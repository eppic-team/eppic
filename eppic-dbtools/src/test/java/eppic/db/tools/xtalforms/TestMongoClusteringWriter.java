package eppic.db.tools.xtalforms;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import org.bson.Document;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

import static eppic.db.tools.xtalforms.TestCrystalFormClusterer.entry;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/**
 * Against a real MongoDB, like TestEntryDAOMongo: runs only if env variable EPPIC_TEST_MONGO_URI is set
 */
public class TestMongoClusteringWriter {

    private MongoClient mongoClient;
    private MongoDatabase mongoDb;

    @Before
    public void setUp() {
        String uri = System.getenv("EPPIC_TEST_MONGO_URI");
        assumeTrue("Needs a MongoDB, with its URI in env variable EPPIC_TEST_MONGO_URI", uri != null && !uri.isBlank());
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
    public void testWriteAndReplace() {
        CrystalFormClusterer clusterer = new CrystalFormClusterer();
        GroupClustering g1 = clusterer.cluster(50, Grouping.COMPOSITION, "1_50", List.of(entry("1abc", 1, 2), entry("2abc", 1, 2), entry("3abc", 3)));
        GroupClustering g2 = clusterer.cluster(50, Grouping.COMPOSITION, "2_50", List.of(entry("4abc", 1)));

        MongoClusteringWriter writer = new MongoClusteringWriter(mongoDb, 50, Grouping.COMPOSITION, true);
        writer.write(g1);
        writer.write(g2);
        assertTrue(MongoUtils.hasExpectedIndices(mongoDb, CrystalFormMemberDB.class));
        assertTrue(MongoUtils.hasExpectedIndices(mongoDb, GlobalInterfaceClusterMemberDB.class));
        assertEquals(4, count("CrystalFormMember", new Document()));
        assertEquals(6, count("GlobalInterfaceClusterMember", new Document()));

        Document doc = mongoDb.getCollection("CrystalFormMember").find(new Document("entryId", "3abc")).first();
        assertEquals("1_50", doc.getString("groupId"));
        assertEquals(50, (int) doc.getInteger("level"));
        assertEquals(2, (int) doc.getInteger("crystalFormId"));
        assertEquals(3, (int) doc.getInteger("numEntriesInGroup"));
        doc = mongoDb.getCollection("GlobalInterfaceClusterMember").find(new Document("entryId", "2abc").append("interfaceClusterId", 2)).first();
        assertEquals(2, (int) doc.getInteger("globalInterfaceClusterId"));
        assertEquals(1, (int) doc.getInteger("crystalFormId"));

        // rewriting a group replaces its documents only
        GroupClustering g1Again = clusterer.cluster(50, Grouping.COMPOSITION, "1_50", List.of(entry("1abc", 1, 2)));
        new MongoClusteringWriter(mongoDb, 50, Grouping.COMPOSITION, false).write(g1Again);
        assertEquals(1, count("CrystalFormMember", new Document("groupId", "1_50")));
        assertEquals(1, count("CrystalFormMember", new Document("groupId", "2_50")));

        // another level, or another grouping, is untouched by a run that replaces all at a level and grouping
        new MongoClusteringWriter(mongoDb, 90, Grouping.COMPOSITION, true).write(clusterer.cluster(90, Grouping.COMPOSITION, "7_90", List.of(entry("1abc", 1))));
        new MongoClusteringWriter(mongoDb, 50, Grouping.ENTITY, true).write(clusterer.cluster(50, Grouping.ENTITY, "1_50", List.of(entry("1abc", 1))));
        assertEquals("entity", mongoDb.getCollection("CrystalFormMember").find(new Document("level", 50).append("grouping", "entity")).first().getString("grouping"));
        MongoClusteringWriter replacing = new MongoClusteringWriter(mongoDb, 50, Grouping.COMPOSITION, true);
        assertEquals(0, count("CrystalFormMember", new Document("level", 50).append("grouping", "composition")));
        assertEquals(1, count("CrystalFormMember", new Document("level", 50).append("grouping", "entity")));
        assertEquals(1, count("CrystalFormMember", new Document("level", 90)));
        try {
            replacing.write(clusterer.cluster(90, Grouping.COMPOSITION, "7_90", List.of(entry("1abc", 1))));
            fail("A writer must only write its level");
        } catch (IllegalArgumentException e) {
            // expected
        }
        try {
            replacing.write(clusterer.cluster(50, Grouping.ENTITY, "1_50", List.of(entry("1abc", 1))));
            fail("A writer must only write its grouping");
        } catch (IllegalArgumentException e) {
            // expected
        }
    }

    private long count(String collection, Document query) {
        return mongoDb.getCollection(collection).countDocuments(query);
    }
}
