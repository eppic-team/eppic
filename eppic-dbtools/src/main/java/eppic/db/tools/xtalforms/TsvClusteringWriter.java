package eppic.db.tools.xtalforms;

import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;

/**
 * Writes the clustering to 2 tab separated files in a dir: {@value #CRYSTAL_FORMS_FILE}, with
 * the crystal form of each entry in each set it is in, and {@value #INTERFACE_CLUSTERS_FILE}, with
 * the global interface cluster of each interface cluster of each entry in each set.
 */
public class TsvClusteringWriter implements ClusteringWriter {

    public static final String CRYSTAL_FORMS_FILE = "crystal_forms.tsv";
    public static final String INTERFACE_CLUSTERS_FILE = "interface_clusters.tsv";

    private final PrintWriter crystalForms;
    private final PrintWriter interfaceClusters;

    /**
     * @param outDir the dir to write to, created if needed. Files in it are overwritten
     * @param description what was run, written as a comment at the top of the files
     */
    public TsvClusteringWriter(File outDir, String description) throws IOException {
        if (!outDir.isDirectory() && !outDir.mkdirs()) {
            throw new IOException("Could not create dir " + outDir);
        }
        crystalForms = new PrintWriter(new File(outDir, CRYSTAL_FORMS_FILE), StandardCharsets.UTF_8);
        interfaceClusters = new PrintWriter(new File(outDir, INTERFACE_CLUSTERS_FILE), StandardCharsets.UTF_8);
        String header = "# " + description + ", " + OffsetDateTime.now();
        crystalForms.println(header);
        crystalForms.println(String.join("\t", "entryId", "level", "grouping", "groupId", "crystalFormId",
                "crystalFormSize", "numCrystalFormsInGroup", "numEntriesInGroup"));
        interfaceClusters.println(header);
        interfaceClusters.println(String.join("\t", "entryId", "interfaceClusterId", "interfaceId", "level", "grouping", "groupId",
                "crystalFormId", "globalInterfaceClusterId", "globalInterfaceClusterSize", "numCrystalForms",
                "numCrystalFormsInGroup"));
    }

    @Override
    public void write(GroupClustering clustering) throws IOException {
        for (CrystalFormMemberDB r : ClusteringWriter.toCrystalFormMembers(clustering)) {
            crystalForms.println(r.getEntryId() + "\t" + r.getLevel() + "\t" + r.getGrouping() + "\t" + r.getGroupId() + "\t" + r.getCrystalFormId()
                    + "\t" + r.getCrystalFormSize() + "\t" + r.getNumCrystalFormsInGroup() + "\t" + r.getNumEntriesInGroup());
        }
        for (GlobalInterfaceClusterMemberDB r : ClusteringWriter.toInterfaceClusterMembers(clustering)) {
            interfaceClusters.println(r.getEntryId() + "\t" + r.getInterfaceClusterId() + "\t" + r.getInterfaceId()
                    + "\t" + r.getLevel() + "\t" + r.getGrouping() + "\t" + r.getGroupId() + "\t" + r.getCrystalFormId()
                    + "\t" + r.getGlobalInterfaceClusterId() + "\t" + r.getGlobalInterfaceClusterSize()
                    + "\t" + r.getNumCrystalForms() + "\t" + r.getNumCrystalFormsInGroup());
        }
        crystalForms.flush();
        interfaceClusters.flush();
        if (crystalForms.checkError() || interfaceClusters.checkError()) {
            throw new IOException("Could not write the clustering of group " + clustering.getGroupId());
        }
    }

    @Override
    public void close() {
        crystalForms.close();
        interfaceClusters.close();
    }
}
