package eppic.db.tools;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbPropertiesReader;
import eppic.db.mongoutils.MongoUtils;
import eppic.db.tools.xtalforms.CrystalFormClusterer;
import eppic.db.tools.xtalforms.DataApiEntityGroupSource;
import eppic.db.tools.xtalforms.EntityGroup;
import eppic.db.tools.xtalforms.LatticeComparison;
import eppic.db.tools.xtalforms.LatticeEntry;
import eppic.db.tools.xtalforms.LatticeInterface;
import eppic.db.tools.xtalforms.LatticeLoader;
import eppic.db.tools.xtalforms.ReferenceFrames;
import gnu.getopt.Getopt;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Compares the lattices of 2 entries in the eppic db: the contact overlap score of all pairs of
 * their interfaces and the lattice overlap score, as {@link ClusterCrystalForms} does for all
 * pairs of entries in a sequence identity group.
 */
public class CompareLattices {

    private static final Logger logger = LoggerFactory.getLogger(CompareLattices.class);

    private static final int DEFAULT_LEVEL = 50;

    public static void main(String[] args) {
        String help = "Usage: CompareLattices\n" +
                " -f <string> : first PDB id\n" +
                " -s <string> : second PDB id\n" +
                " [-l <int>]  : sequence identity level of the groups that make chains comparable, one of " +
                new TreeSet<>(DataApiEntityGroupSource.LEVELS) + ". Default " + DEFAULT_LEVEL + "\n" +
                " [-c <float>]: contact overlap score cutoff for 2 interfaces to match. Default " +
                CrystalFormClusterer.DEFAULT_CO_CUTOFF + "\n" +
                " [-a <float>]: minimum interface area, smaller interfaces are left out. Default " +
                CrystalFormClusterer.DEFAULT_MIN_AREA + "\n" +
                " [-u <url>]  : base URL of the RCSB PDB Data API. Default " + DataApiEntityGroupSource.DEFAULT_BASE_URL + "\n" +
                " [-g <file>] : the db config file. Default " + DbPropertiesReader.DEFAULT_CONFIG_FILE + "\n" +
                "               The db user and password are read from env variables " + MongoUtils.MONGO_USER_ENV_VAR +
                " and " + MongoUtils.MONGO_PASSWORD_ENV_VAR + "\n";

        String entryId1 = null;
        String entryId2 = null;
        int level = DEFAULT_LEVEL;
        double coCutoff = CrystalFormClusterer.DEFAULT_CO_CUTOFF;
        double minArea = CrystalFormClusterer.DEFAULT_MIN_AREA;
        String dataApiUrl = DataApiEntityGroupSource.DEFAULT_BASE_URL;
        File configFile = DbPropertiesReader.DEFAULT_CONFIG_FILE;

        Getopt g = new Getopt("CompareLattices", args, "f:s:l:c:a:u:g:h?");
        int c;
        while ((c = g.getopt()) != -1) {
            switch (c) {
                case 'f' -> entryId1 = g.getOptarg().toLowerCase(Locale.ROOT);
                case 's' -> entryId2 = g.getOptarg().toLowerCase(Locale.ROOT);
                case 'l' -> level = Integer.parseInt(g.getOptarg());
                case 'c' -> coCutoff = Double.parseDouble(g.getOptarg());
                case 'a' -> minArea = Double.parseDouble(g.getOptarg());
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
        if (entryId1 == null || entryId2 == null) {
            System.err.println("Both -f and -s must be given\n");
            System.err.println(help);
            System.exit(1);
        }
        if (!DataApiEntityGroupSource.LEVELS.contains(level)) {
            System.err.println("Level must be one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS));
            System.exit(1);
        }

        try {
            MongoDatabase mongoDb = ClusterCrystalForms.getMongoDatabase(configFile);
            LatticeLoader loader = new LatticeLoader(mongoDb, new DataApiEntityGroupSource(dataApiUrl), level);
            Map<String, List<EntityGroup>> groups = loader.getEntityGroups(List.of(entryId1, entryId2));
            ReferenceFrames frames = ReferenceFrames.build(ReferenceFrames.flatten(groups));
            LatticeEntry first = loader.load(entryId1, groups.getOrDefault(entryId1, List.of()), frames);
            LatticeEntry second = loader.load(entryId2, groups.getOrDefault(entryId2, List.of()), frames);
            if (first == null || second == null) {
                System.err.println("Both entries must be in the db and have contacts");
                System.exit(1);
            }
            System.out.printf("%s vs %s, groups at %d%%: %s vs %s%n", entryId1, entryId2, level, first.getGroups(), second.getGroups());
            if (!first.getGroups().equals(second.getGroups())) {
                System.out.println("The entries don't have the same content: only interfaces between chains in the same groups can match");
            }
            print(new CrystalFormClusterer(minArea, coCutoff, CrystalFormClusterer.DEFAULT_LOS_CUTOFF).compare(first, second));
        } catch (Exception e) {
            logger.error("Comparison failed: {}", e.getMessage(), e);
            System.exit(1);
        }
    }

    private static void print(LatticeComparison comparison) {
        List<LatticeInterface> rows = comparison.getFirstInterfaces();
        List<LatticeInterface> columns = comparison.getSecondInterfaces();
        System.out.println("Contact overlap scores of the interface clusters (rows: first entry, columns: second)");
        StringBuilder sb = new StringBuilder("     ");
        for (LatticeInterface col : columns) sb.append(String.format("%6d", col.getInterfaceClusterId()));
        System.out.println(sb);
        for (int i = 0; i < rows.size(); i++) {
            sb = new StringBuilder(String.format("%4d ", rows.get(i).getInterfaceClusterId()));
            for (int j = 0; j < columns.size(); j++) {
                sb.append(String.format(Locale.ROOT, "%6.3f", comparison.getScores()[i][j]));
            }
            System.out.println(sb);
        }
        System.out.println("Matching pairs:");
        for (LatticeInterface[] match : comparison.getMatches()) {
            System.out.println(match[0] + " " + match[1]);
        }
        System.out.printf(Locale.ROOT, "Lattice overlap: first to second %5.3f, second to first %5.3f, score %5.3f%n",
                comparison.getFirstToSecond(), comparison.getSecondToFirst(), comparison.getLatticeOverlapScore());
    }
}
