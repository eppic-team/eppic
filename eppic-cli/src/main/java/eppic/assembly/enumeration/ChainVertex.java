package eppic.assembly.enumeration;

/**
 * A node of the unit-cell (quotient) graph: one copy of an asymmetric-unit chain,
 * placed by one symmetry operator of the space group, with the translational part
 * of that operator reduced into the unit cell.
 * <p>
 * Implementations must have value-based {@code equals}/{@code hashCode}, since
 * vertices are used as map keys.
 */
public interface ChainVertex {

	/**
	 * @return the id of the asymmetric-unit chain this vertex is a copy of
	 */
	String getChainId();

	/**
	 * @return the index of the symmetry operator (including centring operators)
	 * that places this chain copy in the unit cell
	 */
	int getOperatorId();

	/**
	 * @return the entity of the chain. Chains with the same (or nearly the same)
	 * sequence share an entity.
	 */
	int getEntityId();
}
