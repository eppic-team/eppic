package eppic.imgs;

import eppic.MolViewersHelper;
import eppic.model.db.AssemblyDB;
import eppic.model.db.GraphEdgeDB;
import eppic.model.db.GraphNodeDB;
import eppic.model.db.InterfaceClusterDB;
import eppic.model.db.InterfaceDB;
import eppic.model.db.PdbInfoDB;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;

public class TestThumbnailSpec {

    private static final double DELTA = 1e-6;

    private static InterfaceDB interf(int id, String chain1, String chain2, String operator, int operatorId) {
        InterfaceDB i = new InterfaceDB();
        i.setInterfaceId(id);
        i.setChain1(chain1);
        i.setChain2(chain2);
        i.setOperator(operator);
        i.setOperatorId(operatorId);
        return i;
    }

    private static GraphNodeDB node(String label, boolean in3d, double[] m) {
        GraphNodeDB n = new GraphNodeDB();
        n.setLabel(label);
        n.setIn3dStructure(in3d);
        n.setRxx(m[0]); n.setRxy(m[1]); n.setRxz(m[2]); n.setTx(m[3]);
        n.setRyx(m[4]); n.setRyy(m[5]); n.setRyz(m[6]); n.setTy(m[7]);
        n.setRzx(m[8]); n.setRzy(m[9]); n.setRzz(m[10]); n.setTz(m[11]);
        return n;
    }

    private static double[] translation(double x, double y, double z) {
        return new double[]{1, 0, 0, x, 0, 1, 0, y, 0, 0, 1, z, 0, 0, 0, 1};
    }

    private static AssemblyDB assembly(int id, boolean valid, boolean unitCell, GraphNodeDB... nodes) {
        AssemblyDB a = new AssemblyDB();
        a.setId(id);
        a.setTopologicallyValid(valid);
        a.setUnitCellAssembly(unitCell);
        a.setGraphNodes(new ArrayList<>(List.of(nodes)));
        return a;
    }

    private static PdbInfoDB entry(boolean ncs, List<InterfaceDB> interfaces, List<AssemblyDB> assemblies) {
        PdbInfoDB p = new PdbInfoDB();
        p.setEntryId("1ABC");
        p.setNcsOpsPresent(ncs);
        p.setCellA(50); p.setCellB(60); p.setCellC(70);
        p.setCellAlpha(90); p.setCellBeta(90); p.setCellGamma(90);
        InterfaceClusterDB cluster = new InterfaceClusterDB();
        cluster.setInterfaces(new ArrayList<>(interfaces));
        p.setInterfaceClusters(new ArrayList<>(List.of(cluster)));
        p.setAssemblies(new ArrayList<>(assemblies));
        return p;
    }

    @Test
    public void testInterfacesAndAssemblies() {
        PdbInfoDB p = entry(false,
                List.of(interf(1, "A", "A", "-X,Y+1/2,-Z", 1), interf(2, "A", "B", "X,Y,Z", 0)),
                List.of(assembly(0, false, true, node("A_0", true, translation(0, 0, 0))),
                        assembly(1, true, false,
                                node("A_0", true, translation(0, 0, 0)),
                                node("A_1", true, translation(0, 30, 0)),
                                node("B_0", false, translation(0, 0, 0))),
                        assembly(-1, false, false, node("A_0", true, translation(0, 0, 0)))));

        ThumbnailSpec spec = ThumbnailSpec.fromPdbInfo(p);
        List<ThumbnailSpec.Image> images = spec.getImages();
        // 2 interfaces, only the valid assembly: not the unit cell one, nor the invalid one
        assertEquals(3, images.size());

        ThumbnailSpec.Image i1 = images.get(0);
        assertEquals("1abc.interface.1.75x75.png", i1.fileName());
        assertEquals("A", i1.copies().get(0).chain());
        assertNull(i1.copies().get(0).matrix());
        // same chain: the second copy is named after its operator, as the CLI does
        assertEquals("A", i1.copies().get(1).source());
        assertEquals("A_1", i1.copies().get(1).chain());
        assertEquals(MolViewersHelper.getHexChainColor("A_1", false), i1.copies().get(1).color());
        // -X,Y+1/2,-Z in an orthorhombic cell: 2-fold along y, translated by half of b
        assertArrayEquals(new double[]{-1, 0, 0, 0, 0, 1, 0, 30, 0, 0, -1, 0, 0, 0, 0, 1},
                i1.copies().get(1).matrix(), DELTA);

        ThumbnailSpec.Image i2 = images.get(1);
        assertEquals("B", i2.copies().get(1).chain());
        assertNull(i2.copies().get(1).matrix());

        ThumbnailSpec.Image a1 = images.get(2);
        assertEquals("1abc.assembly.1.75x75.png", a1.fileName());
        assertEquals(2, a1.copies().size());
        assertEquals("A_1", a1.copies().get(1).chain());
        assertEquals("A", a1.copies().get(1).source());
        assertArrayEquals(translation(0, 30, 0), a1.copies().get(1).matrix(), DELTA);
    }

