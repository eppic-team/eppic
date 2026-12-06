package eppic.assembly.enumeration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;

import org.biojava.nbio.structure.StructureException;
import org.jgrapht.Graph;
import org.junit.BeforeClass;
import org.junit.Test;

import eppic.assembly.enumeration.LatticeGraphData.Entry;
import eppic.assembly.xtal.UnitCellGraph;
import eppic.assembly.xtal.XtalTestUtils;

/**
 * Checks that {@link UnitCellGraph}, built from structures and interfaces computed here,
 * gives the same graphs (up to the choice of cell for each chain copy) and the same
 * enumeration as the reference data built from the production REST API.
 */
public class UnitCellGraphTest {

	private static final String[] PDB_IDS = { "1smt", "4hhb", "1j1j", "3hbx", "1a99", "1r1z", "2a7n", "5j11", "1s3f" };

	private static Map<String, Entry> entries;

	@BeforeClass
	public static void setUp() throws IOException {
		entries = LatticeGraphData.load();
	}

	@Test
	public void testSameAsReference() throws IOException, StructureException {
		for (String pdbId : PDB_IDS) {
			Entry ref = entries.get(pdbId);
			assertNotNull(pdbId, ref);
			UnitCellGraph ucg = XtalTestUtils.getUnitCellGraph(pdbId);

			assertEquals(pdbId, ref.lattice.graph.vertexSet().size(), ucg.getGraph().vertexSet().size());
			assertSameUpToClusterFlip(pdbId, edgeKeys(ref.lattice.graph, false), edgeKeys(ucg.getGraph(), false),
					edgeKeys(ucg.getGraph(), true));

			EnumerationResult<?, ?> r1 = new AssemblyEnumerator<>(ref.lattice.graph).enumerate();
			EnumerationResult<?, ?> r2 = new AssemblyEnumerator<>(ucg.getGraph()).enumerate();
			assertEquals(pdbId, r1.getNumValidClusterSets(), r2.getNumValidClusterSets());
			assertEquals(pdbId, r1.getAssemblySets().size(), r2.getAssemblySets().size());
			assertEquals(pdbId, passing(r1), passing(r2));
		}
	}

	/**
	 * Each cluster's edges must be the same, or all reversed: which side of a cluster is the
	 * source is arbitrary, only consistency within the cluster matters.
	 */
	private static void assertSameUpToClusterFlip(String pdbId, Map<Integer, Set<String>> ref, Map<Integer, Set<String>> built,
			Map<Integer, Set<String>> builtReversed) {
		assertEquals(pdbId + " clusters", ref.keySet(), built.keySet());
		for (int c : ref.keySet()) {
			if (!ref.get(c).equals(builtReversed.get(c))) {
				assertEquals(pdbId + " cluster " + c + " edges", ref.get(c), built.get(c));
			}
		}
	}

	/**
	 * Edges per cluster as interface, source and target vertex, without the translation, which
	 * depends on the cell chosen for each chain copy.
	 */
	private static <V extends ChainVertex, E extends InterfaceEdge> Map<Integer, Set<String>> edgeKeys(Graph<V, E> g,
			boolean reversed) {
		Map<Integer, Set<String>> keys = new java.util.TreeMap<>();
		for (E e : g.edgeSet()) {
			V s = g.getEdgeSource(e), t = g.getEdgeTarget(e);
			if (reversed && !e.isIsologous()) {
				V x = s;
				s = t;
				t = x;
			}
			String k = e.isIsologous() ? unordered(s, t) : s.getChainId() + "_" + s.getOperatorId() + ">" + t.getChainId() + "_"
					+ t.getOperatorId();
			keys.computeIfAbsent(e.getClusterId(), x -> new HashSet<>()).add(e.getInterfaceId() + " " + k);
		}
		return keys;
	}

	private static String unordered(ChainVertex a, ChainVertex b) {
		String x = a.getChainId() + "_" + a.getOperatorId(), y = b.getChainId() + "_" + b.getOperatorId();
		return x.compareTo(y) < 0 ? x + "-" + y : y + "-" + x;
	}

	private static Set<SortedSet<Integer>> passing(EnumerationResult<?, ?> r) {
		Set<SortedSet<Integer>> s = new HashSet<>();
		for (AssemblySet<?, ?> a : r.getAssemblySets()) {
			if (a.getLargestPassingClusters() != null) s.add(a.getLargestPassingClusters());
		}
		return s;
	}
}
