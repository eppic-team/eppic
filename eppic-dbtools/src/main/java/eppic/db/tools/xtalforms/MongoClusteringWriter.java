package eppic.db.tools.xtalforms;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Writes the clustering to the {@link CrystalFormMemberDB} and {@link GlobalInterfaceClusterMemberDB}
 * collections, and the metadata of complete runs to {@link CrystalFormClusteringRunDB}.
 * <p>
 * Group ids change between PDB releases, so the results of a run can't be merged with those of
 * another one by group. When clustering all entries, everything at the level and grouping is replaced
 * at the start. When clustering only some sets, the documents of those sets are replaced, which is only
 * consistent if the db has results from the same PDB release. Results of the 2 groupings (see
 * {@link Grouping}) are kept apart by their grouping field, so both can be in the db.
 * <p>
 * For reloading everything, e.g. every week as group ids change, the collections can instead be
 * dropped at the start: much faster than removing millions of documents.
 */
public class MongoClusteringWriter implements ClusteringWriter {

    private static final Logger logger = LoggerFactory.getLogger(MongoClusteringWriter.class);

    static final String LEVEL_FIELD = "level";
    static final String GROUPING_FIELD = "grouping";
    static final String GROUP_ID_FIELD = "groupId";

    private final MongoCollection<Document> crystalForms;
    private final MongoCollection<Document> interfaceClusters;
    private final MongoCollection<Document> runs;
    private final int level;
    private final Grouping grouping;

    /**
     * @param mongoDb the db
     * @param level the identity level that will be written
     * @param grouping the grouping that will be written
     * @param replaceAll true to remove all documents of the level and grouping before writing anything
     * (all sets are going to be written), false to replace only the sets written
     * @param dropAll true to drop the collections before writing anything, all levels and groupings:
     * for reloading everything (implies replaceAll)
     */
    public MongoClusteringWriter(MongoDatabase mongoDb, int level, Grouping grouping, boolean replaceAll, boolean dropAll) {
        this.level = level;
        this.grouping = grouping;
        List<Class<?>> modelClasses = List.of(CrystalFormMemberDB.class, GlobalInterfaceClusterMemberDB.class, CrystalFormClusteringRunDB.class);
        if (dropAll) {
            for (Class<?> modelClass : modelClasses) {
                MongoUtils.dropCollection(mongoDb, modelClass);
            }
            logger.info("Dropped the collections of previous clusterings");
        }
        for (Class<?> modelClass : modelClasses) {
            MongoUtils.createIndices(mongoDb, modelClass);
        }
        crystalForms = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(CrystalFormMemberDB.class).name());
        interfaceClusters = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(GlobalInterfaceClusterMemberDB.class).name());
        runs = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(CrystalFormClusteringRunDB.class).name());
        if (replaceAll && !dropAll) {
            // the run first: without it the results of the level and grouping are known to be incomplete
            Document query = new Document(LEVEL_FIELD, level).append(GROUPING_FIELD, grouping.label());
            runs.deleteMany(query);
            long removed = crystalForms.deleteMany(query).getDeletedCount() + interfaceClusters.deleteMany(query).getDeletedCount();
            logger.info("Removed {} documents of previous clusterings at level {} by {}", removed, level, grouping.label());
        }
    }

    @Override
    public void write(GroupClustering clustering) {
        if (clustering.getLevel() != level || clustering.getGrouping() != grouping) {
            throw new IllegalArgumentException("Writer for level " + level + " by " + grouping.label() + " can't write level "
                    + clustering.getLevel() + " by " + clustering.getGrouping().label());
        }
        Document query = new Document(LEVEL_FIELD, level).append(GROUPING_FIELD, grouping.label())
                .append(GROUP_ID_FIELD, clustering.getGroupId());
        crystalForms.deleteMany(query);
        interfaceClusters.deleteMany(query);
        insert(crystalForms, ClusteringWriter.toCrystalFormMembers(clustering));
        insert(interfaceClusters, ClusteringWriter.toInterfaceClusterMembers(clustering));
    }

    @Override
    public void writeRun(CrystalFormClusteringRunDB run) {
        Document query = new Document(LEVEL_FIELD, run.getLevel()).append(GROUPING_FIELD, run.getGrouping());
        runs.deleteMany(query);
        runs.insertOne(MongoUtils.convertValueToDocument(run));
    }

    private static void insert(MongoCollection<Document> collection, List<?> records) {
        if (!records.isEmpty()) {
            collection.insertMany(records.stream().map(MongoUtils::convertValueToDocument).toList());
        }
    }
}
