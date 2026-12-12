package eppic.db.tools;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbPropertiesReader;
import eppic.db.mongoutils.MongoUtils;
import eppic.db.tools.xtalforms.ClusteringWriter;
import eppic.db.tools.xtalforms.CrystalFormClusterer;
import eppic.db.tools.xtalforms.DataApiEntityGroupSource;
import eppic.db.tools.xtalforms.EntityGroup;
import eppic.db.tools.xtalforms.EntityGroupSource;
import eppic.db.tools.xtalforms.GroupClustering;
import eppic.db.tools.xtalforms.LatticeComparison;
import eppic.db.tools.xtalforms.LatticeEntry;
import eppic.db.tools.xtalforms.LatticeInterface;
import eppic.db.tools.xtalforms.LatticeLoader;
import eppic.db.tools.xtalforms.MongoClusteringWriter;
import eppic.db.tools.xtalforms.ReferenceFrames;
import eppic.db.tools.xtalforms.TsvClusteringWriter;
import gnu.getopt.Getopt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Clusters the crystallographic entries in the eppic db into crystal forms, per sequence
 * identity group of their entities, by how similar their lattices are: how many of their
 * interfaces are the same, by the overlap of their contacts. Interfaces are clustered across the
 * entries of each group too, which tells for each interface in how many crystal forms it appears.
 * <p>
 * The sequence identity groups come from the RCSB PDB Data API. Residues of different entries are
 * compared through alignments of the sequences of each group to a hub sequence (see
 * {@link ReferenceFrames}). The contacts are those of the representative interfaces, in the
 * InterfaceContacts collection.
 */
public class ClusterCrystalForms {

    private static final Logger logger = LoggerFactory.getLogger(ClusterCrystalForms.class);

    private static final int DEFAULT_LEVEL = 50;
    /**
     * Groups up to this size get their lattice overlap matrix printed in debug mode
     */
    private static final int MAX_DEBUG_MATRIX_SIZE = 60;

