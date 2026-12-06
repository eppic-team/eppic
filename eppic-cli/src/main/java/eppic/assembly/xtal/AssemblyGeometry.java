package eppic.assembly.xtal;

import java.awt.Dimension;
import java.awt.geom.Dimension2D;
import java.awt.geom.Rectangle2D;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.SortedMap;
import java.util.TreeMap;

import javax.vecmath.AxisAngle4d;
import javax.vecmath.Matrix4d;
import javax.vecmath.Point3d;
import javax.vecmath.Vector3d;

import org.biojava.nbio.structure.Atom;
import org.biojava.nbio.structure.Calc;
import org.biojava.nbio.structure.Chain;
import org.biojava.nbio.structure.StructureTools;
import org.biojava.nbio.structure.cluster.Subunit;
import org.biojava.nbio.structure.cluster.SubunitClusterer;
import org.biojava.nbio.structure.cluster.SubunitClustererMethod;
import org.biojava.nbio.structure.cluster.SubunitClustererParameters;
import org.biojava.nbio.structure.symmetry.axis.AxisAligner;
import org.biojava.nbio.structure.symmetry.core.QuatSymmetryDetector;
import org.biojava.nbio.structure.symmetry.core.QuatSymmetryParameters;
import org.biojava.nbio.structure.symmetry.core.QuatSymmetryResults;
import org.biojava.nbio.structure.symmetry.core.Rotation;
import org.biojava.nbio.structure.symmetry.core.RotationGroup;
import org.biojava.nbio.structure.symmetry.core.Stoichiometry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import eppic.assembly.BinaryBinPacker;
import eppic.assembly.PointGroupSymmetry;
import eppic.assembly.enumeration.Assembly;
import eppic.assembly.enumeration.AssemblyKind;

/**
 * Coordinates for the assemblies of one split of the crystal: each kind of assembly is placed
 * from its example (unit cell operator plus cell offset per chain), its point group symmetry is
 * found, it is centered at the origin with its main symmetry axis along z, and the kinds are
 * packed side by side in the xy plane so that they don't overlap.
 * <p>
 * Only representative atoms (CA or P) are transformed: they are enough for symmetry and box sizes,
 * and the full chains can be placed afterwards with the resulting operators.
 */
final class AssemblyGeometry {

	private static final Logger logger = LoggerFactory.getLogger(AssemblyGeometry.class);

	/** Space around each assembly when packing, in Å */
	private static final double PADDING = 10;

	/** Point group symmetry per kind, in the order of the kinds given */
	final List<String> symmetries = new ArrayList<>();

	/** Orthonormal operator per chain of the kind examples, from the asymmetric unit chain to its packed place */
	final Map<XtalChainVertex, Matrix4d> packedOperators = new LinkedHashMap<>();

	private AssemblyGeometry() {
	}

	static AssemblyGeometry compute(UnitCellGraph g, List<AssemblyKind<XtalChainVertex, XtalInterfaceEdge>> kinds,
			Comparator<XtalChainVertex> order) {

		AssemblyGeometry geom = new AssemblyGeometry();
		Map<String, Chain> chains = new LinkedHashMap<>();
		for (Chain c : g.getStructure().getPolyChains()) chains.putIfAbsent(c.getName(), c);

		List<Entry<Dimension2D, List<XtalChainVertex>>> boxes = new ArrayList<>();

		for (AssemblyKind<XtalChainVertex, XtalInterfaceEdge> kind : kinds) {
			Assembly<XtalChainVertex, XtalInterfaceEdge> a = kind.getExample();
			List<XtalChainVertex> vertices = new ArrayList<>(a.getGraph().vertexSet());
			vertices.sort(order);

			List<Atom[]> atoms = new ArrayList<>();
			for (XtalChainVertex v : vertices) {
				Matrix4d op = g.getTransformOrthonormal(v, a.getOffset(v));
				Atom[] ca = StructureTools.cloneAtomArray(getRepresentativeAtoms(chains.get(v.getChainId())));
				for (Atom at : ca) Calc.transform(at, op);
				atoms.add(ca);
				geom.packedOperators.put(v, op);
			}

			QuatSymmetryResults symm = getQuatSymm(vertices, atoms, chains, g);
			geom.symmetries.add(symm == null || symm.getSymmetry() == null ? PointGroupSymmetry.UNKNOWN : symm.getSymmetry());

			Vector3d dim = center(symm, vertices, atoms, geom.packedOperators);

			int x = (int) (Math.ceil(dim.x * 2. / PADDING + 1) * PADDING);
			int y = (int) (Math.ceil(dim.y * 2. / PADDING + 1) * PADDING);
			boxes.add(new SimpleEntry<>(new Dimension(x, y), vertices));
		}

		if (boxes.isEmpty()) return geom;

		BinaryBinPacker<List<XtalChainVertex>> packer = new BinaryBinPacker<>(boxes);
		Rectangle2D container = packer.getBounds();
		for (Entry<List<XtalChainVertex>, Rectangle2D> e : packer.getPlacements()) {
			Rectangle2D place = e.getValue();
			double x = place.getX() + place.getWidth() / 2. - container.getWidth() / 2.;
			double y = place.getY() + place.getHeight() / 2. - container.getHeight() / 2.;
			Matrix4d transOp = new Matrix4d();
			transOp.set(1.0, new Vector3d(x, y, 0));
			for (XtalChainVertex v : e.getKey()) {
				Matrix4d op = geom.packedOperators.get(v);
				op.mul(transOp, op);
			}
		}
		return geom;
	}

