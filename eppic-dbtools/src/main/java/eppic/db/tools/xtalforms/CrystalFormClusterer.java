package eppic.db.tools.xtalforms;

import eppic.db.tools.xtalforms.GroupClustering.CrystalForm;
import eppic.db.tools.xtalforms.GroupClustering.GlobalInterfaceCluster;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.LongStream;

/**
 * Clusters a set of entries (see {@link Grouping}) into crystal forms, and their interfaces into
 * global interface clusters, by comparing the lattices of all pairs of entries.
 * <p>
 * Both are single linkage clusterings at a cutoff: 2 entries are in the same crystal form if
 * there is a chain of entries between them with lattice overlap score above the cutoff, and the
 * same for interfaces with the contact overlap score. That is the same as cutting a single
 * linkage dendrogram at the cutoff, but done as the connected components of the graph of pairs
 * above the cutoff, so that it needs no matrix of all pairs: groups have thousands of entries
 * and tens of thousands of interfaces.
 */
public class CrystalFormClusterer {

    public static final double DEFAULT_MIN_AREA = 10;
    public static final double DEFAULT_CO_CUTOFF = 0.2;
    public static final double DEFAULT_LOS_CUTOFF = 0.8;

    private final double minArea;
    private final double coCutoff;
    private final double losCutoff;

    public CrystalFormClusterer() {
        this(DEFAULT_MIN_AREA, DEFAULT_CO_CUTOFF, DEFAULT_LOS_CUTOFF);
    }

    /**
     * @param minArea interfaces with area not above this are left out
     * @param coCutoff contact overlap score above which 2 interfaces are the same
     * @param losCutoff lattice overlap score above which 2 entries are in the same crystal form
     */
    public CrystalFormClusterer(double minArea, double coCutoff, double losCutoff) {
        this.minArea = minArea;
        this.coCutoff = coCutoff;
        this.losCutoff = losCutoff;
    }

    public double getMinArea() {
        return minArea;
    }

    public double getCoCutoff() {
        return coCutoff;
    }

    public double getLosCutoff() {
        return losCutoff;
    }

    /**
     * Compares 2 entries
     */
    public LatticeComparison compare(LatticeEntry first, LatticeEntry second) {
        return new LatticeComparison(first, second, minArea, coCutoff);
    }

    /**
     * @param level the sequence identity level of the groups
     * @param grouping how the entries were put together
     * @param groupId the id of the set of entries: a composition or a group
     * @param groupEntries the entries of the set
     * @return the crystal forms and interface clusters
     */
    public GroupClustering cluster(int level, Grouping grouping, String groupId, List<LatticeEntry> groupEntries) {
        List<LatticeEntry> entries = new ArrayList<>(groupEntries);
        entries.sort(Comparator.comparing(LatticeEntry::getEntryId));
        int n = entries.size();

        // all interfaces above the area, indexed across entries
        List<LatticeInterface> interfaces = new ArrayList<>();
        Map<LatticeInterface, Integer> interfaceIndex = new IdentityHashMap<>();
        for (LatticeEntry entry : entries) {
            for (LatticeInterface interf : entry.getInterfaces(minArea)) {
                interfaceIndex.put(interf, interfaces.size());
                interfaces.add(interf);
            }
        }

        // all pairs of entries, each against itself too for the interfaces within an entry.
        // In parallel, keeping only the pairs above the cutoffs
        List<Edges> edges = IntStream.range(0, n).parallel().mapToObj(i -> {
            LongStream.Builder entryEdges = LongStream.builder();
            LongStream.Builder interfaceEdges = LongStream.builder();
            for (int j = i; j < n; j++) {
                LatticeComparison comparison = compare(entries.get(i), entries.get(j));
                if (j != i && comparison.getLatticeOverlapScore() > losCutoff) {
                    entryEdges.add(pack(i, j));
                }
                for (LatticeInterface[] match : comparison.getMatches()) {
                    interfaceEdges.add(pack(interfaceIndex.get(match[0]), interfaceIndex.get(match[1])));
                }
            }
            return new Edges(entryEdges.build().toArray(), interfaceEdges.build().toArray());
        }).toList();

        UnionFind entrySets = new UnionFind(n);
        UnionFind interfaceSets = new UnionFind(interfaces.size());
        for (Edges e : edges) {
            for (long edge : e.entries) entrySets.union(first(edge), second(edge));
            for (long edge : e.interfaces) interfaceSets.union(first(edge), second(edge));
        }

        List<List<LatticeEntry>> cfMembers = components(entrySets, entries);
        cfMembers.sort(Comparator.<List<LatticeEntry>>comparingInt(c -> -c.size())
                .thenComparing(c -> c.get(0).getEntryId()));
        List<CrystalForm> crystalForms = new ArrayList<>();
        Map<String, Integer> cfIds = new HashMap<>();
        for (List<LatticeEntry> members : cfMembers) {
            CrystalForm cf = new CrystalForm(crystalForms.size() + 1, List.copyOf(members));
            crystalForms.add(cf);
            members.forEach(m -> cfIds.put(m.getEntryId(), cf.id()));
        }

        List<List<LatticeInterface>> icMembers = components(interfaceSets, interfaces);
        List<GlobalInterfaceCluster> unsorted = new ArrayList<>();
        for (List<LatticeInterface> members : icMembers) {
            Set<Integer> cfs = new HashSet<>();
            members.forEach(m -> cfs.add(cfIds.get(m.getEntryId())));
            unsorted.add(new GlobalInterfaceCluster(0, List.copyOf(members), cfs.size()));
        }
        unsorted.sort(Comparator.comparingInt((GlobalInterfaceCluster c) -> -c.numCrystalForms())
                .thenComparingInt(c -> -c.members().size())
                .thenComparing(c -> c.members().get(0).getEntryId())
                .thenComparingInt(c -> c.members().get(0).getInterfaceClusterId()));
        List<GlobalInterfaceCluster> interfaceClusters = new ArrayList<>();
        for (GlobalInterfaceCluster c : unsorted) {
            interfaceClusters.add(new GlobalInterfaceCluster(interfaceClusters.size() + 1, c.members(), c.numCrystalForms()));
        }

        return new GroupClustering(level, grouping, groupId, entries, crystalForms, interfaceClusters);
    }

    /**
     * @return the connected components, each in the order of the items, in order of their first item
     */
    private static <T> List<List<T>> components(UnionFind sets, List<T> items) {
        Map<Integer, List<T>> byRoot = new HashMap<>();
        List<List<T>> components = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            List<T> component = byRoot.computeIfAbsent(sets.find(i), r -> {
                List<T> c = new ArrayList<>();
                components.add(c);
                return c;
            });
            component.add(items.get(i));
        }
        return components;
    }

    private static long pack(int a, int b) {
        return ((long) a << 32) | (b & 0xFFFFFFFFL);
    }

    private static int first(long packed) {
        return (int) (packed >>> 32);
    }

    private static int second(long packed) {
        return (int) packed;
    }

    private record Edges(long[] entries, long[] interfaces) {}

    private static final class UnionFind {
        private final int[] parent;

        UnionFind(int n) {
            parent = new int[n];
            for (int i = 0; i < n; i++) parent[i] = i;
        }

        int find(int i) {
            while (parent[i] != i) {
                parent[i] = parent[parent[i]];
                i = parent[i];
            }
            return i;
        }

        void union(int a, int b) {
            int ra = find(a);
            int rb = find(b);
            if (ra != rb) parent[Math.max(ra, rb)] = Math.min(ra, rb);
        }
    }
}
