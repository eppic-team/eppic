package eppic.assembly.xtal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.vecmath.Matrix4d;
import javax.vecmath.Point3d;

import org.biojava.nbio.structure.Chain;
import org.biojava.nbio.structure.PDBCrystallographicInfo;
import org.biojava.nbio.structure.Structure;
import org.biojava.nbio.structure.contact.StructureInterface;
import org.biojava.nbio.structure.xtal.CrystalCell;
import org.biojava.nbio.structure.xtal.SpaceGroup;
import org.biojava.nbio.structure.xtal.SymoplibParser;
import org.jgrapht.graph.Pseudograph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.assembly.enumeration.CellTranslation;
import eppic.commons.util.GeomTools;

/**
 * The unit-cell (quotient) graph of a crystal structure, the input of
 * {@link eppic.assembly.enumeration.AssemblyEnumerator}, together with what is needed
 * to place its chains in space.
 * <p>
 * Vertices: every polymer chain with an entity of the (NCS-expanded) asymmetric unit, under
 * every space group operator. The operators are taken per chain with their translation
 * reduced so that the chain's centroid falls in the origin cell.
 * <p>
 * Edges: for every interface (chain1 untransformed touching chain2 after a crystal operator)
 * and every operator s, an edge from (chain1, s) to the (chain2, m) its partner lands on, with
 * the whole-cell shift between them. The reverse duplicates (v, u, -t) of isologous interfaces
 * are written once. Edges are oriented consistently within each interface cluster, taking its
 * first member as reference: between two entities the source is always the reference's chain1
 * entity; for a heterologous cluster within one entity, by contact overlap with the reference.
 * <p>
 * Non-crystallographic entries get space group P 1 and an identity cell, so the graph is just
 * the asymmetric unit with all translations zero.
 */
public class UnitCellGraph {

	private static final Logger logger = LoggerFactory.getLogger(UnitCellGraph.class);

	private static final double EPS = 0.0001;

	private final Structure structure;
	private final SpaceGroup spaceGroup;
	private final CrystalCell cell;
	private final Pseudograph<XtalChainVertex, XtalInterfaceEdge> graph;
	/** per chain, the unit cell operators in crystal coordinates */
	private final Map<String, Matrix4d[]> chainOps = new HashMap<>();
	private final Map<String, Integer> chainEntity = new LinkedHashMap<>();
	private final Map<Integer, String> entityRepChain = new LinkedHashMap<>();
	private final Map<Integer, StructureInterface> interfaces = new LinkedHashMap<>();

	private UnitCellGraph(Structure structure) {
		this.structure = structure;
		this.spaceGroup = getSpaceGroup(structure);
		this.cell = getCrystalCell(structure);
		this.graph = new Pseudograph<>(XtalInterfaceEdge.class);
	}

	/**
	 * Build the unit-cell graph.
	 * @param structure the structure, NCS-expanded if it has NCS operators
	 * @param interfaces the interfaces, already clustered
	 */
	public static UnitCellGraph build(Structure structure, List<StructureInterface> interfaces) {
		UnitCellGraph g = new UnitCellGraph(structure);
		g.addVertices();
		g.addEdges(interfaces);
		return g;
	}

	private void addVertices() {
		int numOps = spaceGroup.getNumOperators();
		for (Chain c : structure.getPolyChains()) {
			if (c.getEntityInfo() == null) {
				logger.warn("Chain {} will not be added to the unit cell graph because it has no entity", c.getName());
				continue;
			}
			int entityId = c.getEntityInfo().getMolId();
			chainEntity.put(c.getName(), entityId);
			entityRepChain.putIfAbsent(entityId, c.getEntityInfo().getRepresentative().getName());
			for (int i = 0; i < numOps; i++) graph.addVertex(new XtalChainVertex(c.getName(), i, entityId));
		}
	}

	private void addEdges(List<StructureInterface> interfs) {
		int numOps = spaceGroup.getNumOperators();
		Map<Integer, StructureInterface> clusterRef = new HashMap<>();
		for (StructureInterface interf : interfs) {
			String c1 = interf.getMoleculeIds().getFirst();
			String c2 = interf.getMoleculeIds().getSecond();
			if (!chainEntity.containsKey(c1) || !chainEntity.containsKey(c2)) {
				logger.warn("Interface {} between chains {} and {} skipped: a chain is not in the unit cell graph",
						interf.getId(), c1, c2);
				continue;
			}
			interfaces.put(interf.getId(), interf);
			boolean flip = false;
			if (interf.getCluster() != null) {
				StructureInterface ref = clusterRef.putIfAbsent(interf.getCluster().getId(), interf);
				if (ref != null) flip = isFlipped(interf, ref);
			}

			Matrix4d ci = interf.getTransforms().getSecond().getMatTransform();
			Set<String> seen = new HashSet<>();
			for (int s = 0; s < numOps; s++) {
				Matrix4d m = new Matrix4d(getOperator(c1, s));
				m.mul(ci);
				Matrix4d[] targetOps = chainOps(c2);
				int k = -1;
				int[] t = null;
				for (int j = 0; j < targetOps.length && k < 0; j++) {
					t = integerShift(m, targetOps[j]);
					if (t != null) k = j;
				}
				if (k < 0) {
					logger.error("Interface {}: no unit cell operator matches operator {} composed with the interface operator",
							interf.getId(), s);
					continue;
				}
				String key = c1 + "_" + s + ">" + c2 + "_" + k + ":" + t[0] + "," + t[1] + "," + t[2];
				String rev = c2 + "_" + k + ">" + c1 + "_" + s + ":" + (-t[0]) + "," + (-t[1]) + "," + (-t[2]);
				if (seen.contains(rev)) {
					if (!interf.isIsologous()) {
						logger.warn("Heterologous interface {} gives reversed duplicate edges", interf.getId());
					}
					continue;
				}
				if (!seen.add(key)) continue;

				XtalChainVertex u = new XtalChainVertex(c1, s, chainEntity.get(c1));
				XtalChainVertex v = new XtalChainVertex(c2, k, chainEntity.get(c2));
				CellTranslation tr = new CellTranslation(t[0], t[1], t[2]);
				if (flip) {
					graph.addEdge(v, u, new XtalInterfaceEdge(interf, tr.negate()));
				} else {
					graph.addEdge(u, v, new XtalInterfaceEdge(interf, tr));
				}
			}
		}
	}