	private static Atom[] getRepresentativeAtoms(Chain c) {
		Atom[] ca = StructureTools.getRepresentativeAtomArray(c);
		if (ca.length == 0) {
			// e.g. 2k4g chain A
			logger.info("No representative atoms for chain {}. Using all atoms for symmetry and packing", c.getName());
			ca = StructureTools.getAllAtomArray(c);
		}
		return ca;
	}

	private static QuatSymmetryResults getQuatSymm(List<XtalChainVertex> vertices, List<Atom[]> atoms,
			Map<String, Chain> chains, UnitCellGraph g) {
		try {
			List<Subunit> subunits = new ArrayList<>();
			for (int i = 0; i < vertices.size(); i++) {
				// named by asym id, in the structure of the chain: lets copies of one entity cluster by entity
				subunits.add(new Subunit(atoms.get(i), chains.get(vertices.get(i).getChainId()).getId(), null, g.getStructure()));
			}
			SubunitClustererParameters clusterParams = new SubunitClustererParameters(true);
			clusterParams.setClustererMethod(SubunitClustererMethod.SEQUENCE);
			// copies of one entity always go together, aligned through SEQRES: copies with different
			// observed residues can miss the sequence coverage threshold (e.g. 6sqk)
			clusterParams.setUseEntityIdForSeqIdentityDetermination(true);
			Stoichiometry stoich = SubunitClusterer.cluster(subunits, clusterParams);
			return QuatSymmetryDetector.calcGlobalSymmetry(stoich, new QuatSymmetryParameters());
		} catch (RuntimeException e) {
			logger.warn("Could not find the point group of the assembly with chains {}: {}", vertices, e.getMessage());
			return null;
		}
	}

	/**
	 * Moves the assembly to the origin, with its highest order symmetry axis along z, composing
	 * the move with the operators of its chains.
	 * @return half the dimensions of the box around the assembly
	 */
	private static Vector3d center(QuatSymmetryResults symm, List<XtalChainVertex> vertices, List<Atom[]> atoms,
			Map<XtalChainVertex, Matrix4d> ops) {

		RotationGroup pointgroup = symm == null ? null : symm.getRotationGroup();
		AxisAligner aligner = null;
		Matrix4d transformation;

		if (pointgroup == null || pointgroup.getOrder() < 1) {
			// e.g. overlapping chains as in 1qpi
			logger.warn("No point group for the assembly with chains {}. Centering it at its centroid without aligning it",
					vertices);
			List<Atom> all = new ArrayList<>();
			for (Atom[] ca : atoms) for (Atom at : ca) all.add(at);
			Atom centroid = Calc.getCentroid(all.toArray(new Atom[0]));
			transformation = new Matrix4d();
			transformation.set(1.0, new Vector3d(-centroid.getX(), -centroid.getY(), -centroid.getZ()));
		} else {
			SortedMap<Integer, Vector3d> sortedAxes = new TreeMap<>();
			for (int i = 0; i < pointgroup.getOrder(); i++) {
				Rotation rot = pointgroup.getRotation(i);
				int fold = rot.getFold();
				if (fold < 2) continue;
				AxisAngle4d axis = rot.getAxisAngle();
				sortedAxes.put(-fold, new Vector3d(axis.x, axis.y, axis.z));
			}
			Vector3d normal;
			Vector3d otheraxis = null;
			if (sortedAxes.isEmpty()) {
				normal = new Vector3d(0, 0, 1);
			} else {
				normal = sortedAxes.get(sortedAxes.firstKey());
				normal.normalize();
				for (Vector3d o : sortedAxes.values()) {
					o.normalize();
					if (Math.abs(o.dot(normal)) < 1 - 1e-6) {
						otheraxis = o;
						break;
					}
				}
			}
			aligner = AxisAligner.getInstance(symm);
			Point3d center = aligner.getGeometricCenter();
			transformation = eppic.commons.util.GeomTools.matrixFromPlane(center, normal, otheraxis);
			transformation.invert();
		}

		for (int i = 0; i < vertices.size(); i++) {
			for (Atom at : atoms.get(i)) Calc.transform(at, transformation);
			Matrix4d op = ops.get(vertices.get(i));
			op.mul(transformation, op);
		}

		if (aligner != null) return aligner.getDimension();

		Vector3d half = new Vector3d();
		for (Atom[] ca : atoms) {
			for (Atom at : ca) {
				half.x = Math.max(half.x, Math.abs(at.getX()));
				half.y = Math.max(half.y, Math.abs(at.getY()));
				half.z = Math.max(half.z, Math.abs(at.getZ()));
			}
		}
		return half;
	}
}
