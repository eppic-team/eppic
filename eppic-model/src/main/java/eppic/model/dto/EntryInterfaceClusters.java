package eppic.model.dto;

import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;

import java.util.List;

/**
 * How the interface clusters of an entry recur across the crystal forms of its set(s): for each,
 * its global interface cluster, in how many crystal forms it is and its representative. The
 * members of a global interface cluster are retrieved separately, as there can be thousands.
 *
 * @param entryId the entry
 * @param run the clustering that this comes from
 * @param interfaceClusters one per interface cluster of the entry above the minimum area of the run
 * and set it is in, sorted by interface cluster id
 */
public record EntryInterfaceClusters(String entryId, CrystalFormClusteringRunDB run,
                                     List<GlobalInterfaceClusterMemberDB> interfaceClusters) {}
