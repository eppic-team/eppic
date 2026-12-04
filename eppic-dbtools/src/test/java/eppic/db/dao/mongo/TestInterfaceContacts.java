package eppic.db.dao.mongo;

import com.fasterxml.jackson.core.type.TypeReference;
import eppic.db.mongoutils.ConfigurableMapper;
import eppic.model.db.InterfaceContactsDB;
import org.bson.BsonBinary;
import org.bson.BsonBinarySubType;
import org.bson.BsonDocument;
import org.bson.Document;
import org.bson.codecs.DocumentCodec;
import org.bson.codecs.DecoderContext;
import org.bson.types.Binary;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

/**
 * Tests of how the contacts of interfaces are packed, and how they go to json files and mongo
 * documents and back. None of them need a MongoDB.
 */
public class TestInterfaceContacts {

    @Test
    public void testPackSortsAndRemovesDuplicates() {
        int[][] contacts = {{10, 3}, {2, 50}, {10, 1}, {2, 50}, {300, 7}};
        byte[] packed = InterfaceContactsDB.pack(contacts);
        assertEquals(InterfaceContactsDB.NARROW_WIDTH, packed[0]);
        // 4 unique contacts of 2 indices of 2 bytes, plus the width byte
        assertEquals(1 + 4 * 4, packed.length);
        assertArrayEquals(new int[][] {{2, 50}, {10, 1}, {10, 3}, {300, 7}}, InterfaceContactsDB.unpack(packed));
        // the input is not touched
        assertArrayEquals(new int[] {10, 3}, contacts[0]);
    }

    @Test
    public void testPackLimits() {
        int[][] narrow = {{1, 65535}, {65535, 1}};
        byte[] packed = InterfaceContactsDB.pack(narrow);
        assertEquals(InterfaceContactsDB.NARROW_WIDTH, packed[0]);
        assertArrayEquals(new int[][] {{1, 65535}, {65535, 1}}, InterfaceContactsDB.unpack(packed));

        int[][] wide = {{65536, 2}, {1, 100000}};
        packed = InterfaceContactsDB.pack(wide);
        assertEquals(InterfaceContactsDB.WIDE_WIDTH, packed[0]);
        assertEquals(1 + 2 * 8, packed.length);
        assertArrayEquals(new int[][] {{1, 100000}, {65536, 2}}, InterfaceContactsDB.unpack(packed));
    }

    @Test
    public void testEmpty() {
        byte[] packed = InterfaceContactsDB.pack(new int[0][]);
        assertEquals(1, packed.length);
        assertEquals(0, InterfaceContactsDB.unpack(packed).length);
        assertEquals(0, InterfaceContactsDB.unpack(null).length);
    }

    @Test
    public void testInvalid() {
        for (int[] contact : new int[][] {{0, 1}, {1, -1}, {1, 2, 3}, {1}}) {
            try {
                InterfaceContactsDB.pack(new int[][] {contact});
                fail("Packing an invalid contact should fail");
            } catch (IllegalArgumentException e) {
                // expected
            }
        }
        for (byte[] bytes : new byte[][] {{3, 0, 0, 0, 0, 0, 0}, {2, 0, 1, 0}}) {
            try {
                InterfaceContactsDB.unpack(bytes);
                fail("Unpacking bytes of unexpected format should fail");
            } catch (IllegalArgumentException e) {
                // expected
            }
        }
    }

    /**
     * The serialized files written by the cli with -w, that UploadToDb reads
     */
    @Test
    public void testJsonRoundTrip() throws Exception {
        List<InterfaceContactsDB> contacts = List.of(
                new InterfaceContactsDB("1abc", 1, 1, new int[][] {{5, 6}, {7, 8}}),
                new InterfaceContactsDB("1abc", 3, 2, new int[0][]));
        String json = ConfigurableMapper.getMapper().writeValueAsString(contacts);
        assertFalse("The unpacked pairs must not be serialized", json.contains("contactPairs"));
        List<InterfaceContactsDB> read = ConfigurableMapper.getMapper().readValue(json, new TypeReference<>(){});
        assertEquals(2, read.size());
        assertSame(contacts.get(0), read.get(0));
        assertSame(contacts.get(1), read.get(1));
    }

    /**
     * What goes to mongo, through the BSON encoding and back, without a MongoDB
     */
    @Test
    public void testDocumentRoundTrip() {
        InterfaceContactsDB contacts = new InterfaceContactsDB("1abc", 4, 2, new int[][] {{120, 3}, {5, 6}});
        Document doc = EntryDAOMongo.toDocument(contacts);
        assertTrue(doc.get(EntryDAOMongo.CONTACTS_FIELD) instanceof Binary);

        BsonDocument bson = doc.toBsonDocument();
        BsonBinary binary = bson.getBinary(EntryDAOMongo.CONTACTS_FIELD);
        assertEquals(BsonBinarySubType.BINARY.getValue(), binary.getType());
        assertEquals(1 + 2 * 4, binary.getData().length);

        Document decoded = new DocumentCodec().decode(bson.asBsonReader(), DecoderContext.builder().build());
        assertSame(contacts, InterfaceContactsDAOMongo.fromDocument(decoded));
    }

    static void assertSame(InterfaceContactsDB expected, InterfaceContactsDB actual) {
        assertEquals(expected.getEntryId(), actual.getEntryId());
        assertEquals(expected.getInterfaceId(), actual.getInterfaceId());
        assertEquals(expected.getInterfaceClusterId(), actual.getInterfaceClusterId());
        assertArrayEquals(expected.getContacts(), actual.getContacts());
        assertArrayEquals(expected.getContactPairs(), actual.getContactPairs());
    }
}
