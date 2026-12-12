package eppic.db.dao.mongo;

import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.Sorts;
import eppic.db.dao.DaoException;
import eppic.db.dao.InterfaceContactsDAO;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.InterfaceContactsDB;
import org.bson.Document;
import org.bson.types.Binary;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the documents that {@link EntryDAOMongo} writes for {@link InterfaceContactsDB}. They are
 * mapped by hand rather than with the object mapper because of the packed contacts, which are
 * BSON binary in the db.
 */
public class InterfaceContactsDAOMongo implements InterfaceContactsDAO {

    static final String INTERFACE_ID_FIELD = "interfaceId";
    static final String INTERFACE_CLUSTER_ID_FIELD = "interfaceClusterId";

    private final MongoCollection<Document> collection;

    public InterfaceContactsDAOMongo(MongoDatabase mongoDb) {
        this.collection = mongoDb.getCollection(MongoUtils.getTableMetadataFromJpa(InterfaceContactsDB.class).name());
    }

    @Override
    public List<InterfaceContactsDB> getInterfContacts(String entryId) throws DaoException {
        try {
            List<InterfaceContactsDB> list = new ArrayList<>();
            for (Document doc : collection.find(new Document(EntryDAOMongo.ENTRY_ID_FIELD, entryId))
                    .sort(Sorts.ascending(INTERFACE_ID_FIELD))) {
                list.add(fromDocument(doc));
            }
            return list;
        } catch (Exception e) {
            throw new DaoException(e);
        }
    }

    @Override
    public InterfaceContactsDB getInterfContacts(String entryId, int interfaceId) throws DaoException {
        try {
            Document doc = collection.find(new Document(EntryDAOMongo.ENTRY_ID_FIELD, entryId)
                    .append(INTERFACE_ID_FIELD, interfaceId)).first();
            return doc == null ? null : fromDocument(doc);
        } catch (Exception e) {
            throw new DaoException(e);
        }
    }

    @Override
    public List<String> getEntryIds() throws DaoException {
        try {
            // covered by the entryId-interfId index
            return collection.distinct(EntryDAOMongo.ENTRY_ID_FIELD, String.class).into(new ArrayList<>());
        } catch (Exception e) {
            throw new DaoException(e);
        }
    }

    static InterfaceContactsDB fromDocument(Document doc) {
        InterfaceContactsDB contacts = new InterfaceContactsDB();
        contacts.setEntryId(doc.getString(EntryDAOMongo.ENTRY_ID_FIELD));
        contacts.setInterfaceId(doc.getInteger(INTERFACE_ID_FIELD, 0));
        contacts.setInterfaceClusterId(doc.getInteger(INTERFACE_CLUSTER_ID_FIELD, 0));
        Binary packed = doc.get(EntryDAOMongo.CONTACTS_FIELD, Binary.class);
        contacts.setContacts(packed == null ? null : packed.getData());
        return contacts;
    }
}
