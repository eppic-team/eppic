package eppic.assembly.xtal;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import javax.vecmath.Matrix4d;

import org.biojava.nbio.structure.Structure;
import org.biojava.nbio.structure.StructureException;
import org.biojava.nbio.structure.StructureIO;
import org.biojava.nbio.structure.align.util.AtomCache;
import org.biojava.nbio.structure.contact.StructureInterfaceList;
import org.biojava.nbio.structure.io.FileParsingParameters;
import org.biojava.nbio.structure.xtal.CrystalBuilder;

import eppic.EppicParams;
import eppic.NcsOpsUtils;

/**
 * Loads structures and computes their interfaces the way Main does, for tests.
 */
public class XtalTestUtils {

	public static Structure getStructure(String pdbId) throws IOException, StructureException {
		AtomCache cache = new AtomCache();
		FileParsingParameters params = new FileParsingParameters();
		params.setAlignSeqRes(true);
		cache.setFileParsingParams(params);
		StructureIO.setAtomCache(cache);
		return StructureIO.getStructure(pdbId);
	}

	/**
	 * Interfaces as in Main: NCS expansion, distance cutoff, ASA with the default number of
	 * sphere points, area cutoff and clustering. The structure is NCS-expanded in place.
	 */
	public static StructureInterfaceList getInterfaces(Structure s) {
		CrystalBuilder cb;
		NcsOpsUtils.removeCrystallographicNcsOps(s);
		if (s.getCrystallographicInfo() != null && s.getCrystallographicInfo().getNcsOperators() != null) {
			Map<String, String> chainOrigNames = new HashMap<>();
			Map<String, Matrix4d> chainNcsOps = new HashMap<>();
			CrystalBuilder.expandNcsOps(s, chainOrigNames, chainNcsOps);
			cb = new CrystalBuilder(s, chainOrigNames, chainNcsOps);
		} else {
			cb = new CrystalBuilder(s);
		}
		StructureInterfaceList interfaces = cb.getUniqueInterfaces(EppicParams.INTERFACE_DIST_CUTOFF);
		interfaces.calcAsas(EppicParams.DEF_NSPHEREPOINTS_ASA_CALC, Runtime.getRuntime().availableProcessors(),
				EppicParams.DEF_MIN_SIZE_COFACTOR_FOR_ASA);
		interfaces.removeInterfacesBelowArea(EppicParams.MIN_INTERFACE_AREA_TO_KEEP);
		interfaces.getClusters(EppicParams.CLUSTERING_CONTACT_OVERLAP_SCORE_CUTOFF);
		return interfaces;
	}

	public static UnitCellGraph getUnitCellGraph(String pdbId) throws IOException, StructureException {
		Structure s = getStructure(pdbId);
		StructureInterfaceList interfaces = getInterfaces(s);
		return UnitCellGraph.build(s, interfaces.getList());
	}
}
