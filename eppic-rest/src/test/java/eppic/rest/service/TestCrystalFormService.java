package eppic.rest.service;

import eppic.db.dao.CrystalFormDAO;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.CrystalFormMemberDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import eppic.model.dto.EntryCrystalForms;
import eppic.model.dto.EntryInterfaceClusters;
import jakarta.persistence.NoResultException;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.junit.Assert.*;

/**
 * The service on an in-memory DAO
 */
public class TestCrystalFormService {

    /**
     * Records in memory, filtered and sorted as the mongo DAO does
     */
    static class FakeDao implements CrystalFormDAO {
        final List<CrystalFormClusteringRunDB> runs = new ArrayList<>();
        final List<CrystalFormMemberDB> crystalForms = new ArrayList<>();
        final List<GlobalInterfaceClusterMemberDB> interfaces = new ArrayList<>();

        @Override
        public CrystalFormClusteringRunDB getRun(int level, String grouping) {
            return runs.stream().filter(r -> r.getLevel() == level && r.getGrouping().equals(grouping)).findFirst().orElse(null);
        }

        @Override
        public List<CrystalFormMemberDB> getCrystalForms(String entryId, int level, String grouping) {
            return crystalForms.stream().filter(m -> m.getLevel() == level && m.getGrouping().equals(grouping)
                    && m.getEntryId().equals(entryId)).sorted(Comparator.comparing(CrystalFormMemberDB::getGroupId)).toList();
        }

        @Override
        public List<CrystalFormMemberDB> getSetMembers(int level, String grouping, String groupId) {
            return crystalForms.stream().filter(m -> m.getLevel() == level && m.getGrouping().equals(grouping)
                    && m.getGroupId().equals(groupId)).sorted(Comparator.comparingInt(CrystalFormMemberDB::getCrystalFormId)
                    .thenComparing(CrystalFormMemberDB::getEntryId)).toList();
        }

        @Override
        public List<GlobalInterfaceClusterMemberDB> getInterfaceClusters(String entryId, int level, String grouping) {
            return interfaces.stream().filter(m -> m.getLevel() == level && m.getGrouping().equals(grouping)
                    && m.getEntryId().equals(entryId)).toList();
        }

        @Override
        public List<GlobalInterfaceClusterMemberDB> getGlobalInterfaceClusterMembers(int level, String grouping, String groupId,
                                                                                    int globalInterfaceClusterId) {
            return interfaces.stream().filter(m -> m.getLevel() == level && m.getGrouping().equals(grouping)
                    && m.getGroupId().equals(groupId) && m.getGlobalInterfaceClusterId() == globalInterfaceClusterId).toList();
        }
    }

    @Test
    public void testNothingClustered() {
        CrystalFormService service = new CrystalFormService(new FakeDao());
        assertThrows(NoResultException.class, () -> service.getRun(50, "composition"));
        assertThrows(NoResultException.class, () -> service.getEntryCrystalForms("1abc", 50, "composition"));
        assertThrows(NoResultException.class, () -> service.getEntryInterfaceClusters("1abc", 50, "composition"));
    }

    @Test
    public void testInvalidParameters() {
        CrystalFormService service = new CrystalFormService(new FakeDao());
        assertThrows(IllegalArgumentException.class, () -> service.getRun(40, "composition"));
        assertThrows(IllegalArgumentException.class, () -> service.getRun(50, "cluster"));
    }

    @Test
    public void testEntryCrystalForms() throws Exception {
        FakeDao dao = new FakeDao();
        dao.runs.add(run(50, "composition"));
        // set a+b: 1abc (representative), 2abc and 3abc in crystal form 1, 4abc in 2
        dao.crystalForms.add(cf("2abc", "a+b", 1, "1abc", 0.9));
        dao.crystalForms.add(cf("1abc", "a+b", 1, "1abc", 1));
        dao.crystalForms.add(cf("3abc", "a+b", 1, "1abc", 0.95));
        dao.crystalForms.add(cf("4abc", "a+b", 2, "4abc", 1));
        dao.crystalForms.add(cf("5abc", "a", 1, "5abc", 1));
        CrystalFormService service = new CrystalFormService(dao);

        EntryCrystalForms result = service.getEntryCrystalForms("2ABC", 50, "composition");
        assertEquals("2abc", result.entryId());
        assertNotNull(result.run());
        assertEquals(1, result.sets().size());
        EntryCrystalForms.CrystalFormSet set = result.sets().get(0);
        assertEquals("a+b", set.groupId());
        assertEquals(4, set.numEntries());
        assertEquals(1, set.crystalFormId());
        assertEquals(List.of(new EntryCrystalForms.CrystalFormSummary(1, 3, "1abc"), new EntryCrystalForms.CrystalFormSummary(2, 1, "4abc")),
                set.crystalForms());
        // the representative first, then by decreasing score
        assertEquals(List.of("1abc", "3abc", "2abc"), set.crystalFormMembers().stream().map(CrystalFormMemberDB::getEntryId).toList());

        assertThrows(NoResultException.class, () -> service.getEntryCrystalForms("9xyz", 50, "composition"));
        // another grouping that wasn't run
        assertThrows(NoResultException.class, () -> service.getEntryCrystalForms("2abc", 50, "entity"));
    }

