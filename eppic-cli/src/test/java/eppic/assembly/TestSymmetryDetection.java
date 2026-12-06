package eppic.assembly;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.biojava.nbio.structure.StructureException;
import org.junit.Test;

import eppic.assembly.xtal.XtalAssemblies;
import eppic.assembly.xtal.XtalAssembly;

/**
 * Test for symmetry detection issues.
 *
 * See https://github.com/eppic-team/eppic/issues/55 : symmetry detection can't be done
 * by counting multiplicity of edges only.
 *
 * Also testing detection for heteromers
 *
 * @author duarte_j
 *
 */
public class TestSymmetryDetection {

	@Test
	public void test3hbxD3Assembly() throws IOException, StructureException {
		// 3hbx assembly {1,2,4} is a D3, but interface 4 is multiplicity 6
		assertSymmetry("3hbx", "{1,2,4}", "D3");
	}

	@Test
	public void test1s3fD3Assembly() throws IOException, StructureException {
		assertSymmetry("1s3f", "{1,2,4,5}", "D3");
	}

	@Test
	public void test1j1jD4Assembly() throws IOException, StructureException {
		assertSymmetry("1j1j", "{1,2}", "D4");
	}

	@Test
	public void test4hi5C4Assembly() throws IOException, StructureException {
		// 4hi5, assembly {1,3}: a C4 assembly with cross-interfaces
		assertSymmetry("4hi5", "{1,3}", "C4");
	}

	@Test
	public void test3r93D4HeteromericAssembly() throws IOException, StructureException {
		// 3r93, heteromer with one entity a peptide: interfaces are tangled
		assertSymmetry("3r93", "{1,2,4,7}", "D4");
	}

	@Test
	public void test6sqkC2HeteromericAssembly() throws IOException, StructureException {
		// 6sqk {1,6}: A2B2 C2; the two copies of entity B have different observed residues and
		// fall below the sequence coverage threshold, so they must be clustered by entity
		assertSymmetry("6sqk", "{1,6}", "C2");
	}

	@Test
	public void test3l76PseudoSymmetricDimer() throws IOException, StructureException {
		// 3l76 {7}: NCS dimer with a 100° rotation between the copies. The graph says C2, as
		// production; coordinate-based detection said C1
		assertSymmetry("3l76", "{7}", "C2");
	}

	@Test
	public void test6dwcPseudoSymmetricDimers() throws IOException, StructureException {
		// 6dwc: heavy chain copies related by a 157° rotation, C2 as in production.
		// {8} is disjoint: a light chain monomer and the heavy chain dimer
		XtalAssemblies assemblies = TestLatticeGraph.getXtalAssemblies("6dwc");
		assertEquals(new HashSet<>(Arrays.asList("1C1", "2C2")), getKinds(find(assemblies, "{8}")));
		assertEquals(new HashSet<>(Arrays.asList("4C2")), getKinds(find(assemblies, "{1,8}")));
	}

	@Test
	public void test3fzjD2Assembly() throws IOException, StructureException {
		assertSymmetry("3fzj", "{1,2}", "D2");
	}

	@Test
	public void test1auyIcosahedralAssembly() throws IOException, StructureException {
		// 1auy is a T=3 viral capsid structure with ncs ops that we expand together with space group ops 
		// to produce the full assembly. The largest assembly should be the full icosahedron
		XtalAssemblies assemblies = TestLatticeGraph.getXtalAssemblies("1auy");
		// {}, {3} C2, {2} C3, {1} pentamers + hexamers, {1,2,3} the icosahedron
		assertEquals(assemblies.getAssemblies().toString(), 5, assemblies.size());

		// the icosahedron, as production's {2,3}: cluster 1 doesn't change the split, the largest
		// set passing the equivalence filter is reported
		XtalAssembly ico = find(assemblies, "{1,2,3}");
		assertEquals(1, ico.getDescription().size());
		assertEquals("I", ico.getDescription().get(0).getSymmetry());
		assertEquals(180, ico.getDescription().get(0).getSize());

		// the quasi-equivalent contacts of cluster 1 split the capsid into 12 pentamers and 20
		// hexamers: every chain has the same contacts, so it passes the equivalence filter (the
		// old enumeration rejected it, for having different assemblies of the same entity)
		XtalAssembly penthex = find(assemblies, "{1}");
		assertTrue(penthex.isDisjoint());
		assertEquals(new HashSet<>(Arrays.asList("5C5", "6C6")), getKinds(penthex));
	}

	/**
	 * @return size and symmetry of every kind of the assembly, e.g. "2C2"
	 */
	private static Set<String> getKinds(XtalAssembly a) {
		Set<String> kinds = new HashSet<>();
		for (AssemblyDescription d : a.getDescription()) kinds.add(d.getSize() + d.getSymmetry());
		return kinds;
	}

	private static void assertSymmetry(String pdbId, String clusterIds, String symmetry) throws IOException, StructureException {
		XtalAssemblies assemblies = TestLatticeGraph.getXtalAssemblies(pdbId);
		assertEquals(pdbId + " " + clusterIds, symmetry, find(assemblies, clusterIds).getDescription().get(0).getSymmetry());
	}

	private static XtalAssembly find(XtalAssemblies assemblies, String clusterIds) {
		for (XtalAssembly a : assemblies) {
			if (a.toString().equals(clusterIds)) return a;
		}
		fail("No assembly " + clusterIds + " among " + assemblies.getAssemblies());
		return null;
	}
}
