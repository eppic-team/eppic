package eppic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.BeforeClass;
import org.junit.Test;

import eppic.model.db.AssemblyContentDB;
import eppic.model.db.AssemblyDB;
import eppic.model.db.GraphNodeDB;
import eppic.model.db.PdbInfoDB;

/**
 * Runs the whole pipeline (geometry only) and checks the assemblies in the data model against
 * the EPPIC production ones: same cluster sets, symmetries and compositions; plus the
 * annotations of the new enumeration, pruned with the geometry-only cluster probabilities.
 */
public class TestXtalAssembliesEndToEnd {

	private static final String[] PDB_IDS = { "1smt", "4hhb", "5j11" };

	private static Map<String, Map<String, List<String>>> prodContents;

	@BeforeClass
	public static void setUp() throws IOException {
		prodContents = new HashMap<>();
		try (BufferedReader br = new BufferedReader(new InputStreamReader(TestXtalAssembliesEndToEnd.class
				.getResourceAsStream("/eppic/assembly/enumeration/prod-assembly-contents.txt")))) {
			String line;
			while ((line = br.readLine()) != null) {
				if (line.startsWith("#") || line.isBlank()) continue;
				String[] f = line.split("\t");
				prodContents.computeIfAbsent(f[0], k -> new HashMap<>()).put(f[2], sorted(Arrays.asList(f[3].split(" \\+ "))));
			}
		}
	}

	@Test
	public void testSameAsProduction() throws IOException {
		for (String pdbId : PDB_IDS) {
			File outDir = Files.createTempDirectory("eppicTestXtalAssemblies").toFile();
			Main m = new Main();
			m.run(Utils.generateEppicParams(pdbId, outDir), false);
			PdbInfoDB pdbInfo = m.getDataModelAdaptor().getPdbInfo();

			Map<String, List<String>> contents = new HashMap<>();
			for (AssemblyDB a : pdbInfo.getValidAssemblies()) {
				List<String> l = new ArrayList<>();
				for (AssemblyContentDB c : a.getAssemblyContents()) l.add(c.getSymmetry() + ":" + c.getCompositionRepChainIds());
				contents.put(a.getInterfaceClusterIds(), sorted(l));
				assertEquals(pdbId + " " + a.getInterfaceClusterIds(), a.getAssemblyContents().size() > 1, a.isDisjoint());

				// every chain of the packed structure has its operator
				int numIn3d = 0;
				for (GraphNodeDB n : a.getGraphNodes()) if (n.isIn3dStructure()) numIn3d++;
				int numChains = 0;
				for (AssemblyContentDB c : a.getAssemblyContents()) numChains += c.getMmSize();
				assertEquals(pdbId + " " + a.getInterfaceClusterIds(), numChains, numIn3d);
			}
			assertEquals(pdbId, prodContents.get(pdbId), contents);

			// the unit cell assembly is still there
			assertNotNull(pdbId, pdbInfo.getAssemblies().stream().filter(AssemblyDB::isUnitCellAssembly).findFirst().orElse(null));

			// the search is pruned with the geometry-only probabilities: only by branches of
			// negligible probability, which leave the production assemblies in place
			assertFalse(pdbId, pdbInfo.isAssemblyEnumTruncated());
			assertEquals(pdbId, pdbInfo.getAssemblyEnumNumPrunedBranches() == 0, pdbInfo.isExhaustiveAssemblyEnumeration());
			assertTrue(pdbId, pdbInfo.getAssemblyEnumPrunedProbability() >= 0);
			assertTrue(pdbId, pdbInfo.getAssemblyEnumPrunedProbability() < 1e-3);
			assertTrue(pdbId, pdbInfo.getAssemblyEnumNumSplits() >= pdbInfo.getValidAssemblies().size());
			assertTrue(pdbId, pdbInfo.getAssemblyEnumNumClusterSets() >= pdbInfo.getAssemblyEnumNumSplits());
			assertEquals(pdbId, pdbInfo.getInterfaceClusters().size(), pdbInfo.getAssemblyEnumNumClusters());

			for (File f : outDir.listFiles()) f.delete();
			outDir.delete();
		}
	}

	private static List<String> sorted(List<String> l) {
		List<String> s = new ArrayList<>(l);
		Collections.sort(s);
		return s;
	}
}
