package eppic.db.tools.xtalforms;

import eppic.model.db.ChainClusterDB;
import eppic.model.db.InterfaceClusterDB;
import eppic.model.db.InterfaceContactsDB;
import eppic.model.db.InterfaceDB;
import eppic.model.db.PdbInfoDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The lattice of an entry, as its interface clusters, ready to be compared to the lattices of
 * other entries. See {@link LatticeInterface}.
 */
public final class LatticeEntry {

    private static final Logger logger = LoggerFactory.getLogger(LatticeEntry.class);

    private final String entryId;
    private final List<LatticeInterface> interfaces;
    private final Set<String> groups;
    private final Date releaseDate;
    private final double resolution;

    public LatticeEntry(String entryId, List<LatticeInterface> interfaces, Set<String> groups) {
        this(entryId, interfaces, groups, null, Double.NaN);
    }

    /**
     * @param releaseDate the release date of the entry, null if not known
     * @param resolution the resolution of the entry, NaN if not known
     */
    public LatticeEntry(String entryId, List<LatticeInterface> interfaces, Set<String> groups, Date releaseDate, double resolution) {
        this.entryId = entryId;
        this.releaseDate = releaseDate;
        this.resolution = resolution;
        List<LatticeInterface> sorted = new ArrayList<>(interfaces);
        sorted.sort(Comparator.comparingInt(LatticeInterface::getInterfaceClusterId));
        this.interfaces = Collections.unmodifiableList(sorted);
        this.groups = Collections.unmodifiableSet(new TreeSet<>(groups));
    }

    public String getEntryId() {
        return entryId;
    }

    /**
     * @return all the interface clusters, sorted by id
     */
    public List<LatticeInterface> getInterfaces() {
        return interfaces;
    }

    /**
     * @param minArea the minimum area
     * @return the interface clusters with area above the given one, sorted by id
     */
    public List<LatticeInterface> getInterfaces(double minArea) {
        return interfaces.stream().filter(i -> i.getArea() > minArea).toList();
    }

    /**
     * @return the sequence identity groups of the entities of the entry
     */
    public Set<String> getGroups() {
        return groups;
    }

    /**
     * @return the release date of the entry, null if not known
     */
    public Date getReleaseDate() {
        return releaseDate;
    }

    /**
     * @return the resolution of the entry, NaN if not known
     */
    public double getResolution() {
        return resolution;
    }

    @Override
    public String toString() {
        return entryId;
    }

    /**
     * Makes the lattice of an entry from its data in the db and the sequence identity groups of its entities.
     * @param pdbInfo the entry, without assemblies is enough
     * @param contacts the contacts of the representative interfaces of the entry
     * @param entityGroups the groups of the entities of the entry, from the same level
     * @param frames the reference frames of the groups, which must include those of the entry's entities
     * @return the lattice, or null if there are no contacts for the entry (e.g. loaded before they were stored)
     */
    public static LatticeEntry create(PdbInfoDB pdbInfo, List<InterfaceContactsDB> contacts, List<EntityGroup> entityGroups,
                                      ReferenceFrames frames) {
        String entryId = pdbInfo.getEntryId();
        if (contacts.isEmpty() && !pdbInfo.getInterfaceClusters().isEmpty()) {
            logger.warn("Entry {} has interfaces but no contacts stored. Skipping it", entryId);
            return null;
        }
        Map<String, EntityGroup> chainGroups = getChainGroups(pdbInfo, entityGroups);
        Map<Integer, InterfaceContactsDB> contactsPerCluster = new HashMap<>();
        for (InterfaceContactsDB c : contacts) {
            contactsPerCluster.put(c.getInterfaceClusterId(), c);
        }

        List<LatticeInterface> interfaces = new ArrayList<>();
        for (InterfaceClusterDB cluster : pdbInfo.getInterfaceClusters()) {
            InterfaceContactsDB clusterContacts = contactsPerCluster.get(cluster.getClusterId());
            InterfaceDB rep = clusterContacts == null ? null : cluster.getInterfaces().stream()
                    .filter(i -> i.getInterfaceId() == clusterContacts.getInterfaceId()).findFirst().orElse(null);
            if (rep == null) {
                logger.warn("No contacts for the representative of interface cluster {} of entry {}. It won't match any other",
                        cluster.getClusterId(), entryId);
                interfaces.add(new LatticeInterface(entryId, cluster.getClusterId(), 0, cluster.getAvgArea(), null, null, new int[0][], 0));
                continue;
            }
            interfaces.add(createInterface(entryId, cluster, rep, clusterContacts,
                    chainGroups.get(rep.getChain1()), chainGroups.get(rep.getChain2()), frames));
        }
        Set<String> groups = new TreeSet<>();
        entityGroups.forEach(g -> groups.add(g.groupId()));
        // eppic uses 0 and other non-positive values for unknown resolutions
        double resolution = pdbInfo.getResolution() > 0 ? pdbInfo.getResolution() : Double.NaN;
        return new LatticeEntry(entryId, interfaces, groups, pdbInfo.getReleaseDate(), resolution);
    }

    private static LatticeInterface createInterface(String entryId, InterfaceClusterDB cluster, InterfaceDB rep,
                                                    InterfaceContactsDB contacts, EntityGroup group1, EntityGroup group2,
                                                    ReferenceFrames frames) {
        int[][] pairs = contacts.getContactPairs();
        int[] mapping1 = group1 == null ? null : frames.getMapping(group1);
        int[] mapping2 = group2 == null ? null : frames.getMapping(group2);
        if (mapping1 == null || mapping2 == null) {
            return new LatticeInterface(entryId, cluster.getClusterId(), rep.getInterfaceId(), cluster.getAvgArea(),
                    null, null, new int[0][], pairs.length);
        }
        List<int[]> mapped = new ArrayList<>();
        for (int[] pair : pairs) {
            int ref1 = ReferenceFrames.toHub(mapping1, pair[0]);
            int ref2 = ReferenceFrames.toHub(mapping2, pair[1]);
            if (ref1 != ReferenceFrames.UNMAPPED && ref2 != ReferenceFrames.UNMAPPED) {
                mapped.add(new int[] {ref1, ref2});
            }
        }
        return new LatticeInterface(entryId, cluster.getClusterId(), rep.getInterfaceId(), cluster.getAvgArea(),
                group1.groupId(), group2.groupId(), mapped.toArray(new int[0][]), pairs.length);
    }

    /**
     * The group of each chain, by the author chain ids that EPPIC uses. Chains that are not in the
     * deposited entry (e.g. made by EPPIC from NCS operators) get the group of the representative
     * chain of their chain cluster.
     */
    private static Map<String, EntityGroup> getChainGroups(PdbInfoDB pdbInfo, List<EntityGroup> entityGroups) {
        Map<String, EntityGroup> chainGroups = new HashMap<>();
        for (EntityGroup g : entityGroups) {
            for (String chain : g.authChainIds()) {
                chainGroups.put(chain, g);
            }
        }
        for (ChainClusterDB cc : pdbInfo.getChainClusters()) {
            EntityGroup repGroup = chainGroups.get(cc.getRepChain());
            if (repGroup == null || cc.getMemberChains() == null) continue;
            for (String chain : cc.getMemberChains().split(",")) {
                chainGroups.putIfAbsent(chain.trim(), repGroup);
            }
        }
        return chainGroups;
    }
}
