package eppic.db.tools.xtalforms;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * Writes the clustering to the {@link CrystalFormMemberDB} and {@link GlobalInterfaceClusterMemberDB}
 * collections.
 * <p>
 * Group ids change between PDB releases, so the results of a run can't be merged with those of
 * another one by group. When clustering all entries, everything at the level and grouping is replaced
 * at the start. When clustering only some sets, the documents of those sets are replaced, which is only
 * consistent if the db has results from the same PDB release. Results of the 2 groupings (see
 * {@link Grouping}) are kept apart by their grouping field, so both can be in the db.
 */
public class MongoClusteringWriter implements ClusteringWriter {

    private static final Logger logger = LoggerFactory.getLogger(MongoClusteringWriter.class);

    static final String LEVEL_FIELD = "level";
    static final String GROUPING_FIELD = "grouping";
    static final String GROUP_ID_FIELD = "groupId";

    private final MongoCollection<Document> crystalForms;
    private final MongoCollection<Document> interfaceClusters;
    private final int level;
    private final Grouping grouping;

    /**
     * @param mongoDb the db
     * @param level the identity level that will be written
     * @param grouping the grouping that will be written
     * @param replaceAll true to remove all documents of the level and grouping before writing anything
     * (all sets are going to be written), false to replace only the sets written
     */
    public MongoClusteringWriter(MongoDatabase mongoDb, int level, Grouping grouping, boolean replaceAll) {
        this.level = level;
        this.grouping = grouping;
        for (Class<?> modelClass : List.of(CrystalFormMemberDB.class, GlobalInterfaceClusterMemberDB.class)) {
            MongoUtils.createIndices(mongoDb, modelClass);
        }
        crystalForms = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(CrystalFormMemberDB.class).name());
        interfaceClusters = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(GlobalInterfaceClusterMemberDB.class).name());
        if (replaceAll) {
            Document query = new Document(LEVEL_FIELD, level).append(GROUPING_FIELD, grouping.label());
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

    private static void insert(MongoCollection<Document> collection, List<?> records) {
        if (!records.isEmpty()) {
            collection.insertMany(records.stream().map(MongoUtils::convertValueToDocument).toList());
        }
    }
}
