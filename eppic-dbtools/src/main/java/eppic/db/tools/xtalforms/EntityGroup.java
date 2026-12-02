package eppic.db.tools.xtalforms;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * The membership of a polymer entity of a PDB entry in a sequence identity group, as given by
 * the RCSB PDB Data API (rcsb_polymer_entity_group_membership, aggregation_method
 * sequence_identity) at one identity level, with the sequence of the entity, which
 * {@link ReferenceFrames} aligns to make residues of different entities in the group comparable.
 * <p>
 * Group ids are not stable across PDB releases (the same entity can be in group 124_50 one week
 * and 123_50 the next), so they must only be used to compare entities within one run.
 *
 * @param entryId the PDB id, lower case, as EPPIC entry ids
 * @param entityId the entity id within the entry
 * @param authChainIds the author chain ids of the entity's chains, which is what EPPIC uses for chains
 * @param groupId the sequence identity group
 * @param sequence the canonical one letter sequence of the entity: its residue i is the one with
 * 1-based SEQRES index (seq_id) i, which is what EPPIC stores in the contacts
 * @param exactSequence true if the entity is in no sequence identity group (e.g. short peptides,
 * nucleic acids) and this is a group of its own, of the entities with exactly the same sequence.
 * It makes their interfaces comparable, but it is not one of the groups to cluster entries by
 */
public record EntityGroup(String entryId, String entityId, List<String> authChainIds, String groupId, String sequence,
                          boolean exactSequence) {

    public EntityGroup(String entryId, String entityId, List<String> authChainIds, String groupId, String sequence) {
        this(entryId, entityId, authChainIds, groupId, sequence, false);
    }

    /**
     * The group of an entity that is in no sequence identity group: the entities with the same sequence
     */
    public static EntityGroup ofExactSequence(String entryId, String entityId, List<String> authChainIds, String sequence) {
        return new EntityGroup(entryId, entityId, authChainIds, exactSequenceGroupId(sequence), sequence, true);
    }

    /**
     * @return a group id for the sequence, the same in any run
     */
    static String exactSequenceGroupId(String sequence) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(sequence.getBytes(StandardCharsets.UTF_8));
            return "seq_" + HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
