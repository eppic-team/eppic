package eppic;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import eppic.assembly.*;
import eppic.model.db.InterfaceClusterDB;
import eppic.model.db.InterfaceDB;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.biojava.nbio.core.sequence.io.util.IOUtils;
import org.biojava.nbio.structure.*;
import org.biojava.nbio.structure.align.util.AtomCache;
import org.biojava.nbio.structure.contact.StructureInterface;
import org.biojava.nbio.structure.contact.StructureInterfaceCluster;
import org.biojava.nbio.structure.contact.StructureInterfaceList;
import org.biojava.nbio.structure.io.FileParsingParameters;
import org.biojava.nbio.structure.io.PDBFileParser;
import org.biojava.nbio.structure.chem.ChemCompGroupFactory;
import org.biojava.nbio.structure.chem.DownloadChemCompProvider;
import org.biojava.nbio.structure.io.StructureFiletype;
import org.biojava.nbio.structure.io.cif.CifStructureConverter;
import org.biojava.nbio.structure.xtal.CrystalBuilder;
import org.biojava.nbio.structure.xtal.SpaceGroup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.assembly.gui.LatticeGUIMustache;
import eppic.assembly.xtal.XtalAssemblies;
import eppic.assembly.xtal.XtalAssembly;
import eppic.assembly.layout.LayoutUtils;
import eppic.commons.util.FileTypeGuesser;
import eppic.predictors.CombinedClusterPredictor;
import eppic.predictors.CombinedPredictor;
import eppic.predictors.GeometryClusterPredictor;
import eppic.predictors.GeometryPredictor;

import javax.vecmath.Matrix4d;

/**
 * The eppic full analysis workflow.
 *
 * @author Jose Duarte
 */
public class Main {

	private static final Logger LOGGER = LoggerFactory.getLogger(Main.class);
	
	private static final int STEPS_TOTAL = 4;
	
    private EppicParams params;
	
	private Structure pdb;
	private StructureInterfaceList interfaces;
	private CofactorBurial cofactorBurial;
	private ChainEvolContextList cecs;
	private InterfaceEvolContextList iecList;
	private List<GeometryPredictor> gps;
	private List<GeometryClusterPredictor> gcps;
	
	private XtalAssemblies validAssemblies;
	private LatticeGraph3D latticeGraph3D;

	private File stepsLogFile;
	private int stepCount;

	private DataModelAdaptor modelAdaptor;
		
	public Main() {
		this.params = new EppicParams();
		this.stepCount = 1;
	}
	
	protected Structure getStructure() {
		return pdb;
	}

	// needed for testing
	protected XtalAssemblies getXtalAssemblies() {
	    return validAssemblies;
    }

	// needed for testing
    protected StructureInterfaceList getInterfaces() {
		return interfaces;
	}

		
	/**
	 * Creates the output directory and, if coordinate files are to be written, the temporary
	 * coordinate files directory, in case they don't exist yet.
	 * @throws EppicException if a directory can't be created or exists but is not a directory
	 */
	private void createOutputDirs() throws EppicException {

		createDirIfNeeded(params.getOutDir(), "Output");

		// note that the temp coord files dir is the output dir itself, unless -t was specified
		if (params.isGenerateOutputCoordFiles()) {
			createDirIfNeeded(params.getTempCoordFilesDir(), "Temporary coordinate files");
		}
	}

	private void createDirIfNeeded(File dir, String dirDescription) throws EppicException {
		if (!dir.exists() && !dir.mkdirs()) {
			throw new EppicException(null, dirDescription+" directory "+dir+" could not be created", true);
		}
		if (!dir.isDirectory()) {
			throw new EppicException(null, dirDescription+" directory "+dir+" exists but is not a directory", true);
		}
	}

	public void setUpLogging() {
		
		// the log4j2 log file configuration at runtime, note that elsewhere we use the slf4j interface only
		// see http://stackoverflow.com/questions/14862770/log4j2-assigning-file-appender-filename-at-runtime
		System.setProperty("logFilename", new File(params.getOutDir(),params.getBaseName()+".log").toString());
		
		LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
		ctx.reconfigure();

		// TODO for some reason (bug?) log4j2 2.1 produces a file named with the log4j2.xml $pointer, the only fix I know for now is to remove it manually
		new File("${sys:logFilename}").deleteOnExit();
		// some program that we run (which one???) produces an empty error.log file, let's also remove it here
		new File("error.log").deleteOnExit();

		if (params.getProgressLogFile()!=null) {
			// the steps log file needed for the server, we only initialise it if a -L progress log file was passed (as that is only used by server)
			stepsLogFile = new File(params.getOutDir(),params.getBaseName()+EppicParams.STEPS_LOG_FILE_SUFFIX);
		}
		
		// TODO what about the debug logging? we used to do it from command line param -u, should we do it from xml file?
//		if (params.getDebug())
//			ROOTLOGGER.addAppender(outAppender);

	}

	private void logBuildAndHost() {
        LOGGER.info(EppicParams.PROGRAM_NAME + " version {}", EppicParams.PROGRAM_VERSION);
		LOGGER.info("Build git SHA: {}", EppicParams.BUILD_GIT_SHA);

		try {
            LOGGER.info("Running in host {}", InetAddress.getLocalHost().getHostName());
		} catch (UnknownHostException e) {
			LOGGER.warn("Could not determine host where we are running.");
		}
	}
	
	public void loadConfigFile() {
		// loading settings from config file
		File userConfigFile = new File(System.getProperty("user.home"),EppicParams.CONFIG_FILE_NAME);  
		try {
			if (params.getConfigFile()!=null) {
				LOGGER.info("Loading user configuration file given in command line " + params.getConfigFile());
				params.readConfigFile(params.getConfigFile());
				params.checkConfigFileInput();
			} else if (userConfigFile.exists()) {
				LOGGER.info("Loading user configuration file " + userConfigFile);
				params.readConfigFile(userConfigFile);
				params.checkConfigFileInput();
			} else if (!params.isInputAFile() || params.isDoEvolScoring()) {
				LOGGER.error("No config file could be read at "+userConfigFile+
						". Please set one if you want to run the program using PDB codes as input with -i or if you want to run evolutionary predictions (-s).");
				System.exit(1);
			}
		} catch (IOException e) {
            LOGGER.error("Error while reading from config file: {}", e.getMessage());
			System.exit(1);
		} catch (EppicException e) {
			LOGGER.error(e.getMessage());
			System.exit(1);
		}

	}

