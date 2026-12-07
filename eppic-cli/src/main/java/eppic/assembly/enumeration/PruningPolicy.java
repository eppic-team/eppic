package eppic.assembly.enumeration;

/**
 * Decides whether to cut a branch of the search. Needs cluster probabilities
 * ({@link EnumerationOptions#setClusterProbabilities(java.util.Map)}).
 * <p>
 * A branch is all the cluster sets that extend the current set with clusters later in the
 * search order. Its weight is its probability mass, the sum of the probabilities of all those
 * sets whether valid or not, computed with each cluster probability clamped to
 * [{@link #getProbabilityFloor()}, 1 - {@link #getProbabilityFloor()}]. The weight of a
 * branch is an upper bound on the weight it could add to any split; the weight of a split
 * only grows as the search proceeds. The true (unclamped) mass of every pruned branch is
 * added to {@link EnumerationStats#getPrunedProbabilityMass()}.
 */
@FunctionalInterface
public interface PruningPolicy {

	/**
	 * @param branchWeight upper bound on the weight of the branch
	 * @param bestSplitWeight the largest weight of any split found so far, a lower bound on
	 * the largest split weight of the full search
	 * @return true to skip the branch
	 */
	boolean prune(double branchWeight, double bestSplitWeight);

	/**
	 * @return the floor for cluster probabilities in branch and split weights: with a floor, a
	 * cluster scored exactly 0 or 1 still lets the policy weigh the branches that go against
	 * its score. 0 (the default) for the plain probabilities.
	 */
	default double getProbabilityFloor() {
		return 0;
	}

	/**
	 * @return a stricter policy, to redo a search that went beyond its budget
	 * ({@link EnumerationOptions#setSearchBudget(long, int)}); null (the default) if there is none
	 */
	default PruningPolicy tighter() {
		return null;
	}
}
