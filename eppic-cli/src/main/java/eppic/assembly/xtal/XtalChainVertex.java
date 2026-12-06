package eppic.assembly.xtal;

import java.util.Objects;

import eppic.assembly.enumeration.ChainVertex;

/**
 * A chain copy in the unit cell: a polymer chain of the (NCS-expanded) asymmetric unit
 * placed by one of the unit cell operators of {@link UnitCellGraph}.
 */
public final class XtalChainVertex implements ChainVertex {

	private final String chainId;
	private final int operatorId;
	private final int entityId;

	public XtalChainVertex(String chainId, int operatorId, int entityId) {
		this.chainId = chainId;
		this.operatorId = operatorId;
		this.entityId = entityId;
	}

	@Override
	public String getChainId() {
		return chainId;
	}

	@Override
	public int getOperatorId() {
		return operatorId;
	}

	@Override
	public int getEntityId() {
		return entityId;
	}

	@Override
	public boolean equals(Object o) {
		return o instanceof XtalChainVertex v && v.chainId.equals(chainId) && v.operatorId == operatorId;
	}

	@Override
	public int hashCode() {
		return Objects.hash(chainId, operatorId);
	}

	/**
	 * @return chainId_opId, the format used in the data model
	 */
	@Override
	public String toString() {
		return chainId + "_" + operatorId;
	}
}
