package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;

import org.jgrapht.Graph;
import org.jgrapht.graph.Pseudograph;

/**
 * Enumerates the sets of interface clusters that can be engaged together without
 * producing an infinite structure, and the finite assemblies each set splits the
 * crystal into.
 * <p>
 * Input: the unit-cell (quotient) graph of the crystal. One vertex per chain copy in the
 * unit cell; one edge per contact, oriented, carrying the integer cell shift from source
 * to target and its interface cluster (see {@link InterfaceEdge}). The edge (u, v, t) and
 * the edge (v, u, -t) are the same contact and must appear only once. The graph must allow
 * multiple edges and loops (e.g. a jgrapht {@link Pseudograph}).
 * <p>
 * Algorithm:
 * <ol>
 * <li>A depth-first search adds clusters in a fixed order: by id, or, with cluster probabilities,
 * most certain (p farthest from 0.5) first. Engaging a cluster adds all its
 * edges to an {@link OffsetUnionFind}; if an edge closes a cycle with non-zero net translation
 * (or a monotone constraint breaks) the cluster is skipped, and so are all supersets, which
 * can never be finite again. Every valid set is reached exactly once, unless a
 * {@link PruningPolicy} cuts its branch.</li>
 * <li>For each valid set, the split of the crystal (which nodes are together, and in which
 * cells) is keyed; sets giving the same split are merged, keeping the largest. The
 * equivalence filter is evaluated for every set.</li>
 * <li>For each distinct split, the assemblies are built as subgraphs with offsets, described
 * by composition and canonical form, and grouped into kinds.</li>
 * </ol>
 */
public class AssemblyEnumerator<V extends ChainVertex, E extends InterfaceEdge> {

	private final Graph<V, E> lattice;
	private final EnumerationOptions options;

	private final List<V> vertices;
	private final Map<V, Integer> index;
	private final int n;
	private final int[] nodeEntity;
	private final List<Integer> entities;
	private final int[] maxPerEntityIdx;

	/** cluster ids in search order (forbidden excluded): by id, or most certain first with probabilities */
	private final List<Integer> clusterIds;
	/** per cluster position: edges as u, v, tx, ty, tz */
	private final int[][] clusterEdges;
	private final List<List<E>> clusterEdgeObjects;
	/** per cluster position: (node, code) pairs for the equivalence filter */
	private final int[][] clusterSides;
	/** per cluster position: probability of being biologically relevant, or null without probabilities */
	private final double[] prob;
	/** per cluster position: product of (1 - p) over the clusters from there on; length k + 1 */
	private final double[] suffixOff;
	/** the pruning policy of the current search, null for none */
	private PruningPolicy policy;
	/** per cluster position: probability as the pruning policy sees it (clamped to its floor), or null without a policy */
	private double[] weightProb;
	private double[] suffixOffWeight;

	// search state
	private OffsetUnionFind uf;
	private long numValid;
	private boolean truncated;
	/** the search went beyond its budget and will be redone with a tighter policy */
	private boolean overBudget;
	private boolean budgeted;
	private int numPassingSplits;
	private long numPruned;
	private double prunedMass;
	private double enumeratedMass;
	/** largest weight of any split found so far: a lower bound on the largest split weight of the full search */
	private double bestSplitWeight;
	private Map<PartitionKey, PartitionGroup> groups;

	public AssemblyEnumerator(Graph<V, E> lattice) {
		this(lattice, new EnumerationOptions());
	}

