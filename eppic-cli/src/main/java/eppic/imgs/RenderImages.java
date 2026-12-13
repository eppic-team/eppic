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

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;

/**
 * Renders the interface, assembly and assembly diagram thumbnails of the given entries, separately from the
 * EPPIC computation (which then runs without -l nor -P), and uploads them to S3. For each entry:
 * <ol>
 *     <li>reads it from the db and builds its {@link ThumbnailSpec}: the chains and operators of every image;</li>
 *     <li>skips it if its {@link ImageRenderDB} record has the same fingerprint (unless -F), i.e. its images
 *     would come out the same as the ones already uploaded;</li>
 *     <li>downloads its asymmetric unit from the BinaryCIF repo and renders all its images with one PyMOL
 *     process ({@link PymolThumbnailRenderer}), and its assembly diagrams with graphviz from the 2D layout in the
 *     db ({@link GraphvizDiagramRenderer});</li>
 *     <li>uploads them to every S3 endpoint given, and only then saves its record.</li>
 * </ol>
 * The scratch files of an entry are deleted as soon as it's done. An entry that fails is logged and has no
 * record saved, so that the next run picks it up again. The run fails (exit status 1) if more than the
 * tolerated fraction of entries failed.
 * <p>
 * Run with {@code java -cp eppic-cli.jar eppic.imgs.RenderImages}
 */
@Command(name = "RenderImages", mixinStandardHelpOptions = true,
        description = "Renders the interface, assembly and assembly diagram thumbnails of entries from the db and the BinaryCIF repo, and uploads them to S3")
