package eppic.db.loaders;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectWriter;
import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.DbCliParams;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.*;
import org.rcsb.cif.CifIO;
import org.rcsb.cif.model.CifFile;
import org.rcsb.cif.model.StrColumn;
import org.rcsb.cif.schema.StandardSchemata;
import org.rcsb.cif.schema.mm.EntityPoly;
import org.rcsb.cif.schema.mm.Exptl;
import org.rcsb.cif.schema.mm.MmCifBlock;
import org.rcsb.cif.schema.mm.MmCifFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static com.mongodb.client.model.Projections.*;
import static com.mongodb.client.model.Projections.include;

@Command(name = "FindPdbIdsToLoad", mixinStandardHelpOptions = true,
        description = "Finds the PDB ids that need to be loaded to the db, by comparing it to the PDB archive contents")
public class FindPdbIdsToLoad implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(FindPdbIdsToLoad.class);

    private static final List<Class<?>> COLLECTIONS_TO_RESET = List.of(PdbInfoDB.class, AssemblyDB.class, InterfaceResidueFeaturesDB.class, InterfaceContactsDB.class, HitHspDB.class, UniProtInfoDB.class, UniProtMetadataDB.class);
    private static final String DEFAULT_CIF_BASE_URL = "https://models.rcsb.org/";

    @Option(names = "-l", required = true, paramLabel = "<url>",
            description = "URL to json.gz file with PDB archive contents")
    private String jsonGzUrl;

    @Option(names = "-o", required = true, paramLabel = "<file>",
            description = "Output json.gz file to write the list of PDB ids that need updating")
    private File outUpdateFile;

    @Option(names = "-O", required = true, paramLabel = "<file>",
            description = "Output json.gz file to write the list of PDB ids that are obsoleted")
    private File outObsoleteFile;

    @Option(names = "-n", defaultValue = "1", paramLabel = "<int>",
            description = "Number of threads for parsing CIF files to filter valid entries. Default: ${DEFAULT-VALUE}")
    private int numThreads;

    @Option(names = "-b", paramLabel = "<url>",
            description = "Base URL for grabbing CIF.gz or BCIF.gz PDB archive files. If %%s placeholder present, it is replaced by " +
                    "the 2 middle letters from the PDB id. Default: " + DEFAULT_CIF_BASE_URL)
    private String baseCifUrl;

    @Option(names = "-B",
            description = "Base URL refers to a BCIF.gz repo. If not provided defaults to a CIF.gz repo")
    private boolean isBcifRepo;

    @Option(names = "-F",
            description = "Use FULL mode: the DB collections are wiped and recreated")
    private boolean full;

    @Option(names = "-x", split = ",", paramLabel = "<string>",
            description = "Comma separated list of PDB ids to exclude")
    private Set<String> excludeIds;

    @Mixin
    private DbCliParams dbCliParams;

    public static void main(String[] args) {
        System.exit(new CommandLine(new FindPdbIdsToLoad()).execute(args));
    }

    @Override
    public Integer call() throws IOException, ExecutionException, InterruptedException {

        if (baseCifUrl == null) {
            logger.warn("Base CIF URL not provided. Using default: {}", DEFAULT_CIF_BASE_URL);
            baseCifUrl = DEFAULT_CIF_BASE_URL;
        } else {
            if (!baseCifUrl.endsWith("/")) baseCifUrl = baseCifUrl + "/";
        }
        if (isBcifRepo) {
            logger.info("Considering base URL {} a BCIF.gz repo", baseCifUrl);
        } else {
            logger.info("Considering base URL {} a CIF.gz repo", baseCifUrl);
        }

        MongoDatabase mongoDb = dbCliParams.getMongoDatabase();

        if (full) {
            // remove content and create collections and index
            logger.info("FULL mode was selected. Will drop all data and recreate collections and indexes");
            COLLECTIONS_TO_RESET.forEach(coll -> {
                logger.info("Dropping collection and recreating index for {}", coll.getName());
                MongoUtils.dropCollection(mongoDb, coll);
                MongoUtils.createIndices(mongoDb, coll);
            });
        } else {
            // we might be doing incremental but start from an empty db: we must add indexes in this case too.
            // createIndex is a no-op for an index that already exists, so they are always created rather than
            // checking first whether the collection is empty, which on a full db meant counting every document.
            COLLECTIONS_TO_RESET.forEach(coll -> {
                logger.info("Ensuring indices exist for {} collection (INCREMENTAL mode)", coll.getName());
                MongoUtils.createIndices(mongoDb, coll);
            });
        }

        Map<String, OffsetDateTime> dbEntries = getDbEntries(mongoDb);
        Map<String, OffsetDateTime> currentEntries = getAllCurrentPdbIds();
        logger.info("Entries in db: {}", dbEntries.size());
        logger.info("Current entries from holdings file ({}): {}", jsonGzUrl, currentEntries.size() );
        if (excludeIds != null) {
            excludeIds.forEach(currentEntries::remove);
            logger.info("An exclude list was passed: final number of current entries after excluding from list is: {}. The list is {}", currentEntries.size(), String.join(",", excludeIds));
        }

        Map<String, UpdateType> candidates = findToUpdateCandidates(dbEntries, currentEntries);
        long numOutdated = candidates.values().stream().filter(v -> v == UpdateType.UPDATED).count();
        long numObsoleted = candidates.values().stream().filter(v -> v == UpdateType.OBSOLETED).count();
        long numMissing = candidates.values().stream().filter(v -> v == UpdateType.MISSING).count();
        logger.info("Found total of {} candidates. From those: {} are outdated, {} are obsoleted, {} are missing", candidates.size(), numOutdated, numObsoleted,  numMissing);

        logger.info("Will now find out which are valid entries for EPPIC workflow by parsing {} CIF files. Will use {} threads for parsing", numMissing, numThreads);
        ForkJoinPool myPool = new ForkJoinPool(numThreads);
        Map<String, UpdateType> filteredCandidates = myPool.submit(() ->
                candidates.entrySet().parallelStream()
                        .filter(e -> e.getValue() != UpdateType.MISSING || isValidEntry(e.getKey()))
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
        ).get();
        myPool.shutdown();
        numMissing = filteredCandidates.values().stream().filter(v -> v == UpdateType.MISSING).count();
        logger.info("From the missing set, only {} need adding. The rest are invalid (non crystallograpic or not containing protein)", numMissing);

        logger.info("Final stats. To be loaded (MISSING): {}. To be reloaded (UPDATED): {}. Total to update: {}", numMissing, numOutdated, numMissing + numOutdated);

        writeDiffToOutputFiles(filteredCandidates);
        return 0;
    }

    private void writeDiffToOutputFiles(Map<String, UpdateType> candidates) throws IOException {
        ObjectWriter ow = new ObjectMapper().writer().withDefaultPrettyPrinter();

        // IMPORTANT: we want a shuffle update list so that update process will spread jobs randomly (avoiding large PDB entries in same batch)
        List<Map.Entry<String, UpdateType>> toUpdate = candidates.entrySet().stream()
                .filter(e -> e.getValue() == UpdateType.UPDATED || e.getValue() == UpdateType.MISSING)
                .collect(Collectors.toList());
        Collections.shuffle(toUpdate);
        Map<String, UpdateType> toUpdateMap = new LinkedHashMap<>();
        toUpdate.forEach(e -> toUpdateMap.put(e.getKey(), e.getValue()));
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(outUpdateFile)), StandardCharsets.UTF_8)) {
            writer.write(ow.writeValueAsString(toUpdateMap));
        }
        logger.info("Wrote out {}", outUpdateFile);

        // for obsolete there's no need to shuffle
        String json = ow.writeValueAsString(candidates.entrySet().stream()
                .filter(e -> e.getValue() == UpdateType.OBSOLETED)
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)));
        try (Writer writer = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(outObsoleteFile)), StandardCharsets.UTF_8)) {
            writer.write(json);
        }
        logger.info("Wrote out {}", outObsoleteFile);
    }

    /**
     * For the given pdbId parse its cif.gz/bcif.gz file using base URL baseCifUrl and return true if entry is crystallograpic and contains at least 1 protein entity.
     * Otherwise false
     * @param pdbId
     * @return
     * @throws UncheckedIOException if an IOException happens when reading url
     */
    private boolean isValidEntry(String pdbId) {
        String expandedBaseCifUrl = baseCifUrl;
        if (baseCifUrl.contains("%s")) {
            String hash = pdbId.substring(1, 3);
            expandedBaseCifUrl = String.format(baseCifUrl, hash);
        }
        String cifgzFileUrlStr;
        if (isBcifRepo) {
            cifgzFileUrlStr = expandedBaseCifUrl + pdbId + ".bcif.gz";
        } else {
            cifgzFileUrlStr = expandedBaseCifUrl + pdbId + ".cif.gz";
        }
        URL url;
        try {
            url = new URL(cifgzFileUrlStr);
        } catch (MalformedURLException e) {
            logger.error("Malformed URL: {}. Please make sure input cif base URL is correct", cifgzFileUrlStr);
            throw new UncheckedIOException(e);
        }
        CifFile cifFile;
        try {
            cifFile = CifIO.readFromURL(url);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        MmCifFile mmCifFile = cifFile.as(StandardSchemata.MMCIF);

        // get first block of CIF
        MmCifBlock data = mmCifFile.getFirstBlock();
        Exptl exptl = data.getExptl();
        StrColumn methods = exptl.getMethod();
        boolean isCrystallographic = methods.values().anyMatch(m -> m.equals("X-RAY DIFFRACTION") || m.equals("NEUTRON DIFFRACTION") || m.equals("ELECTRON CRYSTALLOGRAPHY"));
        if (!isCrystallographic) {
            return false;
        }
        EntityPoly entityPoly = data.getEntityPoly();
        StrColumn types = entityPoly.getType();
        return types.values().anyMatch(t -> t.equals("polypeptide(L)"));
    }

    /**
     * Parse eh PDB archive holdings release structures json.gz file and return a map of lower case
     * PDB ids to dates
     * @return
     * @throws IOException
     */
    private Map<String, OffsetDateTime> getAllCurrentPdbIds() throws IOException {
        ObjectMapper mapper = new ObjectMapper();
        URL url;
        try {
            url = new URL(jsonGzUrl);
        } catch (MalformedURLException e) {
            logger.error("Invalid URL provided: {}", jsonGzUrl);
            throw new RuntimeException(e);
        }
        Map<String, OffsetDateTime> pdbIds = new HashMap<>();
        InputStream is = new GZIPInputStream(url.openStream());
        JsonNode tree = mapper.readTree(is);
        Iterator<String> it = tree.fieldNames();
        while (it.hasNext()) {
            String key = it.next();
            OffsetDateTime t = OffsetDateTime.parse(tree.get(key).asText(), DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            pdbIds.put(key.toLowerCase(), t);
        }
        return pdbIds;
    }

    private static Map<String, OffsetDateTime> getDbEntries(MongoDatabase db) {
        return db.getCollection(MongoUtils.getTableMetadataFromJpa(PdbInfoDB.class).name())
                .find()
                .projection(fields(excludeId(), include("entryId"), include("releaseDate")))
                .into(new ArrayList<>())
                .stream()
                .collect(Collectors.toMap(
                        d -> d.getString("entryId"),
                        d -> OffsetDateTime.parse(d.getString("releaseDate"), DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
    }

    private static Map<String, UpdateType> findToUpdateCandidates(Map<String, OffsetDateTime> dbEntries, Map<String, OffsetDateTime> currentEntries) {
        Map<String, UpdateType> candidates = new HashMap<>();
        // loop through all current entries and find if they are in db and up-to-date
        for (Map.Entry<String, OffsetDateTime> currentEntry : currentEntries.entrySet()) {
            if (!dbEntries.containsKey(currentEntry.getKey())) {
                candidates.put(currentEntry.getKey(), UpdateType.MISSING);
            } else {
                if (currentEntry.getValue().isAfter(dbEntries.get(currentEntry.getKey()))) {
                    candidates.put(currentEntry.getKey(), UpdateType.UPDATED);
                }
            }
        }
        // loop through all db entries and find if any are not in current set (then it is obsolete)
        for (Map.Entry<String, OffsetDateTime> dbEntry : dbEntries.entrySet()) {
            if (!currentEntries.containsKey(dbEntry.getKey())) {
                candidates.put(dbEntry.getKey(), UpdateType.OBSOLETED);
            }
        }
        return candidates;
    }

    private enum UpdateType {
        MISSING, UPDATED, OBSOLETED
    }
}
