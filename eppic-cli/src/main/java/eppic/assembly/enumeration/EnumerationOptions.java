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
	private Map<Integer, Double> clusterProbabilities = null;
	private PruningPolicy pruningPolicy = null;
	private long budgetClusterSets = 0;
	private int budgetPassingSplits = 0;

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

	/**
	 * Probability of each interface cluster being biologically relevant. With them, the
	 * probability of a cluster set is the product of p over its clusters and (1 - p) over the
	 * others, and each split gets the summed probability of the sets that give it. Clusters
	 * without a value get 0.5.
	 */
	public EnumerationOptions setClusterProbabilities(Map<Integer, Double> probabilities) {
		this.clusterProbabilities = probabilities == null ? null : new HashMap<>(probabilities);
		return this;
	}

	/**
	 * A policy to cut branches of the search. Needs cluster probabilities. Null (the default)
	 * for an exhaustive search.
	 */
	public EnumerationOptions setPruningPolicy(PruningPolicy policy) {
		this.pruningPolicy = policy;
		return this;
	}

	/**
	 * A budget for a pruned search: when it visits more valid cluster sets, or finds more splits
	 * passing the equivalence filter, than this, the search is redone with
	 * {@link PruningPolicy#tighter()}, as long as there is a tighter policy. The last search
	 * runs to the end (or to {@link #setMaxClusterSets(long)}).
	 * @param maxClusterSets the budget of valid cluster sets, 0 for no limit
	 * @param maxPassingSplits the budget of splits that pass the equivalence filter, 0 for no limit
	 */
	public EnumerationOptions setSearchBudget(long maxClusterSets, int maxPassingSplits) {
		this.budgetClusterSets = maxClusterSets;
		this.budgetPassingSplits = maxPassingSplits;
		return this;
	}

	public long getBudgetClusterSets() {
		return budgetClusterSets;
	}

	public int getBudgetPassingSplits() {
		return budgetPassingSplits;
	}

	/**
	 * @return the cluster probabilities, or null if not set
	 */
	public Map<Integer, Double> getClusterProbabilities() {
		return clusterProbabilities == null ? null : Collections.unmodifiableMap(clusterProbabilities);
	}

	public PruningPolicy getPruningPolicy() {
		return pruningPolicy;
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
