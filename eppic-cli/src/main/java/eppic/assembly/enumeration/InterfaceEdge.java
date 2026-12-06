package eppic.assembly.enumeration;

/**
 * An edge of the unit-cell (quotient) graph: a contact between two chain copies of
 * the unit cell, possibly across a cell boundary.
 * <p>
 * Edges are oriented by the graph: for an edge {@code e} with
 * {@code graph.getEdgeSource(e) == u} and {@code graph.getEdgeTarget(e) == v},
 * {@link #getTranslation()} is the integer cell shift {@code t} such that
 * {@code v} in the cell shifted by {@code t} relative to {@code u}'s cell touches {@code u}.
 * <p>
 * For heterologous (non-isologous) interfaces the source must always be the first
 * partner of the interface (the same surface patch for every edge of a cluster),
 * so that the "side" of a chain in the interface is well defined.
 * <p>
 * Edges must be distinct objects as far as {@code equals} goes, because the graph
 * can hold several edges between the same pair of vertices.
 */
public interface InterfaceEdge {

	/**
	 * @return the id of the interface this edge comes from
	 */
	int getInterfaceId();

	/**
	 * @return the id of the interface cluster. Clusters are the units switched on
	 * and off by the enumeration: engaging a cluster engages all its edges.
	 */
	int getClusterId();

	/**
	 * @return the cell shift from the source vertex to the target vertex
	 */
	CellTranslation getTranslation();

	/**
	 * @return true if the interface is isologous (symmetric, e.g. a 2-fold contact),
	 * i.e. both partners use the same surface patch
	 */
	boolean isIsologous();
}
