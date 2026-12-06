package eppic.assembly.enumeration;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Optional constraints and limits for {@link AssemblyEnumerator}.
 * All constraints are monotone: once violated, adding clusters can't fix them,
 * so they are used to prune the search.
 */
public class EnumerationOptions {

	private final Set<Integer> forbiddenClusters = new HashSet<>();
	private int maxChainsPerAssembly = 0;
	private final Map<Integer, Integer> maxCopiesPerEntity = new HashMap<>();
	private long maxClusterSets = 0;
	private boolean keepAllClusterSets = false;

	/**
	 * Clusters that are never engaged.
	 */
	public EnumerationOptions forbidCluster(int clusterId) {
		forbiddenClusters.add(clusterId);
		return this;
	}

	/**
	 * @param max maximum number of chains in any assembly, 0 for no limit
	 */
	public EnumerationOptions setMaxChainsPerAssembly(int max) {
		this.maxChainsPerAssembly = max;
		return this;
	}

	/**
	 * @param entityId the entity
	 * @param max maximum number of copies of the entity in any assembly
	 */
	public EnumerationOptions setMaxCopiesOfEntity(int entityId, int max) {
		maxCopiesPerEntity.put(entityId, max);
		return this;
	}

	/**
	 * Stop the search after this many valid cluster sets. The result is then
	 * flagged as truncated.
	 * @param max the limit, 0 for no limit
	 */
	public EnumerationOptions setMaxClusterSets(long max) {
		this.maxClusterSets = max;
		return this;
	}

	/**
	 * Keep every valid cluster set, not only the largest one per distinct split of
	 * the crystal. Memory grows with the number of valid sets (up to 2^k).
	 */
	public EnumerationOptions setKeepAllClusterSets(boolean keep) {
		this.keepAllClusterSets = keep;
		return this;
	}

	public Set<Integer> getForbiddenClusters() {
		return Collections.unmodifiableSet(forbiddenClusters);
	}

	public int getMaxChainsPerAssembly() {
		return maxChainsPerAssembly;
	}

	public Map<Integer, Integer> getMaxCopiesPerEntity() {
		return Collections.unmodifiableMap(maxCopiesPerEntity);
	}

	public long getMaxClusterSets() {
		return maxClusterSets;
	}

	public boolean isKeepAllClusterSets() {
		return keepAllClusterSets;
	}
}
