package eppic.imgs;

import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbPropertiesReader;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.ImageRenderDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.io.File;
import java.io.PrintWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * Lists the entries whose thumbnails may need rendering by {@link RenderImages}: those with no
 * {@link ImageRenderDB} record, or whose record was made from a different computation (release date, eppic
 * version or build) or with a different {@link ThumbnailSpec#RENDER_VERSION}. RenderImages then only renders the
 * ones whose thumbnails actually changed (see {@link ThumbnailSpec#getFingerprint(String)}).
 * Also removes the records of entries that are not in the db anymore.
 * <p>
 * Run with {@code java -cp eppic-cli.jar eppic.imgs.FindImagesToRender}
 */
@Command(name = "FindImagesToRender", mixinStandardHelpOptions = true,
        description = "Lists the entries whose thumbnails may need rendering by RenderImages")
public class FindImagesToRender implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(FindImagesToRender.class);

    @Option(names = "-g", required = true, paramLabel = "<file>",
            description = "The db config file (eppic.app.properties). Mongo credentials from the MONGO_USER and MONGO_PWD env vars")
    private File dbConfigFile;

    @Option(names = "-o", required = true, paramLabel = "<file>",
            description = "Output file with the entry ids to render, one per line")
    private File outFile;

    @Option(names = "-F", description = "Full: list all the entries in the db")
    private boolean full;

    @Override
    public Integer call() throws Exception {
        DbPropertiesReader reader = new DbPropertiesReader(dbConfigFile);
        MongoDatabase mongoDb = MongoUtils.getMongoDatabase(reader.getDbName(), reader.getMongoUri(),
                MongoUtils.MONGO_USER_ENV_VAR, MongoUtils.MONGO_PASSWORD_ENV_VAR);
        ImageRenderStore store = new ImageRenderStore(mongoDb);
        store.ensureIndices();

        Map<String, String> sourceKeys = store.getAllSourceKeys();
        Map<String, ImageRenderDB> records = store.getAllRecords();

        int numNew = 0;
        int numChanged = 0;
        List<String> toRender = sourceKeys.keySet().stream().sorted().filter(id -> {
            if (full) return true;
            ImageRenderDB record = records.get(id);
            return record == null
                    || !sourceKeys.get(id).equals(record.getSourceKey())
                    || record.getRenderVersion() != ThumbnailSpec.RENDER_VERSION;
        }).toList();
        for (String id : toRender) {
            if (records.containsKey(id)) numChanged++;
            else numNew++;
        }

        try (PrintWriter pw = new PrintWriter(outFile)) {
            toRender.forEach(pw::println);
        }
        logger.info("{} entries in db, {} with render records. To render: {} ({} without record, {} with an outdated one){}",
                sourceKeys.size(), records.size(), toRender.size(), numNew, numChanged, full ? ". Full mode: all of them" : "");

        long removed = store.removeRecordsNotIn(sourceKeys.keySet());
        logger.info("Removed {} render records of entries no longer in the db", removed);
        return 0;
    }

    public static void main(String[] args) {
        System.exit(new CommandLine(new FindImagesToRender()).execute(args));
    }
}