	public long doLoadPdb() throws EppicException {

		long start = System.currentTimeMillis();
		
		// Before loading anything we make sure that BioJava is set to DownloadChemCompProvider.
		// This is in case the default is ReducedChemCompProvider.
		// That has a huge effect in the understanding of the chemical components, for instance 
		// what residues are non-standard aminoacids
		
		// TODO if BioJava 4.2 changes the default or the behavior of DownloadChemCompProvider
		//      we will need to revise this
		
		
		if (params.getAtomCachePath()!=null)
			ChemCompGroupFactory.setChemCompProvider(new DownloadChemCompProvider(params.getAtomCachePath()));
		else 
			ChemCompGroupFactory.setChemCompProvider(new DownloadChemCompProvider());
		
		params.getProgressLog().println("Loading PDB data: "+(params.getInFile()==null?params.getPdbCode():params.getInFile().getName()));
		writeStep("Calculating Interfaces");

		FileParsingParameters fileParsingParams = new FileParsingParameters();
		// TODO we should parse PDB files with no X padding if no SEQRES is found. Otherwise matching to uniprot doesn't work in many cases
		//fileParsingParams.set????
		fileParsingParams.setAlignSeqRes(true);
		fileParsingParams.setParseBioAssembly(true);

		pdb = null;
		long modDate = 0;
		try {
			if (!params.isInputAFile()) {

				try {
					pdb = readStructureFromPdbCode(fileParsingParams);
					if (params.getCifRepositoryTemplateUrl()!=null) {
						modDate = getLastModDateFromUrl(params.getPdbCode().toLowerCase());
					}

				} catch(IOException e) {
					throw new EppicException(e,"Couldn't get cif file from AtomCache for code "+params.getPdbCode()+". Error: "+e.getMessage(),true);
				}
					
			} else {

				int fileType = FileTypeGuesser.guessFileType(params.getInFile());
				fileParsingParams.setParseBioAssembly(false);

				if (fileType==FileTypeGuesser.CIF_FILE) {

					pdb = CifStructureConverter.fromInputStream(IOUtils.openFile(params.getInFile()), fileParsingParams);

				} else if (fileType==FileTypeGuesser.PDB_FILE || fileType==FileTypeGuesser.RAW_PDB_FILE) {

					PDBFileParser parser = new PDBFileParser();
					parser.setFileParsingParameters(fileParsingParams);

					pdb = parser.parsePDBFile(new FileInputStream(params.getInFile()));
					
				} else {
					throw new EppicException(null, "Could not guess if file is PDB or mmCIF. If PDB file please make sure your file's first line starts with one of the usual tokens, e.g. REMARK, ATOM, CRYST1", true);
				}


			}
		} catch (StructureException e) {
			throw new EppicException(e,"Couldn't load file PDB/mmCIF file. Error: "+e.getMessage(),true);
		} catch (IOException e) {
			throw new EppicException(e,"Problems reading PDB data from "+params.getInFile()+". Error: "+e.getMessage(),true);
		}
		
		if (pdb.getCrystallographicInfo()==null || pdb.getCrystallographicInfo().getCrystalCell()==null) {
			LOGGER.warn("No crystal information found in source "+params.getPdbCode()+". Only asymmetric unit interfaces will be calculated.");
		}
		
		
		// NCS operators that aren't rotations would deform the chains they generate: nothing computed from them makes sense
		List<String> invalidNcsOps = NcsOpsUtils.findInvalidNcsOps(pdb);
		if (!invalidNcsOps.isEmpty()) {
			for (String invalid : invalidNcsOps) {
				LOGGER.error("Invalid {}", invalid);
			}
			throw new EppicException(null, invalidNcsOps.size() + " of the NCS operators (MTRIX or _struct_ncs_oper) of "
					+ (params.getInFile()==null?params.getPdbCode():params.getInFile().getName()) + " are not valid rotations, the file is likely malformed. Can't continue", true);
		}

		// NCS operators that are redundant with crystallographic symmetry would result in overlapping chains when expanded
		NcsOpsUtils.removeCrystallographicNcsOps(pdb);

		// for the webui
		modelAdaptor = new DataModelAdaptor();
		modelAdaptor.setParams(params);
		modelAdaptor.setPdbMetadata(pdb);

		if (!params.isInputAFile() && params.getCifRepositoryTemplateUrl()!=null && params.isGenerateModelSerializedFile()) {
			// Only for weekly update pipeline: use mod date from URL. Because the holdings json file has literally the actual file timestamps. Which not always coincide
			// with the last mod date written in mmCIF. So if we don't use the actual timestamps for the db then the incremental update logic would be wrong
			modelAdaptor.setPdbModDate(modDate);
		}

		return System.currentTimeMillis() - start;
	}

	private Structure readStructureFromPdbCode(FileParsingParameters fileParsingParams) throws StructureException, IOException {

		if (params.getCifRepositoryTemplateUrl()!=null) {

			// 1. Use a different http repository than the official PDB one

			String pdbCode = params.getPdbCode().toLowerCase();
			String url = getPathUrl(params.getCifRepositoryTemplateUrl(), pdbCode);
			URL cifGzUrl = new URL(url);
			pdb = CifStructureConverter.fromInputStream(new GZIPInputStream(cifGzUrl.openStream()), fileParsingParams);

		} else {

			// 2. Use standard PDB http repository as available via BioJava

			AtomCache cache;

			if (params.getAtomCachePath() != null) {
				LOGGER.info("Path given in ATOM_CACHE_PATH, setting AtomCache to {} and ignoring env variable PDB_DIR", params.getAtomCachePath());
				cache = new AtomCache(params.getAtomCachePath());
			} else {
				cache = new AtomCache();
			}
			cache.setFiletype(StructureFiletype.CIF);

			// we set default fetch behavior to FETCH_IF_OUTDATED which is the closest to rsync
			if (params.getFetchBehavior() != null) {
				cache.setFetchBehavior(params.getFetchBehavior());
			} else {
				cache.setFetchBehavior(EppicParams.DEF_FETCH_BEHAVIOR);
			}
			cache.setFileParsingParams(fileParsingParams);

			StructureIO.setAtomCache(cache);

			pdb = StructureIO.getStructure(params.getPdbCode());

		}

		return pdb;
	}

