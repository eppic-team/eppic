package eppic.model.db;

import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.io.Serializable;

/**
 * The crystal form of an entry among a set of entries: those with the same composition (the same
 * sequence identity groups of their entities), or those with an entity in the same group, see
 * {@link #getGrouping()}. Entries in the same crystal form have similar lattices: most of their
 * interfaces are the same. By composition an entry has one, by entity one per group of its entities.
 * <p>
 * Group ids come from the RCSB PDB Data API and are only stable within a PDB release, so these
 * are all recomputed together.
 */
@Table(name = "CrystalFormMember",
        indexes = {
                @Index(name = "entryId_idx", columnList = "entryId"),
                @Index(name = "level-grouping-groupId_idx", columnList = "level,grouping,groupId")})
public class CrystalFormMemberDB implements Serializable {

    private static final long serialVersionUID = 1L;

    private String entryId;
    /**
     * The sequence identity level of the group, in percent
     */
    private int level;
    /**
     * How the entries were put in sets to be clustered: "composition" (a set is the entries with the
     * same composition, and groupId is the composition: the ids of the groups of the entities joined
     * with +) or "entity" (a set is the entries with an entity in a group, and groupId is the group)
     */
    private String grouping;
    private String groupId;
    /**
     * 1-based within the group, in order of decreasing size
     */
    private int crystalFormId;
    private int crystalFormSize;
    /**
     * The representative entry of the crystal form: the member with the highest average lattice
     * overlap score to the other members, and among equals the one with the best resolution
     */
    private String representativeEntryId;
    /**
     * The lattice overlap score of this entry to the representative (1 for the representative)
     */
    private double latticeOverlapToRepresentative;
    private int numCrystalFormsInGroup;
    private int numEntriesInGroup;

    public String getEntryId() {
        return entryId;
    }

    public void setEntryId(String entryId) {
        this.entryId = entryId;
    }

    public int getLevel() {
        return level;
    }

    public void setLevel(int level) {
        this.level = level;
    }

    public String getGrouping() {
        return grouping;
    }

    public void setGrouping(String grouping) {
        this.grouping = grouping;
    }

    public String getGroupId() {
        return groupId;
    }

    public void setGroupId(String groupId) {
        this.groupId = groupId;
    }

    public int getCrystalFormId() {
        return crystalFormId;
    }

    public void setCrystalFormId(int crystalFormId) {
        this.crystalFormId = crystalFormId;
    }

    public int getCrystalFormSize() {
        return crystalFormSize;
    }

    public void setCrystalFormSize(int crystalFormSize) {
        this.crystalFormSize = crystalFormSize;
    }

    public int getNumCrystalFormsInGroup() {
        return numCrystalFormsInGroup;
    }

    public void setNumCrystalFormsInGroup(int numCrystalFormsInGroup) {
        this.numCrystalFormsInGroup = numCrystalFormsInGroup;
    }

    public int getNumEntriesInGroup() {
        return numEntriesInGroup;
    }

    public void setNumEntriesInGroup(int numEntriesInGroup) {
        this.numEntriesInGroup = numEntriesInGroup;
    }

    public String getRepresentativeEntryId() {
        return representativeEntryId;
    }

    public void setRepresentativeEntryId(String representativeEntryId) {
        this.representativeEntryId = representativeEntryId;
    }

    public double getLatticeOverlapToRepresentative() {
        return latticeOverlapToRepresentative;
    }

    public void setLatticeOverlapToRepresentative(double latticeOverlapToRepresentative) {
        this.latticeOverlapToRepresentative = latticeOverlapToRepresentative;
    }
}
