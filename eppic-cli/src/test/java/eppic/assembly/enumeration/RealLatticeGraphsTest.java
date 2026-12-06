package eppic.assembly.enumeration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.BeforeClass;
import org.junit.Test;

import eppic.assembly.enumeration.LatticeGraphData.Cluster;
import eppic.assembly.enumeration.LatticeGraphData.Entry;
import eppic.assembly.enumeration.LatticeGraphData.ProdAssembly;
import eppic.assembly.enumeration.TestLattice.Edge;
import eppic.assembly.enumeration.TestLattice.Vertex;

/**
 * Runs the enumeration on unit-cell graphs of real PDB entries (see {@link LatticeGraphData}
 * and the resource file it reads) and compares with what the EPPIC production
 * enumeration found.
 */
public class RealLatticeGraphsTest {

	private static final long MAX_CLUSTER_SETS = 5_000_000;

	private static Map<String, Entry> entries;
	private static final Map<String, EnumerationResult<Vertex, Edge>> results = new LinkedHashMap<>();
	private static final Map<String, Long> times = new HashMap<>();

	@BeforeClass
	public static void setUp() throws IOException {
		entries = LatticeGraphData.load();
		for (Entry e : entries.values()) {
			long t0 = System.currentTimeMillis();
			results.put(e.pdbId, enumerator(e).enumerate());
			times.put(e.pdbId, System.currentTimeMillis() - t0);
		}
	}

	private static AssemblyEnumerator<Vertex, Edge> enumerator(Entry e) {
		return new AssemblyEnumerator<>(e.lattice.graph,
				new EnumerationOptions().setMaxClusterSets(MAX_CLUSTER_SETS).setKeepAllClusterSets(true));
	}

	@Test
	public void testDataLoads() {
		assertTrue(entries.size() >= 20);
		for (Entry e : entries.values()) {
			int chains = e.entityRepChain.size();
			assertTrue(e.pdbId, chains > 0);
			assertTrue(e.pdbId, e.numOperators > 0);
			assertEquals(e.pdbId, 0, e.lattice.graph.vertexSet().size() % e.numOperators);
			assertFalse(e.pdbId, e.clusters.isEmpty());
			assertFalse(e.pdbId, e.prodAssemblies.isEmpty());
			for (Edge edge : e.lattice.graph.edgeSet()) {
				assertTrue(e.pdbId, e.clusters.containsKey(edge.getClusterId()));
			}
		}
	}

	@Test
	public void testNotTruncated() {
		for (Entry e : entries.values()) assertFalse(e.pdbId, results.get(e.pdbId).isTruncated());
	}

	/**
	 * Interfaces production flags as infinite (a chain touching its own translated copy)
	 * must never be engaged.
	 */
	@Test
	public void testInfiniteClustersNeverEngaged() {
		for (Entry e : entries.values()) {
			Set<Integer> engaged = new HashSet<>();
			for (AssemblySet<Vertex, Edge> s : results.get(e.pdbId).getAssemblySets()) engaged.addAll(s.getEngagedClusters());
			for (Cluster c : e.clusters.values()) {
				if (c.infinite()) assertFalse(e.pdbId + " cluster " + c.id(), engaged.contains(c.id()));
			}
		}
	}

	/**
	 * Every assembly production found is a valid, finite set here too, with the same
	 * compositions, and passes the equivalence filter.
	 */
	@Test
	public void testProdAssembliesValid() {
		for (Entry e : entries.values()) {
			AssemblyEnumerator<Vertex, Edge> en = enumerator(e);
			for (ProdAssembly pa : e.prodAssemblies) {
				String msg = e.pdbId + " " + pa.clusterIds();
				AssemblySet<Vertex, Edge> s = en.evaluate(pa.clusterIds());
				assertNotNull(msg, s);
				assertEquals(msg, prodKinds(pa), kinds(e, s));
				assertTrue(msg, s.passesEquivalenceFilter());
			}
		}
	}

