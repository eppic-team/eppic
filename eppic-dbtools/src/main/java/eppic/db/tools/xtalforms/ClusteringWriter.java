package eppic.db.tools.xtalforms;

import eppic.db.tools.xtalforms.GroupClustering.CrystalForm;
import eppic.db.tools.xtalforms.GroupClustering.GlobalInterfaceCluster;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Writes the clustering of groups somewhere. All writers write the same records, see
 * {@link #toCrystalFormMembers(GroupClustering)} and {@link #toInterfaceClusterMembers(GroupClustering)}.
 */
public interface ClusteringWriter extends Closeable {

    void write(GroupClustering clustering) throws IOException;

    @Override
    default void close() throws IOException {
    }

    /**
     * @return one record per entry of the set, sorted by entry id
     */
    static List<CrystalFormMemberDB> toCrystalFormMembers(GroupClustering clustering) {
        List<CrystalFormMemberDB> records = new ArrayList<>();
        for (CrystalForm cf : clustering.getCrystalForms()) {
            for (LatticeEntry entry : cf.members()) {
                CrystalFormMemberDB r = new CrystalFormMemberDB();
                r.setEntryId(entry.getEntryId());
                r.setLevel(clustering.getLevel());
                r.setGrouping(clustering.getGrouping().label());
                r.setGroupId(clustering.getGroupId());
                r.setCrystalFormId(cf.id());
                r.setCrystalFormSize(cf.members().size());
                r.setNumCrystalFormsInGroup(clustering.getCrystalForms().size());
                r.setNumEntriesInGroup(clustering.getEntries().size());
                records.add(r);
            }
        }
        records.sort(Comparator.comparing(CrystalFormMemberDB::getEntryId));
        return records;
    }

    /**
     * @return one record per interface cluster above the minimum area of each entry of the set,
     * sorted by global interface cluster id, then entry id and interface cluster id
     */
    static List<GlobalInterfaceClusterMemberDB> toInterfaceClusterMembers(GroupClustering clustering) {
        List<GlobalInterfaceClusterMemberDB> records = new ArrayList<>();
        for (GlobalInterfaceCluster gic : clustering.getInterfaceClusters()) {
            for (LatticeInterface interf : gic.members()) {
                GlobalInterfaceClusterMemberDB r = new GlobalInterfaceClusterMemberDB();
                r.setEntryId(interf.getEntryId());
                r.setInterfaceClusterId(interf.getInterfaceClusterId());
                r.setInterfaceId(interf.getInterfaceId());
                r.setLevel(clustering.getLevel());
                r.setGrouping(clustering.getGrouping().label());
                r.setGroupId(clustering.getGroupId());
                r.setCrystalFormId(clustering.getCrystalForm(interf.getEntryId()).id());
                r.setGlobalInterfaceClusterId(gic.id());
                r.setGlobalInterfaceClusterSize(gic.members().size());
                r.setNumCrystalForms(gic.numCrystalForms());
                r.setNumCrystalFormsInGroup(clustering.getCrystalForms().size());
                records.add(r);
            }
        }
        return records;
    }
}
