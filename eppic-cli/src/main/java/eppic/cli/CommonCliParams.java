package eppic.cli;

import eppic.EppicException;
import eppic.EppicParams;
import eppic.HomologsSearchMode;
import eppic.db.mongoutils.MongoUtils;
import picocli.CommandLine;
import picocli.CommandLine.Option;

import java.io.File;
import java.util.List;

public class CommonCliParams {

    // the parameters

    @CommandLine.Option(
            names = "-i",
            required = true,
            paramLabel = "<string>",
            split = ",",
            description = "Input PDB codes or PDB/mmCIF files, comma separated"
    )
    public List<String> inputs;

    @CommandLine.Option(
            names = {"-r", "--tolFailureRate"},
            paramLabel = "<float>",
            description = "Tolerated failure rate: the program will exit with error state if the failure rate exceeds this value. Default: 0 tolerance, i.e. a single failed input leads to error state"
    )
    public double toleratedFailureRate = 0.0;

    @CommandLine.Option(
            names = "-b",
            paramLabel = "<string>",
            description = "Basename for output files. Can only be specified with 1 input. Default: input PDB code or file name. " +
                    "Useful for web server to override entryId from job id."
    )
    public String baseName;

    @Option(
            names = "-s",
            description = "Calculate evolutionary entropy-based scores (core-rim and core-surface). " +
                    "If not specified, only geometric scoring is done.",
            defaultValue = "false"
    )
    private boolean doEvolScoring;

    @Option(
            names = "-d",
            paramLabel = "<float>",
            description = "Sequence identity soft cutoff; if enough homologs ("+ EppicParams.DEF_MIN_NUM_SEQUENCES+") above this threshold " +
                    "the search for homologs stops. Default: ${DEFAULT-VALUE}"
    )
    private double homSoftIdCutoff = EppicParams.DEF_HOM_SOFT_ID_CUTOFF;

    @Option(
            names = "-D",
            paramLabel = "<float>",
            description = "Sequence identity hard cutoff; after applying the soft cutoff (-d), " +
                    "threshold is lowered in "+EppicParams.DEF_HOM_ID_STEP+" steps until this cutoff is reached. " +
                    "Default: ${DEFAULT-VALUE}"
    )
    private double homHardIdCutoff = EppicParams.DEF_HOM_HARD_ID_CUTOFF;

    @Option(
            names = "-o",
            paramLabel = "<dir>",
            description = "Output directory for result files. Default: current directory",
            defaultValue = EppicParams.DEF_OUT_DIR
    )
    public File outDir;

    @Option(
            names = "-a",
            paramLabel = "<int>",
            description = "Number of threads for BLAST, alignment and ASA calculation. Default: ${DEFAULT-VALUE}",
            defaultValue = "" + EppicParams.DEF_NUMTHREADS
    )
    private int numThreads;

    @Option(
            names = "-e",
            paramLabel = "<float>",
            description = "BSA/ASA cutoff for core assignment in geometry predictor. Default: ${DEFAULT-VALUE}"
    )
    private double caCutoffForGeom = EppicParams.DEF_CA_CUTOFF_FOR_GEOM;

    @Option(
            names = "-c",
            paramLabel = "<float>",
            description = "BSA/ASA cutoff for core assignment in core-rim evolutionary predictor. " +
                    "Default: ${DEFAULT-VALUE}"
    )
    private double caCutoffForRimCore = EppicParams.DEF_CA_CUTOFF_FOR_RIMCORE;

    @Option(
            names = "-z",
            paramLabel = "<float>",
            description = "BSA/ASA cutoff for core assignment in core-surface evolutionary predictor. " +
                    "Default: ${DEFAULT-VALUE}"
    )
    private double caCutoffForZscore = EppicParams.DEF_CA_CUTOFF_FOR_ZSCORE;

    @Option(
            names = "-m",
            paramLabel = "<int>",
            description = "Geometry scoring cutoff for number of interface core residues. " +
                    "Below this value geometry call is XTAL, above or equal BIO. Default: ${DEFAULT-VALUE}",
            defaultValue = "" + EppicParams.DEF_MIN_CORE_SIZE_FOR_BIO
    )
    private int minCoreSizeForBio;

    @Option(
            names = "-q",
            paramLabel = "<int>",
            description = "Maximum number of sequences to keep for conservation scores. Default: ${DEFAULT-VALUE}",
            defaultValue = "" + EppicParams.DEF_MAX_NUM_SEQUENCES
    )
    private int maxNumSeqs;

