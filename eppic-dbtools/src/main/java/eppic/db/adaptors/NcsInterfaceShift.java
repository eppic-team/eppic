package eppic.db.adaptors;

import eppic.model.db.AssemblyDB;
import eppic.model.db.GraphEdgeDB;
import eppic.model.db.GraphNodeDB;
import eppic.model.db.InterfaceDB;
import org.biojava.nbio.structure.xtal.CrystalCell;
import org.biojava.nbio.structure.xtal.SpaceGroup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.vecmath.Matrix4d;
import javax.vecmath.Vector3d;
import java.util.List;

/**
 * Corrects the position of the second chain of the interfaces of NCS entries (mostly viral capsids).
 * <p>
 * The NCS operator of a chain isn't stored: it is taken from the node of the chain with operator 0 in the unit cell
 * assembly. But the nodes are moved by whole cells so that every chain is in the origin cell. If the two chains of an
 * interface are moved by different amounts, applying the interface operator on top leaves them apart. The edges of the
 * unit cell assembly do have where the partner of each node is: in which node, and how many cells away.
 */
public class NcsInterfaceShift {

    private static final Logger logger = LoggerFactory.getLogger(NcsInterfaceShift.class);

    /**
     * In A. The shifts are whole cells, anything this small is rounding
     */
    private static final double TOLERANCE = 0.1;

    private NcsInterfaceShift() {}

    /**
     * The translation to apply to the second chain of the given interface, after its NCS operator (as given by the
     * node with operator 0 of the unit cell assembly) and the interface operator, to have it in contact with the
     * first chain, itself placed by its own node with operator 0.
     * @param interf the interface
     * @param unitCellAssembly the unit cell assembly, with its nodes and edges
     * @param cell the crystal cell, can be null if there isn't one
     * @return the translation, or null if none is needed (or if it can't be known, with a warning)
     */
    public static Vector3d getShift(InterfaceDB interf, AssemblyDB unitCellAssembly, CrystalCell cell) {
        if (cell == null || unitCellAssembly == null) {
            return null;
        }
        String chain2Label = interf.getChain2() + "_0";
        String node1Label = interf.getChain1() + "_0";
        String node2Label = interf.getChain2() + "_" + interf.getOperatorId();

        GraphNodeDB chain2Node = findNode(unitCellAssembly.getGraphNodes(), chain2Label);
        GraphNodeDB node2 = findNode(unitCellAssembly.getGraphNodes(), node2Label);
        if (chain2Node == null || node2 == null) {
            logger.warn("No node {} or {} in the unit cell assembly, can't check the position of interface {}", chain2Label, node2Label, interf.getInterfaceId());
            return null;
        }

        Vector3d cellTranslation = findCellTranslation(unitCellAssembly.getGraphEdges(), interf.getInterfaceId(), node1Label, node2Label);
        if (cellTranslation == null && interf.getChain1().equals(interf.getChain2())) {
            // the interface with a 2-fold is the same from both sides, and only one of the two edges is stored
            cellTranslation = findCellTranslation(unitCellAssembly.getGraphEdges(), interf.getInterfaceId(), node2Label, node1Label);
            if (cellTranslation != null) {
                cellTranslation.negate();
            }
        }
        if (cellTranslation == null) {
            logger.warn("No edge {} to {} in the unit cell assembly, can't check the position of interface {}", node1Label, node2Label, interf.getInterfaceId());
            return null;
        }

        // where it should be
        cell.transfToOrthonormal(cellTranslation);
        Vector3d shift = new Vector3d(node2.getTx(), node2.getTy(), node2.getTz());
        shift.add(cellTranslation);

        // minus where it is
        Matrix4d current = cell.transfToOrthonormal(SpaceGroup.getMatrixFromAlgebraic(interf.getOperator()));
        Matrix4d ncsTranslation = new Matrix4d();
        ncsTranslation.setIdentity();
        ncsTranslation.setTranslation(new Vector3d(chain2Node.getTx(), chain2Node.getTy(), chain2Node.getTz()));
        current.mul(ncsTranslation);
        shift.sub(new Vector3d(current.m03, current.m13, current.m23));

        return shift.length() < TOLERANCE ? null : shift;
    }

    private static GraphNodeDB findNode(List<GraphNodeDB> nodes, String label) {
        for (GraphNodeDB node : nodes) {
            if (node.getLabel().equals(label)) {
                return node;
            }
        }
        return null;
    }

    /**
     * The translation of the edge, in cells, or null if there's no such edge. An edge that crosses to another cell is
     * stored more than once (one per segment drawn), and only one of them has the translation.
     */
    private static Vector3d findCellTranslation(List<GraphEdgeDB> edges, int interfaceId, String node1Label, String node2Label) {
        Vector3d translation = null;
        if (edges != null) {
            for (GraphEdgeDB edge : edges) {
                if (edge.getInterfaceId() == interfaceId && node1Label.equals(edge.getNode1Label()) && node2Label.equals(edge.getNode2Label())) {
                    translation = new Vector3d(edge.getXtalTransA(), edge.getXtalTransB(), edge.getXtalTransC());
                    if (translation.lengthSquared() > 0) {
                        break;
                    }
                }
            }
        }
        return translation;
    }
}