    @Test
    public void testNcs() {
        // C5n is chain C moved by NCS operator 5: that operator is the one of node C5n_0 in the unit cell assembly
        PdbInfoDB p = entry(true,
                List.of(interf(1, "C", "C5n", "-X,Y+1/2,-Z", 1)),
                List.of(assembly(0, false, true,
                                node("C_0", true, translation(0, 0, 0)),
                                node("C5n_0", true, translation(10, 0, 0))),
                        assembly(1, true, false,
                                node("C_0", true, translation(0, 0, 0)),
                                node("C5n_0", true, translation(10, 0, 0)))));

        ThumbnailSpec spec = ThumbnailSpec.fromPdbInfo(p);
        ThumbnailSpec.Image i1 = spec.getImages().get(0);
        assertEquals("C", i1.copies().get(1).source());
        assertEquals("C5n", i1.copies().get(1).chain());
        // the NCS op first (x+10), then the crystal op (-x, y+30, -z)
        assertArrayEquals(new double[]{-1, 0, 0, -10, 0, 1, 0, 30, 0, 0, -1, 0, 0, 0, 0, 1},
                i1.copies().get(1).matrix(), DELTA);
        // the first chain has an NCS op of its own (identity here)
        assertArrayEquals(translation(0, 0, 0), i1.copies().get(0).matrix(), DELTA);

        ThumbnailSpec.Image a1 = spec.getImages().get(1);
        assertEquals("C", a1.copies().get(1).source());
        assertEquals("C5n_0", a1.copies().get(1).chain());
    }

    private static GraphEdgeDB edge(int interfaceId, String node1, String node2, int a, int b, int c) {
        GraphEdgeDB e = new GraphEdgeDB();
        e.setInterfaceId(interfaceId);
        e.setNode1Label(node1);
        e.setNode2Label(node2);
        e.setXtalTransA(a);
        e.setXtalTransB(b);
        e.setXtalTransC(c);
        return e;
    }

    @Test
    public void testNcsChainsInDifferentCells() {
        // C5n is 10 A from C along x, but its node is one cell (50 A) further, to have it in the origin cell
        AssemblyDB unitCell = assembly(0, false, true,
                node("C_0", true, translation(0, 0, 0)),
                node("C5n_0", true, translation(60, 0, 0)),
                node("C5n_1", true, new double[]{-1, 0, 0, 90, 0, 1, 0, 30, 0, 0, -1, 0, 0, 0, 0, 1}));
        unitCell.setGraphEdges(new ArrayList<>(List.of(
                // the 2nd segment of an edge comes without the translation
                edge(1, "C_0", "C5n_0", 0, 0, 0), edge(1, "C_0", "C5n_0", -1, 0, 0),
                edge(2, "C_0", "C5n_1", -2, 0, 0),
                // the same from both sides: only stored in the other direction
                edge(3, "C5n_1", "C5n_0", 1, 0, 0))));
        PdbInfoDB p = entry(true,
                List.of(interf(1, "C", "C5n", "X,Y,Z", 0),
                        interf(2, "C", "C5n", "-X,Y+1/2,-Z", 1),
                        interf(3, "C5n", "C5n", "-X,Y+1/2,-Z", 1)),
                List.of(unitCell));

        List<ThumbnailSpec.Image> images = ThumbnailSpec.fromPdbInfo(p).getImages();
        assertArrayEquals(translation(10, 0, 0), images.get(0).copies().get(1).matrix(), DELTA);
        assertArrayEquals(new double[]{-1, 0, 0, -10, 0, 1, 0, 30, 0, 0, -1, 0, 0, 0, 0, 1},
                images.get(1).copies().get(1).matrix(), DELTA);
        // both are one cell further along x than in the asymmetric unit
        assertArrayEquals(new double[]{-1, 0, 0, 40, 0, 1, 0, 30, 0, 0, -1, 0, 0, 0, 0, 1},
                images.get(2).copies().get(1).matrix(), DELTA);
        assertArrayEquals(translation(60, 0, 0), images.get(2).copies().get(0).matrix(), DELTA);
    }

