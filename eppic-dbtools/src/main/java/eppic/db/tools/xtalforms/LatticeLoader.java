package eppic.db.tools.xtalforms;

import com.mongodb.client.MongoDatabase;
import eppic.db.dao.DaoException;
import eppic.db.dao.InterfaceContactsDAO;
import eppic.db.dao.PDBInfoDAO;
import eppic.db.dao.mongo.InterfaceContactsDAOMongo;
import eppic.db.dao.mongo.PDBInfoDAOMongo;
import eppic.model.db.PdbInfoDB;
import jakarta.persistence.NoResultException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Puts together what the clustering needs: the entries from the eppic db, and the sequence
 * identity groups of their entities from an {@link EntityGroupSource}.
 */
public class LatticeLoader {

    private static final Logger logger = LoggerFactory.getLogger(LatticeLoader.class);

    private final PDBInfoDAO pdbInfoDao;
    private final InterfaceContactsDAO contactsDao;
    private final EntityGroupSource groupSource;
    private final int level;
    private Set<String> entryIdsWithContacts;

    public LatticeLoader(MongoDatabase mongoDb, EntityGroupSource groupSource, int level) {
        this(new PDBInfoDAOMongo(mongoDb), new InterfaceContactsDAOMongo(mongoDb), groupSource, level);
    }

    public LatticeLoader(PDBInfoDAO pdbInfoDao, InterfaceContactsDAO contactsDao, EntityGroupSource groupSource, int level) {
        this.pdbInfoDao = pdbInfoDao;
        this.contactsDao = contactsDao;
        this.groupSource = groupSource;
        this.level = level;
    }

    public int getLevel() {
        return level;
    }

    /**
     * The entries that can be clustered: those with contacts in the db. An entry without them is
     * either one without interfaces, which has nothing to compare, or one computed before the
     * contacts were stored, which can't be compared until it is computed again.
     * @return the ids of the entries in the db with contacts
     */
    public Set<String> getEntryIdsWithContacts() throws DaoException {
        if (entryIdsWithContacts == null) {
            entryIdsWithContacts = new HashSet<>(contactsDao.getEntryIds());
        }
        return entryIdsWithContacts;
    }

    /**
     * @return the entity groups of the given entries
     */
    public Map<String, List<EntityGroup>> getEntityGroups(Collection<String> entryIds) throws IOException {
        return groupSource.getEntityGroups(entryIds, level);
    }

    /**
     * @param entityGroups the entity groups of entries
     * @return the entries with an entity in each sequence identity group, per group id (groups of
     * entities with the exact same sequence, see {@link EntityGroup#exactSequence()}, are not included)
     */
    public static Map<String, Set<String>> getEntriesPerGroup(Map<String, List<EntityGroup>> entityGroups) {
        Map<String, Set<String>> entries = new TreeMap<>();
        for (List<EntityGroup> groups : entityGroups.values()) {
            for (EntityGroup g : groups) {
                if (g.exactSequence()) continue;
                entries.computeIfAbsent(g.groupId(), k -> new TreeSet<>()).add(g.entryId());
            }
        }
        return entries;
    }

    /**
     * @param groupId a group
     * @return the entries of the group that are in the db with contacts
     */
    public Set<String> getGroupEntriesWithContacts(String groupId) throws IOException, DaoException {
        Set<String> entries = new TreeSet<>(groupSource.getGroupEntries(groupId));
        entries.retainAll(getEntryIdsWithContacts());
        return entries;
    }

    /**
     * Loads entries from the db, with the reference frames made from their own entities
     * @param entityGroups the entity groups of the entries to load
     * @return the lattices of the entries, without those that are not in the db or have no contacts
     */
    public List<LatticeEntry> load(Map<String, List<EntityGroup>> entityGroups) throws DaoException {
        return load(entityGroups, ReferenceFrames.build(ReferenceFrames.flatten(entityGroups)));
    }

    /**
     * Loads entries from the db
     * @param entityGroups the entity groups of the entries to load
     * @param frames the reference frames, which must include the groups of the entries' entities
     * @return the lattices of the entries, without those that are not in the db or have no contacts
     */
    public List<LatticeEntry> load(Map<String, List<EntityGroup>> entityGroups, ReferenceFrames frames) throws DaoException {
        List<LatticeEntry> entries = new ArrayList<>();
        for (Map.Entry<String, List<EntityGroup>> e : new TreeMap<>(entityGroups).entrySet()) {
            LatticeEntry entry = load(e.getKey(), e.getValue(), frames);
            if (entry != null) {
                entries.add(entry);
            }
        }
        return entries;
    }

    /**
     * Loads an entry from the db
     * @return the lattice, or null if the entry is not in the db or has no contacts
     */
    public LatticeEntry load(String entryId, List<EntityGroup> entityGroups, ReferenceFrames frames) throws DaoException {
        PdbInfoDB pdbInfo;
        try {
            pdbInfo = pdbInfoDao.getPDBInfo(entryId, false);
        } catch (NoResultException e) {
            logger.warn("Entry {} is not in the db", entryId);
            return null;
        }
        return LatticeEntry.create(pdbInfo, contactsDao.getInterfContacts(entryId), entityGroups, frames);
    }
}
