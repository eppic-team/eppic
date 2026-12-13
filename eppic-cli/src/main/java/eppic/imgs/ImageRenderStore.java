package eppic.imgs;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Filters;
import com.mongodb.client.model.ReplaceOptions;
import eppic.db.dao.mongo.PDBInfoDAOMongo;
import eppic.db.mongoutils.ConfigurableMapper;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.ImageRenderDB;
import eppic.model.db.PdbInfoDB;
import org.bson.Document;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Access to the {@link ImageRenderDB} records and to the parts of the PdbInfo documents the image job needs.
 */
public class ImageRenderStore {

    static final String ENTRY_ID_FIELD = "entryId";
    private static final String RELEASE_DATE_FIELD = "releaseDate";
    private static final String RUN_PARAMETERS_FIELD = "runParameters";
    private static final String EPPIC_VERSION_FIELD = "eppicVersion";
    private static final String EPPIC_BUILD_FIELD = "eppicBuild";
    /**
     * Big (residue level data) and not needed for the images
     */
    private static final String CHAIN_CLUSTERS_FIELD = "chainClusters";

    private final MongoDatabase mongoDb;
    private final MongoCollection<Document> pdbInfoCollection;
    private final MongoCollection<Document> renderCollection;

    public ImageRenderStore(MongoDatabase mongoDb) {
        this.mongoDb = mongoDb;
        this.pdbInfoCollection = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(PdbInfoDB.class).name());
        this.renderCollection = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(ImageRenderDB.class).name());
    }

    /**
     * Creates the indices of the ImageRender collection if it doesn't have them, e.g. on the first run
     */
    public void ensureIndices() {
        if (!MongoUtils.hasExpectedIndices(mongoDb, ImageRenderDB.class)) {
            MongoUtils.createIndices(mongoDb, ImageRenderDB.class);
        }
    }

    /**
     * The key of the computation an entry's images come from: if it changed, the entry may need rendering.
     * Made of the release date of the entry and the version and build of eppic that computed it.
     * @param pdbInfoDoc the entry's PdbInfo document, with at least the fields this needs
     * @return the key
     */
    static String getSourceKey(Document pdbInfoDoc) {
        Object releaseDate = pdbInfoDoc.get(RELEASE_DATE_FIELD);
        Document runParameters = pdbInfoDoc.get(RUN_PARAMETERS_FIELD, Document.class);
        Object version = runParameters == null ? null : runParameters.get(EPPIC_VERSION_FIELD);
        Object build = runParameters == null ? null : runParameters.get(EPPIC_BUILD_FIELD);
        return releaseDate + "|" + version + "|" + build;
    }

    static String getReleaseDate(Document pdbInfoDoc) {
        return String.valueOf(pdbInfoDoc.get(RELEASE_DATE_FIELD));
    }

    /**
     * The source keys of all entries in the db
     * @return map of entry id to source key
     */
    public Map<String, String> getAllSourceKeys() {
        Map<String, String> keys = new HashMap<>();
        Document projection = new Document("_id", 0)
                .append(ENTRY_ID_FIELD, 1)
                .append(RELEASE_DATE_FIELD, 1)
                .append(RUN_PARAMETERS_FIELD + "." + EPPIC_VERSION_FIELD, 1)
                .append(RUN_PARAMETERS_FIELD + "." + EPPIC_BUILD_FIELD, 1);
        for (Document doc : pdbInfoCollection.find().projection(projection)) {
            keys.put(doc.getString(ENTRY_ID_FIELD), getSourceKey(doc));
        }
        return keys;
    }

    /**
     * All the render records
     * @return map of entry id to record
     */
    public Map<String, ImageRenderDB> getAllRecords() {
        Map<String, ImageRenderDB> records = new HashMap<>();
        for (Document doc : renderCollection.find().projection(new Document("_id", 0))) {
            ImageRenderDB record = ConfigurableMapper.getMapper().convertValue(doc, ImageRenderDB.class);
            records.put(record.getEntryId(), record);
        }
        return records;
    }

    public ImageRenderDB getRecord(String entryId) {
        Document doc = renderCollection.find(Filters.eq(ENTRY_ID_FIELD, entryId)).projection(new Document("_id", 0)).first();
        return doc == null ? null : ConfigurableMapper.getMapper().convertValue(doc, ImageRenderDB.class);
    }

    public void saveRecord(ImageRenderDB record) {
        renderCollection.replaceOne(Filters.eq(ENTRY_ID_FIELD, record.getEntryId()),
                MongoUtils.convertValueToDocument(record), new ReplaceOptions().upsert(true));
    }

    /**
     * Removes the records of entries that are not in the db anymore, e.g. obsoleted ones
     * @param currentEntryIds the entries in the db
     * @return the number removed
     */
    public long removeRecordsNotIn(Set<String> currentEntryIds) {
        Set<String> toRemove = new HashSet<>();
        for (Document doc : renderCollection.find().projection(new Document("_id", 0).append(ENTRY_ID_FIELD, 1))) {
            String entryId = doc.getString(ENTRY_ID_FIELD);
            if (!currentEntryIds.contains(entryId)) {
                toRemove.add(entryId);
            }
        }
        if (toRemove.isEmpty()) {
            return 0;
        }
        return renderCollection.deleteMany(Filters.in(ENTRY_ID_FIELD, toRemove)).getDeletedCount();
    }

    /**
     * An entry as the image job needs it
     * @param pdbInfo the entry with its assemblies, but no chain clusters
     * @param sourceKey see {@link #getSourceKey(Document)}
     * @param releaseDate the release date as stored
     */
    public record Entry(PdbInfoDB pdbInfo, String sourceKey, String releaseDate) {
    }

    /**
     * Reads the given entry, with its assemblies and without its chain clusters
     * @param entryId the entry id
     * @return the entry, or null if it isn't in the db
     */
    public Entry getEntry(String entryId) {
        Document doc = pdbInfoCollection.find(Filters.eq(ENTRY_ID_FIELD, entryId))
                .projection(new Document("_id", 0).append(CHAIN_CLUSTERS_FIELD, 0))
                .first();
        if (doc == null) {
            return null;
        }
        PdbInfoDB pdbInfo = ConfigurableMapper.getMapper().convertValue(doc, PdbInfoDB.class);
        new PDBInfoDAOMongo(mongoDb).readAssemblies(pdbInfo);
        return new Entry(pdbInfo, getSourceKey(doc), getReleaseDate(doc));
    }
}
