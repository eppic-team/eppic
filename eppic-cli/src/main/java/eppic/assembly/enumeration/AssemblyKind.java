package eppic.assembly.enumeration;

import java.util.Collections;
import java.util.List;

/**
 * Assemblies of an {@link AssemblySet} that are the same (isomorphic labelled graphs):
 * reported once, with the number of copies in the unit cell.
 */
public class AssemblyKind<V extends ChainVertex, E extends InterfaceEdge> {

	private final List<Assembly<V, E>> instances;

	AssemblyKind(List<Assembly<V, E>> instances) {
		this.instances = Collections.unmodifiableList(instances);
	}

	public String getCanonicalForm() {
		return instances.get(0).getCanonicalForm();
	}

	public Composition getComposition() {
		return instances.get(0).getComposition();
	}

	/**
	 * @return the point group symmetry from the graph, the same for every copy (isomorphic graphs)
	 */
	public String getPointGroup() {
		return getExample().getPointGroup();
	}

	/**
	 * @return number of copies of this kind of assembly per unit cell
	 */
	public int getCopiesPerCell() {
		return instances.size();
	}

	/**
	 * @return one example assembly of this kind
	 */
	public Assembly<V, E> getExample() {
		return instances.get(0);
	}

	/**
	 * @return all the copies in the unit cell
	 */
	public List<Assembly<V, E>> getInstances() {
		return instances;
	}

	@Override
	public String toString() {
		return getComposition().getFormula() + " x" + getCopiesPerCell();
	}
}
