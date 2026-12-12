package eppic.db.tools.xtalforms;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The crystal forms and global interface clusters of one set of entries, as computed by
 * {@link CrystalFormClusterer}: those with one composition, or those with an entity in one sequence
 * identity group, depending on the {@link Grouping}.
 */
public final class GroupClustering {

    /**
     * Entries in the same crystal form: their lattices overlap
     * @param id 1-based, in order of decreasing size
     * @param members the entries, sorted by id
     */
    public record CrystalForm(int id, List<LatticeEntry> members) {}

    /**
     * Interface clusters, from any of the entries, that are the same interface
     * @param id 1-based, in order of decreasing number of crystal forms, then size
     * @param members the interface clusters, sorted by entry id then interface cluster id
     * @param numCrystalForms the number of different crystal forms that the members are in. An
     * interface that is in many crystal forms is unlikely to be a crystal artifact
     */
    public record GlobalInterfaceCluster(int id, List<LatticeInterface> members, int numCrystalForms) {}

    private final int level;
    private final Grouping grouping;
    private final String groupId;
    private final List<LatticeEntry> entries;
    private final List<CrystalForm> crystalForms;
    private final List<GlobalInterfaceCluster> interfaceClusters;
    private final Map<String, CrystalForm> crystalFormOfEntry = new HashMap<>();

    GroupClustering(int level, Grouping grouping, String groupId, List<LatticeEntry> entries,
                    List<CrystalForm> crystalForms, List<GlobalInterfaceCluster> interfaceClusters) {
        this.level = level;
        this.grouping = grouping;
        this.groupId = groupId;
        this.entries = Collections.unmodifiableList(entries);
        this.crystalForms = Collections.unmodifiableList(crystalForms);
        this.interfaceClusters = Collections.unmodifiableList(interfaceClusters);
        for (CrystalForm cf : crystalForms) {
            for (LatticeEntry member : cf.members()) {
                crystalFormOfEntry.put(member.getEntryId(), cf);
            }
        }
    }

    /**
     * @return the sequence identity level of the group, in percent
     */
    public int getLevel() {
        return level;
    }

    /**
     * @return how the entries were put together
     */
    public Grouping getGrouping() {
        return grouping;
    }

    /**
     * @return the id of the set of entries: a composition id (see {@link Grouping#compositionOf}) or
     * a group id. Group ids are only meaningful within the PDB release they were taken from
     */
    public String getGroupId() {
        return groupId;
    }

    /**
     * @return the entries of the set, sorted by id
     */
    public List<LatticeEntry> getEntries() {
        return entries;
    }

    public List<CrystalForm> getCrystalForms() {
        return crystalForms;
    }

    public List<GlobalInterfaceCluster> getInterfaceClusters() {
        return interfaceClusters;
    }

    public CrystalForm getCrystalForm(String entryId) {
        return crystalFormOfEntry.get(entryId);
    }
}
