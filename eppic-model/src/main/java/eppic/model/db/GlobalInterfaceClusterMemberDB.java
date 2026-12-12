package eppic.model.db;

import jakarta.persistence.Index;
import jakarta.persistence.Table;

import java.io.Serializable;

/**
 * The global interface cluster of an interface cluster of an entry, among the interfaces of all
 * entries of the same set (see {@link CrystalFormMemberDB#getGrouping()}): interfaces in the same global
 * cluster are the same interface, by their contacts. One that appears in many crystal forms is
 * unlikely to be a crystal artifact.
 * <p>
 * Group ids come from the RCSB PDB Data API and are only stable within a PDB release, so these
 * are all recomputed together. See {@link CrystalFormMemberDB}.
 */
@Table(name = "GlobalInterfaceClusterMember",
        indexes = {
                @Index(name = "entryId-interfClusterId_idx", columnList = "entryId,interfaceClusterId"),
                @Index(name = "level-grouping-groupId-globalIc_idx", columnList = "level,grouping,groupId,globalInterfaceClusterId")})
public class GlobalInterfaceClusterMemberDB implements Serializable {

    private static final long serialVersionUID = 1L;

    private String entryId;
    /**
     * The interface cluster within the entry, as in {@link InterfaceClusterDB#getClusterId()}
     */
    private int interfaceClusterId;
    /**
     * The representative interface of the interface cluster, whose contacts were compared
     */
    private int interfaceId;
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
     * The crystal form of the entry, see {@link CrystalFormMemberDB#getCrystalFormId()}
     */
    private int crystalFormId;
    /**
     * 1-based within the group, in order of decreasing number of crystal forms, then size
     */
    private int globalInterfaceClusterId;
    private int globalInterfaceClusterSize;
    /**
     * The representative interface of the global interface cluster, as entry id and interface
     * cluster id: the member that matches the most other members
     */
    private String representativeEntryId;
    private int representativeInterfaceClusterId;
    /**
     * The contact overlap score of this interface to the representative (1 for the representative)
     */
    private double contactOverlapToRepresentative;
    /**
     * The number of different crystal forms that the global interface cluster is in
     */
    private int numCrystalForms;
    private int numCrystalFormsInGroup;

    public String getEntryId() {
        return entryId;
    }

    public void setEntryId(String entryId) {
        this.entryId = entryId;
    }

    public int getInterfaceClusterId() {
        return interfaceClusterId;
    }

    public void setInterfaceClusterId(int interfaceClusterId) {
        this.interfaceClusterId = interfaceClusterId;
    }

    public int getInterfaceId() {
        return interfaceId;
    }

    public void setInterfaceId(int interfaceId) {
        this.interfaceId = interfaceId;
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

    public int getGlobalInterfaceClusterId() {
        return globalInterfaceClusterId;
    }

    public void setGlobalInterfaceClusterId(int globalInterfaceClusterId) {
        this.globalInterfaceClusterId = globalInterfaceClusterId;
    }

    public int getGlobalInterfaceClusterSize() {
        return globalInterfaceClusterSize;
    }

    public void setGlobalInterfaceClusterSize(int globalInterfaceClusterSize) {
        this.globalInterfaceClusterSize = globalInterfaceClusterSize;
    }

    public int getNumCrystalForms() {
        return numCrystalForms;
    }

    public void setNumCrystalForms(int numCrystalForms) {
        this.numCrystalForms = numCrystalForms;
    }

    public int getNumCrystalFormsInGroup() {
        return numCrystalFormsInGroup;
    }

    public void setNumCrystalFormsInGroup(int numCrystalFormsInGroup) {
        this.numCrystalFormsInGroup = numCrystalFormsInGroup;
    }

    public String getRepresentativeEntryId() {
        return representativeEntryId;
    }

    public void setRepresentativeEntryId(String representativeEntryId) {
        this.representativeEntryId = representativeEntryId;
    }

    public int getRepresentativeInterfaceClusterId() {
        return representativeInterfaceClusterId;
    }

    public void setRepresentativeInterfaceClusterId(int representativeInterfaceClusterId) {
        this.representativeInterfaceClusterId = representativeInterfaceClusterId;
    }

    public double getContactOverlapToRepresentative() {
        return contactOverlapToRepresentative;
    }

    public void setContactOverlapToRepresentative(double contactOverlapToRepresentative) {
        this.contactOverlapToRepresentative = contactOverlapToRepresentative;
    }
}
