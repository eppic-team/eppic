package eppic.db.tools.xtalforms;

import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

public class TestGrouping {

    // hemoglobin-like: alpha in group "a", beta in group "b"
    static final EntityGroup HHB_A = new EntityGroup("4hhb", "1", List.of("A", "C"), "a", "AAAA");
    static final EntityGroup HHB_B = new EntityGroup("4hhb", "2", List.of("B", "D"), "b", "BBBB");

    @Test
    public void testComposition() {
        // copies don't count, the order doesn't either
        assertEquals("a+b", Grouping.compositionOf(List.of(HHB_B, HHB_A)));
        assertEquals("a", Grouping.compositionOf(List.of(
                new EntityGroup("1abc", "1", List.of("A"), "a", "AAAA"),
                new EntityGroup("1abc", "2", List.of("B"), "a", "AAAC"))));
        // a peptide in no group doesn't make another composition
        EntityGroup peptide = EntityGroup.ofExactSequence("1abc", "3", List.of("P"), "HPQGPPC");
        assertEquals("a+b", Grouping.compositionOf(List.of(HHB_A, HHB_B, peptide)));
        // unless the entry has nothing else
        assertEquals(peptide.groupId(), Grouping.compositionOf(List.of(peptide)));
        assertEquals("", Grouping.compositionOf(List.of()));
    }

    @Test
    public void testSets() {
        Map<String, List<EntityGroup>> entries = Map.of(
                "4hhb", List.of(HHB_A, HHB_B),
                "2hhb", List.of(new EntityGroup("2hhb", "1", List.of("A"), "a", "AAAA"), new EntityGroup("2hhb", "2", List.of("B"), "b", "BBBB")),
                // alpha alone, and alpha with a peptide
                "1alf", List.of(new EntityGroup("1alf", "1", List.of("A"), "a", "AAAA")),
                "1alp", List.of(new EntityGroup("1alp", "1", List.of("A"), "a", "AAAA"),
                        EntityGroup.ofExactSequence("1alp", "2", List.of("P"), "HPQGPPC")),
                // alpha with something else
                "1alx", List.of(new EntityGroup("1alx", "1", List.of("A"), "a", "AAAA"), new EntityGroup("1alx", "2", List.of("X"), "x", "XXXX")));

        // by composition each entry is in one set
        Map<String, Set<String>> byComposition = Grouping.COMPOSITION.sets(entries);
        assertEquals(Map.of(
                "a+b", Set.of("2hhb", "4hhb"),
                "a", Set.of("1alf", "1alp"),
                "a+x", Set.of("1alx")), byComposition);

        // by entity the heteromers are in several sets, and the peptide is no set
        Map<String, Set<String>> byEntity = Grouping.ENTITY.sets(entries);
        assertEquals(Map.of(
                "a", Set.of("1alf", "1alp", "1alx", "2hhb", "4hhb"),
                "b", Set.of("2hhb", "4hhb"),
                "x", Set.of("1alx")), byEntity);
        assertEquals("composition", Grouping.COMPOSITION.label());
        assertEquals("entity", Grouping.ENTITY.label());
    }
}
