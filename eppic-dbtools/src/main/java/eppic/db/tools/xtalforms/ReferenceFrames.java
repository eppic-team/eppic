package eppic.db.tools.xtalforms;

import org.biojava.nbio.alignment.Alignments;
import org.biojava.nbio.alignment.Alignments.PairwiseSequenceAlignerType;
import org.biojava.nbio.alignment.SimpleGapPenalty;
import org.biojava.nbio.core.alignment.matrices.SubstitutionMatrixHelper;
import org.biojava.nbio.core.alignment.template.AlignedSequence;
import org.biojava.nbio.core.alignment.template.SequencePair;
import org.biojava.nbio.core.alignment.template.SubstitutionMatrix;
import org.biojava.nbio.core.exceptions.CompoundNotFoundException;
import org.biojava.nbio.core.sequence.ProteinSequence;
import org.biojava.nbio.core.sequence.compound.AminoAcidCompound;
import org.biojava.nbio.core.sequence.compound.AminoAcidCompoundSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A common coordinate frame for the residues of the entities of each sequence identity group, so
 * that contacts of different entries can be compared.
 * <p>
 * Each group gets a hub sequence, the most common sequence among its entities, and each other
 * distinct sequence is aligned to it (Smith-Waterman, BLOSUM62): residues are compared by the hub
 * position they align to. Residues that don't align to the hub (insertions, overhangs outside the
 * local alignment) have no position.
 * <p>
 * The Data API also has alignments of the group members to a reference, but they are not a common
 * frame: e.g. 2 hemoglobin alpha chains that differ in 1 residue (2dn3, 1rvw) are aligned to
 * different parts of the reference, which presumably has 2 globin-like copies.
 */
public class ReferenceFrames {

    private static final Logger logger = LoggerFactory.getLogger(ReferenceFrames.class);

    /**
     * Position that a residue maps to when it doesn't align to the hub
     */
    public static final int UNMAPPED = -1;

    static final int GAP_OPEN = 10;
    static final int GAP_EXTEND = 1;
    private static final SubstitutionMatrix<AminoAcidCompound> MATRIX = SubstitutionMatrixHelper.getBlosum62();

    /**
     * per group, the hub sequence
     */
    private final Map<String, String> hubs;
    /**
     * per group and sequence, the hub position (1-based) of each residue (index 1-based, 0 unused)
     */
    private final Map<String, Map<String, int[]>> mappings;

    private ReferenceFrames(Map<String, String> hubs, Map<String, Map<String, int[]>> mappings) {
        this.hubs = hubs;
        this.mappings = mappings;
    }

    /**
     * Builds the frames of all the groups of the given entities
     * @param entityGroups the entities, of any groups. The frame of each group is made from those given
     * @return the frames
     */
    public static ReferenceFrames build(Collection<EntityGroup> entityGroups) {
        Map<String, Map<String, Integer>> sequenceCounts = new HashMap<>();
        for (EntityGroup g : entityGroups) {
            if (g.sequence() == null || g.sequence().isEmpty()) continue;
            sequenceCounts.computeIfAbsent(g.groupId(), k -> new HashMap<>()).merge(g.sequence(), 1, Integer::sum);
        }
        Map<String, String> hubs = new HashMap<>();
        for (Map.Entry<String, Map<String, Integer>> e : sequenceCounts.entrySet()) {
            hubs.put(e.getKey(), chooseHub(e.getValue()));
        }

        // all distinct (group, sequence) pairs aligned to their hub, in parallel
        Map<String, Map<String, int[]>> mappings = new ConcurrentHashMap<>();
        sequenceCounts.entrySet().parallelStream().forEach(e -> {
            String hub = hubs.get(e.getKey());
            Map<String, int[]> groupMappings = new HashMap<>();
            for (String seq : e.getValue().keySet()) {
                groupMappings.put(seq, seq.equals(hub) ? identity(seq.length()) : align(seq, hub));
            }
            mappings.put(e.getKey(), groupMappings);
        });
        int numSeqs = sequenceCounts.values().stream().mapToInt(Map::size).sum();
        logger.info("Built the reference frames of {} groups, aligning {} distinct sequences to their hubs", hubs.size(), numSeqs);
        return new ReferenceFrames(hubs, mappings);
    }

