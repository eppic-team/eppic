package eppic.assembly.enumeration;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.jgrapht.Graph;

/**
 * A finite assembly: one connected piece of the unit-cell graph under a set of
 * engaged clusters.
 * <p>
 * The graph holds the same vertex and edge objects as the input lattice graph: the
 * vertices of the piece and the engaged edges between them. Because a vertex stands for
 * a chain copy in the reference unit cell, the assembly also needs, for each vertex,
 * the cell it is placed in: {@link #getOffset(ChainVertex)}. To get a chain's coordinates,
 * apply its symmetry operator, then shift by its offset. Offsets are relative to the
 * anchor vertex (the first vertex of the piece in the input graph's vertex order),
 * which is at {@link CellTranslation#ZERO}.
 */
public class Assembly<V extends ChainVertex, E extends InterfaceEdge> {

	private final Graph<V, E> graph;
	private final Map<V, CellTranslation> offsets;
	private final Composition composition;
	private final String canonicalForm;
	private volatile String pointGroup;

	Assembly(Graph<V, E> graph, Map<V, CellTranslation> offsets) {
		this.graph = graph;
		this.offsets = Collections.unmodifiableMap(offsets);
		Map<Integer, Integer> counts = new HashMap<>();
		for (V v : graph.vertexSet()) counts.merge(v.getEntityId(), 1, Integer::sum);
		this.composition = new Composition(counts);
		this.canonicalForm = CanonicalForm.of(graph);
	}

	public Graph<V, E> getGraph() {
		return graph;
	}

	/**
	 * @return the cell shift to apply to the vertex (after its symmetry operator) to
	 * place it in this assembly
	 */
	public CellTranslation getOffset(V v) {
		return offsets.get(v);
	}

	public Map<V, CellTranslation> getOffsets() {
		return offsets;
	}

	public Composition getComposition() {
		return composition;
	}

	public String getCanonicalForm() {
		return canonicalForm;
	}

	/**
	 * @return the point group symmetry of the assembly from its graph ("Cn", "Dn", "T", "O" or
	 * "I"), see {@link GraphPointGroup}
	 */
	public String getPointGroup() {
		if (pointGroup == null) pointGroup = GraphPointGroup.of(graph);
		return pointGroup;
	}

	public int getNumChains() {
		return graph.vertexSet().size();
	}

	@Override
	public String toString() {
		return composition.getFormula() + " " + offsets;
	}
}
