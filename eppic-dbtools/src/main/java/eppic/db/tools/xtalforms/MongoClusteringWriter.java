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
 * another one by group. When clustering all groups, everything at the level is replaced at the
 * start. When clustering only some, the documents of those groups are replaced, which is only
 * consistent if the db has results from the same PDB release.
 */
public class MongoClusteringWriter implements ClusteringWriter {

    private static final Logger logger = LoggerFactory.getLogger(MongoClusteringWriter.class);

    static final String LEVEL_FIELD = "level";
    static final String GROUP_ID_FIELD = "groupId";

    private final MongoCollection<Document> crystalForms;
    private final MongoCollection<Document> interfaceClusters;
    private final int level;

    /**
     * @param mongoDb the db
     * @param level the identity level that will be written
     * @param replaceLevel true to remove all documents of the level before writing anything (all
     * groups are going to be written), false to replace only the groups written
     */
    public MongoClusteringWriter(MongoDatabase mongoDb, int level, boolean replaceLevel) {
        this.level = level;
        for (Class<?> modelClass : List.of(CrystalFormMemberDB.class, GlobalInterfaceClusterMemberDB.class)) {
            MongoUtils.createIndices(mongoDb, modelClass);
        }
        crystalForms = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(CrystalFormMemberDB.class).name());
        interfaceClusters = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(GlobalInterfaceClusterMemberDB.class).name());
        if (replaceLevel) {
            Document query = new Document(LEVEL_FIELD, level);
            long removed = crystalForms.deleteMany(query).getDeletedCount() + interfaceClusters.deleteMany(query).getDeletedCount();
            logger.info("Removed {} documents of previous clusterings at level {}", removed, level);
        }
    }

    @Override
    public void write(GroupClustering clustering) {
        if (clustering.getLevel() != level) {
            throw new IllegalArgumentException("Writer for level " + level + " can't write level " + clustering.getLevel());
        }
        Document query = new Document(LEVEL_FIELD, level).append(GROUP_ID_FIELD, clustering.getGroupId());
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
