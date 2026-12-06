package eppic.assembly.xtal;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.zip.GZIPOutputStream;

import javax.vecmath.Matrix4d;

import org.biojava.nbio.structure.Atom;
import org.biojava.nbio.structure.Calc;
import org.biojava.nbio.structure.Chain;
import org.biojava.nbio.structure.Group;
import org.biojava.nbio.structure.io.cif.AbstractCifFileSupplier;
import org.rcsb.cif.CifBuilder;
import org.rcsb.cif.CifIO;
import org.rcsb.cif.model.Category;
import org.rcsb.cif.schema.StandardSchemata;
import org.rcsb.cif.schema.mm.MmCifBlockBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.assembly.AssemblyDescription;
import eppic.assembly.Stoichiometry;
import eppic.assembly.enumeration.Assembly;
import eppic.assembly.enumeration.AssemblyKind;
import eppic.assembly.enumeration.AssemblySet;
import eppic.commons.util.CallType;
import eppic.predictors.InterfaceTypePredictor;

/**
 * One reported assembly of the crystal: a distinct split into finite assemblies, described by
 * the largest set of interface clusters that gives the split and passes the equivalence filter.
 * Disjoint splits (e.g. A + BC) are one XtalAssembly with several kinds.
 */
public class XtalAssembly {

	private static final Logger logger = LoggerFactory.getLogger(XtalAssembly.class);

	private final XtalAssemblies parent;
	private final AssemblySet<XtalChainVertex, XtalInterfaceEdge> set;

	private int id;

	private double score = Double.NaN;
	private double confidence = Double.NaN;
	private CallType call;
	private String callReason;

	private List<AssemblyDescription> descriptions;
	private Map<XtalChainVertex, Matrix4d> packedOperators;

	XtalAssembly(XtalAssemblies parent, AssemblySet<XtalChainVertex, XtalInterfaceEdge> set) {
		if (set.getLargestPassingClusters() == null) {
			throw new IllegalArgumentException("Split " + set + " has no cluster set passing the equivalence filter");
		}
		this.parent = parent;
		this.set = set;
	}

	/**
	 * @return the identifier, from 1, in the order of {@link XtalAssemblies#getAssemblies()}
	 */
	public int getId() {
		return id;
	}

	void setId(int id) {
		this.id = id;
	}

	/**
	 * @return the engaged interface clusters: the largest set giving this split that passes
	 * the equivalence filter
	 */
	public SortedSet<Integer> getClusterIds() {
		return set.getLargestPassingClusters();
	}

	/**
	 * @return the split as found by the enumeration, with all its cluster sets and masses
	 */
	public AssemblySet<XtalChainVertex, XtalInterfaceEdge> getAssemblySet() {
		return set;
	}

	/**
	 * @return every assembly in the unit cell, built with the edges of {@link #getClusterIds()}
	 */
	public List<Assembly<XtalChainVertex, XtalInterfaceEdge>> getAssemblies() {
		return set.getPassingAssemblies();
	}

	/**
	 * @return the distinct kinds of assemblies, in the order first found
	 */
	public List<AssemblyKind<XtalChainVertex, XtalInterfaceEdge>> getKinds() {
		return set.getPassingKinds();
	}

	/**
	 * @return true if the crystal splits into more than one kind of assembly (e.g. A + BC)
	 */
	public boolean isDisjoint() {
		return getKinds().size() > 1;
	}

	/**
	 * @return the number of chains of the largest kind
	 */
	public int getMaxNumChains() {
		int max = 0;
		for (AssemblyKind<XtalChainVertex, XtalInterfaceEdge> k : getKinds()) max = Math.max(max, k.getComposition().getNumChains());
		return max;
	}

	/**
	 * @return the summed probability of the cluster sets giving this split and passing the
	 * equivalence filter, before normalization; NaN without cluster probabilities
	 */
	public double getProbabilityMass() {
		return set.getPassingProbabilityMass();
	}