	/**
	 * Returns the full path to the cif file given a base URL and PDB id
	 * @param filesFolderPath a URL string with placeholders {middle} (for middle 2 letters of PDB id) and {id} (for PDB id)
	 * @param pdbCode the PDB id
	 * @return the full URL to the cif file
	 */
	private static String getPathUrl(String filesFolderPath, String pdbCode) {
		return filesFolderPath.replaceAll("\\{id}", pdbCode.toLowerCase()).replaceAll("\\{middle}", pdbCode.substring(1, 3).toLowerCase());
	}

	private long getLastModDateFromUrl(String pdbCode) throws IOException {
		URL cifGzUrl = new URL(getPathUrl(params.getCifRepositoryTemplateUrl(), pdbCode));
		HttpURLConnection httpCon = (HttpURLConnection) cifGzUrl.openConnection();
		return httpCon.getLastModified();
	}

	public long doFindInterfaces() throws EppicException {

		long start = System.currentTimeMillis();

		params.getProgressLog().println("Calculating possible interfaces...");

		LOGGER.info("Calculating possible interfaces");
		CrystalBuilder interfFinder;
		Map<String,String> chainOrigNames = null;
		Map<String, Matrix4d > chainNcsOps = null;
		if (modelAdaptor.getPdbInfo().isNcsOpsPresent()) {
			chainOrigNames = new HashMap<>();
			chainNcsOps = new HashMap<>();
			CrystalBuilder.expandNcsOps(pdb,chainOrigNames,chainNcsOps);
			interfFinder = new CrystalBuilder(pdb,chainOrigNames,chainNcsOps);
		} else {
			interfFinder = new CrystalBuilder(pdb);
		}

		modelAdaptor.setChainOrigNames(chainOrigNames);
		modelAdaptor.setChainNcsOps(chainNcsOps);

		modelAdaptor.setChainClustersData(pdb);

		interfaces = interfFinder.getUniqueInterfaces(EppicParams.INTERFACE_DIST_CUTOFF);
		LOGGER.info("Calculating ASAs");
		interfaces.calcAsas(params.getnSpherePointsASAcalc(), params.getNumThreads(), params.getMinSizeCofactorForAsa());
		interfaces.removeInterfacesBelowArea(EppicParams.MIN_INTERFACE_AREA_TO_KEEP);
		
		LOGGER.info("Interfaces calculated with "+params.getnSpherePointsASAcalc()+" sphere points.");

		// the interface ASAs above don't include cofactors (non-polymer groups are not part of the
		// interface molecules), so the residues they bury are calculated separately
		LOGGER.info("Calculating residues buried by cofactors");
		Set<String> interfChainNames = new TreeSet<>();
		for (StructureInterface interf : interfaces) {
			interfChainNames.add(interf.getMoleculeIds().getFirst());
			interfChainNames.add(interf.getMoleculeIds().getSecond());
		}
		cofactorBurial = CofactorBurial.calculate(pdb, interfChainNames, chainOrigNames,
				new CofactorFilter(params.getMinSizeCofactorForAsa(), params.getMinSizeMetalCofactorForAsa()),
				params.getMinAsaForSurface(), params.getCAcutoffForZscore(),
				params.getnSpherePointsASAcalc(), params.getNumThreads());

		LOGGER.info("Calculating interface clusters");

		int clustersSize = interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF).size();
		int numInterfaces = interfaces.size();
        LOGGER.info("Interface clustering done: {} interfaces - {} clusters", numInterfaces, clustersSize);
		StringBuilder msg = new StringBuilder("Interface clusters: ");
		for (int i=0; i<clustersSize;i++) {
			StructureInterfaceCluster cluster = interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF).get(i);
			msg.append(cluster.getId()).append(": ");
			for (StructureInterface interf:cluster.getMembers()) {
				msg.append(interf.getId()).append(" ");
			}
			if (i!=clustersSize-1) msg.append(", ");
		}
		LOGGER.info(msg.toString());

		// TODO how to do the cofactors logging now?
		//if (interfFinder.hasCofactors()) {
		//	LOGGER.info("Cofactors of more than "+params.getMinSizeCofactorForAsa()+" atoms present: they will be taken into account for ASA calculations");
		//	for (String pdbChainCode:pdb.getPdbChainCodes()) {
		//		LOGGER.info("Chain "+pdbChainCode+": "+interfFinder.getNumCofactorsForPdbChainCode(pdbChainCode)+" cofactor(s) - "+
		//				interfFinder.getCofactorsInfoString(pdbChainCode));
		//	}
		//} else {
		//	if (params.getMinSizeCofactorForAsa()<0) {
		//		LOGGER.info("No minimum size for cofactors set. All cofactors will be ignored for ASA calculations");
		//	} else {
		//		LOGGER.info("No cofactors of more than "+params.getMinSizeCofactorForAsa()+" atoms present. Cofactors will be ignored for ASA calculations");
		//	}
		//}


		LOGGER.info("Minimum ASA for a residue to be considered surface: "+String.format("%2.0f",params.getMinAsaForSurface()));
		
		params.getProgressLog().println("Done");

		checkClashes();

		return System.currentTimeMillis() - start;
	}
	
	private void checkClashes() throws EppicException {
		
		// getting the number of clashes per interface
		int[] numClashesPerInterface = new int[interfaces.size()];
		boolean hasInterfacesWithClashes = false;
		boolean tooManyClashes = false;
		int i = 0;
		for (StructureInterface interf:interfaces) {
			numClashesPerInterface[i] = interf.getContacts().getContactsWithinDistance(EppicParams.CLASH_DISTANCE).size();
			if (numClashesPerInterface[i]>0) hasInterfacesWithClashes = true;
			if (numClashesPerInterface[i]>EppicParams.NUM_CLASHES_FOR_ERROR) tooManyClashes = true;
			i++;
		}
		
		if (hasInterfacesWithClashes) {
		
			StringBuilder msg = new StringBuilder("Clashes (atoms distance below " + EppicParams.CLASH_DISTANCE + ") found in:");
			i = 0;
			for (StructureInterface interf:interfaces) {
				if (numClashesPerInterface[i]>0) {		
					msg.append("\nInterface ").append(interf.getId())
							.append(": ").append(interf.getMoleculeIds().getFirst()).append("+")
							.append(interf.getMoleculeIds().getSecond()).append(" (")
							.append(SpaceGroup.getAlgebraicFromMatrix(interf.getTransforms().getSecond().getMatTransform()))
							.append(") Clashes: ").append(numClashesPerInterface[i]);
				}
				i++;
			}
			
			if (tooManyClashes) {
				String excptionMsg = null;
				if (params.isInputAFile()) {
					excptionMsg = "Too many clashes in at least one interface, most likely there is an error in this structure. Please check that the CRYST1 record is correct. "+msg;
				} else {
					excptionMsg = "Too many clashes in at least one interface, most likely there is an error in this structure. "+msg; 
				}
				// New from 3.0.4 : when generating data for WUI, we won't stop when too many clashes.
				// Like this, too many clashes don't look like an error for the precalculation pipeline and for user jobs.
				// For WUI, a warning on top (plus warnings per interface) should replace the effect of this.
				// That goes for any model output, i.e. also for the db upload (-M), which the
				// precalculation workflow uses instead of the serialized file (-w).
				if (!params.isModelTheOutput()) {
					throw new EppicException(null, excptionMsg, true);	
				} else {
					LOGGER.warn(excptionMsg);
				}
								
			} else { 
				LOGGER.warn(msg.toString());
			}

		}
		
	}
	
	public long doFindAssemblies() {

		long start = System.currentTimeMillis();

		params.getProgressLog().println("Calculating possible assemblies...");

		// The cluster probabilities prune the search. With evolutionary scoring they are the combined
		// scores and also score the assemblies; without, they come from the geometry score alone
		// (the logistic model's no-homologs case) and only prune.
		Map<Integer, Double> clusterProbabilities = null;
		boolean scoreAssemblies = false;
		if (interfaces.size() > 0) {
			clusterProbabilities = new HashMap<>();
			List<StructureInterfaceCluster> clusters = interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF);
			if (params.isDoEvolScoring() && iecList != null) {
				scoreAssemblies = true;
				for (StructureInterfaceCluster cluster : clusters) {
					CombinedClusterPredictor ccp = iecList.getCombinedClusterPredictor(cluster.getId());
					if (ccp != null) clusterProbabilities.put(cluster.getId(), ccp.getScore());
				}
			} else {
				// gcps is in the same order as the clusters, see doGeomScoring
				for (int i = 0; i < clusters.size(); i++) {
					clusterProbabilities.put(clusters.get(i).getId(), CombinedPredictor.calcProbabilityNoEvol(gcps.get(i).getScore()));
				}
			}
		}

		validAssemblies = new XtalAssemblies(pdb, interfaces.getList(), clusterProbabilities, scoreAssemblies);

		StringBuilder sb = new StringBuilder();
		for (XtalAssembly a: validAssemblies) {
			sb.append(a.toString()).append(" ");
		}
		LOGGER.info("There are {} topologically possible assemblies: {}", validAssemblies.size(), sb.toString());
					
		params.getProgressLog().println("Done");

		return System.currentTimeMillis() - start;
	}
	
	public long doAssemblyScoring() {

		long start = System.currentTimeMillis();

		modelAdaptor.setAssemblies(validAssemblies, getLatticeGraph3D());

		modelAdaptor.setPdbBioUnits(pdb.getPDBHeader().getBioAssemblies(), validAssemblies, pdb);

		return System.currentTimeMillis() - start;
	}
	
	public long doGeomScoring() throws EppicException {

		long start = System.currentTimeMillis();

		if (interfaces.size()==0) {
			// no interfaces found at all, can happen e.g. in NMR structure with 1 chain, e.g. 1nmr
			LOGGER.info("No interfaces found, nothing to analyse.");
			params.getProgressLog().println("No interfaces found, nothing to analyse.");
			// we still continue so that the web interface can pick it up too
			return System.currentTimeMillis() - start;
		}

		// interface scoring
		gps = new ArrayList<GeometryPredictor>();
		for (StructureInterface interf:interfaces) {
			GeometryPredictor gp = new GeometryPredictor(interf);
			gps.add(gp);
			gp.setBsaToAsaCutoff(params.getCAcutoffForGeom());
			gp.setMinAsaForSurface(params.getMinAsaForSurface());
			gp.setMinCoreSizeForBio(params.getMinCoreSizeForBio());
			gp.computeScores();
		}
		
		// interface cluster scoring
		gcps = new ArrayList<GeometryClusterPredictor>();
		for (StructureInterfaceCluster interfaceCluster:interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF)) {
			List<GeometryPredictor> gpsForCluster = new ArrayList<GeometryPredictor>();
			
			for (int i=0;i<interfaces.size();i++) {
				if ( interfaces.get(i+1).getCluster().getId()==interfaceCluster.getId()) {
					gpsForCluster.add(gps.get(i));
				}
			}
			
			GeometryClusterPredictor gcp = new GeometryClusterPredictor(gpsForCluster);

			gcp.setMinCoreSizeForBio(params.getMinCoreSizeForBio());
			gcp.computeScores();			
			gcps.add(gcp);
		}

		// writing to the model: for the webui and csv output files
		modelAdaptor.setInterfaces(interfaces); // this writes all interface geom info, including h-bonds, disulfides etc
		modelAdaptor.setGeometryScores(gps, gcps);
		modelAdaptor.setResidueBurialDetails(interfaces, cofactorBurial);

		return System.currentTimeMillis() - start;
	}
	
	public long doWriteTextOutputFiles() throws EppicException {

		long start = System.currentTimeMillis();

		// we don't write text files if the model itself is the output (-w or -M)
		if (params.isModelTheOutput()) return System.currentTimeMillis() - start;

		TextOutputWriter toW = new TextOutputWriter(modelAdaptor.getPdbInfo(), modelAdaptor.getInterfFeatures(), params);

		// 0 write .A.aln file
		try {
			toW.writeAlnFiles();
		} catch (IOException e) {
			throw new EppicException(e, "Could not write the homologs alignment files: "+e.getMessage(), true);
		}

		// 1 interfaces info file and contacts info file
		try {
			// if no interfaces found (e.g. NMR) we don't want to write the file
			if (interfaces.size()>0) {
				toW.writeInterfacesInfoFile();
				toW.writeContactsInfoFile();
			}
		} catch(IOException	e) {
			throw new EppicException(e,"Could not write interfaces description or contact list to file: "+e.getMessage(),false);
		}

		// 2 scores file: geom, core-rim, core-surface and combine all in one file
		try {
			toW.writeScoresFile();
		} catch (IOException e) {
			throw new EppicException(e, "Could not write interface scores file. "+e.getMessage(),true);
		}
		
		// 3 write assemblies file
		try {
			toW.writeAssembliesFile();
		} catch (IOException e) {
			throw new EppicException(e, "Could not write the assemblies file: "+e.getMessage(), false);
		}
		
		// 4 write .A.log file
		try {
			toW.writeHomologsSummaries();
		} catch (IOException e) {
			throw new EppicException(e, "Could not write the homologs summaries files: "+e.getMessage(), false);
		}
		
		// 5 write .A.entropies file  
		try {
			toW.writeEntropyFiles();
		} catch (IOException e) {
			throw new EppicException(e, "Could not write the homologs entropies files: "+e.getMessage(), false);
		}

		return System.currentTimeMillis() - start;
	}
	
	public long doWriteCoordFiles() throws EppicException {

		long start = System.currentTimeMillis();

		if (!params.isGenerateOutputCoordFiles()) return System.currentTimeMillis() - start; // no -p or -l specified: nothing to do

		if (params.isGenerateThumbnails()) {
			params.getProgressLog().println("Writing PyMOL files");
			writeStep("Generating Thumbnails and PyMOL Files");
			LOGGER.info("Generating PyMOL files");
		}

		try {

			// the thumbnails are queued and rendered in batches, each with a single PyMOL process, since
			// starting PyMOL is a large part of the time it takes to render one
			PymolRunner pr = new PymolRunner(params.getPymolExe());
			// since 3.1.0 we don't need to keep the precomputed coordinate files, because we can generate on the fly.
			// With thumbnails, PyMOL deletes them once it has rendered them, since they are its input
			boolean deleteCoordFiles = params.isModelTheOutput();

			// since 3.1.0 there's no need to write the evol scores out to files
			
			// INTERFACE files
			for (StructureInterface interf : interfaces) {
				// a hack necessary to handle reduced redundancy in structures with NCS
				if (modelAdaptor.getPdbInfo().isNcsOpsPresent() && modelAdaptor.getPdbInfo().getInterface(interf.getId())==null) {
					LOGGER.info("Skipping generation of interface coordinate file for redundant NCS interface {}", interf.getId());
					continue;
				}
				// note that tempCoordsDir will only be different from outDir if -t option was specified (so that we can specify a fast in memory storage dir in precomputation)
				File outputFile = params.getOutputFile(params.getTempCoordFilesDir(), EppicParams.INTERFACES_COORD_FILES_SUFFIX + "." + interf.getId() + EppicParams.MMCIF_FILE_EXTENSION);
				PrintStream ps = new PrintStream(new GZIPOutputStream(new FileOutputStream(outputFile)));				
				ps.print(interf.toMMCIF());
				ps.close();

				if (params.isGenerateThumbnails()) {
					pr.queueInterfacePng(interf, outputFile, params.getOutDir(),
							params.getBaseName() + EppicParams.INTERFACES_COORD_FILES_SUFFIX + "." + interf.getId(),
							deleteCoordFiles);
				} else if (deleteCoordFiles) {
					outputFile.delete();
				}

				if (params.isGeneratePdbFiles()) { 
					outputFile = params.getOutputFile(EppicParams.INTERFACES_COORD_FILES_SUFFIX + "." + interf.getId() + EppicParams.PDB_FILE_EXTENSION);
					ps = new PrintStream(new GZIPOutputStream(new FileOutputStream(outputFile)));
					ps.print(interf.toPDB());
					ps.close();
				}


			}
				
			// ASSEMBLY files
			for (XtalAssembly a:validAssemblies) {

				// note that tempCoordsDir will only be different from outDir if -t option was specified (so that we can specify a fast in memory storage dir in precomputation)
				File outputFile= params.getOutputFile(params.getTempCoordFilesDir(), EppicParams.ASSEMBLIES_COORD_FILES_SUFFIX+"." + a.getId() + EppicParams.MMCIF_FILE_EXTENSION);
				
				LOGGER.info("Writing assembly {} to {}", a.getId(), outputFile);
				a.writeToMmCifFile(outputFile);

				if (params.isGenerateThumbnails()) {
					pr.queueAssemblyPng(a, outputFile, params.getOutDir(),
							params.getBaseName()+EppicParams.ASSEMBLIES_COORD_FILES_SUFFIX+"."+a.getId(),
							deleteCoordFiles);
				} else if (deleteCoordFiles) {
					outputFile.delete();
				}

				if (params.isGeneratePdbFiles()) {
					outputFile = params.getOutputFile(EppicParams.ASSEMBLIES_COORD_FILES_SUFFIX + "." + a.getId() + EppicParams.PDB_FILE_EXTENSION);
					a.writeToPdbFile(outputFile);
				}

			}

			// renders whatever is still queued
			pr.flush();
			
		} catch (IOException e) {
			throw new EppicException(e, "Couldn't write interface coordinate files or PyMOL png files. " + e.getMessage(), true);
		} catch (InterruptedException e) {
			throw new EppicException(e, "Couldn't generate PyMOL png files, PyMOL thread interrupted: "+e.getMessage(),true);
		}

		return System.currentTimeMillis() - start;
	}

	public long doWriteAssemblyDiagrams() throws EppicException {

		long start = System.currentTimeMillis();

		// should not happen, there should always be 1 assembly (the trivial no-interfaces engaged one)
		if (validAssemblies.size() == 0) return System.currentTimeMillis() - start;

		if (!params.isGenerateDiagrams()) return System.currentTimeMillis() - start;
		
		params.getProgressLog().println("Writing Assembly Diagram files");
		writeStep("Generating assembly diagram Thumbnails");
		LOGGER.info("Generating Assembly Diagram files");

		try {
			LatticeGraph3D latticeGraph = getLatticeGraph3D();
			GraphvizRunner runner = new GraphvizRunner(params.getGraphvizExe());
			String fileFormat = "png";
			

			for (XtalAssembly a:validAssemblies) {
				
				// Generate the png with the assembly diagram via invoking the dot executable

				File pngFile= params.getOutputFile(EppicParams.ASSEMBLIES_DIAGRAM_FILES_SUFFIX+"." + a.getId() + "."+EppicParams.THUMBNAILS_SIZE+"x"+EppicParams.THUMBNAILS_SIZE+"."+fileFormat);

				LOGGER.info("Writing diagram for assembly {} to {}",a.getId(),pngFile);
					
				// Filter down to this assembly
				SortedSet<Integer> clusterIds = a.getClusterIds();
				latticeGraph.filterEngagedClusters(clusterIds);
					
				LatticeGUIMustache guiThumb = new LatticeGUIMustache(LatticeGUIMustache.TEMPLATE_ASSEMBLY_DIAGRAM_THUMB, latticeGraph);
				guiThumb.setLayout2D(LayoutUtils.getDefaultLayout2D(latticeGraph.getCrystalCell()));
				guiThumb.setTitle("Assembly "+a.getId());
				guiThumb.setPdbId(pdb.getPDBCode());
				int dpi = 72; // 72 dots per inch for output
				// size is in inches
				guiThumb.setSize(String.valueOf((double)EppicParams.THUMBNAILS_SIZE/(double)dpi));
				guiThumb.setDpi(String.valueOf(dpi));

				// Generate thumbs via dot file
				//File dotFile= params.getOutputFile(EppicParams.ASSEMBLIES_DIAGRAM_FILES_SUFFIX+"." + a.getId() + ".dot");
				//try (PrintWriter out = new PrintWriter(dotFile)) {
				//	guiThumb.execute(out);
				//}
				//runner.generateFromDot(dotFile, pngFile, fileFormat);

				// Generate thumbs via pipe
				if (params.getGraphvizExe()==null) {
					LOGGER.warn("GRAPHVIZ_EXE was not specified in eppic.conf. Will not generate assembly {} png", a.getId());
				} else {
					runner.generateFromDot(guiThumb, pngFile, fileFormat);
				}

			}

		} catch( IOException|InterruptedException e) {
			throw new EppicException(e, "Couldn't write assembly diagrams. " + e.getMessage(), true);
		}

		return System.currentTimeMillis() - start;
	}

	// TODO implement the HBplus stuff
