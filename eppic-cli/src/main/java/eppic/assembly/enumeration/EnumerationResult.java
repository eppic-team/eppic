package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The output of {@link AssemblyEnumerator#enumerate()}.
 */
public class EnumerationResult<V extends ChainVertex, E extends InterfaceEdge> {

	private final List<AssemblySet<V, E>> assemblySets;
	private final long numValidClusterSets;
	private final boolean truncated;
	private final List<Integer> clusterIds;

	EnumerationResult(List<AssemblySet<V, E>> assemblySets, long numValidClusterSets, boolean truncated,
			List<Integer> clusterIds) {
		this.assemblySets = Collections.unmodifiableList(assemblySets);
		this.numValidClusterSets = numValidClusterSets;
		this.truncated = truncated;
		this.clusterIds = Collections.unmodifiableList(clusterIds);
	}

	/**
	 * @return one entry per distinct split of the crystal, in the order first found
	 * (the all-monomers split, from the empty cluster set, comes first)
	 */
	public List<AssemblySet<V, E>> getAssemblySets() {
		return assemblySets;
	}

	/**
	 * @return the number of valid cluster sets found, including the empty set
	 */
	public long getNumValidClusterSets() {
		return numValidClusterSets;
	}

	/**
	 * @return true if the search stopped at {@link EnumerationOptions#setMaxClusterSets(long)}
	 */
	public boolean isTruncated() {
		return truncated;
	}

	/**
	 * @return the clusters the search switched on and off (forbidden ones excluded), sorted
	 */
	public List<Integer> getClusterIds() {
		return clusterIds;
	}

	/**
	 * @return one example of every distinct assembly (by canonical form, which includes
	 * composition) over all assembly sets, in the order first found
	 */
	public List<Assembly<V, E>> getDistinctAssemblies() {
		Map<String, Assembly<V, E>> m = new LinkedHashMap<>();
		for (AssemblySet<V, E> s : assemblySets) {
			for (AssemblyKind<V, E> k : s.getKinds()) {
				m.putIfAbsent(k.getCanonicalForm(), k.getExample());
			}
		}
		return new ArrayList<>(m.values());
	}
}
