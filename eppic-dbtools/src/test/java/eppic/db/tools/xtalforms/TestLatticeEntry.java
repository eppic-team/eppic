package eppic.db.tools.xtalforms;

import com.fasterxml.jackson.databind.ObjectMapper;
import eppic.model.db.ChainClusterDB;
import eppic.model.db.InterfaceClusterDB;
import eppic.model.db.InterfaceContactsDB;
import eppic.model.db.InterfaceDB;
import eppic.model.db.PdbInfoDB;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Making lattices from what's in the db and the Data API, with synthetic entries
 */
public class TestLatticeEntry {

    @Test
    public void testCreate() {
        // 2 entities: A,B in group a (100 residues), C in group c (50 residues), and chain A_1, made
        // by eppic from an NCS operator, in the chain cluster of A. The frames are made from these
        // entities only, so they are their own hubs and residues keep their indices
        List<EntityGroup> groups = List.of(
                new EntityGroup("1abc", "1", List.of("A", "B"), "a", seq(100)),
                new EntityGroup("1abc", "2", List.of("C"), "c", seq(50)));
        PdbInfoDB pdbInfo = pdbInfo("1abc", List.of(chainCluster("A", "A,B,A_1"), chainCluster("C", "C")));
        // cluster 1: A+B (homo), cluster 2: C+A (hetero), cluster 3: A_1+B, cluster 4: no contacts stored
        addCluster(pdbInfo, 1, 900, interf(1, "A", "B"), interf(2, "B", "A"));
        addCluster(pdbInfo, 2, 500, interf(3, "C", "A"));
        addCluster(pdbInfo, 3, 300, interf(4, "A_1", "B"));
        addCluster(pdbInfo, 4, 20, interf(5, "A", "A"));
        List<InterfaceContactsDB> contacts = List.of(
                new InterfaceContactsDB("1abc", 1, 1, new int[][] {{1, 2}, {3, 4}, {100, 101}}),
                new InterfaceContactsDB("1abc", 3, 2, new int[][] {{5, 6}, {7, 8}}),
                new InterfaceContactsDB("1abc", 4, 3, new int[][] {{1, 2}}));

        LatticeEntry entry = LatticeEntry.create(pdbInfo, contacts, groups, ReferenceFrames.build(groups));
        assertEquals(Set.of("a", "c"), entry.getGroups());
        assertEquals(4, entry.getInterfaces().size());

        LatticeInterface homo = entry.getInterfaces().get(0);
        assertTrue(homo.isHomo());
        assertEquals(1, homo.getInterfaceId());
        // residue 101 is not in the sequence: the contact counts but can't match
        assertEquals(3, homo.size());
        LatticeInterface same = new LatticeInterface("2xyz", 1, 1, 900, "a", "a", new int[][] {{1, 2}, {3, 4}}, 2);
        assertEquals(2.0 * 2 / 5, homo.getContactOverlapScore(same), 1e-9);

        // C+A is oriented as A+C: group a first
        LatticeInterface hetero = entry.getInterfaces().get(1);
        assertEquals("a", hetero.getFirstGroup());
        assertEquals("c", hetero.getSecondGroup());
        LatticeInterface sameHetero = new LatticeInterface("2xyz", 2, 2, 500, "a", "c", new int[][] {{6, 5}, {8, 7}}, 2);
        assertEquals(1.0, hetero.getContactOverlapScore(sameHetero), 1e-9);

        // the NCS made chain gets the group of its chain cluster
        LatticeInterface ncs = entry.getInterfaces().get(2);
        assertTrue(ncs.isHomo());
        assertEquals(1.0, ncs.getContactOverlapScore(new LatticeInterface("2xyz", 3, 3, 300, "a", "a", new int[][] {{1, 2}}, 1)), 1e-9);

        // no contacts for the cluster: it's there, but matches nothing
        LatticeInterface noContacts = entry.getInterfaces().get(3);
        assertFalse(noContacts.isComparable());
        assertEquals(20, noContacts.getArea(), 1e-9);
    }

    @Test
    public void testChainWithoutGroup() {
        // chain D is e.g. a nucleic acid: no group
        List<EntityGroup> groups = List.of(new EntityGroup("1abc", "1", List.of("A"), "a", seq(100)));
        PdbInfoDB pdbInfo = pdbInfo("1abc", List.of(chainCluster("A", "A"), chainCluster("D", "D")));
        addCluster(pdbInfo, 1, 900, interf(1, "A", "D"));
        LatticeEntry entry = LatticeEntry.create(pdbInfo,
                List.of(new InterfaceContactsDB("1abc", 1, 1, new int[][] {{1, 2}, {3, 4}})), groups, ReferenceFrames.build(groups));
        LatticeInterface interf = entry.getInterfaces().get(0);
        assertFalse(interf.isComparable());
        assertEquals(2, interf.size());
    }

    @Test
    public void testEntryWithoutContacts() {
        PdbInfoDB pdbInfo = pdbInfo("1abc", List.of(chainCluster("A", "A")));
        addCluster(pdbInfo, 1, 900, interf(1, "A", "A"));
        ReferenceFrames noFrames = ReferenceFrames.build(List.of());
        assertNull(LatticeEntry.create(pdbInfo, List.of(), List.of(), noFrames));
        // but an entry without interfaces (e.g. a monomer in a huge cell) is fine
        assertNotNull(LatticeEntry.create(pdbInfo("2abc", List.of(chainCluster("A", "A"))), List.of(), List.of(), noFrames));
    }

