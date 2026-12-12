package eppic.db.tools.xtalforms;

import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Clustering of synthetic lattices. The interfaces are made from a few "kinds" of contact sets:
 * interfaces of the same kind are identical, of different kinds share nothing.
 */
public class TestCrystalFormClusterer {

    @Test
    public void testCrystalForms() {
        // 1abc and 2abc: the same lattice (kinds 1, 2, 3)
        // 3abc: shares kind 1 only, plus 2 of its own (4, 5): 1/3 both ways -> another crystal form
        // 4abc: kinds 1, 2, 3, 4: 3/4 to the first ones and 1 back -> average 0.875, same crystal form
        List<LatticeEntry> entries = List.of(
                entry("2abc", 1, 2, 3),
                entry("1abc", 1, 2, 3),
                entry("3abc", 1, 4, 5),
                entry("4abc", 1, 2, 3, 4));
        GroupClustering clustering = new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", entries);

        assertEquals(List.of("1abc", "2abc", "3abc", "4abc"), clustering.getEntries().stream().map(LatticeEntry::getEntryId).toList());
        assertEquals(2, clustering.getCrystalForms().size());
        GroupClustering.CrystalForm first = clustering.getCrystalForms().get(0);
        assertEquals(1, first.id());
        assertEquals(List.of("1abc", "2abc", "4abc"), first.members().stream().map(LatticeEntry::getEntryId).toList());
        assertEquals(2, clustering.getCrystalForm("3abc").id());

        // kind 1 is in both crystal forms, so it comes first
        GroupClustering.GlobalInterfaceCluster kind1 = clustering.getInterfaceClusters().get(0);
        assertEquals(1, kind1.id());
        assertEquals(2, kind1.numCrystalForms());
        assertEquals(4, kind1.members().size());
        // kinds 2, 3 (3 members each) and 4 (in 2 crystal forms, through 3abc and 4abc), 5
        assertEquals(5, clustering.getInterfaceClusters().size());
        GroupClustering.GlobalInterfaceCluster kind4 = clustering.getInterfaceClusters().get(1);
        assertEquals(2, kind4.numCrystalForms());
        assertEquals(Set.of("3abc-2", "4abc-4"), Set.copyOf(kind4.members().stream().map(Object::toString).toList()));
    }

