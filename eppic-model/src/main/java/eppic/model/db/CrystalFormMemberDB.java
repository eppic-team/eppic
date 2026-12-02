package eppic.model.db;

import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.io.Serializable;

/**
 * The crystal form of an entry among the entries with an entity in the same sequence identity
 * group. Entries in the same crystal form have similar lattices: most of their interfaces are
 * the same. An entry with entities in several groups has one per group.
 * <p>
 * Group ids come from the RCSB PDB Data API and are only stable within a PDB release, so these
 * are all recomputed together.
 */
@Table(name = "CrystalFormMember",
        indexes = {
                @Index(name = "entryId_idx", columnList = "entryId"),
                @Index(name = "level-groupId_idx", columnList = "level,groupId")})
public class CrystalFormMemberDB implements Serializable {

    private static final long serialVersionUID = 1L;

    private String entryId;
    /**
     * The sequence identity level of the group, in percent
     */
    private int level;
    private String groupId;
    /**
     * 1-based within the group, in order of decreasing size
     */
    private int crystalFormId;
    private int crystalFormSize;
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
}
