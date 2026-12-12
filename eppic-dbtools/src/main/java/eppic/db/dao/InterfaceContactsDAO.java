package eppic.db.dao;

import eppic.model.db.InterfaceContactsDB;

import java.util.List;

/**
 * DAO for reading the contacts of the representative interfaces of entries. They are written
 * with the rest of their entry, through {@link EntryDAO}.
 */
public interface InterfaceContactsDAO {

	/**
	 * Retrieves the contacts of all representative interfaces of an entry
	 * @param entryId the entry identifier
	 * @return the contacts, one per interface cluster, sorted by interface id. Empty if the
	 * entry is not in the db or has no contacts stored
	 * @throws DaoException if the contacts could not be read
	 */
	List<InterfaceContactsDB> getInterfContacts(String entryId) throws DaoException;

	/**
	 * Retrieves the contacts of a representative interface
	 * @param entryId the entry identifier
	 * @param interfaceId the interface id
	 * @return the contacts, or null if there are none for the interface (not in the db, or not
	 * the representative of its cluster)
	 * @throws DaoException if the contacts could not be read
	 */
	InterfaceContactsDB getInterfContacts(String entryId, int interfaceId) throws DaoException;

	/**
	 * Retrieves the ids of the entries that have contacts stored
	 * @return the entry ids
	 * @throws DaoException if they could not be read
	 */
	List<String> getEntryIds() throws DaoException;
}