    @Test
    public void testRepresentatives() {
        // 1abc and 2abc have the same lattice, 4abc has an extra interface: 1abc (the first of the
        // 2 with the highest average overlap) represents the crystal form
        GroupClustering clustering = new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", List.of(
                entry("1abc", 1, 2, 3), entry("2abc", 1, 2, 3), entry("4abc", 1, 2, 3, 4), entry("3abc", 5)));
        GroupClustering.CrystalForm cf = clustering.getCrystalForm("4abc");
        assertEquals("1abc", cf.representative().getEntryId());
        assertArrayEquals(new double[] {1, 1, 0.875}, cf.scoresToRepresentative(), 1e-6);
        // among equally central members, the best resolution
        LatticeEntry e1 = entry("1abc", 1, 2, 3);
        LatticeEntry e2 = entry("2abc", 1, 2, 3);
        List<LatticeEntry> withResolutions = List.of(
                new LatticeEntry("1abc", e1.getInterfaces(), e1.getGroups(), null, 2.5),
                new LatticeEntry("2abc", e2.getInterfaces(), e2.getGroups(), null, 1.8));
        assertEquals("2abc", new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", withResolutions)
                .getCrystalForms().get(0).representative().getEntryId());
        GroupClustering.CrystalForm single = clustering.getCrystalForm("3abc");
        assertEquals("3abc", single.representative().getEntryId());
        assertArrayEquals(new double[] {1}, single.scoresToRepresentative(), 1e-9);

        // interfaces: a cluster where one member is a partial copy of the others
        int[][] full = kind(7);
        int[][] half = java.util.Arrays.copyOf(full, 5);
        List<LatticeEntry> entries = List.of(
                new LatticeEntry("1aaa", List.of(new LatticeInterface("1aaa", 1, 1, 500, "g", "g", full, 10)), Set.of("g")),
                new LatticeEntry("1bbb", List.of(new LatticeInterface("1bbb", 1, 1, 500, "g", "g", full, 10)), Set.of("g")),
                new LatticeEntry("1ccc", List.of(new LatticeInterface("1ccc", 1, 1, 500, "g", "g", half, 5)), Set.of("g")));
        GroupClustering.GlobalInterfaceCluster ic = new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", entries)
                .getInterfaceClusters().get(0);
        assertEquals(3, ic.members().size());
        // all match each other: the first with the most matches
        assertEquals("1aaa", ic.representative().getEntryId());
        assertArrayEquals(new double[] {1, 1, 2.0 * 5 / 15}, ic.scoresToRepresentative(), 1e-9);
    }

    @Test
    public void testSingleLinkage() {
        // a-b and b-c overlap, a-c doesn't: all in one crystal form through b
        List<LatticeEntry> entries = List.of(
                entry("1aaa", 1, 2, 3, 4, 5),
                entry("1bbb", 1, 2, 3, 4, 5, 6),
                entry("1ccc", 2, 3, 4, 5, 6, 7));
        CrystalFormClusterer clusterer = new CrystalFormClusterer();
        assertTrue(clusterer.compare(entries.get(0), entries.get(1)).getLatticeOverlapScore() > 0.8);
        assertTrue(clusterer.compare(entries.get(1), entries.get(2)).getLatticeOverlapScore() > 0.8);
        assertFalse(clusterer.compare(entries.get(0), entries.get(2)).getLatticeOverlapScore() > 0.8);
        assertEquals(1, clusterer.cluster(50, Grouping.COMPOSITION, "g", entries).getCrystalForms().size());
    }

    @Test
    public void testCutoffsAreExclusive() {
        // 1 of 2 interfaces shared both ways: lattice overlap 0.5, not above a 0.5 cutoff
        List<LatticeEntry> entries = List.of(entry("1aaa", 1, 2), entry("1bbb", 1, 3));
        assertEquals(0.5, new CrystalFormClusterer().compare(entries.get(0), entries.get(1)).getLatticeOverlapScore(), 1e-9);
        assertEquals(2, new CrystalFormClusterer(10, 0.2, 0.5).cluster(50, Grouping.COMPOSITION, "g", entries).getCrystalForms().size());
        assertEquals(1, new CrystalFormClusterer(10, 0.2, 0.49).cluster(50, Grouping.COMPOSITION, "g", entries).getCrystalForms().size());
    }

    @Test
    public void testMinArea() {
        // the interfaces that differ are small: left out, the lattices are the same
        List<LatticeInterface> i1 = new ArrayList<>(entry("1aaa", 1, 2).getInterfaces());
        i1.add(new LatticeInterface("1aaa", 3, 3, 5, "g", "g", kind(3), 10));
        List<LatticeInterface> i2 = new ArrayList<>(entry("1bbb", 1, 2).getInterfaces());
        i2.add(new LatticeInterface("1bbb", 3, 3, 8, "g", "g", kind(4), 10));
        List<LatticeEntry> entries = List.of(new LatticeEntry("1aaa", i1, Set.of("g")), new LatticeEntry("1bbb", i2, Set.of("g")));
        GroupClustering clustering = new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", entries);
        assertEquals(1, clustering.getCrystalForms().size());
        // and they are in no interface cluster
        assertEquals(2, clustering.getInterfaceClusters().size());
        assertEquals(4, ClusteringWriter.toInterfaceClusterMembers(clustering).size());
    }

    @Test
    public void testEntryWithoutInterfaces() {
        List<LatticeEntry> entries = List.of(entry("1aaa", 1), new LatticeEntry("1bbb", List.of(), Set.of("g")));
        LatticeComparison comparison = new CrystalFormClusterer().compare(entries.get(0), entries.get(1));
        assertEquals(0, comparison.getSecondToFirst(), 1e-9);
        assertEquals(2, new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g", entries).getCrystalForms().size());
    }

    @Test
    public void testRecords() {
        GroupClustering clustering = new CrystalFormClusterer().cluster(50, Grouping.COMPOSITION, "g12", List.of(
                entry("1abc", 1, 2), entry("2abc", 1, 2), entry("3abc", 5)));
        List<CrystalFormMemberDB> cfs = ClusteringWriter.toCrystalFormMembers(clustering);
        assertEquals(3, cfs.size());
        CrystalFormMemberDB third = cfs.get(2);
        assertEquals("3abc", third.getEntryId());
        assertEquals("g12", third.getGroupId());
        assertEquals(50, third.getLevel());
        assertEquals("composition", third.getGrouping());
        assertEquals(2, third.getCrystalFormId());
        assertEquals(1, third.getCrystalFormSize());
        assertEquals(2, third.getNumCrystalFormsInGroup());
        assertEquals(3, third.getNumEntriesInGroup());
        assertEquals("3abc", third.getRepresentativeEntryId());
        assertEquals(1, third.getLatticeOverlapToRepresentative(), 1e-9);
        assertEquals("1abc", cfs.get(1).getRepresentativeEntryId());

        List<GlobalInterfaceClusterMemberDB> ics = ClusteringWriter.toInterfaceClusterMembers(clustering);
        assertEquals(5, ics.size());
        GlobalInterfaceClusterMemberDB r = ics.get(0);
        assertEquals("1abc", r.getEntryId());
        assertEquals(1, r.getGlobalInterfaceClusterId());
        assertEquals("composition", r.getGrouping());
        assertEquals("1abc", r.getRepresentativeEntryId());
        assertEquals(1, r.getRepresentativeInterfaceClusterId());
        assertEquals(1, r.getContactOverlapToRepresentative(), 1e-9);
        assertEquals(2, r.getGlobalInterfaceClusterSize());
        assertEquals(1, r.getNumCrystalForms());
        assertEquals(2, r.getNumCrystalFormsInGroup());
    }

    /**
     * An entry whose interface cluster i is of the i-th given kind
     */
    static LatticeEntry entry(String entryId, int... kinds) {
        List<LatticeInterface> interfaces = new ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            int[][] pairs = kind(kinds[i]);
            interfaces.add(new LatticeInterface(entryId, i + 1, i + 1, 1000 - i, "g", "g", pairs, pairs.length));
        }
        return new LatticeEntry(entryId, interfaces, Set.of("g"));
    }

    /**
     * 10 contacts that no other kind has
     */
    static int[][] kind(int kind) {
        int[][] pairs = new int[10][];
        for (int i = 0; i < 10; i++) {
            pairs[i] = new int[] {kind * 100 + i, kind * 100 + 50 + i};
        }
        return pairs;
    }
}
