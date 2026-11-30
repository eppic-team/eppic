package eppic.db.dao;

import eppic.db.loaders.EntryData;
import eppic.model.db.InterfaceResidueFeaturesDB;
import eppic.model.db.PdbInfoDB;

import java.util.List;

/**
 * DAO for writing and removing entries as a whole: an entry is its {@link PdbInfoDB}, with
 * everything that hangs from it, its {@link InterfaceResidueFeaturesDB}s and its
 * {@link eppic.model.db.InterfaceContactsDB}s. These are several
 * documents in the db, in several collections, but they are only ever written and removed
 * together, through here.
 * <p>
 * For reading see {@link PDBInfoDAO}, {@link InterfaceResidueFeaturesDAO} and {@link InterfaceContactsDAO}.
 */
public interface EntryDAO {

	/**
	 * Writes the given entry, replacing whatever the db has for its entry id. Either all of the
	 * entry is written or none of it is.
	 * @param pdbInfo the entry
	 * @param interfResFeatures the residue features of the interfaces of the entry
	 * @throws DaoException if the entry could not be written
	 */
	default void write(PdbInfoDB pdbInfo, List<InterfaceResidueFeaturesDB> interfResFeatures) throws DaoException {
		write(new EntryData(pdbInfo, interfResFeatures));
	}

	/**
	 * Writes the given entry, replacing whatever the db has for its entry id. Either all of the
	 * entry is written or none of it is.
	 * @param entry the entry, with its interface residue features and, if available, the
	 * contacts of its representative interfaces
	 * @throws DaoException if the entry could not be written
	 */
	void write(EntryData entry) throws DaoException;

	/**
	 * Inserts the given entries, none of which must be in the db. This is the fast way of
	 * loading many entries into a db that does not have them. If it fails some of the entries
	 * can have been inserted, but none of them partially.
	 * @param entries the entries
	 * @throws DaoException if not all entries could be inserted
	 */
	void insertAll(List<EntryData> entries) throws DaoException;

	/**
	 * Removes all the data of the given entry
	 * @param entryId the identifier of the entry
	 * @return true if the entry was in the db, false if it was not
	 * @throws DaoException if the entry could not be removed
	 */
	boolean remove(String entryId) throws DaoException;
}
