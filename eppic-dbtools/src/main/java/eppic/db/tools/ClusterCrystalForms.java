package eppic.db.tools;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbCliParams;
import eppic.db.tools.xtalforms.ClusteringWriter;
import eppic.db.tools.xtalforms.CrystalFormClusterer;
import eppic.db.tools.xtalforms.DataApiEntityGroupSource;
import eppic.db.tools.xtalforms.EntityGroup;
import eppic.db.tools.xtalforms.EntityGroupSource;
import eppic.db.tools.xtalforms.GroupClustering;
import eppic.db.tools.xtalforms.Grouping;
import eppic.db.tools.xtalforms.LatticeComparison;
import eppic.db.tools.xtalforms.LatticeEntry;
import eppic.db.tools.xtalforms.LatticeInterface;
import eppic.db.tools.xtalforms.LatticeLoader;
import eppic.db.tools.xtalforms.MongoClusteringWriter;
import eppic.db.tools.xtalforms.ReferenceFrames;
import eppic.db.tools.xtalforms.TsvClusteringWriter;
import eppic.model.db.CrystalFormClusteringRunDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Clusters the crystallographic entries in the eppic db into crystal forms, by how similar their
 * lattices are: how many of their interfaces are the same, by the overlap of their contacts.
 * Entries are compared all against all within sets: by default the entries with the same
 * composition, or with -e the entries with an entity in the same sequence identity group (see
 * {@link Grouping}). Interfaces are clustered across the entries of each set too, which tells for
 * each interface in how many crystal forms it appears.
 * <p>
 * The sequence identity groups come from the RCSB PDB Data API. Residues of different entries are
 * compared through alignments of the sequences of each group to a hub sequence (see
 * {@link ReferenceFrames}). The contacts are those of the representative interfaces, in the
 * InterfaceContacts collection.
 */
@Command(name = "ClusterCrystalForms", mixinStandardHelpOptions = true, sortOptions = false,
        description = "Clusters the crystallographic entries in the db into crystal forms. Entries are compared all against all " +
                "within sets, and each set is clustered on its own",
        footer = {"",
                "Sets of entries:",
                " - By composition (default): a set is the entries with the same composition, i.e. whose entities are " +
                "in the same sequence identity groups, whatever the number of copies. Entities in no group (short " +
                "peptides, nucleic acids) don't count, though their interfaces are still compared, by exact sequence. " +
                "Each entry is in one set and gets one crystal form, and only entries with the same components, " +
                "the ones that can have the same lattice, end up together.",
                " - By entity (-e): a set is the entries with an entity in one sequence identity group, whatever else " +
                "they contain, so heteromers and complexes are clustered once per group of their entities. It is " +
                "useful to follow one protein across crystals of different composition: whether its interfaces " +
                "recur in its crystals alone and in complex (e.g. free trypsin and trypsin with BPTI), or along " +
                "series with varying partners (e.g. antibodies, nanobodies, chaperones), which by composition " +
                "would be split into many small sets. It is slower: e.g. ribosomes are clustered once per group " +
                "of their proteins, about 50 times."})
