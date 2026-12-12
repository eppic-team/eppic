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
 * above the cutoff, so that it needs no matrix of all pairs of interfaces: sets have tens of thousands.
 * The lattice overlap scores of all pairs of entries are kept (sets have up to a few thousand
 * entries), to find the representative of each crystal form.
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
        // In parallel, keeping the lattice overlap scores of all pairs (for the representatives of the
        // crystal forms) and the pairs of interfaces that match
        float[][] latticeOverlaps = new float[n][n];
        List<Edges> edges = IntStream.range(0, n).parallel().mapToObj(i -> {
            LongStream.Builder entryEdges = LongStream.builder();
            LongStream.Builder interfaceEdges = LongStream.builder();
            for (int j = i; j < n; j++) {
                LatticeComparison comparison = compare(entries.get(i), entries.get(j));
                if (j != i) {
                    double score = comparison.getLatticeOverlapScore();
                    latticeOverlaps[i][j] = (float) score;
                    latticeOverlaps[j][i] = (float) score;
                    if (score > losCutoff) entryEdges.add(pack(i, j));
                }
                for (LatticeInterface[] match : comparison.getMatches()) {
                    interfaceEdges.add(pack(interfaceIndex.get(match[0]), interfaceIndex.get(match[1])));
                }
            }
            return new Edges(entryEdges.build().toArray(), interfaceEdges.build().toArray());
        }).toList();

        UnionFind entrySets = new UnionFind(n);
        UnionFind interfaceSets = new UnionFind(interfaces.size());
        // the number of other interfaces that each interface matches
        int[] matches = new int[interfaces.size()];
        for (Edges e : edges) {
            for (long edge : e.entries) entrySets.union(first(edge), second(edge));
            for (long edge : e.interfaces) {
                interfaceSets.union(first(edge), second(edge));
                if (first(edge) != second(edge)) {
                    matches[first(edge)]++;
                    matches[second(edge)]++;
                }
            }
        }

        List<List<Integer>> cfMembers = components(entrySets, n);
        cfMembers.sort(Comparator.<List<Integer>>comparingInt(c -> -c.size())
                .thenComparing(c -> entries.get(c.get(0)).getEntryId()));
        List<CrystalForm> crystalForms = new ArrayList<>();
        Map<String, Integer> cfIds = new HashMap<>();
        for (List<Integer> members : cfMembers) {
            // the representative: the highest average lattice overlap to the other members, and among
            // equals the best resolution (members are in order of entry id, the last tie break)
            int rep = members.get(0);
            double bestSum = -1;
            for (int m : members) {
                double sum = 0;
                for (int k : members) sum += latticeOverlaps[m][k];
                if (sum > bestSum + 1e-6 || (Math.abs(sum - bestSum) <= 1e-6 && betterResolution(entries.get(m), entries.get(rep)))) {
                    bestSum = Math.max(sum, bestSum);
                    rep = m;
                }
            }
            double[] scores = new double[members.size()];
            for (int k = 0; k < members.size(); k++) {
                scores[k] = members.get(k) == rep ? 1 : latticeOverlaps[members.get(k)][rep];
            }
            CrystalForm cf = new CrystalForm(crystalForms.size() + 1, members.stream().map(entries::get).toList(),
                    entries.get(rep), scores);
            crystalForms.add(cf);
            cf.members().forEach(m -> cfIds.put(m.getEntryId(), cf.id()));
        }

        List<GlobalInterfaceCluster> unsorted = new ArrayList<>();
        for (List<Integer> members : components(interfaceSets, interfaces.size())) {
            Set<Integer> cfs = new HashSet<>();
            members.forEach(m -> cfs.add(cfIds.get(interfaces.get(m).getEntryId())));
            // the representative: the one that matches the most others
            int rep = members.get(0);
            for (int m : members) {
                if (matches[m] > matches[rep]) rep = m;
            }
            LatticeInterface repInterface = interfaces.get(rep);
            double[] scores = new double[members.size()];
            for (int k = 0; k < members.size(); k++) {
                scores[k] = members.get(k) == rep ? 1 : repInterface.getContactOverlapScore(interfaces.get(members.get(k)));
            }
            unsorted.add(new GlobalInterfaceCluster(0, members.stream().map(interfaces::get).toList(), cfs.size(),
                    repInterface, scores));
        }
        unsorted.sort(Comparator.comparingInt((GlobalInterfaceCluster c) -> -c.numCrystalForms())
                .thenComparingInt(c -> -c.members().size())
                .thenComparing(c -> c.members().get(0).getEntryId())
                .thenComparingInt(c -> c.members().get(0).getInterfaceClusterId()));
        List<GlobalInterfaceCluster> interfaceClusters = new ArrayList<>();
        for (GlobalInterfaceCluster c : unsorted) {
            interfaceClusters.add(new GlobalInterfaceCluster(interfaceClusters.size() + 1, c.members(), c.numCrystalForms(),
                    c.representative(), c.scoresToRepresentative()));
        }

        return new GroupClustering(level, grouping, groupId, entries, crystalForms, interfaceClusters);
    }

    /**
     * @return the connected components of the items 0..n-1, each with its items in order, in order of
     * their first item
     */
    private static List<List<Integer>> components(UnionFind sets, int n) {
        Map<Integer, List<Integer>> byRoot = new HashMap<>();
        List<List<Integer>> components = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            byRoot.computeIfAbsent(sets.find(i), r -> {
                List<Integer> c = new ArrayList<>();
                components.add(c);
                return c;
            }).add(i);
        }
        return components;
    }

    /**
     * @return true if a has a better (lower) resolution than b. An unknown one is the worst
     */
    private static boolean betterResolution(LatticeEntry a, LatticeEntry b) {
        if (Double.isNaN(a.getResolution())) return false;
        return Double.isNaN(b.getResolution()) || a.getResolution() < b.getResolution();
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
