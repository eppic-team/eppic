package eppic.assembly.xtal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.biojava.nbio.structure.Chain;
import org.biojava.nbio.structure.EntityInfo;
import org.biojava.nbio.structure.EntityType;
import org.biojava.nbio.structure.Structure;
import org.biojava.nbio.structure.contact.StructureInterface;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.EppicParams;
import eppic.assembly.enumeration.AssemblyEnumerator;
import eppic.assembly.enumeration.AssemblySet;
import eppic.assembly.enumeration.EnumerationOptions;
import eppic.assembly.enumeration.EnumerationResult;
import eppic.assembly.enumeration.EnumerationStats;
import eppic.commons.util.CallType;

/**
 * The assemblies of a crystal: builds the unit cell graph, enumerates its splits into finite
 * assemblies and reports, scores and describes those that pass the equivalence filter.
 * <p>
 * Reported assemblies are sorted like EPPIC always did: by size, then with more engaged
 * clusters first, then by cluster ids; and numbered from 1 in that order.
 * <p>
 * With cluster probabilities, the score of an assembly is the probability mass of its split
 * (summed over the cluster sets that give it and pass the filter), normalized over all reported
 * assemblies, and the highest scoring one is called BIO.
 */
public class XtalAssemblies implements Iterable<XtalAssembly> {

	private static final Logger logger = LoggerFactory.getLogger(XtalAssemblies.class);

	/** Interim limit on cluster sets visited, until the search is pruned by score */
	public static final long DEF_MAX_CLUSTER_SETS = 1_000_000;

	private final UnitCellGraph unitCellGraph;
	private final EnumerationOptions options;
	private final EnumerationResult<XtalChainVertex, XtalInterfaceEdge> result;
	private final List<XtalAssembly> assemblies;

	private final Map<String, Chain> chains = new LinkedHashMap<>();
	private final List<Integer> entityIds = new ArrayList<>();
	private final Comparator<XtalChainVertex> chainOrder;

	private boolean scored = false;

	/**
	 * Enumerates with the default options and scores if probabilities are given.
	 * @param structure the asymmetric unit
	 * @param interfaces all interfaces of the crystal, with their clusters
	 * @param clusterProbabilities probability of each interface cluster being biologically
	 * relevant, or null to skip scoring
	 */
	public XtalAssemblies(Structure structure, List<StructureInterface> interfaces, Map<Integer, Double> clusterProbabilities) {
		this(UnitCellGraph.build(structure, interfaces), getDefaultOptions(clusterProbabilities));
	}

	/**
	 * Enumerates with the given options and scores if they have cluster probabilities.
	 */
	public XtalAssemblies(UnitCellGraph unitCellGraph, EnumerationOptions options) {
		this.unitCellGraph = unitCellGraph;
		this.options = options;

		for (Chain c : unitCellGraph.getStructure().getPolyChains()) {
			if (unitCellGraph.getChainEntities().containsKey(c.getName())) chains.putIfAbsent(c.getName(), c);
		}
		for (EntityInfo e : unitCellGraph.getStructure().getEntityInfos()) {
			if (e.getType() == EntityType.POLYMER && unitCellGraph.getEntityRepChains().containsKey(e.getMolId())) {
				entityIds.add(e.getMolId());
			}
		}
		for (int e : unitCellGraph.getEntityRepChains().keySet()) {
			if (!entityIds.contains(e)) entityIds.add(e);
		}
		Map<String, Integer> chainIndex = new HashMap<>();
		for (String c : chains.keySet()) chainIndex.put(c, chainIndex.size());
		chainOrder = Comparator.<XtalChainVertex>comparingInt(v -> chainIndex.get(v.getChainId()))
				.thenComparingInt(XtalChainVertex::getOperatorId);

		this.result = new AssemblyEnumerator<>(unitCellGraph.getGraph(), options).enumerate();
		logger.info("Assembly enumeration: {}", result.getStats());
		if (result.isTruncated()) {
			logger.warn("Assembly enumeration stopped after {} cluster sets: the list of assemblies is incomplete",
					result.getNumValidClusterSets());
		}

		List<XtalAssembly> list = new ArrayList<>();
		for (AssemblySet<XtalChainVertex, XtalInterfaceEdge> s : result.getAssemblySets()) {
			if (s.getLargestPassingClusters() != null) list.add(new XtalAssembly(this, s));
		}
		list.sort(ASSEMBLY_ORDER);
		for (int i = 0; i < list.size(); i++) list.get(i).setId(i + 1);
		this.assemblies = Collections.unmodifiableList(list);

		if (options.getClusterProbabilities() != null) score();
	}