    @Test
    public void testEntityGroupingHasSeveralSets() throws Exception {
        FakeDao dao = new FakeDao();
        dao.runs.add(run(50, "entity"));
        dao.crystalForms.add(cf("1abc", "a", 1, "1abc", 1, "entity"));
        dao.crystalForms.add(cf("1abc", "b", 1, "1abc", 1, "entity"));
        dao.crystalForms.add(cf("2abc", "a", 2, "2abc", 1, "entity"));
        EntryCrystalForms result = new CrystalFormService(dao).getEntryCrystalForms("1abc", 50, "entity");
        assertEquals(List.of("a", "b"), result.sets().stream().map(EntryCrystalForms.CrystalFormSet::groupId).toList());
        assertEquals(2, result.sets().get(0).numEntries());
    }

    @Test
    public void testInterfaces() throws Exception {
        FakeDao dao = new FakeDao();
        dao.runs.add(run(50, "composition"));
        dao.crystalForms.add(cf("1abc", "a", 1, "1abc", 1));
        dao.crystalForms.add(cf("2abc", "a", 2, "2abc", 1));
        dao.crystalForms.add(cf("3abc", "a", 3, "3abc", 1));
        dao.interfaces.add(ic("1abc", 1, "a", 1));
        dao.interfaces.add(ic("1abc", 2, "a", 2));
        dao.interfaces.add(ic("2abc", 1, "a", 1));
        CrystalFormService service = new CrystalFormService(dao);

        EntryInterfaceClusters result = service.getEntryInterfaceClusters("1abc", 50, "composition");
        assertEquals(2, result.interfaceClusters().size());
        // an entry clustered without interfaces (above the minimum area)
        assertTrue(service.getEntryInterfaceClusters("3abc", 50, "composition").interfaceClusters().isEmpty());
        assertThrows(NoResultException.class, () -> service.getEntryInterfaceClusters("9xyz", 50, "composition"));

        List<GlobalInterfaceClusterMemberDB> members = service.getGlobalInterfaceClusterMembers("1abc", 1, 50, "composition");
        assertEquals(List.of("1abc", "2abc"), members.stream().map(GlobalInterfaceClusterMemberDB::getEntryId).toList());
        assertThrows(NoResultException.class, () -> service.getGlobalInterfaceClusterMembers("1abc", 7, 50, "composition"));
    }

    static CrystalFormClusteringRunDB run(int level, String grouping) {
        CrystalFormClusteringRunDB run = new CrystalFormClusteringRunDB();
        run.setLevel(level);
        run.setGrouping(grouping);
        return run;
    }

    static CrystalFormMemberDB cf(String entryId, String groupId, int cfId, String rep, double score) {
        return cf(entryId, groupId, cfId, rep, score, "composition");
    }

    static CrystalFormMemberDB cf(String entryId, String groupId, int cfId, String rep, double score, String grouping) {
        CrystalFormMemberDB m = new CrystalFormMemberDB();
        m.setEntryId(entryId);
        m.setLevel(50);
        m.setGrouping(grouping);
        m.setGroupId(groupId);
        m.setCrystalFormId(cfId);
        m.setRepresentativeEntryId(rep);
        m.setLatticeOverlapToRepresentative(score);
        return m;
    }

    static GlobalInterfaceClusterMemberDB ic(String entryId, int icId, String groupId, int globalId) {
        GlobalInterfaceClusterMemberDB m = new GlobalInterfaceClusterMemberDB();
        m.setEntryId(entryId);
        m.setInterfaceClusterId(icId);
        m.setLevel(50);
        m.setGrouping("composition");
        m.setGroupId(groupId);
        m.setGlobalInterfaceClusterId(globalId);
        return m;
    }
}