    @Option(
            names = "-x",
            paramLabel = "<float>",
            description = "Core-rim score cutoff for calling BIO/XTAL. Below this score: BIO, above: XTAL. " +
                    "Default: ${DEFAULT-VALUE}",
            defaultValue = "" + EppicParams.DEF_CORERIM_SCORE_CUTOFF
    )
    private double coreRimScoreCutoff;

    @Option(
            names = "-y",
            paramLabel = "<float>",
            description = "Core-surface score cutoff for calling BIO/XTAL. Below this score: BIO, above: XTAL. " +
                    "Default: ${DEFAULT-VALUE}",
            defaultValue = "" + EppicParams.DEF_CORESURF_SCORE_CUTOFF
    )
    private double coreSurfScoreCutoff;

    @Option(
            names = "-p",
            description = "Generate coordinate files (gzipped mmCIF) for each interface and assembly."
    )
    private boolean generateOutputCoordFiles = false;

    @Option(
            names = "-t",
            paramLabel = "<dir>",
            description = "Temporary directory for gzipped mmCIF files (-p) and PyMOL files (-l). " +
                    "Useful together with -w to use fast storage."
    )
    private File tempCoordFilesDir;

    @Option(
            names = "-l",
            description = "Generate PyMOL thumbnail PNGs for each interface and assembly. Implies -p."
    )
    private boolean generateThumbnails = false;

    @Option(
            names = "-P",
            description = "Generate assembly diagram images and thumbnails."
    )
    private boolean generateDiagrams = false;

    @Option(
            names = "-f",
            description = "When used with -p, also generate PDB (gzipped) coordinate files."
    )
    private boolean generatePdbFiles = false;

    @Option(
            names = "-w",
            description = "Produce a zip file containing serialized JSON with all data. " +
                    "Coordinate files are removed in this mode."
    )
    private boolean generateModelSerializedFile = false;

    @Option(
            names = {"-T", "--divided-out"},
            paramLabel = "<dir>",
            description = "Move each finished input's output dir into a PDB divided layout tree " +
                    "under this root, i.e. to <root>/<2 middle chars of id>/<id>. An input that " +
                    "fails is left where it was, so it can never overwrite a previous result. " +
                    "With -M the move happens before the db insert, so an entry in the db always " +
                    "has its files in place. Note that with a single input the output dir is -o " +
                    "itself, and it is -o that gets moved."
    )
    private File dividedOutDir;

    @Option(
            names = {"-M", "--upload-to-db"},
            description = "Upload the results of each input straight to MongoDB (requires --db-connection-uri and --db-name), " +
                    "instead of serializing them to a zip file for a separate loading step (-w). " +
                    "Nothing but the images is written to the output dir: no serialized files and " +
                    "no finished file. Can be combined with -w to get both outputs."
    )
    private boolean uploadToDb = false;

    @Option(
            names = "-B",
            description = "Disable BLAST: use SIFTS only and sequence search cache only. " +
                    "Useful for precomputation to avoid dependency on BLAST index files."
    )
    private boolean noBlast = false;

    @Option(
            names = "-U",
            description = "Use local UniProt info via MongoDB (requires --db-connection-uri and --db-name). " +
                    "Otherwise UniProt REST API is used."
    )
    private boolean useLocalUniProtInfo = false;

    @Option(
            names = "-g",
            paramLabel = "<file>",
            description = "EPPIC configuration file. Overrides config file in user's home directory."
    )
    private File configFile;

    @Option(
            names = "--cif-repository-template-url",
            paramLabel = "<url>",
            description = "URL of the gzipped mmCIF files in the repository to read entries from when the input (-i) is a PDB code, " +
                    "with {id} and (optionally) {middle} as placeholders for the lower case PDB id and its 2-letter hash, " +
                    "e.g. http://myserver.org/divided/{middle}/{id}.cif.gz. Overrides " + EppicParams.CIF_REPOSITORY_TEMPLATE_URL_PROPERTY +
                    " in the config file. If neither is given, the standard PDB repository is used."
    )
    private String cifRepositoryTemplateUrl;

    @Option(
            names = "--db-connection-uri",
            paramLabel = "<uri>",
            description = "Connection URI of the MongoDB for sequence search cache, local UniProt info (-U) and results upload (-M), " +
                    "with %%s:%%s in place of the user and password, e.g. mongodb://%%s:%%s@localhost:27017/admin. They are " +
                    "filled in from the env variables " + MongoUtils.MONGO_USER_ENV_VAR + " and " +
                    MongoUtils.MONGO_PASSWORD_ENV_VAR + ". Requires --db-name."
    )
    private String dbConnectionUri;

    @Option(
            names = "--db-name",
            paramLabel = "<string>",
            description = "Name of the database in the MongoDB given in --db-connection-uri."
    )
    private String dbName;