	/**
	 * @return the score: the probability of this split among the reported ones, NaN if not scored
	 */
	public double getScore() {
		return score;
	}

	void setScore(double score) {
		this.score = score;
	}

	public double getConfidence() {
		return confidence;
	}

	/**
	 * @return the call, null if not scored
	 */
	public CallType getCall() {
		return call;
	}

	void setCall(CallType call) {
		this.call = call;
	}

	public String getCallReason() {
		return callReason;
	}

	void calcConfidence() {
		switch (call) {
		case BIO:
			confidence = score;
			callReason = String.format("Highest biological probability assembly in the crystal (%.2f)", score);
			break;
		case CRYSTAL:
			confidence = 1 - score;
			callReason = String.format("Lower biological probability than another assembly in the crystal (%.2f).", score);
			break;
		default:
			confidence = InterfaceTypePredictor.CONFIDENCE_UNASSIGNED;
			callReason = "There is not enough data to classify this assembly.";
		}
	}

	/**
	 * @return one description per kind of assembly: size, symmetry (from the graph, see
	 * {@link AssemblyKind#getPointGroup()}), stoichiometry, composition and chain identifiers
	 * ("chainId_operatorId") of its example. Needs no coordinates.
	 */
	public List<AssemblyDescription> getDescription() {
		computeDescription();
		return descriptions;
	}

	/**
	 * @return for the chains of one example per kind, the orthonormal operator from the
	 * asymmetric unit chain to its place in the packed structure: each kind centered on its main
	 * symmetry axis and the kinds side by side. Computed on first use: it needs the coordinates
	 * and biojava's symmetry detection
	 */
	public Map<XtalChainVertex, Matrix4d> getPackedOperators() {
		computeGeometry();
		return packedOperators;
	}

	/**
	 * @return the packed operator of the given chain and unit cell operator, or null if that
	 * chain copy is not among the examples in the packed structure
	 */
	public Matrix4d getPackedOperator(String chainId, int operatorId) {
		Matrix4d m = getPackedOperators().get(new XtalChainVertex(chainId, operatorId, 0));
		return m == null ? null : new Matrix4d(m);
	}

	/**
	 * @return copies of the asymmetric unit chains moved to their packed places, in the order of
	 * {@link #getPackedOperators()}, keyed by "chainId_operatorId"
	 */
	public Map<String, Chain> getPackedChains() {
		Map<String, Chain> chains = new LinkedHashMap<>();
		for (Map.Entry<XtalChainVertex, Matrix4d> e : getPackedOperators().entrySet()) {
			XtalChainVertex v = e.getKey();
			Chain c = (Chain) parent.getChain(v.getChainId()).clone();
			Calc.transform(c, e.getValue());
			chains.put(v.getChainId() + "_" + v.getOperatorId(), c);
		}
		return chains;
	}

	private synchronized void computeGeometry() {
		if (packedOperators != null) return;
		AssemblyGeometry geom = AssemblyGeometry.compute(parent.getUnitCellGraph(), getKinds(), parent.getChainOrder());
		this.packedOperators = Collections.unmodifiableMap(geom.packedOperators);
	}

