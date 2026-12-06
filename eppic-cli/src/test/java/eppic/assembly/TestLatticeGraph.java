package eppic.assembly;

import java.util.HashSet;
import java.util.Set;

import eppic.assembly.enumeration.AssemblyEnumerator;
import eppic.assembly.enumeration.AssemblySet;
import eppic.assembly.xtal.UnitCellGraph;
import eppic.assembly.xtal.XtalAssemblies;
import eppic.assembly.xtal.XtalChainVertex;
import eppic.assembly.xtal.XtalInterfaceEdge;

import static org.junit.Assert.*;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.vecmath.Matrix4d;
import javax.vecmath.Point3i;

import org.biojava.nbio.structure.Structure;
import org.biojava.nbio.structure.StructureException;
import org.biojava.nbio.structure.StructureIO;
import org.biojava.nbio.structure.align.util.AtomCache;
import org.biojava.nbio.structure.contact.StructureInterfaceList;
import org.biojava.nbio.structure.io.FileParsingParameters;
import org.biojava.nbio.structure.xtal.CrystalBuilder;
import org.junit.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.EppicParams;
import eppic.NcsOpsUtils;

public class TestLatticeGraph {

	private static final Logger logger = LoggerFactory.getLogger(TestLatticeGraph.class);
	
	
	@Test
	public void testInterfaceEdge() throws IOException, StructureException {
		AtomCache cache = new AtomCache();
		FileParsingParameters params = new FileParsingParameters();
		params.setAlignSeqRes(true); 
		cache.setFileParsingParams(params);
		
		Structure s =  StructureIO.getStructure("1smt");
		
		CrystalBuilder cb = new CrystalBuilder(s);
		StructureInterfaceList interfaces = cb.getUniqueInterfaces();
		
		
		// we need InterfaceEdge to be unique per unique object, all the lattice graph code 
		// is implemented with that assumption in mind
		// This test checks for that, in case someone decides to add an equals() and hashCode() in InterfaceEdge
		InterfaceEdge edge1 = new InterfaceEdge(interfaces.get(1),new Point3i(0,0,0));
		InterfaceEdge edge2 = new InterfaceEdge(interfaces.get(1),new Point3i(0,0,0));
		
		InterfaceEdge edge3 = edge1;
		
		assertNotEquals(edge1,edge2);
		
		assertEquals(edge1, edge3);
		
		//LatticeGraph lg = new LatticeGraph(s, interfaces);
		
		//UndirectedGraph<ChainVertex, InterfaceEdge> g = lg.getGraph();		
		
		//for (InterfaceEdge e : g.edgeSet()) {
		//	
		//}
		
		
	}
	
