package eppic.db.tools;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbCliParams;
import eppic.db.tools.xtalforms.CrystalFormClusterer;
import eppic.db.tools.xtalforms.DataApiEntityGroupSource;
import eppic.db.tools.xtalforms.EntityGroup;
import eppic.db.tools.xtalforms.LatticeComparison;
import eppic.db.tools.xtalforms.LatticeEntry;
import eppic.db.tools.xtalforms.LatticeInterface;
import eppic.db.tools.xtalforms.LatticeLoader;
import eppic.db.tools.xtalforms.ReferenceFrames;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Callable;

/**
 * Compares the lattices of 2 entries in the eppic db: the contact overlap score of all pairs of
 * their interfaces and the lattice overlap score, as {@link ClusterCrystalForms} does for all
 * pairs of entries in a sequence identity group.
 */
@Command(name = "CompareLattices", mixinStandardHelpOptions = true,
        description = "Compares the lattices of 2 entries in the db")
public class CompareLattices implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(CompareLattices.class);

    private static final int DEFAULT_LEVEL = 50;

    @Option(names = "-f", required = true, paramLabel = "<string>", description = "First PDB id")
    private String entryId1;

    @Option(names = "-s", required = true, paramLabel = "<string>", description = "Second PDB id")
    private String entryId2;

    @Option(names = "-l", defaultValue = "" + DEFAULT_LEVEL, paramLabel = "<int>",
            description = "Sequence identity level of the groups that make chains comparable: 30, 50, 70, 90, 95 or 100. " +
                    "Default: ${DEFAULT-VALUE}")
    private int level;

    @Option(names = "-c", defaultValue = "" + CrystalFormClusterer.DEFAULT_CO_CUTOFF, paramLabel = "<float>",
            description = "Contact overlap score cutoff for 2 interfaces to match. Default: ${DEFAULT-VALUE}")
    private double coCutoff;

    @Option(names = "-a", defaultValue = "" + CrystalFormClusterer.DEFAULT_MIN_AREA, paramLabel = "<float>",
            description = "Minimum interface area, smaller interfaces are left out. Default: ${DEFAULT-VALUE}")
    private double minArea;

    @Option(names = "-u", defaultValue = DataApiEntityGroupSource.DEFAULT_BASE_URL, paramLabel = "<url>",
            description = "Base URL of the RCSB PDB Data API. Default: ${DEFAULT-VALUE}")
    private String dataApiUrl;

    @Mixin
    private DbCliParams dbCliParams;

    public static void main(String[] args) {
        System.exit(new CommandLine(new CompareLattices()).execute(args));
    }

    @Override
    public Integer call() {
        entryId1 = entryId1.toLowerCase(Locale.ROOT);
        entryId2 = entryId2.toLowerCase(Locale.ROOT);
        if (!DataApiEntityGroupSource.LEVELS.contains(level)) {
            throw new CommandLine.ParameterException(new CommandLine(this),
                    "Level (-l) must be one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS));
        }

        try {
            MongoDatabase mongoDb = dbCliParams.getMongoDatabase();
            LatticeLoader loader = new LatticeLoader(mongoDb, new DataApiEntityGroupSource(dataApiUrl), level);
            Map<String, List<EntityGroup>> groups = loader.getEntityGroups(List.of(entryId1, entryId2));
            ReferenceFrames frames = ReferenceFrames.build(ReferenceFrames.flatten(groups));
            LatticeEntry first = loader.load(entryId1, groups.getOrDefault(entryId1, List.of()), frames);
            LatticeEntry second = loader.load(entryId2, groups.getOrDefault(entryId2, List.of()), frames);
            if (first == null || second == null) {
                System.err.println("Both entries must be in the db and have contacts");
                return 1;
            }
            System.out.printf("%s vs %s, groups at %d%%: %s vs %s%n", entryId1, entryId2, level, first.getGroups(), second.getGroups());
            if (!first.getGroups().equals(second.getGroups())) {
                System.out.println("The entries don't have the same content: only interfaces between chains in the same groups can match");
            }
            print(new CrystalFormClusterer(minArea, coCutoff, CrystalFormClusterer.DEFAULT_LOS_CUTOFF).compare(first, second));
        } catch (Exception e) {
            logger.error("Comparison failed: {}", e.getMessage(), e);
            return 1;
        }
        return 0;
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
