package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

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
 * <li>A depth-first search adds clusters in increasing order. Engaging a cluster adds all its
 * edges to an {@link OffsetUnionFind}; if an edge closes a cycle with non-zero net translation
 * (or a monotone constraint breaks) the cluster is skipped, and so are all supersets, which
 * can never be finite again. Every valid set is reached exactly once.</li>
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

	/** cluster ids in search order (sorted, forbidden excluded) */
	private final List<Integer> clusterIds;
	/** per cluster position: edges as u, v, tx, ty, tz */
	private final int[][] clusterEdges;
	private final List<List<E>> clusterEdgeObjects;
	/** per cluster position: (node, code) pairs for the equivalence filter */
	private final int[][] clusterSides;
	/** per cluster position: probability of being biologically relevant, or null without probabilities */
	private final double[] prob;

	// search state
	private OffsetUnionFind uf;
	private long numValid;
	private boolean truncated;
	private long numPruned;
	private double prunedMass;
	private double enumeratedMass;
	private double bestSplitMass;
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
		clusterIds = new ArrayList<>(byCluster.keySet());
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

		Map<Integer, Double> probs = options.getClusterProbabilities();
		if (probs == null) {
			prob = null;
			if (options.getPruningPolicy() != null) {
				throw new IllegalArgumentException("A pruning policy needs cluster probabilities");
			}
		} else {
			prob = new double[k];
			for (int c = 0; c < k; c++) prob[c] = probs.getOrDefault(clusterIds.get(c), 0.5);
		}
	}

	/**
	 * Run the enumeration.
	 */
	public EnumerationResult<V, E> enumerate() {
		uf = new OffsetUnionFind(nodeEntity, entities.size());
		numValid = 0;
		truncated = false;
		numPruned = 0;
		prunedMass = prob == null ? Double.NaN : 0;
		enumeratedMass = prob == null ? Double.NaN : 0;
		bestSplitMass = 0;
		groups = new LinkedHashMap<>();

		search(0, new BitSet(), 1.0);

		List<AssemblySet<V, E>> sets = new ArrayList<>();
		for (PartitionGroup g : groups.values()) sets.add(buildAssemblySet(g));
		EnumerationStats stats = new EnumerationStats(clusterIds.size(), numValid, sets.size(), truncated, numPruned,
				prunedMass, enumeratedMass);
		return new EnumerationResult<>(sets, stats, clusterIds);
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
	 */
	private void search(int next, BitSet current, double prefix) {
		if (!record(current, prefix, next)) return;
		double running = prefix;
		for (int c = next; c < clusterIds.size(); c++) {
			double childPrefix = prob == null ? 1.0 : running * prob[c];
			if (prob != null) running *= 1 - prob[c];
			PruningPolicy policy = options.getPruningPolicy();
			if (policy != null && policy.prune(childPrefix, bestSplitMass)) {
				numPruned++;
				prunedMass += childPrefix;
				continue;
			}
			int mark = uf.mark();
			if (engage(c)) {
				current.set(c);
				search(c + 1, current, childPrefix);
				current.clear(c);
			}
			uf.rollback(mark);
			if (truncated) return;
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
	private boolean record(BitSet current, double prefix, int next) {
		if (options.getMaxClusterSets() > 0 && numValid >= options.getMaxClusterSets()) {
			truncated = true;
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
			double m = prefix;
			for (int c = next; c < prob.length; c++) m *= 1 - prob[c];
			g.mass += m;
			if (passes) g.passingMass += m;
			enumeratedMass += m;
			bestSplitMass = Math.max(bestSplitMass, g.mass);
		}
		if (g.largest == null || copy.cardinality() > g.largest.cardinality()) {
			g.largest = copy;
			g.largestPasses = passes;
		}
		if (passes && (g.largestPassing == null || copy.cardinality() > g.largestPassing.cardinality())) {
			g.largestPassing = copy;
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
		List<Assembly<V, E>> assemblies = buildAssemblies(g.key.data, g.largest);
		List<Assembly<V, E>> passingAssemblies = null;
		if (g.largestPassing != null) {
			passingAssemblies = g.largestPassing.equals(g.largest) ? assemblies : buildAssemblies(g.key.data, g.largestPassing);
		}
		List<SortedSet<Integer>> all = null;
		if (options.isKeepAllClusterSets()) {
			all = new ArrayList<>();
			for (BitSet b : g.all) all.add(toIds(b));
		}
		return new AssemblySet<>(toIds(g.largest), g.largestPasses,
				g.largestPassing == null ? null : toIds(g.largestPassing), g.count, all, assemblies, passingAssemblies,
				g.mass, g.passingMass);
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
		for (int c = clusters.nextSetBit(0); c >= 0; c = clusters.nextSetBit(c + 1)) {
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
		final List<BitSet> all = new ArrayList<>();

		PartitionGroup(PartitionKey key) {
			this.key = key;
		}
	}
}