    @Test
    public void testNcsNumericChains() {
        PdbInfoDB p = entry(true,
                List.of(interf(1, "31n", "1", "X,Y,Z", 0)),
                List.of(assembly(0, false, true,
                                node("1_0", true, translation(0, 0, 0)),
                                node("3_0", true, translation(0, 0, 0)),
                                node("31n_0", true, translation(10, 0, 0)),
                                node("31n_1", true, translation(20, 0, 0))),
                        assembly(1, true, false,
                                node("1_0", true, translation(0, 0, 0)),
                                node("31n_1", true, translation(20, 0, 0)))));

        List<ThumbnailSpec.Image> images = ThumbnailSpec.fromPdbInfo(p).getImages();
        ThumbnailSpec.ChainCopy c1 = images.get(0).copies().get(0);
        assertEquals("3", c1.source());
        assertEquals("31n", c1.chain());
        assertArrayEquals(translation(10, 0, 0), c1.matrix(), DELTA);
        assertEquals("1", images.get(0).copies().get(1).source());
        assertEquals("3", images.get(1).copies().get(1).source());
        assertEquals("31n_1", images.get(1).copies().get(1).chain());
    }

    @Test
    public void testFingerprint() {
        PdbInfoDB p = entry(false, List.of(interf(1, "A", "A", "-X,Y+1/2,-Z", 1)),
                List.of(assembly(1, true, false, node("A_0", true, translation(0, 0, 0)))));
        String fp = ThumbnailSpec.fromPdbInfo(p).getFingerprint("2020-01-01");
        // stable
        assertEquals(fp, ThumbnailSpec.fromPdbInfo(p).getFingerprint("2020-01-01"));
        // a new release of the entry
        assertNotEquals(fp, ThumbnailSpec.fromPdbInfo(p).getFingerprint("2021-01-01"));
        // numerical noise below the coordinates precision doesn't count
        PdbInfoDB noisy = entry(false, List.of(interf(1, "A", "A", "-X,Y+1/2,-Z", 1)),
                List.of(assembly(1, true, false, node("A_0", true, translation(1e-6, -1e-6, 0)))));
        assertEquals(fp, ThumbnailSpec.fromPdbInfo(noisy).getFingerprint("2020-01-01"));
        // a different operator does
        PdbInfoDB moved = entry(false, List.of(interf(1, "A", "A", "-X,Y+1/2,-Z", 1)),
                List.of(assembly(1, true, false, node("A_0", true, translation(1, 0, 0)))));
        assertNotEquals(fp, ThumbnailSpec.fromPdbInfo(moved).getFingerprint("2020-01-01"));
    }

    private static GraphNodeDB node2d(String label, double x, double y, String color) {
        GraphNodeDB n = node(label, true, translation(0, 0, 0));
        n.setInGraph2d(true);
        n.setPos2dX(x);
        n.setPos2dY(y);
        n.setColor(color);
        return n;
    }

    private static GraphEdgeDB edge(String n1, String n2, String color, boolean in2d) {
        GraphEdgeDB e = new GraphEdgeDB();
        e.setNode1Label(n1);
        e.setNode2Label(n2);
        e.setColor(color);
        e.setInGraph2d(in2d);
        return e;
    }

    @Test
    public void testDiagrams() {
        GraphNodeDB notIn2d = node("A_2", true, translation(0, 0, 0));
        AssemblyDB a1 = assembly(1, true, false, node2d("A_0", 10.5, 20, "ff0000"), node2d("A_1", 110, 20, "ff0000"), notIn2d);
        a1.setGraphEdges(new ArrayList<>(List.of(
                edge("A_0", "A_1", "00ff00", true),
                // a second segment of the same edge: not in the 2D graph
                edge("A_0", "A_1", "00ff00", false),
                edge("A_1", "A_2", "0000ff", false))));
        AssemblyDB unitCell = assembly(0, false, true, node2d("A_0", 0, 0, "ff0000"));
        unitCell.setGraphEdges(new ArrayList<>());
        PdbInfoDB p = entry(false, List.of(), List.of(unitCell, a1));

        ThumbnailSpec spec = ThumbnailSpec.fromPdbInfo(p);
        // only the valid assembly
        assertEquals(1, spec.getDiagrams().size());
        assertEquals(2, spec.getNumPngs());
        ThumbnailSpec.Diagram d = spec.getDiagrams().get(0);
        assertEquals("1abc.diagram.1.75x75.png", d.fileName());
        assertEquals(2, d.nodes().size());
        assertEquals(1, d.edges().size());

        String dot = GraphvizDiagramRenderer.getDot(d);
        assertTrue(dot.startsWith("digraph \"Assembly 1\" {"));
        assertTrue(dot.contains("size=\"1.0416666666666667,1.0416666666666667!\""));
        assertTrue(dot.contains("\t\"A_0\" [ pos=\"10.5,20.0\" color=\"#ff0000\" fillcolor=\"#ff0000\"]\n"));
        assertTrue(dot.contains("\t\"A_0\" -> \"A_1\" [ color=\"#00ff00\" ]\n"));
        assertFalse(dot.contains("A_2"));

        // the layout is part of the fingerprint
        String fp = spec.getFingerprint("2020-01-01");
        a1.getGraphNodes().get(0).setPos2dX(50);
        assertNotEquals(fp, ThumbnailSpec.fromPdbInfo(p).getFingerprint("2020-01-01"));
    }
}
