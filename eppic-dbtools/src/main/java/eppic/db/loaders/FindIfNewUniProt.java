package eppic.db.loaders;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.ConfigurableMapper;
import eppic.db.mongoutils.DbCliParams;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.UniProtMetadataDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.concurrent.Callable;

import static com.mongodb.client.model.Projections.excludeId;

@Command(name = "FindIfNewUniProt", mixinStandardHelpOptions = true,
        description = "Finds out whether there is a UniProt release newer than the one in the db")
public class FindIfNewUniProt implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(FindIfNewUniProt.class);

    @Option(names = "-u", required = true, paramLabel = "<url>",
            description = "URL to a UniProt resource (e.g. FASTA file) from which the release date will be obtained by looking at http headers")
    private String upUrl;

    @Option(names = "-o", required = true, paramLabel = "<file>",
            description = "Output text file to write the new UniProt release version. If no new UniProt is available, then 'False' is written out")
    private File outFile;

    @Option(names = "-F",
            description = "Force new UniProt version: the online UniProt version is considered to be new, irrespective of the contents of the database")
    private boolean force;

    @Mixin
    private DbCliParams dbCliParams;

    @Override
    public Integer call() throws IOException {
        MongoDatabase mongoDb = dbCliParams.getMongoDatabase();

        String dbVersion = null;

        if (!force) {
            String collName = MongoUtils.getTableMetadataFromJpa(UniProtMetadataDB.class).name();
            UniProtMetadataDB upMetadata = ConfigurableMapper.getMapper().convertValue(mongoDb.getCollection(collName).find()
                    .projection(excludeId()).first(), UniProtMetadataDB.class);
            if (upMetadata != null) {
                dbVersion = upMetadata.getVersion();
            }
        } else {
            logger.info("The -F switch was provided: forcing a new UniProt version without looking at db contents");
        }
        logger.info("Found UniProt version in database: {}", dbVersion);

        String onlineUniProtVer = findUniProtVerFromUrl(upUrl);
        if (onlineUniProtVer == null) {
            logger.error("Could not find UniProt version from url {}.", upUrl);
            throw new IllegalStateException("Could not find UniProt version from url " + upUrl);
        }
        logger.info("Found online UniProt version is: {}", onlineUniProtVer);

        logger.info("Writing output file {}", outFile);
        boolean isNewUniProt = isNewUniProtVersion(onlineUniProtVer, dbVersion);
        try(PrintWriter pw = new PrintWriter(Files.newBufferedWriter(outFile.toPath()))) {
            if (isNewUniProt) {
                pw.println(onlineUniProtVer);
            } else {
                pw.println("False");
            }
        }
        return 0;
    }

    public static void main(String[] args) {
        System.exit(new CommandLine(new FindIfNewUniProt()).execute(args));
    }

    private static String findUniProtVerFromUrl(String url) throws IOException {
        URL cifGzUrl = new URL(url);
        HttpURLConnection httpCon = (HttpURLConnection) cifGzUrl.openConnection();
        return httpCon.getHeaderField("X-UniProt-Release");
    }

    private static boolean isNewUniProtVersion(String onlineVer, String dbVer) {
        if (dbVer == null) {
            logger.info("Considering this is a new UniProt version because db version was null");
            return true;
        }

        Integer[] dbYearMonth = getYearAndMonth(dbVer);
        Integer[] onlineYearMonth = getYearAndMonth(onlineVer);

        boolean isNewUniProt = false;
        if (onlineYearMonth[0] > dbYearMonth[0]) {
            isNewUniProt = true;
        } else if (onlineYearMonth[0].equals(dbYearMonth[0])) {
            if (onlineYearMonth[1] > dbYearMonth[1]) {
                isNewUniProt = true;
            }
        } else {
            throw new IllegalArgumentException("UniProt version year from db ("+dbVer+") is newer than the one found online ("+onlineVer+")! Something is wrong");
        }
        return isNewUniProt;
    }

    private static Integer[] getYearAndMonth(String upVer) {
        String[] tokens = upVer.split("_");
        if (tokens.length != 2) {
            throw new IllegalArgumentException("Invalid UniProt version: " + upVer);
        }
        return new Integer[]{Integer.valueOf(tokens[0]), Integer.valueOf(tokens[1])};
    }
}