	public AssemblyEnumerator(Graph<V, E> lattice, EnumerationOptions options) {
		this.lattice = lattice;
		this.options = options;

		vertices = new ArrayList<>(lattice.vertexSet());
		n = vertices.size();
		index = new HashMap<>();
		for (int i = 0; i < n; i++) index.put(vertices.get(i), i);

		TreeSet<Integer> ents = new TreeSet<>();
		for (V v : vertices) ents.add(v.getEntityId());
		entities = new ArrayList<>(ents);
		nodeEntity = new int[n];
		for (int i = 0; i < n; i++) nodeEntity[i] = entities.indexOf(vertices.get(i).getEntityId());
		maxPerEntityIdx = new int[entities.size()];
		for (int e = 0; e < entities.size(); e++) {
			maxPerEntityIdx[e] = options.getMaxCopiesPerEntity().getOrDefault(entities.get(e), 0);
		}

		TreeMap<Integer, List<E>> byCluster = new TreeMap<>();
		for (E e : lattice.edgeSet()) {
			if (options.getForbiddenClusters().contains(e.getClusterId())) continue;
			byCluster.computeIfAbsent(e.getClusterId(), k -> new ArrayList<>()).add(e);
		}
		Map<Integer, Double> probs = options.getClusterProbabilities();
		if (probs == null && options.getPruningPolicy() != null) {
			throw new IllegalArgumentException("A pruning policy needs cluster probabilities");
		}
		List<Integer> ids = new ArrayList<>(byCluster.keySet());
		if (probs != null) {
			// most certain first (p far from 0.5), so that a pruning policy cuts near the top of the tree
			ids.sort(Comparator.comparingDouble((Integer id) -> -Math.abs(probs.getOrDefault(id, 0.5) - 0.5))
					.thenComparingInt(id -> id));
		}
		clusterIds = ids;
		int k = clusterIds.size();
		clusterEdges = new int[k][];
		clusterSides = new int[k][];
		clusterEdgeObjects = new ArrayList<>();
		for (int c = 0; c < k; c++) {
			List<E> es = byCluster.get(clusterIds.get(c));
			clusterEdgeObjects.add(es);
			int[] arr = new int[5 * es.size()];
			int[] sides = new int[4 * es.size()];
			for (int j = 0; j < es.size(); j++) {
				E e = es.get(j);
				int u = index.get(lattice.getEdgeSource(e));
				int v = index.get(lattice.getEdgeTarget(e));
				CellTranslation t = e.getTranslation();
				arr[5 * j] = u;
				arr[5 * j + 1] = v;
				arr[5 * j + 2] = t.x();
				arr[5 * j + 3] = t.y();
				arr[5 * j + 4] = t.z();
				// side 0: isologous; 1: first partner (source); 2: second partner (target).
				// Between two entities the sides are set by the orientation alone: an
				// "isologous" flag there would give copies of one entity different codes
				// when a cluster mixes isologous and heterologous members (e.g. 2bnz)
				boolean iso = e.isIsologous() && nodeEntity[u] == nodeEntity[v];
				sides[4 * j] = u;
				sides[4 * j + 1] = 3 * c + (iso ? 0 : 1);
				sides[4 * j + 2] = v;
				sides[4 * j + 3] = 3 * c + (iso ? 0 : 2);
			}
			clusterEdges[c] = arr;
			clusterSides[c] = sides;
		}

		if (probs == null) {
			prob = null;
			suffixOff = null;
		} else {
			prob = new double[k];
			for (int c = 0; c < k; c++) prob[c] = probs.getOrDefault(clusterIds.get(c), 0.5);
			suffixOff = suffixOff(prob);
		}
	}

	private void setPolicy(PruningPolicy p) {
		policy = p;
		if (p == null) {
			weightProb = null;
			suffixOffWeight = null;
		} else {
			double floor = p.getProbabilityFloor();
			weightProb = new double[prob.length];
			for (int c = 0; c < prob.length; c++) weightProb[c] = Math.min(Math.max(prob[c], floor), 1 - floor);
			suffixOffWeight = suffixOff(weightProb);
		}
	}

	private static double[] suffixOff(double[] p) {
		double[] s = new double[p.length + 1];
		s[p.length] = 1;
		for (int c = p.length - 1; c >= 0; c--) s[c] = s[c + 1] * (1 - p[c]);
		return s;
	}

