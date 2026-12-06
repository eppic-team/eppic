package eppic.assembly.enumeration;

/**
 * A union-find over the nodes of the unit-cell graph that also tracks, for each node,
 * its lattice offset (which cell it sits in) relative to its parent, so that it can
 * detect when an added edge closes a cycle with a non-zero net translation (i.e.
 * the component becomes infinite).
 * <p>
 * No path compression is done, so that every merge can be undone exactly, in
 * reverse order, with {@link #mark()} and {@link #rollback(int)}. Union by rank keeps
 * trees of logarithmic height.
 * <p>
 * Roots also keep the component size and a count of nodes per entity, so that
 * monotone constraints can be checked on merged components.
 */
public class OffsetUnionFind {

	/** Result of {@link #addEdge}. */
	public enum AddResult {
		/** two components were merged */
		MERGED,
		/** the edge closed a cycle with zero net translation: nothing changed */
		CYCLE_OK,
		/** the edge closed a cycle with non-zero net translation: the component is infinite. Nothing changed. */
		INFINITE
	}

	private final int[] parent;
	/** offset of each node relative to its parent, as x,y,z triplets */
	private final int[] offset;
	private final int[] rank;
	private final int[] size;
	/** per-root counts of nodes per entity index, as rows of numEntities */
	private final int[] entityCounts;
	private final int numEntities;

	/** undo stack: attached root, new parent root, whether the parent's rank was incremented */
	private int[] undoAttached;
	private int[] undoParent;
	private boolean[] undoRankIncr;
	private int undoTop = 0;

	// scratch output of find
	private final int[] foundOffset = new int[3];

	/**
	 * @param entityIndices for each node, its entity as an index in [0, numEntities)
	 * @param numEntities number of distinct entities
	 */
	public OffsetUnionFind(int[] entityIndices, int numEntities) {
		int n = entityIndices.length;
		this.numEntities = numEntities;
		parent = new int[n];
		offset = new int[3 * n];
		rank = new int[n];
		size = new int[n];
		entityCounts = new int[n * numEntities];
		for (int i = 0; i < n; i++) {
			parent[i] = i;
			size[i] = 1;
			entityCounts[i * numEntities + entityIndices[i]] = 1;
		}
		int cap = Math.max(1, n);
		undoAttached = new int[cap];
		undoParent = new int[cap];
		undoRankIncr = new boolean[cap];
	}

	public int size() {
		return parent.length;
	}

	/**
	 * Find the root of node i. Afterwards {@link #lastOffset()} holds the offset of
	 * i relative to the root.
	 * @return the root
	 */
	public int find(int i) {
		int x = 0, y = 0, z = 0;
		while (parent[i] != i) {
			x += offset[3 * i];
			y += offset[3 * i + 1];
			z += offset[3 * i + 2];
			i = parent[i];
		}
		foundOffset[0] = x;
		foundOffset[1] = y;
		foundOffset[2] = z;
		return i;
	}

	/**
	 * @return the offset relative to its root of the node passed to the last {@link #find(int)} call.
	 * The array is reused by the next call.
	 */
	public int[] lastOffset() {
		return foundOffset;
	}

	/**
	 * Convenience: the offset of node i relative to its root.
	 */
	public CellTranslation offsetToRoot(int i) {
		find(i);
		return new CellTranslation(foundOffset[0], foundOffset[1], foundOffset[2]);
	}

	/**
	 * Add the edge u -> v with translation t, meaning v's position equals u's position plus t.
	 */
	public AddResult addEdge(int u, int v, int tx, int ty, int tz) {
		int ru = find(u);
		int oux = foundOffset[0], ouy = foundOffset[1], ouz = foundOffset[2];
		int rv = find(v);
		int ovx = foundOffset[0], ovy = foundOffset[1], ovz = foundOffset[2];

		// position of rv relative to ru: pos(rv) - pos(ru) = ou + t - ov
		int dx = oux + tx - ovx;
		int dy = ouy + ty - ovy;
		int dz = ouz + tz - ovz;

		if (ru == rv) {
			return (dx == 0 && dy == 0 && dz == 0) ? AddResult.CYCLE_OK : AddResult.INFINITE;
		}

		int attached, newParent;
		if (rank[ru] < rank[rv]) {
			// attach ru under rv: offset(ru) = pos(ru) - pos(rv) = -d
			attached = ru;
			newParent = rv;
			dx = -dx;
			dy = -dy;
			dz = -dz;
		} else {
			attached = rv;
			newParent = ru;
		}
		boolean rankIncr = rank[attached] == rank[newParent];

		parent[attached] = newParent;
		offset[3 * attached] = dx;
		offset[3 * attached + 1] = dy;
		offset[3 * attached + 2] = dz;
		if (rankIncr) rank[newParent]++;
		size[newParent] += size[attached];
		int a = attached * numEntities, p = newParent * numEntities;
		for (int e = 0; e < numEntities; e++) {
			entityCounts[p + e] += entityCounts[a + e];
		}
		push(attached, newParent, rankIncr);
		return AddResult.MERGED;
	}

	public AddResult addEdge(int u, int v, CellTranslation t) {
		return addEdge(u, v, t.x(), t.y(), t.z());
	}

	/**
	 * @return the current height of the undo stack, to pass later to {@link #rollback(int)}
	 */
	public int mark() {
		return undoTop;
	}

	/**
	 * Undo merges, in reverse order, until the undo stack is back to the given height.
	 */
	public void rollback(int mark) {
		while (undoTop > mark) {
			undoTop--;
			int attached = undoAttached[undoTop];
			int p = undoParent[undoTop];
			size[p] -= size[attached];
			int ao = attached * numEntities, po = p * numEntities;
			for (int e = 0; e < numEntities; e++) {
				entityCounts[po + e] -= entityCounts[ao + e];
			}
			if (undoRankIncr[undoTop]) rank[p]--;
			parent[attached] = attached;
			offset[3 * attached] = 0;
			offset[3 * attached + 1] = 0;
			offset[3 * attached + 2] = 0;
		}
	}

	/**
	 * @return the size of the component of the given root (only valid for roots)
	 */
	public int componentSize(int root) {
		return size[root];
	}

	/**
	 * @return the number of nodes of the given entity index in the component of the given root (only valid for roots)
	 */
	public int entityCount(int root, int entityIndex) {
		return entityCounts[root * numEntities + entityIndex];
	}

	private void push(int attached, int newParent, boolean rankIncr) {
		if (undoTop == undoAttached.length) {
			int cap = undoAttached.length * 2;
			undoAttached = java.util.Arrays.copyOf(undoAttached, cap);
			undoParent = java.util.Arrays.copyOf(undoParent, cap);
			undoRankIncr = java.util.Arrays.copyOf(undoRankIncr, cap);
		}
		undoAttached[undoTop] = attached;
		undoParent[undoTop] = newParent;
		undoRankIncr[undoTop] = rankIncr;
		undoTop++;
	}
}