	/**
	 * Each production assembly is a distinct split of the crystal. Where production
	 * enumerated exhaustively, its splits are exactly the splits here that have a cluster
	 * set passing the equivalence filter; otherwise a subset of them.
	 */
	@Test
	public void testSplitsMatchProd() {
		System.out.printf("%-5s %-12s %4s %4s %3s %10s %7s %7s %6s %5s %5s%n", "pdb", "sg", "V", "E", "k", "validSets",
				"splits", "passing", "ms", "prod", "exh");
		for (Entry e : entries.values()) {
			EnumerationResult<Vertex, Edge> r = results.get(e.pdbId);
			List<AssemblySet<Vertex, Edge>> splits = r.getAssemblySets();
			Set<Integer> passing = new TreeSet<>();
			for (int i = 0; i < splits.size(); i++) if (splits.get(i).getLargestPassingClusters() != null) passing.add(i);

			Set<Integer> prodSplits = new TreeSet<>();
			for (ProdAssembly pa : e.prodAssemblies) {
				int found = -1;
				for (int i = 0; i < splits.size() && found < 0; i++) {
					if (splits.get(i).getAllClusterSets().contains(pa.clusterIds())) found = i;
				}
				assertTrue(e.pdbId + " " + pa.clusterIds() + " not enumerated", found >= 0);
				assertTrue(e.pdbId + " " + pa.clusterIds() + " same split as another prod assembly", prodSplits.add(found));
			}
			System.out.printf("%-5s %-12s %4d %4d %3d %10d %7d %7d %6d %5d %5s%n", e.pdbId, e.spaceGroup,
					e.lattice.graph.vertexSet().size(), e.lattice.graph.edgeSet().size(), r.getClusterIds().size(),
					r.getNumValidClusterSets(), splits.size(), passing.size(), times.get(e.pdbId), prodSplits.size(),
					e.prodExhaustive);
			if (e.prodExhaustive) assertEquals(e.pdbId, passing, prodSplits);
			else assertTrue(e.pdbId, passing.containsAll(prodSplits));
		}
	}

	/**
	 * 1a99 (P 21 21 2, one entity, 4 chains A-D): the chains fall into two pairs with different
	 * environments. B and D sit on crystallographic 2-folds (cluster 1: B-B and D-D), A and C don't,
	 * and A-C (cluster 2) is heterologous. Any engaged cluster gives non-isomorphic subassemblies,
	 * so every set except the empty one fails the equivalence filter.
	 * Same as master's TestLatticeGraph#testIsomorphicDetection1a99, see
	 * https://github.com/eppic-team/eppic-science/issues/14
	 */
	@Test
	public void test1a99NonIsomorphicSubassemblies() {
		Entry e = entries.get("1a99");
		EnumerationResult<Vertex, Edge> r = results.get("1a99");
		assertEquals(63, r.getNumValidClusterSets());
		assertEquals(63, r.getAssemblySets().size());
		for (AssemblySet<Vertex, Edge> s : r.getAssemblySets()) {
			assertEquals(s.getEngagedClusters().toString(), s.getEngagedClusters().isEmpty(), s.passesEquivalenceFilter());
		}

		AssemblyEnumerator<Vertex, Edge> en = enumerator(e);
		// clusters 1-4 alone are finite but non-isomorphic
		for (int c = 1; c <= 4; c++) {
			AssemblySet<Vertex, Edge> s = en.evaluate(Set.of(c));
			assertNotNull("cluster " + c, s);
			assertFalse("cluster " + c, s.passesEquivalenceFilter());
		}
		// cluster 1: B and D dimerize on the 2-fold, A and C stay monomers
		AssemblySet<Vertex, Edge> s1 = en.evaluate(Set.of(1));
		Map<String, Integer> copies = new TreeMap<>();
		for (AssemblyKind<Vertex, Edge> k : s1.getKinds()) copies.put(k.getComposition().getFormula(), k.getCopiesPerCell());
		assertEquals(Map.of("A", 8, "A2", 4), copies);

		// clusters 4 and 5: two dimers of the same composition (C-D and A-B) through different
		// interfaces, i.e. two different kinds
		AssemblySet<Vertex, Edge> s45 = en.evaluate(Set.of(4, 5));
		assertEquals(2, s45.getKinds().size());
		for (AssemblyKind<Vertex, Edge> k : s45.getKinds()) {
			assertEquals("A2", k.getComposition().getFormula());
			assertEquals(4, k.getCopiesPerCell());
		}
		assertFalse(s45.passesEquivalenceFilter());
	}

	/** distinct compositions of an assembly set, as rep chain to count */
	private static Set<Map<String, Integer>> kinds(Entry e, AssemblySet<Vertex, Edge> s) {
		Set<Map<String, Integer>> set = new HashSet<>();
		for (AssemblyKind<Vertex, Edge> k : s.getKinds()) {
			Map<String, Integer> m = new TreeMap<>();
			k.getComposition().getEntityCounts().forEach((ent, c) -> m.put(e.entityRepChain.get(ent), c));
			set.add(m);
		}
		return set;
	}

	/** parse production contents such as "A(2) B(2)" */
	private static Set<Map<String, Integer>> prodKinds(ProdAssembly pa) {
		Set<Map<String, Integer>> set = new HashSet<>();
		for (String c : pa.contents()) {
			Map<String, Integer> m = new TreeMap<>();
			for (String tok : c.trim().split("\\s+")) {
				int p = tok.indexOf('(');
				if (p < 0) m.merge(tok, 1, Integer::sum);
				else m.merge(tok.substring(0, p), Integer.parseInt(tok.substring(p + 1, tok.length() - 1)), Integer::sum);
			}
			set.add(m);
		}
		return set;
	}
}
