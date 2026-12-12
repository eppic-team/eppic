package eppic.db.dao.mongo;

import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Sorts;
import eppic.db.dao.CrystalFormDAO;
import eppic.db.dao.DaoException;
import eppic.db.mongoutils.ConfigurableMapper;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.bson.Document;
import org.bson.conversions.Bson;

import java.util.ArrayList;
import java.util.List;

import static com.mongodb.client.model.Projections.excludeId;

/**
 * Reads the crystal form clustering from MongoDB. A collection that doesn't exist (nothing was
 * clustered yet) reads as empty.
 */
public class CrystalFormDAOMongo implements CrystalFormDAO {

    private static final String ENTRY_ID = "entryId";
    private static final String LEVEL = "level";
    private static final String GROUPING = "grouping";
    private static final String GROUP_ID = "groupId";

    private final MongoDatabase mongoDb;
    private final String crystalForms;
    private final String interfaceClusters;
    private final String runs;

    public CrystalFormDAOMongo(MongoDatabase mongoDb) {
        this.mongoDb = mongoDb;
        crystalForms = MongoUtils.getTableMetadataFromJpa(CrystalFormMemberDB.class).name();
        interfaceClusters = MongoUtils.getTableMetadataFromJpa(GlobalInterfaceClusterMemberDB.class).name();
        runs = MongoUtils.getTableMetadataFromJpa(CrystalFormClusteringRunDB.class).name();
    }

    @Override
    public CrystalFormClusteringRunDB getRun(int level, String grouping) throws DaoException {
        List<CrystalFormClusteringRunDB> found = find(runs, levelAndGrouping(level, grouping), null, CrystalFormClusteringRunDB.class);
        return found.isEmpty() ? null : found.get(0);
    }

    @Override
    public List<CrystalFormMemberDB> getCrystalForms(String entryId, int level, String grouping) throws DaoException {
        return find(crystalForms, levelAndGrouping(level, grouping).append(ENTRY_ID, entryId),
                Sorts.ascending(GROUP_ID), CrystalFormMemberDB.class);
    }

    @Override
    public List<CrystalFormMemberDB> getSetMembers(int level, String grouping, String groupId) throws DaoException {
        return find(crystalForms, levelAndGrouping(level, grouping).append(GROUP_ID, groupId),
                Sorts.ascending("crystalFormId", ENTRY_ID), CrystalFormMemberDB.class);
    }

    @Override
    public List<GlobalInterfaceClusterMemberDB> getInterfaceClusters(String entryId, int level, String grouping) throws DaoException {
        return find(interfaceClusters, levelAndGrouping(level, grouping).append(ENTRY_ID, entryId),
                Sorts.ascending("interfaceClusterId", GROUP_ID), GlobalInterfaceClusterMemberDB.class);
    }

    @Override
    public List<GlobalInterfaceClusterMemberDB> getGlobalInterfaceClusterMembers(int level, String grouping, String groupId,
                                                                                int globalInterfaceClusterId) throws DaoException {
        return find(interfaceClusters, levelAndGrouping(level, grouping).append(GROUP_ID, groupId)
                        .append("globalInterfaceClusterId", globalInterfaceClusterId),
                Sorts.ascending(ENTRY_ID, "interfaceClusterId"), GlobalInterfaceClusterMemberDB.class);
    }

    private static Document levelAndGrouping(int level, String grouping) {
        return new Document(LEVEL, level).append(GROUPING, grouping);
    }

    private <T> List<T> find(String collection, Document query, Bson sort, Class<T> modelClass) throws DaoException {
        try {
            var cursor = mongoDb.getCollection(collection).find(query).projection(excludeId());
            if (sort != null) cursor = cursor.sort(sort);
            return cursor.map(doc -> ConfigurableMapper.getMapper().convertValue(doc, modelClass)).into(new ArrayList<>());
        } catch (Exception e) {
            throw new DaoException(e);
        }
    }
}
