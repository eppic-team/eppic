package eppic.db.tools.xtalforms;

import org.junit.Test;

import static org.junit.Assert.*;

public class TestLatticeInterface {

    @Test
    public void testIdenticalAndPartial() {
        LatticeInterface a = homo("1abc", 1, new int[][] {{1, 2}, {3, 4}, {5, 6}, {7, 8}});
        LatticeInterface b = homo("2abc", 1, new int[][] {{1, 2}, {3, 4}, {5, 6}, {7, 8}});
        LatticeInterface c = homo("3abc", 1, new int[][] {{1, 2}, {3, 4}, {9, 10}, {11, 12}, {13, 14}, {15, 16}});
        assertEquals(1.0, a.getContactOverlapScore(b), 1e-9);
        // 2 shared out of 4 + 6
        assertEquals(2.0 * 2 / 10, a.getContactOverlapScore(c), 1e-9);
        assertEquals(a.getContactOverlapScore(c), c.getContactOverlapScore(a), 1e-9);
    }

    @Test
    public void testHomoInterfacesCompareInBothDirections() {
        LatticeInterface a = homo("1abc", 1, new int[][] {{1, 2}, {3, 4}, {5, 6}});
        // the same interface, with the chains the other way round
        LatticeInterface inverted = homo("2abc", 1, new int[][] {{2, 1}, {4, 3}, {6, 5}});
        assertEquals(1.0, a.getContactOverlapScore(inverted), 1e-9);
        assertEquals(1.0, inverted.getContactOverlapScore(a), 1e-9);
    }

    @Test
    public void testHeteroInterfacesAreOrientedByGroup() {
        // chain of group "a" first in one, second in the other: canonically they are the same
        LatticeInterface ab = new LatticeInterface("1abc", 1, 1, 500, "a", "b", new int[][] {{10, 20}, {11, 21}}, 2);
        LatticeInterface ba = new LatticeInterface("2abc", 1, 1, 500, "b", "a", new int[][] {{20, 10}, {21, 11}}, 2);
        assertEquals("a", ba.getFirstGroup());
        assertTrue(ab.isSameContent(ba));
        assertFalse(ab.isHomo());
        assertEquals(1.0, ab.getContactOverlapScore(ba), 1e-9);
        // a hetero interface is not compared inverted: residue 10 of a with 20 of b is not 20 of a with 10 of b
        LatticeInterface swappedResidues = new LatticeInterface("3abc", 1, 1, 500, "a", "b", new int[][] {{20, 10}, {21, 11}}, 2);
        assertEquals(0, ab.getContactOverlapScore(swappedResidues), 1e-9);
    }

    @Test
    public void testDifferentContentDoesntMatch() {
        LatticeInterface aa = new LatticeInterface("1abc", 1, 1, 500, "a", "a", new int[][] {{1, 2}}, 1);
        LatticeInterface ab = new LatticeInterface("2abc", 1, 1, 500, "a", "b", new int[][] {{1, 2}}, 1);
        LatticeInterface noGroup = new LatticeInterface("3abc", 1, 1, 500, "a", null, new int[0][], 1);
        assertEquals(0, aa.getContactOverlapScore(ab), 1e-9);
        assertFalse(noGroup.isComparable());
        assertEquals(0, noGroup.getContactOverlapScore(noGroup), 1e-9);
        assertEquals(0, aa.getContactOverlapScore(noGroup), 1e-9);
    }

    @Test
    public void testUnmappedContactsCountButDontMatch() {
        // 2 contacts mapped out of 4: the other 2 count in the size
        LatticeInterface partlyMapped = new LatticeInterface("1abc", 1, 1, 500, "g", "g", new int[][] {{1, 2}, {3, 4}}, 4);
        LatticeInterface full = homo("2abc", 1, new int[][] {{1, 2}, {3, 4}});
        assertEquals(4, partlyMapped.size());
        assertEquals(2.0 * 2 / 6, partlyMapped.getContactOverlapScore(full), 1e-9);
    }

    @Test
    public void testIntersectionSize() {
        assertEquals(0, LatticeInterface.intersectionSize(new long[0], new long[] {1, 2}));
        assertEquals(2, LatticeInterface.intersectionSize(new long[] {1, 3, 5, 7}, new long[] {2, 3, 4, 7, 9}));
        assertEquals(3, LatticeInterface.intersectionSize(new long[] {1, 2, 3}, new long[] {1, 2, 3}));
    }

    static LatticeInterface homo(String entryId, int clusterId, int[][] pairs) {
        return new LatticeInterface(entryId, clusterId, clusterId, 500, "g", "g", pairs, pairs.length);
    }
}
