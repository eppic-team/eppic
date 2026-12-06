package eppic.assembly.enumeration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.Test;

import eppic.assembly.enumeration.TestLattice.Vertex;

public class CanonicalFormTest {

	/** heterologous ring of n chains of one entity */
	private static String ring(int n, int[] order) {
		TestLattice l = new TestLattice();
		Vertex[] vs = new Vertex[n];
		// add vertices in the given order, to check independence from vertex order
		for (int i : order) vs[i] = l.v("A", i, 1);
		for (int i = 0; i < n; i++) l.hetero(vs[i], vs[(i + 1) % n], 1, 0, 0, 0);
		return CanonicalForm.of(l.graph);
	}

	@Test
	public void testVertexOrderIndependence() {
		Random r = new Random(42);
		String ref = ring(6, new int[] { 0, 1, 2, 3, 4, 5 });
		for (int trial = 0; trial < 20; trial++) {
			List<Integer> perm = new ArrayList<>();
			for (int i = 0; i < 6; i++) perm.add(i);
			Collections.shuffle(perm, r);
			assertEquals(ref, ring(6, perm.stream().mapToInt(Integer::intValue).toArray()));
		}
	}

	@Test
	public void testDistinguishesLabels() {
		// A-B dimer with cluster 1 vs cluster 2
		TestLattice l1 = new TestLattice();
		l1.hetero(l1.v("A", 0, 1), l1.v("B", 0, 2), 1, 0, 0, 0);
		TestLattice l2 = new TestLattice();
		l2.hetero(l2.v("A", 0, 1), l2.v("B", 0, 2), 2, 0, 0, 0);
		assertNotEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l2.graph));

		// A-A dimer vs A-B dimer
		TestLattice l3 = new TestLattice();
		l3.hetero(l3.v("A", 0, 1), l3.v("A", 1, 1), 1, 0, 0, 0);
		assertNotEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l3.graph));
	}

	@Test
	public void testDirectionMatters() {
		// a path A->A->A (head to tail) vs A<-A->A (both tails on the middle chain)
		TestLattice l1 = new TestLattice();
		Vertex a = l1.v("A", 0, 1), b = l1.v("A", 1, 1), c = l1.v("A", 2, 1);
		l1.hetero(a, b, 1, 0, 0, 0);
		l1.hetero(b, c, 1, 0, 0, 0);
		TestLattice l2 = new TestLattice();
		a = l2.v("A", 0, 1);
		b = l2.v("A", 1, 1);
		c = l2.v("A", 2, 1);
		l2.hetero(b, a, 1, 0, 0, 0);
		l2.hetero(b, c, 1, 0, 0, 0);
		assertNotEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l2.graph));
		// reversing all edges of the first one gives an isomorphic graph
		TestLattice l3 = new TestLattice();
		a = l3.v("A", 0, 1);
		b = l3.v("A", 1, 1);
		c = l3.v("A", 2, 1);
		l3.hetero(c, b, 1, 0, 0, 0);
		l3.hetero(b, a, 1, 0, 0, 0);
		assertEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l3.graph));
	}

	@Test
	public void testMultiEdges() {
		TestLattice l1 = new TestLattice();
		Vertex a = l1.v("A", 0, 1), b = l1.v("A", 1, 1);
		l1.iso(a, b, 1, 0, 0, 0);
		l1.iso(a, b, 2, 0, 0, 0);
		TestLattice l2 = new TestLattice();
		a = l2.v("A", 0, 1);
		b = l2.v("A", 1, 1);
		l2.iso(a, b, 1, 0, 0, 0);
		assertNotEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l2.graph));
	}

	@Test
	public void testRegularNonIsomorphic() {
		// two 2-regular graphs on 6 vertices: a 6-ring vs two 3-rings (same refinement colours)
		TestLattice l1 = new TestLattice();
		Vertex[] v = new Vertex[6];
		for (int i = 0; i < 6; i++) v[i] = l1.v("A", i, 1);
		for (int i = 0; i < 6; i++) l1.iso(v[i], v[(i + 1) % 6], 1, 0, 0, 0);
		TestLattice l2 = new TestLattice();
		for (int i = 0; i < 6; i++) v[i] = l2.v("A", i, 1);
		for (int i = 0; i < 3; i++) {
			l2.iso(v[i], v[(i + 1) % 3], 1, 0, 0, 0);
			l2.iso(v[3 + i], v[3 + (i + 1) % 3], 1, 0, 0, 0);
		}
		assertNotEquals(CanonicalForm.of(l1.graph), CanonicalForm.of(l2.graph));
	}
}
