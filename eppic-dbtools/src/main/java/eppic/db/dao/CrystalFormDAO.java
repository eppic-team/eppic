package eppic.db.dao;

import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;

import java.util.List;

/**
 * DAO for reading the crystal form clustering, as written by ClusterCrystalForms: the
 * {@link CrystalFormMemberDB}, {@link GlobalInterfaceClusterMemberDB} and
 * {@link CrystalFormClusteringRunDB} collections. All of it is per identity level and grouping
 * ("composition" or "entity").
 * <p>
 * Group ids change between PDB releases, so lookups start from entry ids, which don't.
 */
public interface CrystalFormDAO {

	/**
	 * @return the metadata of the clustering at the level and grouping, null if there is no
	 * complete one
	 */
	CrystalFormClusteringRunDB getRun(int level, String grouping) throws DaoException;

	/**
	 * @return the crystal forms of the entry: one per set it is in (by composition, one at most), empty
	 * if the entry wasn't clustered
	 */
	List<CrystalFormMemberDB> getCrystalForms(String entryId, int level, String grouping) throws DaoException;

	/**
	 * @return all the entries of a set with their crystal forms, sorted by crystal form id then entry id
	 */
	List<CrystalFormMemberDB> getSetMembers(int level, String grouping, String groupId) throws DaoException;

	/**
	 * @return the global interface clusters of the interface clusters of the entry, in every set it is
	 * in, sorted by interface cluster id
	 */
	List<GlobalInterfaceClusterMemberDB> getInterfaceClusters(String entryId, int level, String grouping) throws DaoException;

	/**
	 * @return the members of a global interface cluster of a set, sorted by entry id then interface cluster id
	 */
	List<GlobalInterfaceClusterMemberDB> getGlobalInterfaceClusterMembers(int level, String grouping, String groupId,
																		 int globalInterfaceClusterId) throws DaoException;
}