public class RenderImages implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(RenderImages.class);

    @Option(names = "-i", required = true, paramLabel = "<file>",
            description = "File with the entry ids to render, one per line")
    private File listFile;

    @Option(names = "-g", required = true, paramLabel = "<file>",
            description = "The db config file (eppic.app.properties). Mongo credentials from the MONGO_USER and MONGO_PWD env vars")
    private File dbConfigFile;

    @Option(names = "-b", required = true, paramLabel = "<url>",
            description = "Base url of the BinaryCIF repo: entries are read from <url><id>.bcif.gz")
    private String bcifBaseUrl;

    @Option(names = "-p", defaultValue = "/usr/bin/pymol", paramLabel = "<file>",
            description = "PyMOL executable, 3.1+ (for BinaryCIF). Default: ${DEFAULT-VALUE}")
    private File pymolExe;

    @Option(names = "-G", defaultValue = "/usr/bin/dot", paramLabel = "<file>",
            description = "Graphviz dot executable, for the assembly diagrams. Default: ${DEFAULT-VALUE}")
    private File dotExe;

    @Option(names = "-s", required = true, paramLabel = "<dir>",
            description = "Scratch dir, for the coordinates and pngs of the entry being rendered")
    private File scratchDir;

    @Option(names = "-e", split = ",", paramLabel = "<url>",
            description = "S3 endpoint(s) to upload to, comma separated. Credentials from AWS_ACCESS_KEY_ID and " +
                    "AWS_SECRET_ACCESS_KEY. Without any, nothing is uploaded and no render record is saved: a dry run, " +
                    "e.g. with -o to look at the images")
    private List<String> s3Endpoints = new ArrayList<>();

    @Option(names = "-d", paramLabel = "<s3url>",
            description = "Destination bucket and prefix, e.g. s3://images-a/eppic/, the same in all endpoints. Required with -e")
    private String s3Destination;

    @Option(names = "-o", paramLabel = "<dir>",
            description = "Also copy the pngs to this dir")
    private File outDir;

    @Option(names = "-F", description = "Force: render even the entries whose images didn't change")
    private boolean force;

    @Option(names = "-r", defaultValue = "0.01", paramLabel = "<fraction>",
            description = "Fraction of failed entries tolerated before the run fails. Default: ${DEFAULT-VALUE}")
    private double toleratedFailureRate;

    @Option(names = "-t", defaultValue = "30", paramLabel = "<minutes>",
            description = "PyMOL timeout per entry, in minutes. Default: ${DEFAULT-VALUE}")
    private long pymolTimeoutMinutes;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    @Override
    public Integer call() throws Exception {
        List<String> entryIds = Files.readAllLines(listFile.toPath()).stream()
                .map(String::trim).filter(s -> !s.isEmpty()).toList();
        logger.info("Will render the thumbnails of {} entries from {}", entryIds.size(), listFile);
        if (entryIds.isEmpty()) {
            return 0;
        }
        boolean upload = !s3Endpoints.isEmpty();
        if (upload && s3Destination == null) {
            throw new CommandLine.ParameterException(new CommandLine(this), "-d is required with -e");
        }
        if (!upload) {
            logger.warn("No S3 endpoints given: dry run, nothing will be uploaded and no render records will be saved");
        }
        if (outDir != null) {
            Files.createDirectories(outDir.toPath());
        }

        DbPropertiesReader reader = new DbPropertiesReader(dbConfigFile);
        MongoDatabase mongoDb = MongoUtils.getMongoDatabase(reader.getDbName(), reader.getMongoUri(),
                MongoUtils.MONGO_USER_ENV_VAR, MongoUtils.MONGO_PASSWORD_ENV_VAR);
        ImageRenderStore store = new ImageRenderStore(mongoDb);
        store.ensureIndices();

        Files.createDirectories(scratchDir.toPath());
        PymolThumbnailRenderer renderer = new PymolThumbnailRenderer(pymolExe, scratchDir, pymolTimeoutMinutes);
        GraphvizDiagramRenderer diagramRenderer = new GraphvizDiagramRenderer(dotExe);

        int numRendered = 0;
        int numUnchanged = 0;
        int numImages = 0;
        List<String> failed = new ArrayList<>();
        long start = System.currentTimeMillis();

        try (S3ImageUploader uploader = upload ? new S3ImageUploader(s3Endpoints, s3Destination) : null) {
            if (uploader != null) {
                logger.info("Uploading to {}", uploader.describe());
            }
            for (String entryId : entryIds) {
                File entryDir = new File(scratchDir, entryId);
                try {
                    int n = processEntry(entryId, store, renderer, diagramRenderer, uploader, entryDir);
                    if (n < 0) {
                        numUnchanged++;
                    } else {
                        numRendered++;
                        numImages += n;
                    }
                } catch (Exception e) {
                    logger.error("Failed processing {}: {}", entryId, e.getMessage(), e);
                    failed.add(entryId);
                } finally {
                    deleteRecursively(entryDir.toPath());
                }
            }
        }

        logger.info("Processed all {} entries in {} s: {} rendered ({} images), {} unchanged, {} failed{}",
                entryIds.size(), (System.currentTimeMillis() - start) / 1000, numRendered, numImages, numUnchanged,
                failed.size(), failed.isEmpty() ? "" : ": " + String.join(",", failed));

        double failureRate = (double) failed.size() / entryIds.size();
        if (failureRate > toleratedFailureRate) {
            logger.error("Failure rate {} is above the tolerated {}", String.format(Locale.ROOT, "%.3f", failureRate), toleratedFailureRate);
            return 1;
        }
        return 0;
    }

    /**
     * @param uploader null for a dry run: nothing uploaded, no record saved
     * @return the number of images rendered, or -1 if the entry was skipped because its images didn't change
     */
    private int processEntry(String entryId, ImageRenderStore store, PymolThumbnailRenderer renderer,
                             GraphvizDiagramRenderer diagramRenderer, S3ImageUploader uploader, File entryDir) throws IOException, InterruptedException {
        ImageRenderStore.Entry entry = store.getEntry(entryId);
        if (entry == null) {
            throw new IOException("Entry " + entryId + " is not in the db");
        }
        ThumbnailSpec spec = ThumbnailSpec.fromPdbInfo(entry.pdbInfo());
        String fingerprint = spec.getFingerprint(entry.releaseDate());

        ImageRenderDB record = store.getRecord(entryId);
        if (!force && record != null && fingerprint.equals(record.getFingerprint())
                && record.getRenderVersion() == ThumbnailSpec.RENDER_VERSION) {
            // same images as the ones uploaded: only the record needs to know it's up to date
            if (uploader != null) {
                record.setSourceKey(entry.sourceKey());
                store.saveRecord(record);
            }
            logger.info("Thumbnails of {} unchanged, skipping", entryId);
            return -1;
        }

        List<File> pngFiles = new ArrayList<>();
        if (spec.getNumPngs() > 0) {
            Files.createDirectories(entryDir.toPath());
            if (!spec.getImages().isEmpty()) {
                File coordFile = downloadBcif(entryId, entryDir);
                pngFiles.addAll(renderer.render(spec, coordFile, entryDir));
            }
            pngFiles.addAll(diagramRenderer.render(spec, entryDir));
            if (outDir != null) {
                for (File png : pngFiles) {
                    Files.copy(png.toPath(), new File(outDir, png.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            if (uploader != null) {
                uploader.upload(pngFiles);
            }
        }

        if (uploader == null) {
            logger.info("Finished processing {}: {} thumbnails rendered (dry run)", entryId, pngFiles.size());
            return pngFiles.size();
        }

        ImageRenderDB newRecord = new ImageRenderDB();
        newRecord.setEntryId(entryId);
        newRecord.setSourceKey(entry.sourceKey());
        newRecord.setFingerprint(fingerprint);
        newRecord.setRenderVersion(ThumbnailSpec.RENDER_VERSION);
        newRecord.setNumImages(pngFiles.size());
        newRecord.setRenderedAt(new Date());
        store.saveRecord(newRecord);
        logger.info("Finished processing {}: {} thumbnails rendered and uploaded", entryId, pngFiles.size());
        return pngFiles.size();
    }

    /**
     * Downloads the entry's BinaryCIF, decompressed (PyMOL reads it by its .bcif extension). Note this reads
     * whatever version the repo has now: it is assumed to be the one the entry was computed from, which holds when
     * this runs in the same weekly cycle as the computation.
     */
    private File downloadBcif(String entryId, File entryDir) throws IOException, InterruptedException {
        String url = bcifBaseUrl + entryId.toLowerCase(Locale.ROOT) + ".bcif.gz";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofMinutes(5)).GET().build();
        HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Got status " + response.statusCode() + " for " + url);
        }
        File out = new File(entryDir, entryId.toLowerCase(Locale.ROOT) + ".bcif");
        try (BufferedInputStream bis = new BufferedInputStream(response.body())) {
            // gzipped or not, whatever the repo serves (as ciftools' CifIO.readFromURL, which FindPdbIdsToLoad uses)
            bis.mark(2);
            boolean gzipped = bis.read() == 0x1f && bis.read() == 0x8b;
            bis.reset();
            try (InputStream is = gzipped ? new GZIPInputStream(bis) : bis) {
                Files.copy(is, out.toPath());
            }
        }
        return out;
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            logger.warn("Could not delete {}: {}", dir, e.getMessage());
        }
    }

    public static void main(String[] args) {
        System.exit(new CommandLine(new RenderImages()).execute(args));
    }
}
