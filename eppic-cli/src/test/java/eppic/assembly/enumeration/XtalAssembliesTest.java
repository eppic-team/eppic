package eppic.assembly.enumeration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.vecmath.Matrix4d;

import org.biojava.nbio.structure.StructureException;
import org.junit.BeforeClass;
import org.junit.Test;

import eppic.assembly.AssemblyDescription;
import eppic.assembly.PointGroupSymmetry;
import eppic.assembly.enumeration.LatticeGraphData.Entry;
import eppic.assembly.xtal.UnitCellGraph;
import eppic.assembly.xtal.XtalAssemblies;
import eppic.assembly.xtal.XtalAssembly;
import eppic.assembly.xtal.XtalTestUtils;
import eppic.commons.util.CallType;

/**
 * Checks the reported assemblies of {@link XtalAssemblies}, built from structures, against the
 * EPPIC production assemblies: same clusters, symmetries and compositions.
 */
public class XtalAssembliesTest {

	private static final String[] PDB_IDS = { "1smt", "4hhb", "1j1j", "3hbx", "1a99", "1r1z", "2a7n", "5j11", "1s3f" };

	private static Map<String, Entry> entries;

	@BeforeClass
	public static void setUp() throws IOException {
		entries = LatticeGraphData.load();
	}

	/**
	 * Same assemblies as production, with the same symmetry and composition per kind. Ids are
	 * compared only for entries without disjoint assemblies: production sorted disjoint ones by the
	 * size of whichever kind came first, here they are sorted by their largest kind.
	 */
	@Test
	public void testSameAsProduction() throws IOException, StructureException {
		Map<String, Map<String, List<String>>> prodContents = new HashMap<>();
		Map<String, Map<String, Integer>> prodIds = new HashMap<>();
		Set<String> withDisjoint = new HashSet<>();
		try (BufferedReader br = new BufferedReader(new InputStreamReader(
				XtalAssembliesTest.class.getResourceAsStream("/eppic/assembly/enumeration/prod-assembly-contents.txt")))) {
			String line;
			while ((line = br.readLine()) != null) {
				if (line.startsWith("#") || line.isBlank()) continue;
				String[] f = line.split("\t");
				List<String> contents = Arrays.asList(f[3].split(" \\+ "));
				prodContents.computeIfAbsent(f[0], k -> new HashMap<>()).put(f[2], sorted(contents));
				prodIds.computeIfAbsent(f[0], k -> new HashMap<>()).put(f[2], Integer.parseInt(f[1]));
				if (contents.size() > 1) withDisjoint.add(f[0]);
			}
		}

		for (String pdbId : PDB_IDS) {
			assertNotNull(pdbId, entries.get(pdbId));
			XtalAssemblies xa = new XtalAssemblies(XtalTestUtils.getUnitCellGraph(pdbId),
					XtalAssemblies.getDefaultOptions(null));
			assertFalse(xa.isScored());

			Map<String, List<String>> contents = new HashMap<>();
			for (XtalAssembly a : xa) {
				List<String> l = new ArrayList<>();
				for (AssemblyDescription d : a.getDescription()) l.add(d.getSymmetry() + ":" + d.getCompositionRepChainIds());
				contents.put(a.toString(), sorted(l));
				assertNull(a.getCall());
				if (!withDisjoint.contains(pdbId)) {
					assertEquals(pdbId + " " + a, prodIds.get(pdbId).get(a.toString()), Integer.valueOf(a.getId()));
				}
			}
			assertEquals(pdbId, prodContents.get(pdbId), contents);

			for (int i = 1; i < xa.size(); i++) {
				assertTrue(pdbId, xa.getAssemblies().get(i - 1).getMaxNumChains() <= xa.getAssemblies().get(i).getMaxNumChains());
			}
		}
	}

	@Test
	public void testDescriptionsAndPacking() throws IOException, StructureException {
		for (String pdbId : PDB_IDS) {
			XtalAssemblies xa = new XtalAssemblies(XtalTestUtils.getUnitCellGraph(pdbId),
					XtalAssemblies.getDefaultOptions(null));
			for (XtalAssembly a : xa) {
				int numChains = 0;
				for (AssemblyDescription d : a.getDescription()) {
					assertNotEquals(pdbId + " " + a, PointGroupSymmetry.UNKNOWN, d.getSymmetry());
					assertEquals(pdbId + " " + a, d.getSize(), d.getChainIds().split(",").length);
					numChains += d.getSize();
				}
				assertEquals(pdbId + " " + a, a.getKinds().size(), a.getDescription().size());
				assertEquals(pdbId + " " + a, a.isDisjoint(), a.getKinds().size() > 1);
				assertEquals(pdbId + " " + a, numChains, a.getPackedOperators().size());
				for (Map.Entry<eppic.assembly.xtal.XtalChainVertex, Matrix4d> e : a.getPackedOperators().entrySet()) {
					assertNotNull(a.getPackedOperator(e.getKey().getChainId(), e.getKey().getOperatorId()));
				}
			}
		}
	}

	@Test
	public void testScoring() throws IOException, StructureException {
		UnitCellGraph ucg = XtalTestUtils.getUnitCellGraph("4hhb");
		Map<Integer, Double> probs = new HashMap<>();
		for (int c : ucg.getClusterIds()) probs.put(c, c <= 2 ? 0.9 : 0.1);
		XtalAssemblies xa = new XtalAssemblies(ucg, XtalAssemblies.getDefaultOptions(probs));
		assertTrue(xa.isScored());
		double sum = 0;
		int numBio = 0;
		XtalAssembly best = null;
		for (XtalAssembly a : xa) {
			sum += a.getScore();
			assertNotNull(a.getCallReason());
			if (a.getCall() == CallType.BIO) {
				numBio++;
				best = a;
			}
		}
		assertEquals(1.0, sum, 1e-9);
		assertEquals(1, numBio);
		for (XtalAssembly a : xa) assertTrue(a.getScore() <= best.getScore());
		assertEquals(best.getScore(), best.getConfidence(), 1e-12);
	}

	@Test
	public void testWriteFiles() throws IOException, StructureException {
		XtalAssemblies xa = new XtalAssemblies(XtalTestUtils.getUnitCellGraph("4hhb"), XtalAssemblies.getDefaultOptions(null));
		File dir = Files.createTempDirectory("xtalassemblies").toFile();
		for (XtalAssembly a : xa) {
			File cif = new File(dir, a.getId() + ".cif.gz");
			File pdb = new File(dir, a.getId() + ".pdb.gz");
			a.writeToMmCifFile(cif);
			a.writeToPdbFile(pdb);
			assertTrue(cif.length() > 0);
			assertTrue(pdb.length() > 0);
			cif.delete();
			pdb.delete();
		}
		dir.delete();
	}

	private static List<String> sorted(List<String> l) {
		List<String> s = new ArrayList<>(l);
		Collections.sort(s);
		return s;
	}
}