public class ClusterCrystalForms implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(ClusterCrystalForms.class);

    private static final int DEFAULT_LEVEL = 50;
    /**
     * Groups up to this size get their lattice overlap matrix printed in debug mode
     */
    private static final int MAX_DEBUG_MATRIX_SIZE = 60;

    @Option(names = "-i", paramLabel = "<string>",
            description = "PDB id: the entries with the same composition as it are clustered. With -e, PDB id and author chain id, " +
                    "e.g. 4hhbA: the entries with an entity in the sequence identity group of the chain's entity are clustered " +
                    "(the chain can be left out if the entry has one group)")
    private String entryString;

    @Option(names = "-A",
            description = "Cluster all entries in the db, in all their sets (ignores -i). Only entries with contacts stored can be " +
                    "clustered, the others are left out")
    private boolean all;

    @Option(names = "-e", description = "Put entries in sets by entity instead of by composition, see below")
    private boolean byEntity;

    @Option(names = "-l", defaultValue = "" + DEFAULT_LEVEL, paramLabel = "<int>",
            description = "Sequence identity level of the groups: 30, 50, 70, 90, 95 or 100. Default: ${DEFAULT-VALUE}")
    private int level;

    @Option(names = "-c", defaultValue = "" + CrystalFormClusterer.DEFAULT_CO_CUTOFF, paramLabel = "<float>",
            description = "Contact overlap score cutoff for 2 interfaces to be the same. Default: ${DEFAULT-VALUE}")
    private double coCutoff;

    @Option(names = "-a", defaultValue = "" + CrystalFormClusterer.DEFAULT_MIN_AREA, paramLabel = "<float>",
            description = "Minimum interface area, smaller interfaces are left out. Default: ${DEFAULT-VALUE}")
    private double minArea;

    @Option(names = "-s", defaultValue = "" + CrystalFormClusterer.DEFAULT_LOS_CUTOFF, paramLabel = "<float>",
            description = "Lattice overlap score cutoff for 2 entries to be in the same crystal form. Default: ${DEFAULT-VALUE}")
    private double losCutoff;

    @Option(names = "-o", paramLabel = "<dir>",
            description = "Write the results to tab separated files " + TsvClusteringWriter.CRYSTAL_FORMS_FILE + " and " +
                    TsvClusteringWriter.INTERFACE_CLUSTERS_FILE + " in this dir")
    private File outDir;

    @Option(names = "-M",
            description = "Write the results to the db (collections CrystalFormMember, GlobalInterfaceClusterMember and, when -A " +
                    "finishes, CrystalFormClusteringRun). With -A all previous results at the level and grouping are replaced, " +
                    "otherwise those of the set clustered")
    private boolean writeToDb;

    @Option(names = "-D",
            description = "With -A -M, drop the collections first, removing all previous results of any level and grouping. For " +
                    "reloading from scratch, e.g. every week: group ids change between PDB releases, so results of different " +
                    "weeks can't be mixed")
    private boolean drop;

    @Option(names = "-d", description = "Print debug output: the lattice overlap matrix of small sets")
    private boolean debug;

    @Option(names = "-u", defaultValue = DataApiEntityGroupSource.DEFAULT_BASE_URL, paramLabel = "<url>",
            description = "Base URL of the RCSB PDB Data API. Default: ${DEFAULT-VALUE}")
    private String dataApiUrl;

    @Mixin
    private DbCliParams dbCliParams;

    public static void main(String[] args) {
        System.exit(new CommandLine(new ClusterCrystalForms()).execute(args));
    }

    @Override
    public Integer call() {
        if (!all && entryString == null) {
            throw new CommandLine.ParameterException(new CommandLine(this), "Either -i or -A must be given");
        }
        if (!DataApiEntityGroupSource.LEVELS.contains(level)) {
            throw new CommandLine.ParameterException(new CommandLine(this),
                    "Level (-l) must be one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS));
        }
        if (drop && !(all && writeToDb)) {
            throw new CommandLine.ParameterException(new CommandLine(this), "-D can only be used with -A and -M");
        }
        Grouping grouping = byEntity ? Grouping.ENTITY : Grouping.COMPOSITION;

        logger.info("ClusterCrystalForms, eppic {} ({})", BuildInfo.VERSION, BuildInfo.GIT_SHA);
        try {
            MongoDatabase mongoDb = dbCliParams.getMongoDatabase();
            LatticeLoader loader = new LatticeLoader(mongoDb, new DataApiEntityGroupSource(dataApiUrl), level);
            CrystalFormClusterer clusterer = new CrystalFormClusterer(minArea, coCutoff, losCutoff);
            String description = String.format(Locale.ROOT, "ClusterCrystalForms %s, by %s, level %d%%, min area %.1f, " +
                    "contact overlap cutoff %.2f, lattice overlap cutoff %.2f", all ? "-A" : "-i " + entryString,
                    grouping.label(), level, minArea, coCutoff, losCutoff);

            List<ClusteringWriter> writers = new ArrayList<>();
            if (outDir != null) writers.add(new TsvClusteringWriter(outDir, description));
            if (writeToDb) writers.add(new MongoClusteringWriter(mongoDb, level, grouping, all, drop));

            try {
                if (all) {
                    clusterAll(loader, grouping, clusterer, writers, debug, dataApiUrl);
                } else {
                    clusterSetOf(entryString, loader, grouping, clusterer, writers, debug);
                }
            } finally {
                for (ClusteringWriter w : writers) w.close();
            }
        } catch (Exception e) {
            logger.error("Clustering failed: {}", e.getMessage(), e);
            return 1;
        }
        return 0;
    }

    private static void clusterSetOf(String entryString, LatticeLoader loader, Grouping grouping, CrystalFormClusterer clusterer,
                                     List<ClusteringWriter> writers, boolean debug) throws Exception {
        Matcher m = Pattern.compile("^(\\w{4})\\.?(\\w*)$").matcher(entryString);
        if (!m.matches()) {
            throw new IllegalArgumentException("Invalid PDB id and chain: " + entryString);
        }
        String entryId = m.group(1).toLowerCase(Locale.ROOT);
        String chain = m.group(2);
        if (!loader.getEntryIdsWithContacts().contains(entryId)) {
            throw new IllegalArgumentException("Entry " + entryId + " is not in the db or has no contacts stored");
        }
        List<EntityGroup> entryGroups = loader.getEntityGroups(List.of(entryId)).getOrDefault(entryId, List.of());

        String setId;
        Set<String> candidates;
        if (grouping == Grouping.COMPOSITION) {
            if (!chain.isEmpty()) {
                logger.warn("Chain {} ignored: by composition the set of an entry is that of its composition", chain);
            }
            setId = Grouping.compositionOf(entryGroups);
            if (setId.isEmpty()) {
                throw new IllegalArgumentException("Entry " + entryId + " has no entities in groups at " + loader.getLevel() + "%");
            }
            // the entries with all the groups of the composition, whose composition is then checked
            candidates = new TreeSet<>(Set.of(entryId));
            List<String> groupIds = entryGroups.stream().filter(eg -> !eg.exactSequence()).map(EntityGroup::groupId).distinct().toList();
            if (!groupIds.isEmpty()) {
                candidates = loader.getGroupEntriesWithContacts(groupIds.get(0));
                for (String groupId : groupIds.subList(1, groupIds.size())) {
                    candidates.retainAll(loader.getGroupEntriesWithContacts(groupId));
                }
            }
        } else {
            setId = chooseGroup(entryId, chain, entryGroups, loader.getLevel());
            candidates = loader.getGroupEntriesWithContacts(setId);
        }
        Map<String, List<EntityGroup>> entityGroups = loader.getEntityGroups(candidates);
        Set<String> members = grouping.sets(entityGroups).getOrDefault(setId, Set.of(entryId));
        logger.info("The {} {} of {} has {} entries with contacts in the db", grouping.label(), setId, entryId, members.size());
        Map<String, List<EntityGroup>> memberGroups = new HashMap<>();
        members.forEach(e -> memberGroups.put(e, entityGroups.get(e)));
        // frames from all the candidates loaded, so that hubs are the same as in any run over a superset
        ReferenceFrames frames = ReferenceFrames.build(ReferenceFrames.flatten(entityGroups));
        clusterSet(loader.getLevel(), grouping, setId, loader.load(memberGroups, frames), clusterer, writers, debug);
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

    private static void clusterAll(LatticeLoader loader, Grouping grouping, CrystalFormClusterer clusterer,
                                   List<ClusteringWriter> writers, boolean debug, String dataApiUrl) throws Exception {
        Set<String> dbEntries = loader.getEntryIdsWithContacts();
        logger.info("{} entries with contacts in the db. Getting the groups of their entities", dbEntries.size());
        Map<String, List<EntityGroup>> entityGroups = loader.getEntityGroups(dbEntries);
        Map<String, Set<String>> sets = grouping.sets(entityGroups);
        logger.info("{} entries are in {} sets by {} at {}% ({} entries unknown to the Data API)", entityGroups.size(),
                sets.size(), grouping.label(), loader.getLevel(), dbEntries.size() - entityGroups.size());
        // one set of frames for all: by entity an interface between chains of 2 groups is clustered in
        // both groups, and must be seen the same way in both
        ReferenceFrames frames = ReferenceFrames.build(ReferenceFrames.flatten(entityGroups));

        int done = 0;
        Set<String> clustered = new HashSet<>();
        int numCrystalForms = 0;
        int numInterfaceClusters = 0;
        Date latestRelease = null;
        for (Map.Entry<String, Set<String>> set : sets.entrySet()) {
            Map<String, List<EntityGroup>> setEntityGroups = new HashMap<>();
            set.getValue().forEach(e -> setEntityGroups.put(e, entityGroups.get(e)));
            GroupClustering clustering = clusterSet(loader.getLevel(), grouping, set.getKey(),
                    loader.load(setEntityGroups, frames), clusterer, writers, debug);
            numCrystalForms += clustering.getCrystalForms().size();
            numInterfaceClusters += clustering.getInterfaceClusters().size();
            for (LatticeEntry e : clustering.getEntries()) {
                clustered.add(e.getEntryId());
                if (e.getReleaseDate() != null && (latestRelease == null || e.getReleaseDate().after(latestRelease))) {
                    latestRelease = e.getReleaseDate();
                }
            }
            if (++done % 1000 == 0) {
                logger.info("Clustered {}/{} sets", done, sets.size());
            }
        }

        CrystalFormClusteringRunDB run = new CrystalFormClusteringRunDB();
        run.setLevel(loader.getLevel());
        run.setGrouping(grouping.label());
        run.setRunDate(new Date());
        run.setLatestEntryReleaseDate(latestRelease);
        run.setMinArea(clusterer.getMinArea());
        run.setContactOverlapCutoff(clusterer.getCoCutoff());
        run.setLatticeOverlapCutoff(clusterer.getLosCutoff());
        run.setNumEntries(clustered.size());
        run.setNumSets(sets.size());
        run.setNumCrystalForms(numCrystalForms);
        run.setNumGlobalInterfaceClusters(numInterfaceClusters);
        run.setDataApiUrl(dataApiUrl);
        run.setEppicVersion(BuildInfo.VERSION);
        run.setEppicGitSha(BuildInfo.GIT_SHA);
        for (ClusteringWriter w : writers) {
            w.writeRun(run);
        }
        logger.info("Clustered {} entries in {} sets: {} crystal forms, {} global interface clusters",
                clustered.size(), sets.size(), numCrystalForms, numInterfaceClusters);
    }

    private static GroupClustering clusterSet(int level, Grouping grouping, String setId, List<LatticeEntry> entries,
                                              CrystalFormClusterer clusterer, List<ClusteringWriter> writers, boolean debug) throws IOException {
        long start = System.currentTimeMillis();
        GroupClustering clustering = clusterer.cluster(level, grouping, setId, entries);
        long time = System.currentTimeMillis() - start;
        printSummary(clustering, time);
        if (debug && entries.size() <= MAX_DEBUG_MATRIX_SIZE) {
            printLatticeOverlapMatrix(clustering, clusterer);
        }
        for (ClusteringWriter w : writers) {
            w.write(clustering);
        }
        return clustering;
    }

    private static void printSummary(GroupClustering clustering, long timeMs) {
        System.out.printf("### %s %s: %d entries, %d crystal forms, %d interface clusters (%.1f s)%n",
                clustering.getGrouping() == Grouping.COMPOSITION ? "Composition" : "Group", clustering.getGroupId(), clustering.getEntries().size(), clustering.getCrystalForms().size(),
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
}
