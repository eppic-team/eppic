package eppic.assembly.enumeration;

/**
 * Cuts a branch whose weight is below epsilon times the best split weight found so far, or
 * below the absolute weight delta.
 * <p>
 * The relative cut adapts to the scores: the best weight found so far never exceeds the final
 * best, so every branch cut by it weighs less than epsilon times the largest split weight of
 * the full search. With a probability floor f, a cluster set that goes against the scores of m
 * clusters (engaging an unlikely one or leaving out a likely one) weighs at most (f / (1 - f))^m
 * of the best, so the relative cut roughly bounds how many of those a reported assembly can
 * have: about log(epsilon) / log(f / (1 - f)).
 * <p>
 * The absolute cut bounds the work when the probability is spread over very many splits and
 * even the best one weighs little: branches at the same depth of the search are disjoint, so
 * at most k / delta cluster sets are visited for k clusters. It starts at 0; {@link #tighter()}
 * raises it by a factor 10 at a time, for a search that goes beyond its budget
 * ({@link EnumerationOptions#setSearchBudget(long, int)}).
 */
public class WeightPruning implements PruningPolicy {

	/** first non-zero absolute cut tried by {@link #tighter()} */
	public static final double FIRST_DELTA = 1e-6;
	/** largest absolute cut {@link #tighter()} goes to */
	public static final double MAX_DELTA = 0.1;

	private final double epsilon;
	private final double delta;
	private final double probabilityFloor;

	/**
	 * @param epsilon fraction of the best split weight below which a branch is cut, in [0, 1)
	 * @param delta absolute weight below which a branch is cut, in [0, 1)
	 * @param probabilityFloor see {@link PruningPolicy#getProbabilityFloor()}, in [0, 0.5)
	 */
	public WeightPruning(double epsilon, double delta, double probabilityFloor) {
		if (epsilon < 0 || epsilon >= 1) throw new IllegalArgumentException("epsilon must be in [0, 1)");
		if (delta < 0 || delta >= 1) throw new IllegalArgumentException("delta must be in [0, 1)");
		if (probabilityFloor < 0 || probabilityFloor >= 0.5) {
			throw new IllegalArgumentException("probabilityFloor must be in [0, 0.5)");
		}
		this.epsilon = epsilon;
		this.delta = delta;
		this.probabilityFloor = probabilityFloor;
	}

	@Override
	public boolean prune(double branchWeight, double bestSplitWeight) {
		return branchWeight < delta || branchWeight < epsilon * bestSplitWeight;
	}

	@Override
	public double getProbabilityFloor() {
		return probabilityFloor;
	}

	/**
	 * @return the same policy with a 10 times larger absolute cut ({@link #FIRST_DELTA} after 0),
	 * or null beyond {@link #MAX_DELTA}
	 */
	@Override
	public PruningPolicy tighter() {
		double next = delta == 0 ? FIRST_DELTA : delta * 10;
		if (next > MAX_DELTA * 1.0001) return null;
		return new WeightPruning(epsilon, next, probabilityFloor);
	}

	public double getEpsilon() {
		return epsilon;
	}

	public double getDelta() {
		return delta;
	}

	@Override
	public String toString() {
		return String.format("weight below %.3g of the best split or below %.3g, probability floor %.3g", epsilon, delta,
				probabilityFloor);
	}
}