    @Test
    public void testParseDataApiResponse() throws Exception {
        // the shape of the response to the GraphQL query, for 4HHB
        String json = """
                [{"rcsb_id": "4HHB", "polymer_entities": [
                  {"rcsb_polymer_entity_container_identifiers": {"entity_id": "1", "auth_asym_ids": ["A", "C"]},
                   "entity_poly": {"pdbx_seq_one_letter_code_can": "VLSPADKTNV"},
                   "rcsb_polymer_entity_group_membership": [
                     {"group_id": "147_90", "aggregation_method": "sequence_identity", "similarity_cutoff": 90.0},
                     {"group_id": "123_50", "aggregation_method": "sequence_identity", "similarity_cutoff": 50.0},
                     {"group_id": "P69905", "aggregation_method": "matching_uniprot_accession", "similarity_cutoff": null}]},
                  {"rcsb_polymer_entity_container_identifiers": {"entity_id": "2", "auth_asym_ids": ["B", "D"]},
                   "entity_poly": {"pdbx_seq_one_letter_code_can": "VHLTPEEKSA"},
                   "rcsb_polymer_entity_group_membership": [
                     {"group_id": "70_50", "aggregation_method": "sequence_identity", "similarity_cutoff": 50.0}]},
                  {"rcsb_polymer_entity_container_identifiers": {"entity_id": "3", "auth_asym_ids": ["P"]},
                   "entity_poly": {"pdbx_seq_one_letter_code_can": "HPQGPPCKX"},
                   "rcsb_polymer_entity_group_membership": null}]}]
                """;
        Map<String, List<EntityGroup>> groups = DataApiEntityGroupSource.parseEntries(new ObjectMapper().readTree(json), 50);
        List<EntityGroup> hhb = groups.get("4hhb");
        assertEquals(3, hhb.size());
        // a peptide in no group gets a group by its exact sequence, the same in any entry and run
        EntityGroup peptide = hhb.get(2);
        assertTrue(peptide.exactSequence());
        assertFalse(hhb.get(0).exactSequence());
        assertEquals(EntityGroup.ofExactSequence("1xyz", "2", List.of("Q"), "HPQGPPCKX").groupId(), peptide.groupId());
        assertNotEquals(EntityGroup.ofExactSequence("1xyz", "2", List.of("Q"), "HPQGPPCKA").groupId(), peptide.groupId());
        // and it is not a group to cluster by
        assertEquals(Set.of("123_50", "70_50"), Grouping.ENTITY.sets(groups).keySet());
        assertEquals(Set.of("123_50+70_50"), Grouping.COMPOSITION.sets(groups).keySet());
        EntityGroup alpha = hhb.get(0);
        assertEquals("4hhb", alpha.entryId());
        assertEquals("1", alpha.entityId());
        assertEquals(List.of("A", "C"), alpha.authChainIds());
        assertEquals("123_50", alpha.groupId());
        assertEquals("VLSPADKTNV", alpha.sequence());
        assertEquals("70_50", hhb.get(1).groupId());
        assertEquals("VHLTPEEKSA", hhb.get(1).sequence());

        // at 90% only alpha is in a group (in this response): the others fall back to their exact sequence
        List<EntityGroup> at90 = DataApiEntityGroupSource.parseEntries(new ObjectMapper().readTree(json), 90).get("4hhb");
        assertEquals(List.of("147_90"), at90.stream().filter(g -> !g.exactSequence()).map(EntityGroup::groupId).toList());
        assertEquals(2, at90.stream().filter(EntityGroup::exactSequence).count());
        assertTrue(DataApiEntityGroupSource.isComputedModel("AF_AFP69905F1_1"));
        assertFalse(DataApiEntityGroupSource.isComputedModel("4HHB_1"));
    }

    /**
     * A protein sequence of the given length
     */
    static String seq(int length) {
        String letters = "ACDEFGHIKLMNPQRSTVWY";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) sb.append(letters.charAt((i * 7) % letters.length()));
        return sb.toString();
    }

    static PdbInfoDB pdbInfo(String entryId, List<ChainClusterDB> chainClusters) {
        PdbInfoDB pdbInfo = new PdbInfoDB();
        pdbInfo.setEntryId(entryId);
        pdbInfo.setChainClusters(new ArrayList<>(chainClusters));
        pdbInfo.setInterfaceClusters(new ArrayList<>());
        return pdbInfo;
    }

    static ChainClusterDB chainCluster(String repChain, String members) {
        ChainClusterDB cc = new ChainClusterDB();
        cc.setRepChain(repChain);
        cc.setMemberChains(members);
        return cc;
    }

    static InterfaceDB interf(int id, String chain1, String chain2) {
        InterfaceDB interf = new InterfaceDB();
        interf.setInterfaceId(id);
        interf.setChain1(chain1);
        interf.setChain2(chain2);
        return interf;
    }

    static void addCluster(PdbInfoDB pdbInfo, int clusterId, double area, InterfaceDB... members) {
        InterfaceClusterDB cluster = new InterfaceClusterDB();
        cluster.setClusterId(clusterId);
        cluster.setAvgArea(area);
        cluster.setInterfaces(new ArrayList<>(List.of(members)));
        pdbInfo.getInterfaceClusters().add(cluster);
    }
}