    // We parse the raw string from the CLI and convert it to HomologsSearchMode after parsing.
    @Option(
            names = "-H",
            paramLabel = "<string>",
            description = "Homologs search mode: \"local\" (only UniProt region covered by PDB) " +
                    "or \"global\" (full UniProt entry). Default: ${DEFAULT-VALUE}"
    )
    private HomologsSearchMode homologsSearchMode = EppicParams.DEF_HOMOLOGS_SEARCH_MODE;

    @Option(
            names = "-O",
            description = "Restrict homolog search to same domain of life as query."
    )
    private boolean filterByDomain = false;


    private void checkCommandLineInput() throws EppicException {

        if (inputs.size()>1 && baseName!=null){
            throw new EppicException(null, "Basename cannot be specified when multiple inputs are given.", true);
        }

        if (configFile!=null && !configFile.exists()) {
            throw new EppicException(null, "Specified config file "+configFile+" doesn't exist",true);
        }

        if (cifRepositoryTemplateUrl != null && !cifRepositoryTemplateUrl.contains("{id}")) {
            throw new EppicException(null, "The URL given in --cif-repository-template-url must contain the {id} placeholder: '" +
                    cifRepositoryTemplateUrl + "'", true);
        }

        if ((dbConnectionUri == null) != (dbName == null)) {
            throw new EppicException(null, "Options --db-connection-uri and --db-name must be provided together", true);
        }

        if (noBlast && dbConnectionUri == null) {
            throw new EppicException(null, "The no-blast mode (-B) requires a db to query sequence search cache (--db-connection-uri and --db-name)", true);
        }

        if (homologsSearchMode==null) {
            // invalid string passed as homologs search mode
            throw new EppicException(null, "Invalid string specified as homologs search mode (-H).", true);
        }

        if (homSoftIdCutoff<homHardIdCutoff) {
            homHardIdCutoff = homSoftIdCutoff;
        }

        // -l implies -p
        if (generateThumbnails) {
            generateOutputCoordFiles = true;
        }

        if (useLocalUniProtInfo && dbConnectionUri == null) {
            throw new EppicException(null, "A db must be provided (--db-connection-uri and --db-name) when using local UniProt info from db (-U)", true);
        }

        if (uploadToDb && dbConnectionUri == null) {
            throw new EppicException(null, "A db must be provided (--db-connection-uri and --db-name) when uploading results to db (-M)", true);
        }
    }

    public EppicParams toEppicParams() throws EppicException {
        checkCommandLineInput();

        EppicParams eppicParams = new EppicParams();

        eppicParams.setCoreRimScoreCutoff( coreRimScoreCutoff);
        eppicParams.setCoreSurfScoreCutoff(coreSurfScoreCutoff);
        eppicParams.setHomHardCutoff(homHardIdCutoff);
        eppicParams.setHomSoftIdCutoff(homSoftIdCutoff);
        eppicParams.setMaxNumSeqs(maxNumSeqs);
        eppicParams.setHomologsSearchMode(homologsSearchMode);
        eppicParams.setCAcutoffForGeom(caCutoffForGeom);
        eppicParams.setCAcutoffForRimCore(caCutoffForRimCore);
        eppicParams.setCAcutoffForZscore(caCutoffForZscore);
        eppicParams.setMinCoreSizeForBio(minCoreSizeForBio);

        eppicParams.setDoEvolScoring(doEvolScoring);
        eppicParams.setNoBlast(noBlast);
        eppicParams.setIsFilterByDomain(filterByDomain);
        eppicParams.setUseLocalUniProtInfo(useLocalUniProtInfo);
        eppicParams.setGenerateOutputCoordFiles(generateOutputCoordFiles);
        eppicParams.setGenerateDiagrams(generateDiagrams);
        eppicParams.setGenerateModelSerializedFile(generateModelSerializedFile);
        eppicParams.setUploadToDb(uploadToDb);
        eppicParams.setDividedOutDir(dividedOutDir);
        eppicParams.setGenerateThumbnails(generateThumbnails);
        eppicParams.setGeneratePdbFiles(generatePdbFiles);

        eppicParams.setNumThreads(numThreads);
        eppicParams.setOutDir(outDir);
        // note: if null (-t not specified), the coord files go to the output dir, which for multiple
        // inputs is the per-input subdir. See EppicParams.getTempCoordFilesDir()
        eppicParams.setTempCoordFilesDir(tempCoordFilesDir);

        eppicParams.setConfigFile(configFile);
        eppicParams.setCifRepositoryTemplateUrl(cifRepositoryTemplateUrl);
        eppicParams.setDbConnectionUri(dbConnectionUri);
        eppicParams.setDbName(dbName);

        return eppicParams;
    }

}
