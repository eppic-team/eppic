package eppic.db.tools.xtalforms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Gets the sequence identity groups of entities from the RCSB PDB Data API: the group
 * memberships and sequences with GraphQL, in batches of entries, and the members of a group from
 * the REST endpoint of the group.
 */
public class DataApiEntityGroupSource implements EntityGroupSource {

    private static final Logger logger = LoggerFactory.getLogger(DataApiEntityGroupSource.class);

    public static final String DEFAULT_BASE_URL = "https://data.rcsb.org";
    /**
     * The identity levels that the Data API has groups for
     */
    public static final Set<Integer> LEVELS = Set.of(30, 50, 70, 90, 95, 100);

    private static final String SEQUENCE_IDENTITY = "sequence_identity";
    private static final int BATCH_SIZE = 100;
    private static final int MAX_ATTEMPTS = 4;
    private static final String QUERY = "{entries(entry_ids:%s){rcsb_id polymer_entities{"
            + "rcsb_polymer_entity_container_identifiers{entity_id auth_asym_ids} "
            + "entity_poly{pdbx_seq_one_letter_code_can} "
            + "rcsb_polymer_entity_group_membership{group_id aggregation_method similarity_cutoff}}}}";

    private final String baseUrl;
    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public DataApiEntityGroupSource() {
        this(DEFAULT_BASE_URL);
    }

    public DataApiEntityGroupSource(String baseUrl) {
        this.baseUrl = baseUrl;
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
    }

    @Override
    public Map<String, List<EntityGroup>> getEntityGroups(Collection<String> entryIds, int level) throws IOException {
        checkLevel(level);
        List<String> ids = entryIds.stream().map(id -> id.toUpperCase(Locale.ROOT)).distinct().sorted().toList();
        Map<String, List<EntityGroup>> groups = new HashMap<>();
        for (int i = 0; i < ids.size(); i += BATCH_SIZE) {
            List<String> batch = ids.subList(i, Math.min(i + BATCH_SIZE, ids.size()));
            ObjectNode body = mapper.createObjectNode();
            body.put("query", String.format(QUERY, mapper.writeValueAsString(batch)));
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + "/graphql"))
                    .timeout(Duration.ofMinutes(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            JsonNode response = send(request);
            if (response.has("errors")) {
                throw new IOException("Data API errors for entries " + batch + ": " + response.get("errors"));
            }
            groups.putAll(parseEntries(response.path("data").path("entries"), level));
            if (ids.size() > BATCH_SIZE) {
                logger.info("Got the entity groups of {}/{} entries", Math.min(i + BATCH_SIZE, ids.size()), ids.size());
            }
        }
        return groups;
    }

    @Override
    public Set<String> getGroupEntries(String groupId) throws IOException {
        String path = "/rest/v1/core/polymer_entity_groups/" + URLEncoder.encode(groupId, StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path)).timeout(Duration.ofMinutes(2)).GET().build();
        JsonNode response = send(request);
        Set<String> entries = new TreeSet<>();
        for (JsonNode member : response.path("rcsb_group_container_identifiers").path("group_member_ids")) {
            String entityId = member.asText();
            if (isComputedModel(entityId)) continue;
            entries.add(entityId.substring(0, entityId.lastIndexOf('_')).toLowerCase(Locale.ROOT));
        }
        return entries;
    }

    /**
     * Parses the entries of a GraphQL response
     * @param entries the array of entries in the response
     * @param level the identity level of the groups to take
     * @return the entity groups per lower case entry id
     */
    static Map<String, List<EntityGroup>> parseEntries(JsonNode entries, int level) {
        Map<String, List<EntityGroup>> groups = new HashMap<>();
        for (JsonNode entry : entries) {
            String entryId = entry.path("rcsb_id").asText().toLowerCase(Locale.ROOT);
            List<EntityGroup> entityGroups = new ArrayList<>();
            for (JsonNode entity : entry.path("polymer_entities")) {
                JsonNode ids = entity.path("rcsb_polymer_entity_container_identifiers");
                List<String> chains = new ArrayList<>();
                ids.path("auth_asym_ids").forEach(c -> chains.add(c.asText()));
                String sequence = entity.path("entity_poly").path("pdbx_seq_one_letter_code_can").asText("");
                String entityId = ids.path("entity_id").asText();
                EntityGroup group = null;
                for (JsonNode membership : entity.path("rcsb_polymer_entity_group_membership")) {
                    if (SEQUENCE_IDENTITY.equals(membership.path("aggregation_method").asText())
                            && membership.path("similarity_cutoff").asDouble() == level) {
                        group = new EntityGroup(entryId, entityId, List.copyOf(chains), membership.path("group_id").asText(), sequence);
                    }
                }
                // e.g. short peptides and nucleic acids are in no group: they are comparable by exact sequence
                if (group == null && !sequence.isEmpty()) {
                    group = EntityGroup.ofExactSequence(entryId, entityId, List.copyOf(chains), sequence);
                }
                if (group != null) {
                    entityGroups.add(group);
                }
            }
            groups.put(entryId, entityGroups);
        }
        return groups;
    }

    /**
     * Computed structure models (e.g. AF_AFP12345F1_1, MA_...) are members of groups too
     */
    static boolean isComputedModel(String entityId) {
        return entityId.startsWith("AF_") || entityId.startsWith("MA_");
    }

    private JsonNode send(HttpRequest request) throws IOException {
        IOException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (attempt > 1) {
                long waitMs = 2000L << (attempt - 2);
                logger.warn("Request to {} failed ({}), retrying in {} s", request.uri(), last.getMessage(), waitMs / 1000);
                sleep(waitMs);
            }
            HttpResponse<String> response;
            try {
                response = client.send(request, HttpResponse.BodyHandlers.ofString());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            } catch (IOException e) {
                last = e;
                continue;
            }
            if (response.statusCode() == 200) {
                return mapper.readTree(response.body());
            }
            last = new IOException("HTTP " + response.statusCode() + " from " + request.uri());
            // not worth retrying a client error, other than being throttled
            if (response.statusCode() < 500 && response.statusCode() != 429) {
                throw last;
            }
        }
        throw last;
    }

    private static void sleep(long ms) throws IOException {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    private static void checkLevel(int level) {
        if (!LEVELS.contains(level)) {
            throw new IllegalArgumentException("No sequence identity groups at " + level + "%. Available: " + new TreeSet<>(LEVELS));
        }
    }
}
