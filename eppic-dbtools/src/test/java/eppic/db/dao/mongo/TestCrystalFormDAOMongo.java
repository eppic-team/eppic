package eppic.db.dao.mongo;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import eppic.db.dao.CrystalFormDAO;
import eppic.db.dao.DaoException;
import eppic.db.tools.xtalforms.CrystalFormClusterer;
import eppic.db.tools.xtalforms.GroupClustering;
import eppic.db.tools.xtalforms.Grouping;
import eppic.db.tools.xtalforms.LatticeEntry;
import eppic.db.tools.xtalforms.LatticeInterface;
import eppic.db.tools.xtalforms.MongoClusteringWriter;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/**
 * Reading what MongoClusteringWriter writes. Against a real MongoDB, like TestEntryDAOMongo: runs only if
 * env variable EPPIC_TEST_MONGO_URI is set
 */
public class TestCrystalFormDAOMongo {

    private MongoClient mongoClient;
    private MongoDatabase mongoDb;

    @Before
    public void setUp() {
        String uri = System.getenv(TestEntryDAOMongo.MONGO_URI_ENV_VAR);
        assumeTrue("Needs a MongoDB, with its URI in env variable " + TestEntryDAOMongo.MONGO_URI_ENV_VAR, uri != null && !uri.isBlank());
        mongoClient = MongoClients.create(uri);
        mongoDb = mongoClient.getDatabase("eppic_test_" + System.nanoTime());
    }

    @After
    public void tearDown() {
        if (mongoClient != null) {
            mongoDb.drop();
            mongoClient.close();
        }
    }

    @Test
    public void testNothingClustered() throws DaoException {
        CrystalFormDAO dao = new CrystalFormDAOMongo(mongoDb);
        assertNull(dao.getRun(50, "composition"));
        assertTrue(dao.getCrystalForms("1abc", 50, "composition").isEmpty());
        assertTrue(dao.getInterfaceClusters("1abc", 50, "composition").isEmpty());
        assertTrue(dao.getSetMembers(50, "composition", "1_50").isEmpty());
    }

    @Test
    public void testRead() throws DaoException {
        CrystalFormClusterer clusterer = new CrystalFormClusterer();
        MongoClusteringWriter writer = new MongoClusteringWriter(mongoDb, 50, Grouping.COMPOSITION, true, true);
        GroupClustering g1 = clusterer.cluster(50, Grouping.COMPOSITION, "1_50",
                List.of(entry("1abc", 1, 2), entry("2abc", 1, 2), entry("3abc", 1, 3)));
        writer.write(g1);
        writer.write(clusterer.cluster(50, Grouping.COMPOSITION, "2_50", List.of(entry("4abc", 1))));
        CrystalFormClusteringRunDB run = new CrystalFormClusteringRunDB();
        run.setLevel(50);
        run.setGrouping("composition");
        run.setRunDate(new Date(1_800_000_000_000L));
        run.setNumEntries(4);
        writer.writeRun(run);

        CrystalFormDAO dao = new CrystalFormDAOMongo(mongoDb);
        CrystalFormClusteringRunDB readRun = dao.getRun(50, "composition");
        assertEquals(4, readRun.getNumEntries());
        assertEquals(run.getRunDate(), readRun.getRunDate());
        assertNull(dao.getRun(50, "entity"));

        List<CrystalFormMemberDB> own = dao.getCrystalForms("3abc", 50, "composition");
        assertEquals(1, own.size());
        assertEquals("1_50", own.get(0).getGroupId());
        assertEquals(2, own.get(0).getCrystalFormId());

        List<CrystalFormMemberDB> set = dao.getSetMembers(50, "composition", "1_50");
        assertEquals(List.of("1abc", "2abc", "3abc"), set.stream().map(CrystalFormMemberDB::getEntryId).toList());
        assertEquals(List.of(1, 1, 2), set.stream().map(CrystalFormMemberDB::getCrystalFormId).toList());

        List<GlobalInterfaceClusterMemberDB> interfaces = dao.getInterfaceClusters("1abc", 50, "composition");
        assertEquals(List.of(1, 2), interfaces.stream().map(GlobalInterfaceClusterMemberDB::getInterfaceClusterId).toList());
        // kind 1 is in all 3 entries, in 2 crystal forms
        GlobalInterfaceClusterMemberDB kind1 = interfaces.get(0);
        assertEquals(2, kind1.getNumCrystalForms());
        List<GlobalInterfaceClusterMemberDB> members = dao.getGlobalInterfaceClusterMembers(50, "composition", "1_50",
                kind1.getGlobalInterfaceClusterId());
        assertEquals(List.of("1abc", "2abc", "3abc"), members.stream().map(GlobalInterfaceClusterMemberDB::getEntryId).toList());
    }

    static LatticeEntry entry(String entryId, int... kinds) {
        List<LatticeInterface> interfaces = new ArrayList<>();
        for (int i = 0; i < kinds.length; i++) {
            int[][] pairs = new int[10][];
            for (int k = 0; k < 10; k++) pairs[k] = new int[] {kinds[i] * 100 + k, kinds[i] * 100 + 50 + k};
            interfaces.add(new LatticeInterface(entryId, i + 1, i + 1, 1000 - i, "g", "g", pairs, pairs.length));
        }
        return new LatticeEntry(entryId, interfaces, Set.of("g"));
    }
}
