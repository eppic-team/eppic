package eppic.assembly.enumeration;

import java.util.Collections;
import java.util.List;
import java.util.SortedSet;

/**
 * One distinct way of splitting the crystal into finite assemblies.
 * <p>
 * Several sets of engaged clusters can produce the same split (e.g. when a cluster only
 * links chains that are already in the same assembly). The split is described with the
 * largest of those sets, {@link #getEngagedClusters()}, which is also the union of all
 * of them.
 */
public class AssemblySet<V extends ChainVertex, E extends InterfaceEdge> {

	private final SortedSet<Integer> engagedClusters;
	private final boolean passesEquivalenceFilter;
	private final SortedSet<Integer> largestPassingClusters;
	private final int numClusterSets;
	private final List<SortedSet<Integer>> allClusterSets;
	private final List<Assembly<V, E>> assemblies;
	private final List<AssemblyKind<V, E>> kinds;

	AssemblySet(SortedSet<Integer> engagedClusters, boolean passesEquivalenceFilter,
			SortedSet<Integer> largestPassingClusters, int numClusterSets, List<SortedSet<Integer>> allClusterSets,
			List<Assembly<V, E>> assemblies, List<AssemblyKind<V, E>> kinds) {
		this.engagedClusters = Collections.unmodifiableSortedSet(engagedClusters);
		this.passesEquivalenceFilter = passesEquivalenceFilter;
		this.largestPassingClusters = largestPassingClusters == null ? null
				: Collections.unmodifiableSortedSet(largestPassingClusters);
		this.numClusterSets = numClusterSets;
		this.allClusterSets = allClusterSets == null ? null : Collections.unmodifiableList(allClusterSets);
		this.assemblies = Collections.unmodifiableList(assemblies);
		this.kinds = Collections.unmodifiableList(kinds);
	}

	/**
	 * @return the largest set of clusters producing this split
	 */
	public SortedSet<Integer> getEngagedClusters() {
		return engagedClusters;
	}

	/**
	 * Equivalence filter on {@link #getEngagedClusters()}: every chain copy of the same
	 * entity takes part in the same engaged interfaces, as (cluster, side) pairs.
	 */
	public boolean passesEquivalenceFilter() {
		return passesEquivalenceFilter;
	}

	/**
	 * @return the largest set of clusters that produces this split and passes the
	 * equivalence filter, or null if none does
	 */
	public SortedSet<Integer> getLargestPassingClusters() {
		return largestPassingClusters;
	}

	/**
	 * @return how many valid cluster sets produce this split
	 */
	public int getNumClusterSets() {
		return numClusterSets;
	}

	/**
	 * @return all cluster sets producing this split, in enumeration order, or null if
	 * {@link EnumerationOptions#setKeepAllClusterSets(boolean)} was not set
	 */
	public List<SortedSet<Integer>> getAllClusterSets() {
		return allClusterSets;
	}

	/**
	 * @return every assembly in the unit cell, including monomers
	 */
	public List<Assembly<V, E>> getAssemblies() {
		return assemblies;
	}

	/**
	 * @return the distinct kinds of assemblies, each with copies per cell
	 */
	public List<AssemblyKind<V, E>> getKinds() {
		return kinds;
	}

	@Override
	public String toString() {
		return "clusters " + engagedClusters + (passesEquivalenceFilter ? "" : " (fails equivalence)") + ": " + kinds;
	}
}