	/**
	 * Run the enumeration.
	 */
	public EnumerationResult<V, E> enumerate() {
		PruningPolicy p = options.getPruningPolicy();
		int numSearches = 0;
		while (true) {
			setPolicy(p);
			budgeted = p != null && p.tighter() != null
					&& (options.getBudgetClusterSets() > 0 || options.getBudgetPassingSplits() > 0);
			numSearches++;
			runSearch();
			if (!overBudget) break;
			p = p.tighter();
		}
		if (numPruned > 0 || truncated) completeRepresentatives();

		List<AssemblySet<V, E>> sets = new ArrayList<>();
		for (PartitionGroup g : groups.values()) sets.add(buildAssemblySet(g));
		EnumerationStats stats = new EnumerationStats(clusterIds.size(), numValid, sets.size(), truncated, numPruned,
				prunedMass, enumeratedMass, numSearches, policy == null ? null : policy.toString());
		List<Integer> sortedIds = new ArrayList<>(clusterIds);
		Collections.sort(sortedIds);
		return new EnumerationResult<>(sets, stats, sortedIds);
	}

	private void runSearch() {
		uf = new OffsetUnionFind(nodeEntity, entities.size());
		numValid = 0;
		truncated = false;
		overBudget = false;
		numPassingSplits = 0;
		numPruned = 0;
		prunedMass = prob == null ? Double.NaN : 0;
		enumeratedMass = prob == null ? Double.NaN : 0;
		bestSplitWeight = policy == null ? 0 : greedySetWeight();
		groups = new LinkedHashMap<>();
		search(0, new BitSet(), 1.0, 1.0);
	}

	/**
	 * After an incomplete search, the largest cluster set of a split may lie in a branch that was
	 * not visited. The sets giving one split are closed under union, so the largest one is the
	 * found set plus every cluster whose edges all fall within the split's assemblies: extend the
	 * representatives to it, so that a split is reported under the same clusters as by an
	 * exhaustive search. The largest passing set is extended too, greedily, within it.
	 */
	private void completeRepresentatives() {
		for (PartitionGroup g : groups.values()) {
			uf = new OffsetUnionFind(nodeEntity, entities.size());
			for (int c = g.largest.nextSetBit(0); c >= 0; c = g.largest.nextSetBit(c + 1)) engage(c);
			BitSet union = (BitSet) g.largest.clone();
			for (int c = 0; c < clusterIds.size(); c++) {
				if (union.get(c)) continue;
				int mark = uf.mark();
				boolean within = true;
				int[] es = clusterEdges[c];
				for (int j = 0; j < es.length && within; j += 5) {
					within = uf.addEdge(es[j], es[j + 1], es[j + 2], es[j + 3], es[j + 4]) == OffsetUnionFind.AddResult.CYCLE_OK;
				}
				uf.rollback(mark);
				if (within) union.set(c);
			}
			if (union.equals(g.largest)) continue;
			g.largest = union;
			g.largestPasses = passesEquivalence(union);
			if (g.largestPasses) {
				g.largestPassing = union;
			} else if (g.largestPassing != null) {
				BitSet passing = (BitSet) g.largestPassing.clone();
				for (int c = union.nextSetBit(0); c >= 0; c = union.nextSetBit(c + 1)) {
					if (passing.get(c)) continue;
					passing.set(c);
					if (!passesEquivalence(passing)) passing.clear(c);
				}
				g.largestPassing = passing;
			}
		}
	}

	/**
	 * A starting bound for pruning: the weight of the valid set built by engaging, in search
	 * order, every cluster with p above 0.5 that keeps the set valid. A set's weight is at most
	 * that of its split, so this is at most the largest split weight.
	 */
	private double greedySetWeight() {
		uf = new OffsetUnionFind(nodeEntity, entities.size());
		double w = 1;
		for (int c = 0; c < clusterIds.size(); c++) {
			boolean on = false;
			if (weightProb[c] > 0.5) {
				int mark = uf.mark();
				on = engage(c);
				if (!on) uf.rollback(mark);
			}
			w *= on ? weightProb[c] : 1 - weightProb[c];
		}
		uf = new OffsetUnionFind(nodeEntity, entities.size());
		return w;
	}

