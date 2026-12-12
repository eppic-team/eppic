package eppic.rest.endpoints;

import eppic.db.dao.DaoException;
import eppic.model.db.CrystalFormClusteringRunDB;
import eppic.model.db.GlobalInterfaceClusterMemberDB;
import eppic.model.dto.EntryCrystalForms;
import eppic.model.dto.EntryInterfaceClusters;
import eppic.rest.commons.AppConstants;
import eppic.rest.service.CrystalFormService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * The crystal form clustering of the precomputed PDB entries: which entries share a crystal form,
 * and in how many crystal forms each interface appears. Everything is looked up by PDB id, as
 * the ids of sequence groups change between PDB releases.
 */
@RestController
@RequestMapping(AppConstants.ENDPOINTS_COMMON_PREFIX + "v${build.project_major_version}/crystalForms")
@CrossOrigin
@Tag(name = "Crystal forms service",
        description = "provides the clustering of PDB entries into crystal forms, by the similarity of their " +
                "lattices, and of their interfaces across crystal forms.")
public class CrystalFormResource {

    private static final String LEVEL_DESC = "Sequence identity level of the groups that make entities comparable, one of 30, 50, 70, 90, 95, 100";
    private static final String GROUPING_DESC = "How entries are put in sets to cluster: 'composition' (entries with the same " +
            "sequence groups of their entities) or 'entity' (entries with an entity in a sequence group, so complexes are in several sets)";

    private final CrystalFormService service;

    @Autowired
    public CrystalFormResource(CrystalFormService service) {
        this.service = service;
    }

    @GetMapping(value = "/run", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get the metadata of the clustering: when it was run, on what data and with what parameters.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "OK",
                            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    schema = @Schema(implementation = CrystalFormClusteringRunDB.class))),
                    @ApiResponse(responseCode = "404", description = "There is no complete clustering at the level and grouping")})
    public CrystalFormClusteringRunDB getRun(
            @Parameter(description = LEVEL_DESC) @RequestParam(defaultValue = "" + CrystalFormService.DEFAULT_LEVEL) int level,
            @Parameter(description = GROUPING_DESC) @RequestParam(defaultValue = CrystalFormService.DEFAULT_GROUPING) String grouping)
            throws DaoException {
        return service.getRun(level, grouping);
    }

    @GetMapping(value = "/entry/{pdbId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get the crystal form of an entry, with its members, and a summary of the other crystal forms " +
            "of the entries it was clustered with.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "OK",
                            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    schema = @Schema(implementation = EntryCrystalForms.class))),
                    @ApiResponse(responseCode = "404", description = "There is no clustering, or the entry is not in it")})
    public EntryCrystalForms getEntryCrystalForms(
            @PathVariable("pdbId") String pdbId,
            @Parameter(description = LEVEL_DESC) @RequestParam(defaultValue = "" + CrystalFormService.DEFAULT_LEVEL) int level,
            @Parameter(description = GROUPING_DESC) @RequestParam(defaultValue = CrystalFormService.DEFAULT_GROUPING) String grouping)
            throws DaoException {
        return service.getEntryCrystalForms(pdbId, level, grouping);
    }

    @GetMapping(value = "/interfaces/{pdbId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get, for each interface cluster of an entry, its global interface cluster across the entries it was " +
            "clustered with: in how many crystal forms the interface appears, and its representative.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "OK",
                            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    schema = @Schema(implementation = EntryInterfaceClusters.class))),
                    @ApiResponse(responseCode = "404", description = "There is no clustering, or the entry is not in it")})
    public EntryInterfaceClusters getEntryInterfaceClusters(
            @PathVariable("pdbId") String pdbId,
            @Parameter(description = LEVEL_DESC) @RequestParam(defaultValue = "" + CrystalFormService.DEFAULT_LEVEL) int level,
            @Parameter(description = GROUPING_DESC) @RequestParam(defaultValue = CrystalFormService.DEFAULT_GROUPING) String grouping)
            throws DaoException {
        return service.getEntryInterfaceClusters(pdbId, level, grouping);
    }

    @GetMapping(value = "/interfaceCluster/{pdbId}/{interfaceClusterId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Get the members of the global interface cluster of an interface cluster of an entry: the same " +
            "interface in other entries, with their crystal forms.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "OK",
                            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                                    array = @ArraySchema(schema = @Schema(implementation = GlobalInterfaceClusterMemberDB.class)))),
                    @ApiResponse(responseCode = "404", description = "There is no clustering, or the interface cluster is not in it")})
    public List<GlobalInterfaceClusterMemberDB> getGlobalInterfaceClusterMembers(
            @PathVariable("pdbId") String pdbId,
            @PathVariable("interfaceClusterId") int interfaceClusterId,
            @Parameter(description = LEVEL_DESC) @RequestParam(defaultValue = "" + CrystalFormService.DEFAULT_LEVEL) int level,
            @Parameter(description = GROUPING_DESC) @RequestParam(defaultValue = CrystalFormService.DEFAULT_GROUPING) String grouping)
            throws DaoException {
        return service.getGlobalInterfaceClusterMembers(pdbId, interfaceClusterId, level, grouping);
    }
}
