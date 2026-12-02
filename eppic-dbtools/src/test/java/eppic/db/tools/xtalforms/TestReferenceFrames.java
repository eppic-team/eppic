package eppic.db.tools.xtalforms;

import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public class TestReferenceFrames {

    // human hemoglobin alpha (2dn3) and its V96W mutant (1rvw): the Data API aligns them to
    // different parts of their group's reference, here they must get the same frame
    static final String HBA = "VLSPADKTNVKAAWGKVGAHAGEYGAEALERMFLSFPTTKTYFPHFDLSHGSAQVKGHGKKVADALTNAVAHVDDMPNALSALSDLHAHKLRVDPVNFKLLSHCLLVTLAAHLPAEFTPAVHASLDKFLASVSTVLTSKYR";
    static final String HBA_V96W = HBA.substring(0, 95) + "W" + HBA.substring(96);

    @Test
    public void testPointMutantMapsOneToOne() {
        ReferenceFrames frames = ReferenceFrames.build(List.of(
                group("2dn3", HBA), group("4hhb", HBA), group("1rvw", HBA_V96W)));
        assertEquals(HBA, frames.getHub("g"));
        int[] mutant = frames.getMapping(group("1rvw", HBA_V96W));
        for (int i = 1; i <= HBA.length(); i++) {
            assertEquals(i, ReferenceFrames.toHub(mutant, i));
        }
        assertEquals(ReferenceFrames.UNMAPPED, ReferenceFrames.toHub(mutant, 0));
        assertEquals(ReferenceFrames.UNMAPPED, ReferenceFrames.toHub(mutant, HBA.length() + 1));
    }

    @Test
    public void testTagsAndTruncations() {
        String tagged = "MGSSHHHHHHSSGLVPRGSH" + HBA;
        String truncated = HBA.substring(10, 120);
        ReferenceFrames frames = ReferenceFrames.build(List.of(
                group("1aaa", HBA), group("1bbb", HBA), group("1ccc", tagged), group("1ddd", truncated)));
        int[] t = frames.getMapping(group("1ccc", tagged));
        // the tag doesn't align, the rest is shifted by its length
        assertEquals(ReferenceFrames.UNMAPPED, ReferenceFrames.toHub(t, 5));
        assertEquals(1, ReferenceFrames.toHub(t, 21));
        assertEquals(96, ReferenceFrames.toHub(t, 116));
        int[] tr = frames.getMapping(group("1ddd", truncated));
        assertEquals(11, ReferenceFrames.toHub(tr, 1));
        assertEquals(120, ReferenceFrames.toHub(tr, 110));
    }

    @Test
    public void testHubIsMostCommonThenLongest() {
        assertEquals("BBB", ReferenceFrames.chooseHub(Map.of("AAAA", 1, "BBB", 2)));
        assertEquals("AAAA", ReferenceFrames.chooseHub(Map.of("AAAA", 2, "BBB", 2)));
        assertEquals("AAA", ReferenceFrames.chooseHub(Map.of("BBB", 1, "AAA", 1)));
    }

    @Test
    public void testFramesArePerGroup() {
        EntityGroup a = new EntityGroup("1aaa", "1", List.of("A"), "g1", HBA);
        EntityGroup b = new EntityGroup("1aaa", "2", List.of("B"), "g2", "ACDEFGHIKLMNPQRSTVWY");
        ReferenceFrames frames = ReferenceFrames.build(List.of(a, b));
        assertEquals(2, frames.size());
        assertEquals("ACDEFGHIKLMNPQRSTVWY", frames.getHub("g2"));
        assertNull(frames.getMapping(new EntityGroup("1bbb", "1", List.of("A"), "g3", HBA)));
    }

    @Test
    public void testUnusualLetters() {
        // e.g. selenocysteine U, unknown X, and letters that are not amino acids: indices are kept
        String odd = HBA.substring(0, 50) + "UX" + HBA.substring(52);
        ReferenceFrames frames = ReferenceFrames.build(List.of(group("1aaa", HBA), group("1bbb", HBA), group("1ccc", odd)));
        int[] m = frames.getMapping(group("1ccc", odd));
        assertEquals(50, ReferenceFrames.toHub(m, 50));
        assertEquals(53, ReferenceFrames.toHub(m, 53));
    }

    static EntityGroup group(String entryId, String seq) {
        return new EntityGroup(entryId, "1", List.of("A"), "g", seq);
    }
}