    public static void main(String[] args) {
        String help = "Usage: ClusterCrystalForms\n" +
                " -i <string> : PDB id and author chain id, e.g. 4hhbA: the entries in the sequence identity group of\n" +
                "               the chain's entity are clustered. The chain can be left out if the entry has one group\n" +
                " -A          : cluster all entries in the db, in all their groups (ignores -i). Only entries with\n" +
                "               contacts stored can be clustered, the others are left out\n" +
                " [-l <int>]  : sequence identity level of the groups, one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS) +
                ". Default " + DEFAULT_LEVEL + "\n" +
                " [-c <float>]: contact overlap score cutoff for 2 interfaces to be the same. Default " +
                CrystalFormClusterer.DEFAULT_CO_CUTOFF + "\n" +
                " [-a <float>]: minimum interface area, smaller interfaces are left out. Default " +
                CrystalFormClusterer.DEFAULT_MIN_AREA + "\n" +
                " [-s <float>]: lattice overlap score cutoff for 2 entries to be in the same crystal form. Default " +
                CrystalFormClusterer.DEFAULT_LOS_CUTOFF + "\n" +
                " [-o <dir>]  : write the results to tab separated files " + TsvClusteringWriter.CRYSTAL_FORMS_FILE +
                " and " + TsvClusteringWriter.INTERFACE_CLUSTERS_FILE + " in this dir\n" +
                " [-M]        : write the results to the db (collections CrystalFormMember and GlobalInterfaceClusterMember).\n" +
                "               With -A all previous results at the level are replaced, otherwise those of the group\n" +
                " [-d]        : print debug output: the lattice overlap matrix of small groups\n" +
                " [-u <url>]  : base URL of the RCSB PDB Data API. Default " + DataApiEntityGroupSource.DEFAULT_BASE_URL + "\n" +
                " [-g <file>] : the db config file. Default " + DbPropertiesReader.DEFAULT_CONFIG_FILE + "\n" +
                "               The db user and password are read from env variables " + MongoUtils.MONGO_USER_ENV_VAR +
                " and " + MongoUtils.MONGO_PASSWORD_ENV_VAR + "\n";

        String entryString = null;
        boolean all = false;
        int level = DEFAULT_LEVEL;
        double coCutoff = CrystalFormClusterer.DEFAULT_CO_CUTOFF;
        double minArea = CrystalFormClusterer.DEFAULT_MIN_AREA;
        double losCutoff = CrystalFormClusterer.DEFAULT_LOS_CUTOFF;
        File outDir = null;
        boolean writeToDb = false;
        boolean debug = false;
        String dataApiUrl = DataApiEntityGroupSource.DEFAULT_BASE_URL;
        File configFile = DbPropertiesReader.DEFAULT_CONFIG_FILE;

        Getopt g = new Getopt("ClusterCrystalForms", args, "i:Al:c:a:s:o:Mdu:g:h?");
        int c;
        while ((c = g.getopt()) != -1) {
            switch (c) {
                case 'i' -> entryString = g.getOptarg();
                case 'A' -> all = true;
                case 'l' -> level = Integer.parseInt(g.getOptarg());
                case 'c' -> coCutoff = Double.parseDouble(g.getOptarg());
                case 'a' -> minArea = Double.parseDouble(g.getOptarg());
                case 's' -> losCutoff = Double.parseDouble(g.getOptarg());
                case 'o' -> outDir = new File(g.getOptarg());
                case 'M' -> writeToDb = true;
                case 'd' -> debug = true;
                case 'u' -> dataApiUrl = g.getOptarg();
                case 'g' -> configFile = new File(g.getOptarg());
                case 'h' -> {
                    System.out.println(help);
                    System.exit(0);
                }
                default -> {
                    System.err.println(help);
                    System.exit(1);
                }
            }
        }
        if (!all && entryString == null) {
            System.err.println("Either -i or -A must be given\n");
            System.err.println(help);
            System.exit(1);
        }
        if (!DataApiEntityGroupSource.LEVELS.contains(level)) {
            System.err.println("Level must be one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS));
            System.exit(1);
        }

        try {
            MongoDatabase mongoDb = getMongoDatabase(configFile);
            LatticeLoader loader = new LatticeLoader(mongoDb, new DataApiEntityGroupSource(dataApiUrl), level);
            CrystalFormClusterer clusterer = new CrystalFormClusterer(minArea, coCutoff, losCutoff);
            String description = String.format(Locale.ROOT, "ClusterCrystalForms %s, level %d%%, min area %.1f, " +
                    "contact overlap cutoff %.2f, lattice overlap cutoff %.2f", all ? "-A" : "-i " + entryString,
                    level, minArea, coCutoff, losCutoff);

            List<ClusteringWriter> writers = new ArrayList<>();
            if (outDir != null) writers.add(new TsvClusteringWriter(outDir, description));
            if (writeToDb) writers.add(new MongoClusteringWriter(mongoDb, level, all));

            try {
                if (all) {
                    clusterAll(loader, clusterer, writers, debug);
                } else {
                    clusterGroupOf(entryString, loader, clusterer, writers, debug);
                }
            } finally {
                for (ClusteringWriter w : writers) w.close();
            }
        } catch (Exception e) {
            logger.error("Clustering failed: {}", e.getMessage(), e);
            System.exit(1);
        }
    }

    private static void clusterGroupOf(String entryString, LatticeLoader loader, CrystalFormClusterer clusterer,
                                       List<ClusteringWriter> writers, boolean debug) throws Exception {
        Matcher m = Pattern.compile("^(\\w{4})\\.?(\\w*)$").matcher(entryString);
        if (!m.matches()) {
            throw new IllegalArgumentException("Invalid PDB id and chain: " + entryString);
        }
        String entryId = m.group(1).toLowerCase(Locale.ROOT);
        String chain = m.group(2);

        List<EntityGroup> entryGroups = loader.getEntityGroups(List.of(entryId)).getOrDefault(entryId, List.of());
        String groupId = chooseGroup(entryId, chain, entryGroups, loader.getLevel());

        if (!loader.getEntryIdsWithContacts().contains(entryId)) {
            throw new IllegalArgumentException("Entry " + entryId + " is not in the db or has no contacts stored");
        }
        Set<String> members = loader.getGroupEntriesWithContacts(groupId);
        logger.info("Group {} of {}{} has {} entries with contacts in the db", groupId, entryId, chain, members.size());
        Map<String, List<EntityGroup>> entityGroups = loader.getEntityGroups(members);
        clusterGroup(loader.getLevel(), groupId, loader.load(entityGroups), clusterer, writers, debug);
    }

    private static String chooseGroup(String entryId, String chain, List<EntityGroup> entryGroups, int level) {
        // the groups of entities with an exact sequence are not groups to cluster by
        entryGroups = entryGroups.stream().filter(g -> !g.exactSequence()).toList();
        Set<String> groupIds = new TreeSet<>();
        entryGroups.forEach(g -> groupIds.add(g.groupId()));
        if (!chain.isEmpty()) {
            for (EntityGroup g : entryGroups) {
                if (g.authChainIds().contains(chain)) return g.groupId();
            }
            throw new IllegalArgumentException("Chain " + chain + " of " + entryId + " is not in any group at " + level + "%");
        }
        if (groupIds.size() == 1) {
            return groupIds.iterator().next();
        }
        StringBuilder sb = new StringBuilder();
        for (EntityGroup g : entryGroups) {
            sb.append(String.format("%n  chains %s: group %s", g.authChainIds(), g.groupId()));
        }
        throw new IllegalArgumentException(groupIds.isEmpty() ?
                "Entry " + entryId + " has no entities in groups at " + level + "%" :
                "Entry " + entryId + " has entities in several groups, give a chain, e.g. " + entryId +
                        entryGroups.get(0).authChainIds().get(0) + ":" + sb);
    }

    private static void clusterAll(LatticeLoader loader, CrystalFormClusterer clusterer,
                                   List<ClusteringWriter> writers, boolean debug) throws Exception {
        Set<String> dbEntries = loader.getEntryIdsWithContacts();
        logger.info("{} entries with contacts in the db. Getting the groups of their entities", dbEntries.size());
        Map<String, List<EntityGroup>> entityGroups = loader.getEntityGroups(dbEntries);
        Map<String, Set<String>> groups = LatticeLoader.getEntriesPerGroup(entityGroups);
        logger.info("{} entries are in {} groups at {}% ({} entries unknown to the Data API)", entityGroups.size(),
                groups.size(), loader.getLevel(), dbEntries.size() - entityGroups.size());
        // one set of frames for all: an interface between chains of 2 groups is clustered in both
        // groups, and must be seen the same way in both
        ReferenceFrames frames = ReferenceFrames.build(ReferenceFrames.flatten(entityGroups));

        int done = 0;
        for (Map.Entry<String, Set<String>> group : groups.entrySet()) {
            Map<String, List<EntityGroup>> groupEntityGroups = new HashMap<>();
            group.getValue().forEach(e -> groupEntityGroups.put(e, entityGroups.get(e)));
            clusterGroup(loader.getLevel(), group.getKey(), loader.load(groupEntityGroups, frames), clusterer, writers, debug);
            if (++done % 1000 == 0) {
                logger.info("Clustered {}/{} groups", done, groups.size());
            }
        }
    }

    private static void clusterGroup(int level, String groupId, List<LatticeEntry> entries, CrystalFormClusterer clusterer,
                                     List<ClusteringWriter> writers, boolean debug) throws IOException {
        long start = System.currentTimeMillis();
        GroupClustering clustering = clusterer.cluster(level, groupId, entries);
        long time = System.currentTimeMillis() - start;
        printSummary(clustering, time);
        if (debug && entries.size() <= MAX_DEBUG_MATRIX_SIZE) {
            printLatticeOverlapMatrix(clustering, clusterer);
        }
        for (ClusteringWriter w : writers) {
            w.write(clustering);
        }
    }

    private static void printSummary(GroupClustering clustering, long timeMs) {
        System.out.printf("### Group %s: %d entries, %d crystal forms, %d interface clusters (%.1f s)%n",
                clustering.getGroupId(), clustering.getEntries().size(), clustering.getCrystalForms().size(),
                clustering.getInterfaceClusters().size(), timeMs / 1000.0);
        for (GroupClustering.CrystalForm cf : clustering.getCrystalForms()) {
            System.out.printf("Crystal form %d (%d): %s%n", cf.id(), cf.members().size(),
                    String.join(" ", cf.members().stream().map(LatticeEntry::getEntryId).toList()));
        }
        int numCfs = clustering.getCrystalForms().size();
        for (GroupClustering.GlobalInterfaceCluster ic : clustering.getInterfaceClusters()) {
            // the clusters in a single crystal form are the long tail: the summary has the ones that recur
            if (ic.numCrystalForms() < 2) break;
            System.out.printf("Interface cluster %d, in %d/%d crystal forms: %s%n", ic.id(), ic.numCrystalForms(), numCfs,
                    String.join(" ", ic.members().stream().map(LatticeInterface::toString).toList()));
        }
    }

    private static void printLatticeOverlapMatrix(GroupClustering clustering, CrystalFormClusterer clusterer) {
        List<LatticeEntry> entries = clustering.getEntries();
        StringBuilder sb = new StringBuilder("Lattice overlap scores (first to second : second to first)\n     ");
        for (LatticeEntry e : entries) sb.append(String.format("%11s ", e.getEntryId()));
        sb.append('\n');
        for (LatticeEntry e1 : entries) {
            sb.append(String.format("%4s ", e1.getEntryId()));
            for (LatticeEntry e2 : entries) {
                LatticeComparison comp = clusterer.compare(e1, e2);
                sb.append(String.format(Locale.ROOT, "%5.3f:%5.3f ", comp.getFirstToSecond(), comp.getSecondToFirst()));
            }
            sb.append('\n');
        }
        System.out.print(sb);
    }

    static MongoDatabase getMongoDatabase(File configFile) throws IOException {
        DbPropertiesReader reader = new DbPropertiesReader(configFile);
        return MongoUtils.getMongoDatabase(reader.getDbName(), reader.getMongoUri(),
                MongoUtils.MONGO_USER_ENV_VAR, MongoUtils.MONGO_PASSWORD_ENV_VAR);
    }
}
