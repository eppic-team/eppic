package eppic.assembly.enumeration;

import static eppic.assembly.enumeration.TestLattice.t;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.junit.Test;

import eppic.assembly.enumeration.TestLattice.Edge;
import eppic.assembly.enumeration.TestLattice.Vertex;

public class AssemblyEnumeratorTest {

	private static EnumerationResult<Vertex, Edge> run(TestLattice l) {
		return new AssemblyEnumerator<>(l.graph).enumerate();
	}

	private static EnumerationResult<Vertex, Edge> run(TestLattice l, EnumerationOptions o) {
		return new AssemblyEnumerator<>(l.graph, o).enumerate();
	}

	private static Set<Set<Integer>> engagedSets(EnumerationResult<Vertex, Edge> r) {
		return r.getAssemblySets().stream().map(s -> (Set<Integer>) new TreeSet<>(s.getEngagedClusters()))
				.collect(Collectors.toSet());
	}

	private static AssemblySet<Vertex, Edge> setWith(EnumerationResult<Vertex, Edge> r, Integer... clusters) {
		Set<Integer> want = new TreeSet<>(Arrays.asList(clusters));
		return r.getAssemblySets().stream().filter(s -> s.getEngagedClusters().equals(want)).findFirst()
				.orElseThrow(() -> new AssertionError("No assembly set with clusters " + want));
	}

	private static Set<Integer> s(Integer... ids) {
		return new TreeSet<>(Arrays.asList(ids));
	}

