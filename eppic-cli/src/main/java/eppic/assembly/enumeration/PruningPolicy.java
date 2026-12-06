package eppic.assembly.enumeration;

/**
 * Decides whether to cut a branch of the search. Needs cluster probabilities
 * ({@link EnumerationOptions#setClusterProbabilities(java.util.Map)}).
 * <p>
 * A branch is all the cluster sets that extend the current set with clusters later in the
 * search order. Its probability mass, the sum of the probabilities of all those sets
 * whether valid or not, is an upper bound on the mass the branch could add to any split.
 * The mass of every pruned branch is added to {@link EnumerationStats#getPrunedProbabilityMass()}.
 */
@FunctionalInterface
public interface PruningPolicy {

	/**
	 * @param branchMass upper bound on the probability mass of the branch
	 * @param bestSplitMass the largest probability mass of any split found so far
	 * @return true to skip the branch
	 */
	boolean prune(double branchMass, double bestSplitMass);
}
