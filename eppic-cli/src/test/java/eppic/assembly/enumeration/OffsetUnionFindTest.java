package eppic.assembly.enumeration;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

import eppic.assembly.enumeration.OffsetUnionFind.AddResult;

public class OffsetUnionFindTest {

	private static final CellTranslation X = new CellTranslation(1, 0, 0);
	private static final CellTranslation Y = new CellTranslation(0, 1, 0);

	@Test
	public void testMergeTracksOffsets() {
		OffsetUnionFind uf = new OffsetUnionFind(new int[] { 0, 0, 0, 0 }, 1);
		assertEquals(AddResult.MERGED, uf.addEdge(0, 1, X));
		assertEquals(AddResult.MERGED, uf.addEdge(2, 3, Y));
		assertEquals(AddResult.MERGED, uf.addEdge(1, 2, CellTranslation.ZERO));
		// positions relative to node 0: 1 at +x, 2 at +x, 3 at +x+y
		CellTranslation p0 = uf.offsetToRoot(0);
		assertEquals(X, uf.offsetToRoot(1).minus(p0));
		assertEquals(X, uf.offsetToRoot(2).minus(p0));
		assertEquals(X.plus(Y), uf.offsetToRoot(3).minus(p0));
		assertEquals(4, uf.componentSize(uf.find(0)));
	}

	@Test
	public void testCycles() {
		OffsetUnionFind uf = new OffsetUnionFind(new int[] { 0, 0, 0 }, 1);
		uf.addEdge(0, 1, X);
		uf.addEdge(1, 2, Y);
		// closing with zero net translation: 2 -> 0 by -x-y
		assertEquals(AddResult.CYCLE_OK, uf.addEdge(2, 0, X.plus(Y).negate()));
		// same thing expressed in the other direction
		assertEquals(AddResult.CYCLE_OK, uf.addEdge(0, 2, X.plus(Y)));
		// closing with a net translation
		assertEquals(AddResult.INFINITE, uf.addEdge(2, 0, CellTranslation.ZERO));
		// self contact with a translation
		assertEquals(AddResult.INFINITE, uf.addEdge(1, 1, X));
		assertEquals(AddResult.CYCLE_OK, uf.addEdge(1, 1, CellTranslation.ZERO));
	}

	@Test
	public void testRollbackRestoresState() {
		OffsetUnionFind uf = new OffsetUnionFind(new int[] { 0, 1, 0, 1 }, 2);
		uf.addEdge(0, 1, X);
		int mark = uf.mark();
		uf.addEdge(2, 3, Y);
		uf.addEdge(1, 3, X);
		int r = uf.find(0);
		assertEquals(4, uf.componentSize(r));
		assertEquals(2, uf.entityCount(r, 0));
		assertEquals(2, uf.entityCount(r, 1));

		uf.rollback(mark);
		assertEquals(mark, uf.mark());
		r = uf.find(0);
		assertEquals(r, uf.find(1));
		assertEquals(2, uf.componentSize(r));
		assertEquals(1, uf.entityCount(r, 0));
		assertEquals(1, uf.entityCount(r, 1));
		assertNotEquals(r, uf.find(2));
		assertEquals(uf.find(2), 2);
		assertEquals(uf.find(3), 3);
		assertEquals(CellTranslation.ZERO, uf.offsetToRoot(2));
		assertEquals(X, uf.offsetToRoot(1).minus(uf.offsetToRoot(0)));

		// after a rollback the previously consistent cycle is gone, and a different one can be added
		assertEquals(AddResult.MERGED, uf.addEdge(1, 3, CellTranslation.ZERO));

		uf.rollback(0);
		for (int i = 0; i < 4; i++) {
			assertEquals(i, uf.find(i));
			assertEquals(1, uf.componentSize(i));
		}
	}
}