	/**
	 * Options used by the pipeline: the interim cap on cluster sets and the probabilities, if any.
	 */
	public static EnumerationOptions getDefaultOptions(Map<Integer, Double> clusterProbabilities) {
		return new EnumerationOptions()
				.setMaxClusterSets(DEF_MAX_CLUSTER_SETS)
				.setClusterProbabilities(clusterProbabilities);
	}

	private static final Comparator<XtalAssembly> ASSEMBLY_ORDER = (a0, a1) -> {
		int c = Integer.compare(a0.getMaxNumChains(), a1.getMaxNumChains());
		if (c != 0) return c;
		List<Integer> ids0 = new ArrayList<>(a0.getClusterIds());
		List<Integer> ids1 = new ArrayList<>(a1.getClusterIds());
		if (ids0.size() != ids1.size()) return Integer.compare(ids1.size(), ids0.size());
		for (int i = 0; i < ids0.size(); i++) {
			c = Integer.compare(ids0.get(i), ids1.get(i));
			if (c != 0) return c;
		}
		return 0;
	};

	private void score() {
		double sum = 0;
		double max = -1;
		XtalAssembly best = null;
		for (XtalAssembly a : assemblies) {
			double p = a.getProbabilityMass();
			sum += p;
			// strictly greater: ties go to the first one, i.e. the smallest assembly
			if (p > max) {
				max = p;
				best = a;
			}
		}

		boolean normalize = true;
		if (sum < EppicParams.MIN_TOTAL_ASSEMBLY_SCORE) {
			logger.warn("The total probability of valid assemblies is only {}. Assembly enumeration may be incomplete.",
					String.format("%.2f", sum));
			normalize = false;
		}
		for (XtalAssembly a : assemblies) {
			a.setScore(normalize ? a.getProbabilityMass() / sum : a.getProbabilityMass());
			a.setCall(a == best ? CallType.BIO : CallType.CRYSTAL);
			a.calcConfidence();
		}
		scored = true;
	}

	/**
	 * @return true if the assemblies have scores and calls
	 */
	public boolean isScored() {
		return scored;
	}

	/**
	 * @return the reported assemblies, sorted and numbered from 1
	 */
	public List<XtalAssembly> getAssemblies() {
		return assemblies;
	}

	/**
	 * @return the assembly with the given id, or null
	 */
	public XtalAssembly getAssembly(int id) {
		return id >= 1 && id <= assemblies.size() ? assemblies.get(id - 1) : null;
	}

	public int size() {
		return assemblies.size();
	}

	@Override
	public Iterator<XtalAssembly> iterator() {
		return assemblies.iterator();
	}

	public UnitCellGraph getUnitCellGraph() {
		return unitCellGraph;
	}

	public Structure getStructure() {
		return unitCellGraph.getStructure();
	}

	public EnumerationOptions getOptions() {
		return options;
	}

	/**
	 * @return the raw enumeration, with every split including those failing the equivalence filter
	 */
	public EnumerationResult<XtalChainVertex, XtalInterfaceEdge> getEnumerationResult() {
		return result;
	}

	public EnumerationStats getStats() {
		return result.getStats();
	}

	/**
	 * @return the asymmetric unit polymer chain with the given name
	 */
	Chain getChain(String chainId) {
		return chains.get(chainId);
	}

	/**
	 * @return the names of the polymer chains in the graph, in the order of the structure
	 */
	List<String> getChainIds() {
		return new ArrayList<>(chains.keySet());
	}

	/**
	 * @return the polymer entity ids in the graph, in the order of the structure
	 */
	List<Integer> getEntityIds() {
		return entityIds;
	}

	Comparator<XtalChainVertex> getChainOrder() {
		return chainOrder;
	}

	/**
	 * @return the cluster ids as EPPIC writes them, e.g. "{1,3}"
	 */
	public static String toClusterIdsString(Collection<Integer> clusterIds) {
		return clusterIds.stream().sorted().map(String::valueOf).collect(Collectors.joining(",", "{", "}"));
	}
}
