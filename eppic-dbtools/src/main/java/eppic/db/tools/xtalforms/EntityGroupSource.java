package eppic.db.tools.xtalforms;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where the sequence identity groups of entities come from
 */
public interface EntityGroupSource {

    /**
     * @param entryIds PDB ids, any case
     * @param level the sequence identity level in percent, one of those the source has groups for
     * @return per entry id (lower case), the group of each of its polymer entities that has
     * one at the level. Entries unknown to the source are missing from the map.
     */
    Map<String, List<EntityGroup>> getEntityGroups(Collection<String> entryIds, int level) throws IOException;

    /**
     * @param groupId a group id, as in {@link EntityGroup#groupId()}
     * @return the PDB ids (lower case) of the experimental entries with an entity in the group
     */
    Set<String> getGroupEntries(String groupId) throws IOException;
}