	/**
	 * Evaluate one given set of clusters, without searching: e.g. to check a set found
	 * elsewhere.
	 * @param clusters cluster ids to engage. Ids with no edges in the graph are ignored.
	 * @return the assembly set for exactly these clusters, or null if they make an infinite
	 * structure, break a constraint or include a forbidden cluster
	 */
	public AssemblySet<V, E> evaluate(java.util.Set<Integer> clusters) {
		uf = new OffsetUnionFind(nodeEntity, entities.size());
		BitSet set = new BitSet();
		for (int id : clusters) {
			if (options.getForbiddenClusters().contains(id)) return null;
			int c = clusterIds.indexOf(id);
			if (c < 0) continue;
			if (!engage(c)) return null;
			set.set(c);
		}
		PartitionGroup g = new PartitionGroup(currentPartition());
		g.count = 1;
		g.mass = setMass(set);
		g.passingMass = 0;
		g.largest = set;
		g.largestPasses = passesEquivalence(set);
		g.largestPassing = g.largestPasses ? set : null;
		if (g.largestPasses) g.passingMass = g.mass;
		g.all.add(set);
		return buildAssemblySet(g);
	}

	/**
	 * @param prefix with probabilities: product of p over the clusters in current and of
	 * (1 - p) over the clusters before next that are not in current. It is also the total
	 * mass of all sets in this branch (current plus any clusters from next on).
	 * @param weight the same as prefix with the probabilities the pruning policy sees
	 */
	private void search(int next, BitSet current, double prefix, double weight) {
		if (!record(current, prefix, weight, next)) return;
		double running = prefix;
		double runningWeight = weight;
		for (int c = next; c < clusterIds.size(); c++) {
			double childPrefix = prob == null ? 1.0 : running * prob[c];
			if (prob != null) running *= 1 - prob[c];
			double childWeight = 1.0;
			if (policy != null) {
				childWeight = runningWeight * weightProb[c];
				runningWeight *= 1 - weightProb[c];
				if (policy.prune(childWeight, bestSplitWeight)) {
					numPruned++;
					prunedMass += childPrefix;
					continue;
				}
			}
			int mark = uf.mark();
			if (engage(c)) {
				current.set(c);
				search(c + 1, current, childPrefix, childWeight);
				current.clear(c);
			}
			uf.rollback(mark);
			if (truncated || overBudget) return;
		}
	}

	/**
	 * @return product of p over the set and (1 - p) over the other clusters, NaN without probabilities
	 */
	private double setMass(BitSet set) {
		if (prob == null) return Double.NaN;
		double m = 1;
		for (int c = 0; c < prob.length; c++) m *= set.get(c) ? prob[c] : 1 - prob[c];
		return m;
	}

	/**
	 * Add all edges of cluster c. On false the caller rolls back.
	 */
	private boolean engage(int c) {
		int[] es = clusterEdges[c];
		int maxChains = options.getMaxChainsPerAssembly();
		for (int j = 0; j < es.length; j += 5) {
			OffsetUnionFind.AddResult r = uf.addEdge(es[j], es[j + 1], es[j + 2], es[j + 3], es[j + 4]);
			if (r == OffsetUnionFind.AddResult.INFINITE) return false;
			if (r == OffsetUnionFind.AddResult.MERGED) {
				int root = uf.find(es[j]);
				if (maxChains > 0 && uf.componentSize(root) > maxChains) return false;
				for (int e = 0; e < maxPerEntityIdx.length; e++) {
					if (maxPerEntityIdx[e] > 0 && uf.entityCount(root, e) > maxPerEntityIdx[e]) return false;
				}
			}
		}
		return true;
	}