	@Test
	public void testTranslationContactNeverEngaged() {
		// P1, one chain touching its own copy in the next cell
		TestLattice l = new TestLattice();
		Vertex a = l.v("A", 0, 1);
		l.iso(a, a, 1, 1, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(l);
		assertEquals(1, r.getNumValidClusterSets());
		assertEquals(1, r.getAssemblySets().size());
		AssemblySet<Vertex, Edge> mono = r.getAssemblySets().get(0);
		assertTrue(mono.getEngagedClusters().isEmpty());
		assertEquals(1, mono.getAssemblies().size());
		assertEquals("A", mono.getKinds().get(0).getComposition().getFormula());
		assertTrue(mono.passesEquivalenceFilter());
	}

	@Test
	public void testTwoFoldDimers() {
		// P2-like: two copies of one chain, two different 2-fold contacts and a translation contact
		TestLattice l = new TestLattice();
		Vertex a0 = l.v("A", 0, 1), a1 = l.v("A", 1, 1);
		l.iso(a0, a1, 1, 0, 0, 0);
		l.iso(a0, a1, 2, 0, 0, 1);
		l.iso(a0, a0, 3, 1, 0, 0);
		l.iso(a1, a1, 3, 1, 0, 0);

		EnumerationResult<Vertex, Edge> r = run(l);
		// {}, {1}, {2}; {1,2} makes an infinite chain along z; 3 is never possible
		assertEquals(3, r.getNumValidClusterSets());
		assertEquals(Set.of(s(), s(1), s(2)), engagedSets(r));
		assertEquals(List.of(1, 2, 3), r.getClusterIds());

		AssemblySet<Vertex, Edge> d1 = setWith(r, 1);
		assertEquals(1, d1.getKinds().size());
		AssemblyKind<Vertex, Edge> k = d1.getKinds().get(0);
		assertEquals("A2", k.getComposition().getFormula());
		assertEquals(1, k.getCopiesPerCell());
		assertTrue(d1.passesEquivalenceFilter());

		// offsets: the dimer through cluster 2 spans two cells
		Assembly<Vertex, Edge> d2 = setWith(r, 2).getAssemblies().get(0);
		assertEquals(CellTranslation.ZERO, d2.getOffset(a0));
		assertEquals(t(0, 0, 1), d2.getOffset(a1));
		assertEquals(1, d2.getGraph().edgeSet().size());

		// the two dimers are different kinds (different clusters)
		assertEquals(3, r.getDistinctAssemblies().size());
	}

	@Test
	public void testRingClosureAndHelix() {
		// C4: heterologous contacts op0->op1->op2->op3->op0, all in the same cell
		TestLattice l = new TestLattice();
		Vertex[] v = new Vertex[4];
		for (int i = 0; i < 4; i++) v[i] = l.v("A", i, 1);
		for (int i = 0; i < 4; i++) l.hetero(v[i], v[(i + 1) % 4], 1, 0, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(l);
		assertEquals(2, r.getNumValidClusterSets());
		AssemblySet<Vertex, Edge> c4 = setWith(r, 1);
		assertEquals("A4", c4.getKinds().get(0).getComposition().getFormula());
		assertEquals(1, c4.getKinds().get(0).getCopiesPerCell());
		assertEquals(4, c4.getAssemblies().get(0).getGraph().edgeSet().size());
		assertTrue(c4.passesEquivalenceFilter());

		// 4_1 screw: same contacts but the closing one goes up a cell: infinite helix
		TestLattice h = new TestLattice();
		for (int i = 0; i < 4; i++) v[i] = h.v("A", i, 1);
		for (int i = 0; i < 3; i++) h.hetero(v[i], v[i + 1], 1, 0, 0, 0);
		h.hetero(v[3], v[0], 1, 0, 0, 1);
		r = run(h);
		assertEquals(1, r.getNumValidClusterSets());
		assertEquals(Set.of(s()), engagedSets(r));
	}

	@Test
	public void testSameSplitFromDifferentSets() {
		// two different interfaces between the same pair, both consistent:
		// {1}, {2} and {1,2} all give the same dimer split
		TestLattice l = new TestLattice();
		Vertex a0 = l.v("A", 0, 1), a1 = l.v("A", 1, 1);
		l.iso(a0, a1, 1, 0, 0, 0);
		l.iso(a0, a1, 2, 0, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(l, new EnumerationOptions().setKeepAllClusterSets(true));
		assertEquals(4, r.getNumValidClusterSets());
		assertEquals(2, r.getAssemblySets().size());
		AssemblySet<Vertex, Edge> d = setWith(r, 1, 2);
		assertEquals(3, d.getNumClusterSets());
		assertEquals(List.of(s(1), s(1, 2), s(2)), d.getAllClusterSets());
		// the representative graph has both edges
		assertEquals(2, d.getAssemblies().get(0).getGraph().edgeSet().size());
	}

	@Test
	public void testHeterotetramer() {
		// P2 with two entities: A-B heterologous contact and an A-A 2-fold
		TestLattice l = new TestLattice();
		Vertex a0 = l.v("A", 0, 1), a1 = l.v("A", 1, 1);
		Vertex b0 = l.v("B", 0, 2), b1 = l.v("B", 1, 2);
		l.hetero(a0, b0, 1, 0, 0, 0);
		l.hetero(a1, b1, 1, 0, 0, 0);
		l.iso(a0, a1, 2, 0, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(l);
		assertEquals(4, r.getNumValidClusterSets());

		AssemblySet<Vertex, Edge> tet = setWith(r, 1, 2);
		assertEquals(1, tet.getKinds().size());
		assertEquals("A2B2", tet.getKinds().get(0).getComposition().getFormula());
		assertEquals(Map.of(1, 2, 2, 2), tet.getKinds().get(0).getComposition().getEntityCounts());

		AssemblySet<Vertex, Edge> ab = setWith(r, 1);
		assertEquals(1, ab.getKinds().size());
		assertEquals("AB", ab.getKinds().get(0).getComposition().getFormula());
		assertEquals(2, ab.getKinds().get(0).getCopiesPerCell());

		AssemblySet<Vertex, Edge> aa = setWith(r, 2);
		assertEquals(2, aa.getKinds().size());
		Map<String, Integer> copies = new HashMap<>();
		for (AssemblyKind<Vertex, Edge> k : aa.getKinds()) copies.put(k.getComposition().toString(), k.getCopiesPerCell());
		assertEquals(Map.of("A2 {1=2}", 1, "A {2=1}", 2), copies);

		// distinct assemblies: A monomer, B monomer, AB, A2, A2B2
		assertEquals(5, r.getDistinctAssemblies().size());
	}

	@Test
	public void testEquivalenceFilter() {
		// two chains of the same entity in the ASU (NCS), P1
		TestLattice l = new TestLattice();
		Vertex a = l.v("A", 0, 1), b = l.v("B", 0, 1);
		l.iso(a, b, 1, 0, 0, 0);
		assertTrue(setWith(run(l), 1).passesEquivalenceFilter());

		// head-to-tail: A and B are on different sides
		TestLattice h = new TestLattice();
		a = h.v("A", 0, 1);
		b = h.v("B", 0, 1);
		h.hetero(a, b, 1, 0, 0, 0);
		AssemblySet<Vertex, Edge> s = setWith(run(h), 1);
		assertFalse(s.passesEquivalenceFilter());
		assertNull(s.getLargestPassingClusters());

		// four NCS chains: cluster 1 pairs A-B and C-D, every chain takes part once: passes.
		// cluster 2 joins only A and C: B and D are left out, fails alone and on top of 1
		TestLattice f = new TestLattice();
		a = f.v("A", 0, 1);
		b = f.v("B", 0, 1);
		Vertex c = f.v("C", 0, 1), d = f.v("D", 0, 1);
		f.iso(a, b, 1, 0, 0, 0);
		f.iso(c, d, 1, 0, 0, 0);
		f.iso(a, c, 2, 0, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(f);
		assertTrue(setWith(r).passesEquivalenceFilter());
		assertTrue(setWith(r, 1).passesEquivalenceFilter());
		assertEquals("A2", setWith(r, 1).getKinds().get(0).getComposition().getFormula());
		assertEquals(2, setWith(r, 1).getKinds().get(0).getCopiesPerCell());
		assertFalse(setWith(r, 2).passesEquivalenceFilter());
		assertFalse(setWith(r, 1, 2).passesEquivalenceFilter());
	}

	@Test
	public void testLargestPassingWithinSameSplit() {
		// A, B NCS dimer through isologous cluster 1, plus a heterologous cluster 2 between
		// the same pair: {1} and {1,2} give the same split, only {1} passes
		TestLattice l = new TestLattice();
		Vertex a = l.v("A", 0, 1), b = l.v("B", 0, 1);
		l.iso(a, b, 1, 0, 0, 0);
		l.hetero(a, b, 2, 0, 0, 0);
		AssemblySet<Vertex, Edge> s = setWith(run(l), 1, 2);
		assertFalse(s.passesEquivalenceFilter());
		assertEquals(s(1), s.getLargestPassingClusters());
	}

	@Test
	public void testConstraints() {
		TestLattice l = new TestLattice();
		Vertex a0 = l.v("A", 0, 1), a1 = l.v("A", 1, 1);
		Vertex b0 = l.v("B", 0, 2), b1 = l.v("B", 1, 2);
		l.hetero(a0, b0, 1, 0, 0, 0);
		l.hetero(a1, b1, 1, 0, 0, 0);
		l.iso(a0, a1, 2, 0, 0, 0);

		EnumerationResult<Vertex, Edge> r = run(l, new EnumerationOptions().setMaxChainsPerAssembly(2));
		assertEquals(Set.of(s(), s(1), s(2)), engagedSets(r));

		r = run(l, new EnumerationOptions().setMaxCopiesOfEntity(1, 1));
		assertEquals(Set.of(s(), s(1)), engagedSets(r));

		r = run(l, new EnumerationOptions().forbidCluster(2));
		assertEquals(Set.of(s(), s(1)), engagedSets(r));
		assertEquals(List.of(1), r.getClusterIds());

		r = run(l, new EnumerationOptions().setMaxClusterSets(2));
		assertTrue(r.isTruncated());
		assertEquals(2, r.getNumValidClusterSets());
	}

	/**
	 * Compare against brute force over all subsets on random small unit-cell graphs.
	 */
	@Test
	public void testAgainstBruteForce() {
		Random rnd = new Random(1234);
		for (int trial = 0; trial < 500; trial++) {
			TestLattice l = new TestLattice();
			int n = 1 + rnd.nextInt(6);
			List<Vertex> vs = new ArrayList<>();
			for (int i = 0; i < n; i++) vs.add(l.v("C" + (i % 3), i / 3, 1 + rnd.nextInt(2)));
			int k = 1 + rnd.nextInt(6);
			for (int c = 1; c <= k; c++) {
				int ne = 1 + rnd.nextInt(3);
				for (int j = 0; j < ne; j++) {
					Vertex u = vs.get(rnd.nextInt(n)), w = vs.get(rnd.nextInt(n));
					int x = rnd.nextInt(3) - 1, y = rnd.nextInt(3) - 1, z = rnd.nextInt(3) - 1;
					if (rnd.nextBoolean()) { x = 0; y = 0; z = 0; }
					l.add(u, w, c, x, y, z, rnd.nextBoolean());
				}
			}
			int maxChains = rnd.nextInt(3) == 0 ? 1 + rnd.nextInt(n) : 0;
			EnumerationOptions opts = new EnumerationOptions().setKeepAllClusterSets(true)
					.setMaxChainsPerAssembly(maxChains);
			EnumerationResult<Vertex, Edge> r = run(l, opts);

			// brute force
			Set<Set<Integer>> valid = new HashSet<>();
			Map<List<Integer>, Set<Integer>> unionBySplit = new HashMap<>();
			for (int mask = 0; mask < (1 << k); mask++) {
				Set<Integer> set = new TreeSet<>();
				for (int c = 1; c <= k; c++) if ((mask & (1 << (c - 1))) != 0) set.add(c);
				List<Integer> split = bruteSplit(l, vs, set, maxChains);
				if (split == null) continue;
				valid.add(set);
				unionBySplit.computeIfAbsent(split, x -> new TreeSet<>()).addAll(set);
			}
			Set<Set<Integer>> found = new HashSet<>();
			for (AssemblySet<Vertex, Edge> as : r.getAssemblySets()) {
				for (SortedSet<Integer> cs : as.getAllClusterSets()) found.add(new TreeSet<>(cs));
			}
			assertEquals("trial " + trial, valid, found);
			assertEquals("trial " + trial, valid.size(), r.getNumValidClusterSets());
			assertEquals("trial " + trial, unionBySplit.size(), r.getAssemblySets().size());
			// the representative is the union of all sets with that split
			assertEquals("trial " + trial, new HashSet<>(unionBySplit.values()), engagedSets(r));

			// every engaged edge in an assembly is consistent with the offsets
			for (AssemblySet<Vertex, Edge> as : r.getAssemblySets()) {
				int total = 0;
				for (Assembly<Vertex, Edge> a : as.getAssemblies()) {
					total += a.getNumChains();
					for (Edge e : a.getGraph().edgeSet()) {
						Vertex s = a.getGraph().getEdgeSource(e), w = a.getGraph().getEdgeTarget(e);
						assertEquals(a.getOffset(w), a.getOffset(s).plus(e.getTranslation()));
					}
				}
				assertEquals(n, total);
			}
		}
	}

	/**
	 * Split probability masses equal the brute-force sums over valid cluster sets, and with a
	 * pruning policy the visited plus pruned mass covers the full mass.
	 */
	@Test
	public void testProbabilityMassesAndPruning() {
		Random rnd = new Random(99);
		for (int trial = 0; trial < 300; trial++) {
			TestLattice l = new TestLattice();
			int n = 1 + rnd.nextInt(6);
			List<Vertex> vs = new ArrayList<>();
			for (int i = 0; i < n; i++) vs.add(l.v("C" + (i % 3), i / 3, 1 + rnd.nextInt(2)));
			int k = 1 + rnd.nextInt(7);
			Map<Integer, Double> probs = new HashMap<>();
			for (int c = 1; c <= k; c++) {
				probs.put(c, rnd.nextDouble());
				int ne = 1 + rnd.nextInt(3);
				for (int j = 0; j < ne; j++) {
					Vertex u = vs.get(rnd.nextInt(n)), w = vs.get(rnd.nextInt(n));
					int x = rnd.nextInt(3) - 1, y = rnd.nextInt(3) - 1, z = rnd.nextInt(3) - 1;
					if (rnd.nextBoolean()) { x = 0; y = 0; z = 0; }
					l.add(u, w, c, x, y, z, rnd.nextBoolean());
				}
			}
			EnumerationResult<Vertex, Edge> r = run(l, new EnumerationOptions().setClusterProbabilities(probs));

			Map<List<Integer>, Double> massBySplit = new HashMap<>();
			double total = 0;
			for (int mask = 0; mask < (1 << k); mask++) {
				Set<Integer> set = new TreeSet<>();
				double m = 1;
				for (int c = 1; c <= k; c++) {
					boolean on = (mask & (1 << (c - 1))) != 0;
					if (on) set.add(c);
					m *= on ? probs.get(c) : 1 - probs.get(c);
				}
				List<Integer> split = bruteSplit(l, vs, set, 0);
				if (split == null) continue;
				massBySplit.merge(split, m, Double::sum);
				total += m;
			}
			assertEquals("trial " + trial, total, r.getStats().getEnumeratedProbabilityMass(), 1e-9);
			List<Double> expected = new ArrayList<>(massBySplit.values());
			List<Double> found = new ArrayList<>();
			for (AssemblySet<Vertex, Edge> s : r.getAssemblySets()) found.add(s.getProbabilityMass());
			expected.sort(null);
			found.sort(null);
			assertEquals("trial " + trial, expected.size(), found.size());
			for (int i = 0; i < expected.size(); i++) assertEquals("trial " + trial, expected.get(i), found.get(i), 1e-9);

			// prune branches below a threshold
			double threshold = 0.05;
			EnumerationResult<Vertex, Edge> p = run(l, new EnumerationOptions().setClusterProbabilities(probs)
					.setPruningPolicy((branchMass, best) -> branchMass < threshold));
			EnumerationStats st = p.getStats();
			assertTrue(st.getEnumeratedProbabilityMass() <= total + 1e-12);
			assertTrue(st.getEnumeratedProbabilityMass() + st.getPrunedProbabilityMass() >= total - 1e-12);
			assertEquals(st.getNumPrunedBranches() == 0, st.isExhaustive());
			if (st.getNumPrunedBranches() == 0) assertEquals(r.getNumValidClusterSets(), p.getNumValidClusterSets());
		}
	}

	@Test
	public void testDisjointFlag() {
		TestLattice l = new TestLattice();
		Vertex a0 = l.v("A", 0, 1), a1 = l.v("A", 1, 1);
		l.v("B", 0, 2);
		l.v("B", 1, 2);
		l.iso(a0, a1, 1, 0, 0, 0);
		EnumerationResult<Vertex, Edge> r = run(l);
		assertTrue(setWith(r).isDisjoint()); // A and B monomers
		assertTrue(setWith(r, 1).isDisjoint()); // A2 + B
		TestLattice h = new TestLattice();
		Vertex b0 = h.v("A", 0, 1), b1 = h.v("A", 1, 1);
		h.iso(b0, b1, 1, 0, 0, 0);
		r = run(h);
		assertFalse(setWith(r).isDisjoint());
		assertFalse(setWith(r, 1).isDisjoint());
	}

	/**
	 * Brute force: place nodes by BFS over the engaged edges.
	 * @return a split key (per node: anchor and relative offset), or null if infinite or a constraint fails
	 */
	private static List<Integer> bruteSplit(TestLattice l, List<Vertex> vs, Set<Integer> clusters, int maxChains) {
		int n = vs.size();
		int[] comp = new int[n];
		Arrays.fill(comp, -1);
		CellTranslation[] pos = new CellTranslation[n];
		List<Integer> key = new ArrayList<>();
		for (int start = 0; start < n; start++) {
			if (comp[start] >= 0) continue;
			comp[start] = start;
			pos[start] = CellTranslation.ZERO;
			List<Integer> queue = new ArrayList<>(List.of(start));
			for (int qi = 0; qi < queue.size(); qi++) {
				Vertex u = vs.get(queue.get(qi));
				int ui = queue.get(qi);
				for (Edge e : l.graph.edgesOf(u)) {
					if (!clusters.contains(e.getClusterId())) continue;
					Vertex s = l.graph.getEdgeSource(e), t = l.graph.getEdgeTarget(e);
					// for loops, consider both directions
					for (int dir = 0; dir < 2; dir++) {
						Vertex from = dir == 0 ? s : t, to = dir == 0 ? t : s;
						if (!from.equals(u)) continue;
						CellTranslation tr = dir == 0 ? e.getTranslation() : e.getTranslation().negate();
						int wi = vs.indexOf(to);
						CellTranslation p = pos[ui].plus(tr);
						if (comp[wi] < 0) {
							comp[wi] = start;
							pos[wi] = p;
							queue.add(wi);
						} else if (!pos[wi].equals(p)) {
							return null;
						}
					}
				}
			}
			if (maxChains > 0 && queue.size() > maxChains) return null;
		}
		for (int i = 0; i < n; i++) {
			key.add(comp[i]);
			key.add(pos[i].x());
			key.add(pos[i].y());
			key.add(pos[i].z());
		}
		return key;
	}
}