	/**
	 * @return true if the interface's chain1 side corresponds to the reference's chain2 side
	 */
	private boolean isFlipped(StructureInterface interf, StructureInterface ref) {
		int e1 = chainEntity.get(interf.getMoleculeIds().getFirst());
		int e2 = chainEntity.get(interf.getMoleculeIds().getSecond());
		if (e1 != e2) {
			return e1 != chainEntity.get(ref.getMoleculeIds().getFirst());
		}
		if (interf.isIsologous()) return false;
		double keep = interf.getContactOverlapScore(ref, false);
		double flip = interf.getContactOverlapScore(ref, true);
		if (Math.abs(keep - flip) < 0.1) {
			logger.warn("Orientation of interface {} relative to {} in its cluster is ambiguous (overlap {} vs {} inverted)",
					interf.getId(), ref.getId(), String.format("%.2f", keep), String.format("%.2f", flip));
		}
		return flip > keep;
	}

	/**
	 * @return the integer translation n such that m = op + n, or null if they differ otherwise
	 */
	private static int[] integerShift(Matrix4d m, Matrix4d op) {
		for (int r = 0; r < 3; r++) {
			for (int c = 0; c < 3; c++) {
				if (Math.abs(m.getElement(r, c) - op.getElement(r, c)) > EPS) return null;
			}
		}
		int[] t = new int[3];
		for (int r = 0; r < 3; r++) {
			double d = m.getElement(r, 3) - op.getElement(r, 3);
			long n = Math.round(d);
			if (Math.abs(d - n) > EPS) return null;
			t[r] = (int) n;
		}
		return t;
	}

	private Matrix4d[] chainOps(String chainId) {
		return chainOps.computeIfAbsent(chainId, id -> {
			int n = spaceGroup.getNumOperators();
			Matrix4d[] ops = new Matrix4d[n];
			for (int i = 0; i < n; i++) ops[i] = spaceGroup.getTransformation(i);
			Point3d reference = GeomTools.getCentroid(structure.getPolyChainByPDB(id));
			cell.transfToCrystal(reference);
			return cell.transfToOriginCellCrystal(ops, reference);
		});
	}

	/**
	 * @return the unit cell operator of the chain, in crystal coordinates
	 */
	public Matrix4d getOperator(String chainId, int opId) {
		return chainOps(chainId)[opId];
	}

	/**
	 * @return the transformation, in orthonormal coordinates, that places the asymmetric
	 * unit chain of the vertex at the vertex shifted by the given whole-cell offset
	 */
	public Matrix4d getTransformOrthonormal(XtalChainVertex v, CellTranslation offset) {
		Matrix4d m = new Matrix4d(getOperator(v.getChainId(), v.getOperatorId()));
		m.m03 += offset.x();
		m.m13 += offset.y();
		m.m23 += offset.z();
		return cell.transfToOrthonormal(m);
	}

	public Pseudograph<XtalChainVertex, XtalInterfaceEdge> getGraph() {
		return graph;
	}

	public Structure getStructure() {
		return structure;
	}

	public SpaceGroup getSpaceGroup() {
		return spaceGroup;
	}

	public CrystalCell getCell() {
		return cell;
	}

	/**
	 * @return chain id to entity id, for the chains in the graph
	 */
	public Map<String, Integer> getChainEntities() {
		return Collections.unmodifiableMap(chainEntity);
	}

	/**
	 * @return entity id to its representative chain id
	 */
	public Map<Integer, String> getEntityRepChains() {
		return Collections.unmodifiableMap(entityRepChain);
	}

	/**
	 * @return the interfaces in the graph, by interface id
	 */
	public Map<Integer, StructureInterface> getInterfaces() {
		return Collections.unmodifiableMap(interfaces);
	}

	/**
	 * @return the interface cluster ids present in the graph, sorted
	 */
	public List<Integer> getClusterIds() {
		Set<Integer> ids = new java.util.TreeSet<>();
		for (XtalInterfaceEdge e : graph.edgeSet()) ids.add(e.getClusterId());
		return new ArrayList<>(ids);
	}

	/**
	 * @return the space group of the structure, or P 1 if it is not crystallographic
	 */
	public static SpaceGroup getSpaceGroup(Structure s) {
		PDBCrystallographicInfo info = s.getCrystallographicInfo();
		if (info != null && info.getSpaceGroup() != null) return info.getSpaceGroup();
		logger.info("No space group found, most likely a non-crystallographic entry. Using P 1");
		return SymoplibParser.getSpaceGroup("P 1");
	}

	/**
	 * @return the cell of the structure, or the identity cell 1 1 1 90 90 90 if it is not crystallographic
	 */
	public static CrystalCell getCrystalCell(Structure s) {
		PDBCrystallographicInfo info = s.getCrystallographicInfo();
		if (info != null && info.getCrystalCell() != null) return info.getCrystalCell();
		logger.info("No cell found, most likely a non-crystallographic entry. Using 1 1 1 90 90 90");
		return new CrystalCell(1, 1, 1, 90, 90, 90);
	}
}
