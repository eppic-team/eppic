package eppic.assembly.xtal;

import org.biojava.nbio.structure.contact.StructureInterface;

import eppic.assembly.enumeration.CellTranslation;
import eppic.assembly.enumeration.InterfaceEdge;

/**
 * One copy in the unit cell of an interface. Equality is identity: the graph holds
 * several edges between the same pair of vertices.
 */
public final class XtalInterfaceEdge implements InterfaceEdge {

	private final StructureInterface interf;
	private final CellTranslation translation;

	public XtalInterfaceEdge(StructureInterface interf, CellTranslation translation) {
		this.interf = interf;
		this.translation = translation;
	}

	public StructureInterface getInterface() {
		return interf;
	}

	@Override
	public int getInterfaceId() {
		return interf.getId();
	}

	@Override
	public int getClusterId() {
		return interf.getCluster() == null ? -1 : interf.getCluster().getId();
	}

	@Override
	public CellTranslation getTranslation() {
		return translation;
	}

	@Override
	public boolean isIsologous() {
		return interf.isIsologous();
	}

	public boolean isInfinite() {
		return interf.isInfinite();
	}

	@Override
	public String toString() {
		return "i" + getInterfaceId() + "c" + getClusterId() + translation;
	}
}
