package eppic.db.tools.xtalforms;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * How entries are put in sets to be clustered, each set all against all.
 */
public enum Grouping {

    /**
     * A set is the entries with the same composition: the same sequence identity groups of their
     * entities (see {@link #compositionOf(List)}). Each entry is in exactly one set.
     */
    COMPOSITION,

    /**
     * A set is the entries with an entity in one sequence identity group, whatever else they
     * contain. An entry with entities in several groups is in several sets.
     */
    ENTITY;

    /**
     * The separator of the group ids in a composition id
     */
    public static final String COMPOSITION_SEPARATOR = "+";

    /**
     * @return the name used in the output, lower case
     */
    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    /**
     * The composition of an entry: the ids of the sequence identity groups of its entities, sorted
     * and joined with {@value #COMPOSITION_SEPARATOR}. Copies don't count (an a2b2 and an ab
     * asymmetric unit have the same composition). Entities in no group, which have a group of their
     * own by exact sequence (e.g. short peptides and nucleic acids), don't count either: otherwise every
     * different peptide or oligonucleotide would split a series into compositions of one entry. Only if
     * the entry has no entity in a group are those used.
     * @param entityGroups the groups of the entities of an entry
     * @return the composition id, empty if the entry has no groups
     */
    public static String compositionOf(List<EntityGroup> entityGroups) {
        Set<String> groups = new TreeSet<>();
        entityGroups.stream().filter(g -> !g.exactSequence()).forEach(g -> groups.add(g.groupId()));
        if (groups.isEmpty()) {
            entityGroups.forEach(g -> groups.add(g.groupId()));
        }
        return String.join(COMPOSITION_SEPARATOR, groups);
    }

    /**
     * Puts the given entries in sets
     * @param entityGroups the groups of the entities of each entry
     * @return the entries of each set, by set id (a composition id or a group id)
     */
    public Map<String, Set<String>> sets(Map<String, List<EntityGroup>> entityGroups) {
        Map<String, Set<String>> sets = new TreeMap<>();
        for (Map.Entry<String, List<EntityGroup>> e : entityGroups.entrySet()) {
            if (this == COMPOSITION) {
                String composition = compositionOf(e.getValue());
                if (!composition.isEmpty()) {
                    sets.computeIfAbsent(composition, k -> new TreeSet<>()).add(e.getKey());
                }
            } else {
                for (EntityGroup g : e.getValue()) {
                    // the groups by exact sequence are not groups to cluster by
                    if (!g.exactSequence()) {
                        sets.computeIfAbsent(g.groupId(), k -> new TreeSet<>()).add(g.entryId());
                    }
                }
            }
        }
        return sets;
    }
}