//	public void doHBPlus() throws EppicException {
//
//		if (interfaces.size() == 0) return;
//		
//		if (params.getHbplusExe() != null && params.getHbplusExe().exists()) {
//
//			if (!params.isGenerateInterfacesPdbFiles()) {
//				LOGGER.info("HBPlus is set in config file but -l was not used, will not do H-bond calculation with HBPlus");
//				return;
//			}
//
//			try {
//
//				for (StructureInterface interf : interfaces) {
//					if (interf.isFirstProtein() && interf.isSecondProtein()) {
//						// note this file will be overwritten later by doWritePdbFiles()
//						File pdbFile = params.getOutputFile("." + interf.getId() + ".pdb.gz");
//						try {
//							interf.writeToPdbFile(pdbFile, true, true);
//						} catch (IOException e) {
//							throw new EppicException(e, "Couldn't write interface PDB files. " + e.getMessage(), true);
//						}
//						LOGGER.info("Running HBPlus for interface "+interf.getId());
//						interf.runHBPlus(params.getHbplusExe(), pdbFile);						
//					}
//				}
//
//			} catch (IOException e) {
//				throw new EppicException(e, "Couldn't run HBPlus. Error: " + e.getMessage(), true);
//			} catch (InterruptedException e) {
//				throw new EppicException(e, "Problems while running HBPlus. " + e.getMessage(), true);
//			}
//		} else {
//			LOGGER.info("HBPlus is not set or set to an invalid path. Will do H-bond calculation with internal algorithm.");
//		}
//	}


	public long doWriteFinalFiles() throws EppicException {

		long start = System.currentTimeMillis();
		
		if (params.isModelTheOutput()) {
			// this has to come before either output, it adds all the cached warnings
			modelAdaptor.setInterfaceWarnings();
		}

		if (params.isGenerateModelSerializedFile()) {

			modelAdaptor.writeSerializedModelFiles(
					params.getOutputFile(EppicParams.SERIALIZED_PDBINFO_FILE_SUFFIX),
					params.getOutputFile(EppicParams.SERIALIZED_INTERF_FEATURES_FILE_SUFFIX),
					params.getOutputFile(EppicParams.SERIALIZED_INTERF_CONTACTS_FILE_SUFFIX),
					params.getOutputFile(EppicParams.SERIALIZED_FILES_ZIP_SUFFIX)
					);

			// finally we write a signal file for the wui to know that job is finished
			try {
				FileWriter fw = new FileWriter(new File(params.getOutDir(), EppicParams.FINISHED_FILE_NAME));
				fw.close();
			} catch (IOException e) {
				throw new EppicException(e, "Couldn't write the finished file", true);
			}
		}

		// before the db insert, so that an entry that is in the db always has its files
		// where the service expects to find them
		if (params.getDividedOutDir() != null) {
			placeInDividedTree();
		}

		if (params.isUploadToDb()) {
			// no finished file here: the db record is what says the entry is done. The
			// uploader is created per entry, but the mongo client behind it is a jvm-wide
			// singleton, so this does not open a connection per entry
			new DbUploader(params.getDbConfigFile())
					.upload(modelAdaptor.getPdbInfo(), modelAdaptor.getInterfFeatures(), modelAdaptor.getInterfContacts());
		}

		return System.currentTimeMillis() - start;
	}
	
	/**
	 * Moves this entry's output dir into the PDB divided layout under the root given in -T,
	 * i.e. to &lt;root&gt;/&lt;2 middle chars of the id&gt;/&lt;id&gt;.
	 *
	 * <p>Called at the very end of a successful entry, once everything has been written to
	 * the output dir. An entry that throws never gets here: its half written dir stays where
	 * it was, which is what keeps a failed run from replacing good results of a previous one.
	 *
	 * @throws EppicException if the id is too short to have a hash, or the move fails
	 */
	private void placeInDividedTree() throws EppicException {

		String entryId = modelAdaptor.getPdbInfo().getEntryId();
		if (entryId.length() < 3) {
			throw new EppicException(null, "Can't place entry " + entryId + " in a divided tree: "
					+ "its id is too short to have a 2 character hash", true);
		}

		Path src = params.getOutDir().toPath();
		Path dest = params.getDividedOutDir().toPath()
				.resolve(entryId.substring(1, 3))
				.resolve(entryId);

		try {
			Files.createDirectories(dest.getParent());
			// a rename can't replace a non-empty dir, so a recomputed entry's previous
			// results have to be removed first
			if (Files.exists(dest)) {
				LOGGER.info("Removing existing data for {} at {}", entryId, dest);
				deleteRecursively(dest);
			}
			// the tree is on the same filesystem as the output dir in any sane setup, so
			// this is a rename and not a copy
			Files.move(src, dest);
		} catch (IOException e) {
			throw new EppicException(e, "Could not move output dir " + src + " to " + dest
					+ ": " + e.getMessage(), true);
		}

		LOGGER.info("Moved output of {} to {}", entryId, dest);
		// so that anything looking at the output dir after this finds the entry where it is now
		params.setOutDir(dest.toFile());
	}

	private static void deleteRecursively(Path dir) throws IOException {
		// the walk has to be materialised before anything is deleted, and reverse order
		// puts a dir's contents before the dir itself
		List<Path> paths;
		try (Stream<Path> walk = Files.walk(dir)) {
			paths = walk.sorted(Comparator.reverseOrder()).toList();
		}
		for (Path path : paths) {
			Files.delete(path);
		}
	}

	private void findUniqueChains() {
		StringBuilder sb = new StringBuilder();
		sb.append("Unique sequences: ");
		
		for (EntityInfo chainCluster:pdb.getEntityInfos()) {

			if (chainCluster.getType() == EntityType.POLYMER) {
				// in mmCIF files some sugars are annotated as compounds with no chains linked to them, e.g. 3s26
				if (chainCluster.getChains().isEmpty()) continue;

				sb.append(DataModelAdaptor.getChainClusterString(chainCluster));
				sb.append(" ");
			}
		}
		
		LOGGER.info(sb.toString());
	}
	
	public long doFindEvolContext() throws EppicException {

		long start = System.currentTimeMillis();

		if (interfaces.size()==0) return System.currentTimeMillis() - start;
		
		findUniqueChains();

		cecs = new ChainEvolContextList(pdb, params);
		cecs.initUniProtVer(params);
		
		// a) getting the uniprot ids corresponding to the query (the pdb sequence)
		writeStep("Finding Homologs and Calculating Entropies");		
		cecs.retrieveQueryData(params);
		modelAdaptor.setUniProtVersion(cecs.getUniprotVer());
		
		// b) getting the homologs and sequence data and filtering it
		cecs.retrieveHomologs(params);

		// c) align
		cecs.align(params);
		
		// d) computing entropies
		cecs.computeEntropies(params);

		return System.currentTimeMillis() - start;
	}
	
	public long doEvolScoring() throws EppicException {
		long start = System.currentTimeMillis();

		if (interfaces.size()==0) return System.currentTimeMillis() - start;

		iecList = new InterfaceEvolContextList(interfaces, cecs, cofactorBurial);
		iecList.setUsePdbResSer(params.isUsePdbResSer());

		writeStep("Scoring Interfaces");
		
		if (params.isDoEvolScoring()) {

			// setting cut-offs
			iecList.setCoreRimScoreCutoff(params.getCoreRimScoreCutoff());
			iecList.setCoreSurfScoreCutoff(params.getCoreSurfScoreCutoff());
			iecList.setMinNumSeqs(params.getMinNumSeqs());
			
			// core-rim
			iecList.setCoreRimPredBsaToAsaCutoff(params.getCAcutoffForRimCore(), params.getMinAsaForSurface()); // calls calcRimAndCores as well
			iecList.scoreCoreRim();

			// core-surface
			iecList.setCoreSurfacePredBsaToAsaCutoff(params.getCAcutoffForZscore(), params.getMinAsaForSurface()); // calls calcRimAndCores as well
			iecList.scoreCoreSurface();

			// note this adds also the entropies to the residue details
			modelAdaptor.setEvolScores(iecList);
				
		}

		return System.currentTimeMillis() - start;
	}
	
	public long doCombinedScoring() throws EppicException {
		long start = System.currentTimeMillis();

		if (interfaces.size()==0) return System.currentTimeMillis() - start;
		
		// interface scoring
		List<CombinedPredictor> cps = new ArrayList<>();
		for (int i=0;i<iecList.size();i++) {
			CombinedPredictor cp = 
					new CombinedPredictor(iecList.get(i), gps.get(i), iecList.get(i).getEvolCoreRimPredictor(), iecList.get(i).getEvolCoreSurfacePredictor());
			cp.computeScores();
			cps.add(cp);
		}
		
		// interface cluster scoring
		List<CombinedClusterPredictor> ccps = new ArrayList<>();
		for (StructureInterfaceCluster interfaceCluster:interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF)) {
			List<CombinedPredictor> ccpsForCluster = new ArrayList<>();
			
			for (int i=0;i<interfaces.size();i++) {
				if ( interfaces.get(i+1).getCluster().getId()==interfaceCluster.getId()) {
					ccpsForCluster.add(cps.get(i));
				}
			}
			
			CombinedClusterPredictor ccp = new CombinedClusterPredictor(ccpsForCluster);

			ccp.computeScores();
			ccps.add(ccp);
			iecList.setCombinedClusterPredictor(interfaceCluster.getId(), ccp);
		}			

		modelAdaptor.setCombinedPredictors(cps, ccps);

		params.getProgressLog().println("Done scoring");

		return System.currentTimeMillis() - start;
	}

	/**
	 * @return the 3D lattice graph for display, built on first use
	 */
	private LatticeGraph3D getLatticeGraph3D() {
		if (latticeGraph3D == null) {
			latticeGraph3D = LatticeGraph3D.forDisplay(pdb, interfaces.getList());
		}
		return latticeGraph3D;
	}

	private void writeStep(String text) {
		if (stepsLogFile==null) return;
		try {
			PrintStream stepsLog = new PrintStream(stepsLogFile);
			stepsLog.println("step_num="+stepCount);
			stepsLog.println("step="+text);
			stepsLog.println("step_total="+STEPS_TOTAL);
			stepCount++;
			stepsLog.close();
		} catch(FileNotFoundException e) {
			LOGGER.error("Couldn't write to steps log file "+stepsLogFile);
		}
	}

	/**
	 * Run the full eppic analysis given a parameters object
	 * @param params the parameters
     * @param loadConfigFile whether to load the config file
	 */
	public void run(EppicParams params, boolean loadConfigFile) {
		this.params = params;
		run(loadConfigFile);
	}
	
	private void run(boolean loadConfigFile) {

		long start = System.currentTimeMillis();
		long loadPdbTime, findInterfTime, findAssembliesTime, geomScoringTime,
				findEvolContextTime, evolScoringTime, combinedScoringTime, assemblyScoringTime,
				writeTextOutputFilesTime, writeCoordFilesTime, writeAssemblyDiagramsTime, writeFinalFilesTime;
		findEvolContextTime = evolScoringTime = combinedScoringTime = 0;

		try {

			// output dirs must exist before anything is written to them, including the log file (which is in outDir)
			createOutputDirs();

			// this has to come after getting the command line args, since it reads the location and name of log file from those
			setUpLogging();
			
			logBuildAndHost();

			if (loadConfigFile) loadConfigFile();
			
			// 0 load pdb
			loadPdbTime = doLoadPdb();

			// 1 finding interfaces
			findInterfTime = doFindInterfaces();
					
			// TODO call doHBPlus when fixed
			// try hbplus if executable is set, writes pdb files needed for it (which then are overwritten in doWritePdbFiles)
			//doHBPlus();
			
			geomScoringTime = doGeomScoring();

			if (params.isDoEvolScoring()) {
				// 3 finding evolutionary context		
				findEvolContextTime = doFindEvolContext();

				// 4 scoring
				evolScoringTime = doEvolScoring();
				
				// 5 combined scoring
				combinedScoringTime = doCombinedScoring();
				
			}
			
			// 6 find the assemblies, scoring them with the cluster probabilities if there are any,
			// and predict the most likely assembly
			findAssembliesTime = doFindAssemblies();

			assemblyScoringTime = doAssemblyScoring();
			
			// 7 write TSV files (only if not in -w) 	
			writeTextOutputFilesTime = doWriteTextOutputFiles();
			
			// 8 write coordinate files (in -p or -l) and pymol png files (-l)
			writeCoordFilesTime = doWriteCoordFiles();
			
			// 9 write assembly diagrams (only if in -P)
			writeAssemblyDiagramsTime = doWriteAssemblyDiagrams();
			
			// 10 writing out the model: the serialized file and "finish" file for web ui (-w),
			//    and/or the db record (-M)
			writeFinalFilesTime = doWriteFinalFiles();

			long end = System.currentTimeMillis();
			String partialTimingsStr = "[loadPdbTime, findInterfTime, findAssembliesTime, geomScoringTime, " +
					"findEvolContextTime, evolScoringTime, combinedScoringTime, assemblyScoringTime, " +
					"twriteTextOutputFilesTime, writeCoordFilesTime, writeAssemblyDiagramsTime, writeFinalFilesTime]";
			LOGGER.info("Finished successfully (total runtime {}s). Partial timings in ms {}: {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}",
					(end-start)/1000L, partialTimingsStr,
					loadPdbTime, findInterfTime, findAssembliesTime, geomScoringTime,
					findEvolContextTime, evolScoringTime, combinedScoringTime, assemblyScoringTime,
					writeTextOutputFilesTime, writeCoordFilesTime, writeAssemblyDiagramsTime, writeFinalFilesTime);

		} catch (Exception e) {
            if (e instanceof EppicException) {
                LOGGER.error(e.getMessage());
            } else {
                StringBuilder stack = new StringBuilder();
                for (StackTraceElement el : e.getStackTrace())
                    stack.append("\tat ").append(el.toString()).append("\n");
                LOGGER.error("Unexpected error. Stack trace:\n{}\n{}\nPlease report a bug to " + EppicParams.CONTACT_EMAIL, e, stack.toString());
            }
            // especially important for MainMultiInput to handle problems per entry run
            throw new RuntimeException(e);
		}

	}
	
	public DataModelAdaptor getDataModelAdaptor() {
		return modelAdaptor;
	}
	

}