	private synchronized void computeDescription() {
		if (descriptions != null) return;

		List<String> allChains = parent.getChainIds();
		List<Integer> allEntities = parent.getEntityIds();
		List<AssemblyDescription> ds = new ArrayList<>();
		for (int i = 0; i < getKinds().size(); i++) {
			Assembly<XtalChainVertex, XtalInterfaceEdge> a = getKinds().get(i).getExample();
			List<XtalChainVertex> vertices = new ArrayList<>(a.getGraph().vertexSet());
			vertices.sort(parent.getChainOrder());

			List<String> nodeChains = new ArrayList<>();
			List<Integer> nodeEntities = new ArrayList<>();
			StringBuilder chainIds = new StringBuilder();
			for (XtalChainVertex v : vertices) {
				nodeChains.add(v.getChainId());
				nodeEntities.add(v.getEntityId());
				if (chainIds.length() > 0) chainIds.append(',');
				chainIds.append(v.getChainId()).append('_').append(v.getOperatorId());
			}
			Stoichiometry<String> chainSto = new Stoichiometry<>(nodeChains, allChains);
			Stoichiometry<Integer> entitySto = new Stoichiometry<>(nodeEntities, allEntities);

			ds.add(new AssemblyDescription(vertices.size(), getKinds().get(i).getPointGroup(), chainSto.toFormattedString(),
					entitySto.toFormattedString(e -> parent.getUnitCellGraph().getEntityRepChains().get(e)),
					entitySto.toFormattedStringRelettered(), chainIds.toString()));
		}

		StringBuilder sb = new StringBuilder();
		for (AssemblyDescription d : ds) {
			if (sb.length() > 0) sb.append(',');
			sb.append(d.getSize()).append('/').append(d.getStoichiometry()).append('/').append(d.getSymmetry());
		}
		logger.info("Assembly {} size/stoichiometry/symmetry: {}", this, sb);

		this.descriptions = Collections.unmodifiableList(ds);
	}

	/**
	 * Writes the packed structure to a gzipped PDB file, one model per chain.
	 */
	public void writeToPdbFile(File file) throws IOException {
		try (PrintStream ps = new PrintStream(new GZIPOutputStream(new FileOutputStream(file)))) {
			int modelId = 1;
			for (Chain c : getPackedChains().values()) {
				ps.println("MODEL" + String.format("%9d", modelId));
				ps.print(c.toPDB());
				ps.println("TER");
				ps.println("ENDMDL");
				modelId++;
			}
			ps.println("END");
		}
	}

	/**
	 * Writes the packed structure to a gzipped mmCIF file, with author and asym ids
	 * "chainId_operatorId". Atom ids are renumbered if there are symmetry-related copies of a
	 * chain, so that viewers like 3Dmol.js read their atoms as distinct.
	 */
	public void writeToMmCifFile(File file) throws IOException {
		Map<String, Chain> chains = getPackedChains();
		Set<String> uniqueChains = new HashSet<>();
		for (Chain c : chains.values()) uniqueChains.add(c.getName());
		boolean symRelatedChainsExist = chains.size() != uniqueChains.size();

		MmCifBlockBuilder mmCifBlockBuilder = CifBuilder.enterFile(StandardSchemata.MMCIF)
				.enterBlock("eppic_assembly_" + getId());

		List<AbstractCifFileSupplier.WrappedAtom> wrappedAtoms = new ArrayList<>();
		int atomId = 1;
		for (Map.Entry<String, Chain> e : chains.entrySet()) {
			String chainId = e.getKey();
			for (Group g : e.getValue().getAtomGroups()) {
				// altloc groups intentionally not written, as for interfaces (see #220)
				for (Atom a : g.getAtoms()) {
					wrappedAtoms.add(new AbstractCifFileSupplier.WrappedAtom(1, chainId, chainId, a,
							symRelatedChainsExist ? atomId : a.getPDBserial()));
					atomId++;
				}
			}
		}
		Category atomSite = wrappedAtoms.stream().collect(AbstractCifFileSupplier.toAtomSite());
		mmCifBlockBuilder.addCategory(atomSite);

		String mmciftxt = new String(CifIO.writeText(mmCifBlockBuilder.leaveBlock().leaveFile()));
		try (PrintStream ps = new PrintStream(new GZIPOutputStream(new FileOutputStream(file)))) {
			ps.print(mmciftxt);
		}
	}

	/**
	 * @return the engaged cluster ids, e.g. "{1,3}"
	 */
	@Override
	public String toString() {
		return XtalAssemblies.toClusterIdsString(getClusterIds());
	}
}
