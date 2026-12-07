package eppic.assembly.enumeration;

/**
 * Figures about how an enumeration went, to report alongside its results.
 */
public final class EnumerationStats {

	private final int numClusters;
	private final long numValidClusterSets;
	private final int numSplits;
	private final boolean truncated;
	private final long numPrunedBranches;
	private final double prunedProbabilityMass;
	private final double enumeratedProbabilityMass;
	private final int numSearches;
	private final String pruningPolicy;

	EnumerationStats(int numClusters, long numValidClusterSets, int numSplits, boolean truncated, long numPrunedBranches,
			double prunedProbabilityMass, double enumeratedProbabilityMass, int numSearches, String pruningPolicy) {
		this.numSearches = numSearches;
		this.pruningPolicy = pruningPolicy;
		this.numClusters = numClusters;
		this.numValidClusterSets = numValidClusterSets;
		this.numSplits = numSplits;
		this.truncated = truncated;
		this.numPrunedBranches = numPrunedBranches;
		this.prunedProbabilityMass = prunedProbabilityMass;
		this.enumeratedProbabilityMass = enumeratedProbabilityMass;
	}

	/**
	 * @return number of interface clusters the search switched on and off
	 */
	public int getNumClusters() {
		return numClusters;
	}

	/**
	 * @return number of valid (finite, within constraints) cluster sets found, including the empty set
	 */
	public long getNumValidClusterSets() {
		return numValidClusterSets;
	}

	/**
	 * @return number of distinct splits of the crystal found
	 */
	public int getNumSplits() {
		return numSplits;
	}

	/**
	 * @return true if the search stopped at {@link EnumerationOptions#setMaxClusterSets(long)}
	 */
	public boolean isTruncated() {
		return truncated;
	}

	/**
	 * @return number of branches cut by the {@link PruningPolicy}
	 */
	public long getNumPrunedBranches() {
		return numPrunedBranches;
	}

	/**
	 * @return upper bound on the probability mass of the valid cluster sets skipped by pruning,
	 * NaN without cluster probabilities
	 */
	public double getPrunedProbabilityMass() {
		return prunedProbabilityMass;
	}

	/**
	 * @return total probability mass of the valid cluster sets found, NaN without cluster probabilities
	 */
	public double getEnumeratedProbabilityMass() {
		return enumeratedProbabilityMass;
	}

	/**
	 * @return number of searches run: more than 1 if a search went beyond its budget and was
	 * redone with a tighter pruning policy. The other figures are those of the last search.
	 */
	public int getNumSearches() {
		return numSearches;
	}

	/**
	 * @return the pruning policy of the last search, as text; null without pruning
	 */
	public String getPruningPolicy() {
		return pruningPolicy;
	}

	/**
	 * @return true if every valid cluster set was visited: not truncated and nothing pruned
	 */
	public boolean isExhaustive() {
		return !truncated && numPrunedBranches == 0;
	}

	@Override
	public String toString() {
		return String.format("%d clusters, %d valid cluster sets, %d splits%s%s", numClusters, numValidClusterSets, numSplits,
				truncated ? ", truncated" : "",
				numPrunedBranches > 0 ? String.format(", %d branches pruned (mass <= %.3g)", numPrunedBranches, prunedProbabilityMass) : "")
				+ (numSearches > 1 ? String.format(", %d searches", numSearches) : "")
				+ (pruningPolicy != null ? ", pruning: " + pruningPolicy : "");
	}
}
