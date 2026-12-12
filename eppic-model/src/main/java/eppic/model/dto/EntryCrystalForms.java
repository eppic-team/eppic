package eppic.model.dto;

import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;

import java.util.List;

/**
 * The crystal forms of an entry: in each set of entries it was clustered in (one by composition,
 * one per sequence identity group of its entities by entity), its crystal form with all its
 * members, and a summary of the other crystal forms of the set.
 *
 * @param entryId the entry
 * @param run the clustering that this comes from
 * @param sets the sets the entry is in, sorted by group id
 */
public record EntryCrystalForms(String entryId, CrystalFormClusteringRunDB run, List<CrystalFormSet> sets) {

    /**
     * @param groupId the set: a composition (group ids joined with +) or a group id. Only meaningful
     * within the run, as group ids change between PDB releases
     * @param numEntries the entries in the set
     * @param crystalFormId the crystal form of the entry
     * @param crystalForms all the crystal forms of the set, sorted by id (i.e. by decreasing size)
     * @param crystalFormMembers the members of the entry's crystal form, the representative first and
     * then by decreasing lattice overlap score to it
     */
    public record CrystalFormSet(String groupId, int numEntries, int crystalFormId, List<CrystalFormSummary> crystalForms,
                                 List<CrystalFormMemberDB> crystalFormMembers) {}

    /**
     * @param crystalFormId 1-based within the set
     * @param size the number of entries in it
     * @param representativeEntryId its representative entry
     */
    public record CrystalFormSummary(int crystalFormId, int size, String representativeEntryId) {}
}