	@Test
	public void testCycleDetection1smt() throws IOException, StructureException {

		// 1smt (P 1 21 1 with 1 entity and 2 molecules A,B)
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("1smt");
		
		// cluster 1: isologous between A+B
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		
		// cluster 3: classic infinite A+A on screw axis
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));
		
	}
	
	@Test
	public void testCycleDetection1r1z() throws IOException, StructureException {

		// 1r1z (P 1 with 1 entity and 4 molecules A,B,C,D)
		// the crystal contains a "hidden" cycle, see issue https://github.com/eppic-team/eppic-science/issues/45
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("1r1z");
		
		// cluster 1: a C4 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
	}
	
	@Test
	public void testCycleDetection1ble() throws IOException, StructureException {

		// 1ble (P 43 3 2 with 1 entity and 1 molecule A): high symmetry with lots of in-cell translations
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("1ble");
		
		// cluster 1: a C3 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		
		// cluster 3: isologous
		a = ab.evaluate(ids(3));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
	}
	
	@Test
	public void testMixedIsologousHeteromericCluster2bnz() throws IOException, StructureException {

		// 2bnz (protein + 2 DNA strand entities E,G and F,H): cluster 2 has an isologous F-E
		// member and a heterologous H-G one. Between two entities only the orientation counts,
		// so E and G (and F and H) are equivalent and the DNA dimers pass the filter
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("2bnz");
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(2));
		assertTrue(isFinite(a));
		assertTrue(isValid(a));
	}

	@Test
	public void testCycleDetection4mml() throws IOException, StructureException {

		// 4mml (P 6 with 1 entity and 1 molecule A)
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("4mml");
		
		// cluster 1: a C6 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: isologous
		a = ab.evaluate(ids(2));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));

		// cluster 3: classic infinite
		a = ab.evaluate(ids(3));		
		assertFalse(isValid(a));
		assertFalse(isFinite(a));


		// cluster 4: classic infinite
		a = ab.evaluate(ids(4));		
		assertFalse(isValid(a));
		assertFalse(isFinite(a));


		// clusters 1+2: an open cycle
		a = ab.evaluate(ids(new int[]{1,2}));		
		assertFalse(isValid(a));
		assertFalse(isFinite(a));

	}
	
	@Test
	public void testCycleDetection4jf3() throws IOException, StructureException {

		// 4jf3 (P 3 with 1 entity and 2 molecules A,B): 
		// A,B are related by a pseudo 2-fold screw (actually the lattice is really a P 63 lattice)
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("4jf3");
		
		// cluster 1: a C3 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: a pseudo 3-fold screw
		a = ab.evaluate(ids(2));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));		
		
		// cluster 3: pseudo 2-fold screw
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));
		
	}
	
	@Test
	public void testCycleDetection3vkx() throws IOException, StructureException {

		// 3vkx (I 21 3 with 1 entity and 1 molecule A): high symmetry with lots of in-cell translations  
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("3vkx");
		
		// cluster 1: a C3 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: isologous
		a = ab.evaluate(ids(2));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));		
		
		// cluster 3: isologous
		a = ab.evaluate(ids(3));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));

		// cluster 4: 3-fold screw, classic infinite
		a = ab.evaluate(ids(4));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));

	}
	
	@Test
	public void testCycleDetection3riq() throws IOException, StructureException {

		// 3riq (I 21 3 with 1 entity and 1 molecule A): high symmetry with lots of in-cell translations  
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("3riq");
		
		// cluster 1: a C3 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: isologous
		a = ab.evaluate(ids(2));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));		
		
		// cluster 3: open cycle, classic infinite
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));

		// cluster 4: isologous
		a = ab.evaluate(ids(4));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 5: pure fractional translation, classic infinite
		a = ab.evaluate(ids(5));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));
		

	}

	@Test
	public void testCycleDetection4b29() throws IOException, StructureException {

		// 4b29 (I 21 3 with 1 entity and 1 molecule A): high symmetry with lots of in-cell translations  
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("4b29");
		
		// cluster 1: isologous
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: closed C3 cycle
		a = ab.evaluate(ids(2));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));		
		
		// cluster 3: open C3 cycle (classic infinite)
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));		

	}
	
	@Test
	public void testCycleDetection4nla() throws IOException, StructureException {

		// 4nla (I 2 3 with 1 entity and 1 molecule A): high symmetry with lots of in-cell translations  
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("4nla");
		
		// cluster 1: a C3 cycle
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: open 3 cycle
		a = ab.evaluate(ids(2));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));		

		// cluster 3: isologous
		a = ab.evaluate(ids(3));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));

		// cluster 4: isologous
		a = ab.evaluate(ids(4));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 5: closed C3 cycle
		a = ab.evaluate(ids(5));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		

	}
	
	@Test
	public void testCycleDetection3iue() throws IOException, StructureException {

		// 3iue (P 1 21 1 with 1 entity and 2 molecules A,B)
		// see issue https://jira-bsse.ethz.ch/browse/CRK-121
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("3iue");
		
		// cluster 1: isologous through NCS
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		
		// cluster 2: isologous
		a = ab.evaluate(ids(2));
		assertTrue(isValid(a));
		assertTrue(isFinite(a));		
		
		// cluster 3: classic infinite
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));
		
		// clusters 1+2: open cycle
		a = ab.evaluate(ids(new int[]{1,2}));
		assertFalse(isValid(a));
		assertFalse(isFinite(a));
		

	}
	
	/**
	 * See issue #175
	 * 5t89 has 2 entities. Assembly {1,3} has 2 isologous interfaces (disconnected, one for each entity) that
	 * must be detected as valid.
	 */
	@Test
	public void testCycleDetection5t89() throws IOException, StructureException {
		// see issue https://github.com/eppic-team/eppic/issues/175
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("5t89");

		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		assertTrue(passesEquivalence(a));

		a = ab.evaluate(ids(3));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		assertTrue(passesEquivalence(a));

		// interface clusters 1 and 3 are both isologous (and homomeric) but in different connected components in graph
		int[] set1 = {1, 3};
		a = ab.evaluate(ids(set1));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		assertTrue(passesEquivalence(a));
		
		int[] set2 = {1, 3, 5, 6};
		a = ab.evaluate(ids(set2));		
		assertTrue(isValid(a));
		assertTrue(isFinite(a));
		assertTrue(passesEquivalence(a));

	}
	
	@Test
	public void testIsomorphicDetection1a99() throws IOException, StructureException {

		// 1a99 
		// see issue https://github.com/eppic-team/eppic-science/issues/14
		AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> ab = getEnumerator("1a99");
		
		// cluster 1: non-isomorphic (even if isologous!)
		AssemblySet<XtalChainVertex, XtalInterfaceEdge> a = ab.evaluate(ids(1));
		assertTrue(isFinite(a));
		assertFalse(isValid(a));
		assertFalse(passesEquivalence(a));
		
		// cluster 2: non-isomorphic
		a = ab.evaluate(ids(2));
		assertFalse(isValid(a));
		assertFalse(passesEquivalence(a));		
		
		// cluster 3: non-isomorphic
		a = ab.evaluate(ids(3));
		assertFalse(isValid(a));
		assertFalse(passesEquivalence(a));
		
		// cluster 4: non-isomorphic
		a = ab.evaluate(ids(4));
		assertFalse(isValid(a));
		assertFalse(passesEquivalence(a));
		

	}
	
	/**
	 * 1qpi has its DNA in 2 alternate orientations, deposited as 2 chains (M all altloc A, N all
	 * altloc B) on top of each other. The edge between them has zero length, for which no arc can
	 * be built: it must be drawn with a default length instead of failing the 3D layout.
	 */
	@Test
	public void testCoincidentVertices1qpi() throws IOException, StructureException {
		Structure s = getStructure("1qpi");
		StructureInterfaceList interfaces = getAllInterfaces(s);

		// the same way Main builds it for DataModelAdaptor.setAssemblies
		LatticeGraph3D lg3d = LatticeGraph3D.forDisplay(s, interfaces.getList());

		assertFalse(lg3d.getGraph().edgeSet().isEmpty());
		for (InterfaceEdge3D edge : lg3d.getGraph().edgeSet()) {
			assertFalse("No segments for edge " + edge, edge.getSegments().isEmpty());
			for (ParametricCircularArc arc : edge.getSegments()) {
				assertTrue("Arc of edge " + edge + " has zero length", arc.getStart().distance(arc.getEnd()) > 0);
				assertTrue("Arc of edge " + edge + " has no valid radius", Double.isFinite(arc.getRadius()));
			}
			for (OrientedCircle circle : edge.getCircles()) {
				assertTrue("Circle of edge " + edge + " has no orientation", circle.getCenter().distance(circle.getPerpendicular()) > 0);
			}
		}
	}

	@Test
	public void testCellMmcifGeneration() throws IOException, StructureException {
		
		String pdbId = "2trx";
				
		logger.info("Calculating interfaces for "+pdbId);
		
		AtomCache cache = new AtomCache();
		FileParsingParameters params = new FileParsingParameters();
		params.setAlignSeqRes(true); 
		cache.setFileParsingParams(params);
		StructureIO.setAtomCache(cache);
		
		Structure s =  StructureIO.getStructure(pdbId);
		CrystalBuilder cb = new CrystalBuilder(s);
		StructureInterfaceList interfaces = cb.getUniqueInterfaces();
		interfaces.calcAsas();
		interfaces.removeInterfacesBelowArea();
		interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF);
		
		LatticeGraph3D lg3d = new LatticeGraph3D(s);
		
		ByteArrayOutputStream os = new ByteArrayOutputStream();
		
		PrintWriter out = new PrintWriter(os);
		lg3d.writeCellToMmCifFile(out);
		out.close();
		
		List<String> symmetryFields = new ArrayList<>();
		
		BufferedReader br = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(os.toByteArray())));
		String line;
		while ( (line = br.readLine())!=null) {
			if (line.startsWith("_symmetry")) {
				System.out.println(line);
				String[] tokens = line.split("\\s+");
				symmetryFields.add(tokens[0]);				
			}
		}
		br.close();
		
		// here we test that the space group field has the right name (with a hyphen between H and M), see https://github.com/biojava/biojava/issues/480
		
		//_symmetry.entry_id                         2TRX 
		//_symmetry.space_group_name_H-M             'C 1 2 1' 
		//_symmetry.pdbx_full_space_group_name_H-M   ? 
		//_symmetry.cell_setting                     ? 
		//_symmetry.Int_Tables_number                ? 

		assertTrue(symmetryFields.contains("_symmetry.space_group_name_H-M"));

	}
	

	/**
	 * Utility to facilitate testing of lattice graph related stuff: an enumerator over the unit
	 * cell graph of the given PDB id, to evaluate sets of clusters
	 */
	public static AssemblyEnumerator<XtalChainVertex, XtalInterfaceEdge> getEnumerator(String pdbId) throws IOException, StructureException {
		Structure s = getStructure(pdbId);
		StructureInterfaceList interfaces = getAllInterfaces(s);
		return new AssemblyEnumerator<>(UnitCellGraph.build(s, interfaces.getList()).getGraph());
	}

	/**
	 * Utility: the assemblies of the given PDB id, not scored
	 */
	public static XtalAssemblies getXtalAssemblies(String pdbId) throws IOException, StructureException {
		Structure s = getStructure(pdbId);
		StructureInterfaceList interfaces = getAllInterfaces(s);
		return new XtalAssemblies(s, interfaces.getList(), null);
	}

	private static Set<Integer> ids(int... ids) {
		Set<Integer> set = new HashSet<>();
		for (int id : ids) set.add(id);
		return set;
	}

	/**
	 * Finite: closed symmetry, as the old enumeration called it
	 */
	private static boolean isFinite(AssemblySet<?, ?> a) {
		return a != null;
	}

	/**
	 * Same entity copies in the same interfaces: what the old enumeration called isomorphic
	 */
	private static boolean passesEquivalence(AssemblySet<?, ?> a) {
		return a != null && a.passesEquivalenceFilter();
	}

	/**
	 * A valid assembly: finite and passing the equivalence filter
	 */
	private static boolean isValid(AssemblySet<?, ?> a) {
		return passesEquivalence(a);
	}

	public static Structure getStructure(String pdbId) throws IOException, StructureException {
		AtomCache cache = new AtomCache();
		FileParsingParameters params = new FileParsingParameters();
		params.setAlignSeqRes(true); 
		cache.setFileParsingParams(params);
		StructureIO.setAtomCache(cache);
		
		Structure s =  StructureIO.getStructure(pdbId);
		
		return s;
	}
	
	public static StructureInterfaceList getAllInterfaces(Structure s)  {
		return getAllInterfaces(s, true);
	}
	
	public static StructureInterfaceList getAllInterfaces(Structure s, boolean fast)  {
		logger.info("Calculating interfaces for "+s.getIdentifier().toString());

		CrystalBuilder cb;

		// same as in Main: ncs ops that are redundant with crystallographic symmetry must be ignored
		NcsOpsUtils.removeCrystallographicNcsOps(s);

		// we need to expand the ncs ops to be able to test properly entries with ncs ops
		if (s.getCrystallographicInfo().getNcsOperators()!=null) {
			Map<String,String> chainOrigNames = new HashMap<>();
			Map<String, Matrix4d> chainNcsOps = new HashMap<>();
			CrystalBuilder.expandNcsOps(s,chainOrigNames,chainNcsOps);
			cb = new CrystalBuilder(s,chainOrigNames,chainNcsOps);
		} else {
			cb = new CrystalBuilder(s);
		}

		StructureInterfaceList interfaces = cb.getUniqueInterfaces();
		int spherePoints = StructureInterfaceList.DEFAULT_ASA_SPHERE_POINTS;
		if (fast) spherePoints = spherePoints / 10;
		interfaces.calcAsas(spherePoints,
				Runtime.getRuntime().availableProcessors(),
				StructureInterfaceList.DEFAULT_MIN_COFACTOR_SIZE);
		interfaces.removeInterfacesBelowArea();
		interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF);
		return interfaces;
	}
}
