package eppic.assembly.enumeration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.function.Supplier;

/**
 * One distinct way of splitting the crystal into finite assemblies.
 * <p>
 * Several sets of engaged clusters can produce the same split (e.g. when a cluster only
 * links chains that are already in the same assembly). The split is described with the
 * largest of those sets, {@link #getEngagedClusters()}, which is also the union of all
 * of them.
 * <p>
 * The assemblies are built on first access: a large search can find many splits, most of
 * which are never looked at (e.g. those that fail the equivalence filter).
 */
public class AssemblySet<V extends ChainVertex, E extends InterfaceEdge> {

	private final SortedSet<Integer> engagedClusters;
	private final boolean passesEquivalenceFilter;
	private final SortedSet<Integer> largestPassingClusters;
	private final int numClusterSets;
	private final List<SortedSet<Integer>> allClusterSets;
	private Supplier<List<Assembly<V, E>>> assembliesSupplier;
	private Supplier<List<Assembly<V, E>>> passingAssembliesSupplier;
	private final boolean passingSameAsLargest;
	private List<Assembly<V, E>> assemblies;
	private List<AssemblyKind<V, E>> kinds;
	private List<Assembly<V, E>> passingAssemblies;
	private List<AssemblyKind<V, E>> passingKinds;
	private final double probabilityMass;
	private final double passingProbabilityMass;

	AssemblySet(SortedSet<Integer> engagedClusters, boolean passesEquivalenceFilter,
			SortedSet<Integer> largestPassingClusters, int numClusterSets, List<SortedSet<Integer>> allClusterSets,
			Supplier<List<Assembly<V, E>>> assemblies, Supplier<List<Assembly<V, E>>> passingAssemblies,
			boolean passingSameAsLargest, double probabilityMass, double passingProbabilityMass) {
		this.engagedClusters = Collections.unmodifiableSortedSet(engagedClusters);
		this.passesEquivalenceFilter = passesEquivalenceFilter;
		this.largestPassingClusters = largestPassingClusters == null ? null
				: Collections.unmodifiableSortedSet(largestPassingClusters);
		this.numClusterSets = numClusterSets;
		this.allClusterSets = allClusterSets == null ? null : Collections.unmodifiableList(allClusterSets);
		this.assembliesSupplier = assemblies;
		this.passingAssembliesSupplier = passingAssemblies;
		this.passingSameAsLargest = passingSameAsLargest;
		this.probabilityMass = probabilityMass;
		this.passingProbabilityMass = passingProbabilityMass;
	}

	private void buildLargest() {
		if (kinds != null) return;
		List<Assembly<V, E>> l = assembliesSupplier.get();
		assemblies = Collections.unmodifiableList(l);
		kinds = groupIntoKinds(l);
		assembliesSupplier = null;
	}

	private void buildPassing() {
		if (passingKinds != null || passingAssembliesSupplier == null && !passingSameAsLargest) return;
		if (passingSameAsLargest) {
			buildLargest();
			passingAssemblies = assemblies;
			passingKinds = kinds;
		} else {
			List<Assembly<V, E>> l = passingAssembliesSupplier.get();
			passingAssemblies = Collections.unmodifiableList(l);
			passingKinds = groupIntoKinds(l);
		}
		passingAssembliesSupplier = null;
	}

	private static <V extends ChainVertex, E extends InterfaceEdge> List<AssemblyKind<V, E>> groupIntoKinds(
			List<Assembly<V, E>> assemblies) {
		Map<String, List<Assembly<V, E>>> byForm = new LinkedHashMap<>();
		for (Assembly<V, E> a : assemblies) byForm.computeIfAbsent(a.getCanonicalForm(), f -> new ArrayList<>()).add(a);
		List<AssemblyKind<V, E>> kinds = new ArrayList<>();
		for (List<Assembly<V, E>> l : byForm.values()) kinds.add(new AssemblyKind<>(l));
		return Collections.unmodifiableList(kinds);
	}

	/**
	 * @return the assemblies with the edges of {@link #getLargestPassingClusters()}, or null if
	 * no cluster set of this split passes the equivalence filter
	 */
	public List<Assembly<V, E>> getPassingAssemblies() {
		buildPassing();
		return passingAssemblies;
	}

	/**
	 * @return the kinds of {@link #getPassingAssemblies()}, or null
	 */
	public List<AssemblyKind<V, E>> getPassingKinds() {
		buildPassing();
		return passingKinds;
	}

	/**
	 * @return summed probability of all valid cluster sets giving this split, NaN without
	 * cluster probabilities. With pruning, only of the sets visited.
	 */
	public double getProbabilityMass() {
		return probabilityMass;
	}

	/**
	 * @return summed probability of the cluster sets giving this split that pass the
	 * equivalence filter, NaN without cluster probabilities
	 */
	public double getPassingProbabilityMass() {
		return passingProbabilityMass;
	}

	/**
	 * @return true if the crystal splits into more than one kind of assembly (e.g. A + BC)
	 */
	public boolean isDisjoint() {
		return getKinds().size() > 1;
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
		buildLargest();
		return assemblies;
	}

	/**
	 * @return the distinct kinds of assemblies, each with copies per cell
	 */
	public List<AssemblyKind<V, E>> getKinds() {
		buildLargest();
		return kinds;
	}

	@Override
	public String toString() {
		return "clusters " + engagedClusters + (passesEquivalenceFilter ? "" : " (fails equivalence)") + ": " + getKinds();
	}
}
