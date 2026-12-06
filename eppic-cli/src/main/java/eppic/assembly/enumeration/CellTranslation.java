package eppic.assembly.enumeration;

/**
 * An integer lattice vector: a shift by a whole number of unit cells.
 */
public record CellTranslation(int x, int y, int z) {

	public static final CellTranslation ZERO = new CellTranslation(0, 0, 0);

	public CellTranslation plus(CellTranslation o) {
		return new CellTranslation(x + o.x, y + o.y, z + o.z);
	}

	public CellTranslation minus(CellTranslation o) {
		return new CellTranslation(x - o.x, y - o.y, z - o.z);
	}

	public CellTranslation negate() {
		return new CellTranslation(-x, -y, -z);
	}

	public boolean isZero() {
		return x == 0 && y == 0 && z == 0;
	}

	@Override
	public String toString() {
		return "(" + x + "," + y + "," + z + ")";
	}
}