    /**
     * @return the hub sequence of the group, null if there is no frame for it
     */
    public String getHub(String groupId) {
        return hubs.get(groupId);
    }

    /**
     * @param group an entity in a group, which must have been given to {@link #build(Collection)}
     * @return the hub position of each residue of the entity, by 1-based SEQRES index (seq_id),
     * with index 0 unused, or null if the entity's group has no frame
     */
    public int[] getMapping(EntityGroup group) {
        Map<String, int[]> groupMappings = mappings.get(group.groupId());
        return groupMappings == null ? null : groupMappings.get(group.sequence());
    }

    /**
     * @param mapping a mapping from {@link #getMapping(EntityGroup)}
     * @param seqId a 1-based SEQRES index
     * @return the hub position, or {@link #UNMAPPED}
     */
    public static int toHub(int[] mapping, int seqId) {
        return seqId >= 1 && seqId < mapping.length ? mapping[seqId] : UNMAPPED;
    }

    /**
     * The most common sequence, then the longest, then the first alphabetically, so that it doesn't
     * depend on the order of the input
     */
    static String chooseHub(Map<String, Integer> counts) {
        return counts.entrySet().stream()
                .min(Comparator.<Map.Entry<String, Integer>>comparingInt(e -> -e.getValue())
                        .thenComparingInt(e -> -e.getKey().length())
                        .thenComparing(Map.Entry::getKey))
                .orElseThrow().getKey();
    }

    static int[] identity(int length) {
        int[] mapping = new int[length + 1];
        for (int i = 0; i <= length; i++) mapping[i] = i;
        mapping[0] = UNMAPPED;
        return mapping;
    }

    /**
     * Aligns a sequence to the hub
     * @return the hub position of each residue of the sequence (1-based, index 0 unused)
     */
    static int[] align(String seq, String hub) {
        int[] mapping = new int[seq.length() + 1];
        Arrays.fill(mapping, UNMAPPED);
        ProteinSequence s;
        ProteinSequence h;
        try {
            s = toProteinSequence(seq);
            h = toProteinSequence(hub);
        } catch (CompoundNotFoundException e) {
            logger.warn("Could not read a sequence to align it, none of its residues will be comparable: {}", e.getMessage());
            return mapping;
        }
        SequencePair<ProteinSequence, AminoAcidCompound> pair = Alignments.getPairwiseAlignment(
                s, h, PairwiseSequenceAlignerType.LOCAL, new SimpleGapPenalty(GAP_OPEN, GAP_EXTEND), MATRIX);
        AlignedSequence<ProteinSequence, AminoAcidCompound> sa = pair.getQuery();
        AlignedSequence<ProteinSequence, AminoAcidCompound> ha = pair.getTarget();
        for (int col = 1; col <= pair.getLength(); col++) {
            if (!sa.isGap(col) && !ha.isGap(col)) {
                mapping[sa.getSequenceIndexAt(col)] = ha.getSequenceIndexAt(col);
            }
        }
        return mapping;
    }

    /**
     * Letters that are not amino acids are read as X, so that residue indices are kept
     */
    private static ProteinSequence toProteinSequence(String seq) throws CompoundNotFoundException {
        AminoAcidCompoundSet compoundSet = AminoAcidCompoundSet.getAminoAcidCompoundSet();
        StringBuilder sb = new StringBuilder(seq.length());
        for (int i = 0; i < seq.length(); i++) {
            String c = String.valueOf(Character.toUpperCase(seq.charAt(i)));
            sb.append(compoundSet.getCompoundForString(c) == null ? "X" : c);
        }
        return new ProteinSequence(sb.toString());
    }

    /**
     * @return the number of groups with a frame
     */
    public int size() {
        return hubs.size();
    }

    /**
     * @return all entity groups in the given map, flattened
     */
    public static List<EntityGroup> flatten(Map<String, List<EntityGroup>> entityGroups) {
        return entityGroups.values().stream().flatMap(List::stream).toList();
    }
}