	/**
	 * Record the current valid set.
	 * @return false if the search must stop
	 */
	private boolean record(BitSet current, double prefix, double weight, int next) {
		if (options.getMaxClusterSets() > 0 && numValid >= options.getMaxClusterSets()) {
			truncated = true;
			return false;
		}
		if (budgeted && options.getBudgetClusterSets() > 0 && numValid >= options.getBudgetClusterSets()) {
			overBudget = true;
			return false;
		}
		numValid++;
		PartitionKey key = currentPartition();
		PartitionGroup g = groups.computeIfAbsent(key, PartitionGroup::new);
		boolean passes = passesEquivalence(current);
		BitSet copy = (BitSet) current.clone();
		g.count++;
		if (prob != null) {
			// clusters from next on are all off for this set
			double m = prefix * suffixOff[next];
			g.mass += m;
			if (passes) g.passingMass += m;
			enumeratedMass += m;
		}
		if (policy != null) {
			// group weights only grow, so the best one is a lower bound on the final best
			g.weight += weight * suffixOffWeight[next];
			bestSplitWeight = Math.max(bestSplitWeight, g.weight);
		}
		if (g.largest == null || copy.cardinality() > g.largest.cardinality()) {
			g.largest = copy;
			g.largestPasses = passes;
		}
		if (passes && g.largestPassing == null) numPassingSplits++;
		if (passes && (g.largestPassing == null || copy.cardinality() > g.largestPassing.cardinality())) {
			g.largestPassing = copy;
		}
		if (budgeted && options.getBudgetPassingSplits() > 0 && numPassingSplits > options.getBudgetPassingSplits()) {
			overBudget = true;
			return false;
		}
		if (options.isKeepAllClusterSets()) g.all.add(copy);
		return true;
	}

	/**
	 * For each node: index of the anchor (lowest-index node of its component) and its
	 * offset relative to the anchor.
	 */
	private PartitionKey currentPartition() {
		int[] key = new int[4 * n];
		int[] rootAnchor = new int[n];
		Arrays.fill(rootAnchor, -1);
		int[] anchorOff = new int[3 * n];
		for (int i = 0; i < n; i++) {
			int r = uf.find(i);
			int[] o = uf.lastOffset();
			if (rootAnchor[r] < 0) {
				rootAnchor[r] = i;
				anchorOff[3 * r] = o[0];
				anchorOff[3 * r + 1] = o[1];
				anchorOff[3 * r + 2] = o[2];
			}
			key[4 * i] = rootAnchor[r];
			key[4 * i + 1] = o[0] - anchorOff[3 * r];
			key[4 * i + 2] = o[1] - anchorOff[3 * r + 1];
			key[4 * i + 3] = o[2] - anchorOff[3 * r + 2];
		}
		return new PartitionKey(key);
	}

	/**
	 * Every node of the same entity must take part in the same multiset of engaged
	 * (cluster, side) pairs.
	 */
	private boolean passesEquivalence(BitSet current) {
		int[] counts = new int[n];
		for (int c = current.nextSetBit(0); c >= 0; c = current.nextSetBit(c + 1)) {
			int[] s = clusterSides[c];
			for (int j = 0; j < s.length; j += 2) counts[s[j]]++;
		}
		int[][] lists = new int[n][];
		for (int i = 0; i < n; i++) lists[i] = new int[counts[i]];
		Arrays.fill(counts, 0);
		for (int c = current.nextSetBit(0); c >= 0; c = current.nextSetBit(c + 1)) {
			int[] s = clusterSides[c];
			for (int j = 0; j < s.length; j += 2) lists[s[j]][counts[s[j]]++] = s[j + 1];
		}
		int[] firstOfEntity = new int[entities.size()];
		Arrays.fill(firstOfEntity, -1);
		for (int i = 0; i < n; i++) {
			Arrays.sort(lists[i]);
			int e = nodeEntity[i];
			if (firstOfEntity[e] < 0) firstOfEntity[e] = i;
			else if (!Arrays.equals(lists[i], lists[firstOfEntity[e]])) return false;
		}
		return true;
	}

