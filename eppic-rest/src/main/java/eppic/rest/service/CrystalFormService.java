package eppic.rest.service;

import com.mongodb.client.MongoDatabase;
import eppic.db.dao.CrystalFormDAO;
import eppic.db.dao.DaoException;
import eppic.db.dao.mongo.CrystalFormDAOMongo;
import eppic.db.mongoutils.MongoUtils;
import eppic.db.tools.xtalforms.DataApiEntityGroupSource;
import eppic.db.tools.xtalforms.Grouping;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import eppic.model.dto.EntryCrystalForms;
import eppic.model.dto.EntryInterfaceClusters;
import eppic.rest.commons.EppicRestProperties;
import jakarta.persistence.NoResultException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The crystal form clustering of the precomputed PDB entries (see eppic.db.tools.ClusterCrystalForms),
 * always looked up by entry: group ids change between PDB releases.
 */
@Service
public class CrystalFormService {

    public static final int DEFAULT_LEVEL = 50;
    public static final String DEFAULT_GROUPING = "composition";

    private final CrystalFormDAO dao;

    @Autowired
    public CrystalFormService(EppicRestProperties eppicRestProperties) {
        this(new CrystalFormDAOMongo(MongoUtils.getMongoDatabase(eppicRestProperties.getDbName(), eppicRestProperties.getMongoUri(),
                MongoUtils.MONGO_USER_ENV_VAR, MongoUtils.MONGO_PASSWORD_ENV_VAR)));
    }

    public CrystalFormService(CrystalFormDAO dao) {
        this.dao = dao;
    }

    /**
     * @return the metadata of the clustering at the level and grouping
     * @throws NoResultException if there is no complete clustering for them
     * @throws IllegalArgumentException if the level or grouping are not valid
     */
    public CrystalFormClusteringRunDB getRun(int level, String grouping) throws DaoException {
        check(level, grouping);
        CrystalFormClusteringRunDB run = dao.getRun(level, grouping);
        if (run == null) {
            throw new NoResultException("No crystal form clustering at level " + level + " by " + grouping);
        }
        return run;
    }

    /**
     * @return the crystal forms of the entry
     * @throws NoResultException if there is no clustering, or the entry is not in it
     */
    public EntryCrystalForms getEntryCrystalForms(String entryId, int level, String grouping) throws DaoException {
        CrystalFormClusteringRunDB run = getRun(level, grouping);
        String id = entryId.toLowerCase(Locale.ROOT);
        List<EntryCrystalForms.CrystalFormSet> sets = new ArrayList<>();
        for (CrystalFormMemberDB own : getClusteredEntry(id, level, grouping)) {
            List<CrystalFormMemberDB> setMembers = dao.getSetMembers(level, grouping, own.getGroupId());
            Map<Integer, List<CrystalFormMemberDB>> byCrystalForm = new TreeMap<>();
            for (CrystalFormMemberDB m : setMembers) {
                byCrystalForm.computeIfAbsent(m.getCrystalFormId(), k -> new ArrayList<>()).add(m);
            }
            List<EntryCrystalForms.CrystalFormSummary> summaries = new ArrayList<>();
            byCrystalForm.forEach((cfId, members) -> summaries.add(new EntryCrystalForms.CrystalFormSummary(
                    cfId, members.size(), members.get(0).getRepresentativeEntryId())));
            List<CrystalFormMemberDB> ownCrystalForm = new ArrayList<>(byCrystalForm.getOrDefault(own.getCrystalFormId(), List.of()));
            ownCrystalForm.sort(Comparator.comparingDouble(CrystalFormMemberDB::getLatticeOverlapToRepresentative).reversed()
                    .thenComparing(m -> !m.getEntryId().equals(m.getRepresentativeEntryId()))
                    .thenComparing(CrystalFormMemberDB::getEntryId));
            sets.add(new EntryCrystalForms.CrystalFormSet(own.getGroupId(), setMembers.size(), own.getCrystalFormId(),
                    summaries, ownCrystalForm));
        }
        return new EntryCrystalForms(id, run, sets);
    }

    /**
     * @return the global interface clusters of the interface clusters of the entry
     * @throws NoResultException if there is no clustering, or the entry is not in it
     */
    public EntryInterfaceClusters getEntryInterfaceClusters(String entryId, int level, String grouping) throws DaoException {
        CrystalFormClusteringRunDB run = getRun(level, grouping);
        String id = entryId.toLowerCase(Locale.ROOT);
        getClusteredEntry(id, level, grouping);
        // an entry can be clustered without interfaces above the minimum area: then the list is empty
        return new EntryInterfaceClusters(id, run, dao.getInterfaceClusters(id, level, grouping));
    }

    /**
     * @return the members of the global interface cluster(s) of an interface cluster of the entry: one
     * by composition, or one per set the entry is in by entity
     * @throws NoResultException if there is no clustering, or the interface cluster is not in it
     */
    public List<GlobalInterfaceClusterMemberDB> getGlobalInterfaceClusterMembers(String entryId, int interfaceClusterId,
                                                                                int level, String grouping) throws DaoException {
        getRun(level, grouping);
        String id = entryId.toLowerCase(Locale.ROOT);
        List<GlobalInterfaceClusterMemberDB> members = new ArrayList<>();
        for (GlobalInterfaceClusterMemberDB own : dao.getInterfaceClusters(id, level, grouping)) {
            if (own.getInterfaceClusterId() == interfaceClusterId) {
                members.addAll(dao.getGlobalInterfaceClusterMembers(level, grouping, own.getGroupId(), own.getGlobalInterfaceClusterId()));
            }
        }
        if (members.isEmpty()) {
            throw new NoResultException("Interface cluster " + interfaceClusterId + " of entry " + id
                    + " is not in the crystal form clustering at level " + level + " by " + grouping
                    + " (the entry was not clustered, or the interface is below the minimum area)");
        }
        return members;
    }

    private List<CrystalFormMemberDB> getClusteredEntry(String entryId, int level, String grouping) throws DaoException {
        List<CrystalFormMemberDB> own = dao.getCrystalForms(entryId, level, grouping);
        if (own.isEmpty()) {
            throw new NoResultException("Entry " + entryId + " is not in the crystal form clustering at level " + level
                    + " by " + grouping + ": only crystallographic entries computed since contacts are stored are");
        }
        return own;
    }

    private static void check(int level, String grouping) {
        if (!DataApiEntityGroupSource.LEVELS.contains(level)) {
            throw new IllegalArgumentException("Level must be one of " + new TreeSet<>(DataApiEntityGroupSource.LEVELS));
        }
        if (Arrays.stream(Grouping.values()).noneMatch(g -> g.label().equals(grouping))) {
            throw new IllegalArgumentException("Grouping must be one of "
                    + Arrays.stream(Grouping.values()).map(Grouping::label).toList());
        }
    }
}