	private AssemblySet<V, E> buildAssemblySet(PartitionGroup g) {
		// built on demand: most splits of a large search are never looked at
		int[] key = g.key.data;
		BitSet largest = g.largest;
		BitSet largestPassing = g.largestPassing;
		boolean sameAsLargest = largestPassing != null && largestPassing.equals(largest);
		Supplier<List<Assembly<V, E>>> passingAssemblies = largestPassing == null || sameAsLargest ? null
				: () -> buildAssemblies(key, largestPassing);
		List<SortedSet<Integer>> all = null;
		if (options.isKeepAllClusterSets()) {
			all = new ArrayList<>();
			for (BitSet b : g.all) all.add(toIds(b));
		}
		return new AssemblySet<>(toIds(g.largest), g.largestPasses,
				g.largestPassing == null ? null : toIds(g.largestPassing), g.count, all,
				() -> buildAssemblies(key, largest), passingAssemblies, sameAsLargest, g.mass, g.passingMass);
	}

	/**
	 * The assemblies of a split, with the edges of the given clusters.
	 */
	private List<Assembly<V, E>> buildAssemblies(int[] key, BitSet clusters) {
		// components keyed by anchor index, in anchor order
		Map<Integer, Pseudograph<V, E>> graphs = new LinkedHashMap<>();
		Map<Integer, Map<V, CellTranslation>> offsets = new HashMap<>();
		for (int i = 0; i < n; i++) {
			int anchor = key[4 * i];
			V v = vertices.get(i);
			graphs.computeIfAbsent(anchor, a -> newGraph()).addVertex(v);
			offsets.computeIfAbsent(anchor, a -> new LinkedHashMap<>())
					.put(v, new CellTranslation(key[4 * i + 1], key[4 * i + 2], key[4 * i + 3]));
		}
		// clusters in id order, whatever the search order
		List<Integer> positions = new ArrayList<>();
		for (int c = clusters.nextSetBit(0); c >= 0; c = clusters.nextSetBit(c + 1)) positions.add(c);
		positions.sort(Comparator.comparingInt(clusterIds::get));
		for (int c : positions) {
			for (E e : clusterEdgeObjects.get(c)) {
				V s = lattice.getEdgeSource(e);
				V t = lattice.getEdgeTarget(e);
				int anchor = key[4 * index.get(s)];
				graphs.get(anchor).addEdge(s, t, e);
			}
		}
		List<Assembly<V, E>> assemblies = new ArrayList<>();
		for (Map.Entry<Integer, Pseudograph<V, E>> en : graphs.entrySet()) {
			assemblies.add(new Assembly<>(en.getValue(), offsets.get(en.getKey())));
		}
		return assemblies;
	}

	private SortedSet<Integer> toIds(BitSet b) {
		SortedSet<Integer> s = new TreeSet<>();
		for (int c = b.nextSetBit(0); c >= 0; c = b.nextSetBit(c + 1)) s.add(clusterIds.get(c));
		return s;
	}

	private Pseudograph<V, E> newGraph() {
		return new Pseudograph<>((s, t) -> {
			throw new UnsupportedOperationException("Assembly graphs hold the lattice graph's edges only");
		});
	}

	private record PartitionKey(int[] data) {
		@Override
		public boolean equals(Object o) {
			return o instanceof PartitionKey k && Arrays.equals(k.data, data);
		}

		@Override
		public int hashCode() {
			return Arrays.hashCode(data);
		}
	}

	private static final class PartitionGroup {
		final PartitionKey key;
		int count;
		BitSet largest;
		boolean largestPasses;
		BitSet largestPassing;
		double mass;
		double passingMass;
		double weight;
		final List<BitSet> all = new ArrayList<>();

		PartitionGroup(PartitionKey key) {
			this.key = key;
		}
	}
}
