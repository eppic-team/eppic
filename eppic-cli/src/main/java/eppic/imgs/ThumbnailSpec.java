package eppic.imgs;

import eppic.EppicParams;
import eppic.MolViewersHelper;
import eppic.model.db.AssemblyDB;
import eppic.model.db.GraphEdgeDB;
import eppic.model.db.GraphNodeDB;
import eppic.model.db.InterfaceDB;
import eppic.model.db.PdbInfoDB;
import org.biojava.nbio.structure.xtal.CrystalCell;
import org.biojava.nbio.structure.xtal.SpaceGroup;

import javax.vecmath.Matrix4d;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the thumbnails of one entry are made of, built from the db data only: for every interface and every
 * topologically valid assembly, the chains of the asymmetric unit to copy, the Cartesian operator to apply to
 * each copy, and the chain name and colour each copy gets. This is all that
 * {@code render_thumbnails.py} needs, besides the asymmetric unit coordinates.
 * <p>
 * Also the assembly diagrams (rendered with graphviz by {@link GraphvizDiagramRenderer}): the nodes and edges of the
 * 2D layout of each valid assembly's graph, as stored in the db for the UI ({@code inGraph2d}), which is what the
 * CLI draws them from with {@code -P}.
 * <p>
 * The images, their file names, chain names and colours are the ones the CLI writes with {@code -l}
 * ({@link eppic.PymolRunner}), and the coordinates are rebuilt the way eppic-rest's CoordFilesAdaptor does
 * for the coordinate downloads:
 * <ul>
 *     <li>interfaces: chain1 as in the asymmetric unit, chain2 transformed by the interface operator, converted
 *     to Cartesian with the cell. chain2 is named {@code chain_opId} when both chains are the same;</li>
 *     <li>assemblies: every graph node that is in the 3D structure, named after its label ({@code chain_opId})
 *     and transformed by its (already Cartesian) operator;</li>
 *     <li>NCS entries: chains named like {@code A1n} are copies of chain A by an NCS operator, which is taken
 *     from the node of that chain with operator 0 in the unit cell assembly (id 0).</li>
 * </ul>
 */
public class ThumbnailSpec {

    /**
     * Bump to re-render every entry, e.g. after a change of style in render_thumbnails.py
     */
    public static final int RENDER_VERSION = 1;

    public static final String INTERFACE_TYPE = "interface";
    public static final String ASSEMBLY_TYPE = "assembly";
    public static final String DIAGRAM_TYPE = "diagram";

    /**
     * The end of the NCS chain names given by biojava, e.g. C5n: original chain name C, NCS operator 5
     */
    private static final Pattern NCS_SUFFIX_REGEX = Pattern.compile("\\d+n");
    /**
     * An NCS chain name whose original chain name has letters only, so that where it ends is clear
     */
    private static final Pattern NCS_CHAIN_NAME_REGEX = Pattern.compile("([A-Za-z]+)(\\d+n)");

    private static final int UNIT_CELL_ASSEMBLY_ID = 0;

    /**
     * A copy of a chain of the asymmetric unit (with its ligands, i.e. everything with that author chain id)
     * @param source the author chain id in the asymmetric unit
     * @param chain the chain name it gets in the image, which also determines its colour
     * @param color the PyMOL colour (0xRRGGBB)
     * @param matrix the row-major homogeneous 4x4 Cartesian operator to apply, or null for none
     */
    public record ChainCopy(String source, String chain, String color, double[] matrix) {
    }

    /**
     * @param type {@link #INTERFACE_TYPE} or {@link #ASSEMBLY_TYPE}
     * @param id the interface or assembly id
     * @param fileName the png file name, as the CLI names it
     * @param copies the chain copies that make up the image
     */
    public record Image(String type, int id, String fileName, List<ChainCopy> copies) {
    }

    /**
     * A node of an assembly diagram
     * @param label the node id, {@code chain_opId}
     * @param x the x of its 2D layout position
     * @param y the y of its 2D layout position
     * @param color the hex colour (no #), or null for the default
     */
    public record DiagramNode(String label, double x, double y, String color) {
    }

    /**
     * An edge of an assembly diagram
     * @param node1 the label of one node
     * @param node2 the label of the other node
     * @param color the hex colour (no #), or null for the default
     */
    public record DiagramEdge(String node1, String node2, String color) {
    }

    /**
     * @param id the assembly id
     * @param fileName the png file name, as the CLI names it
     * @param nodes the nodes of the 2D layout
     * @param edges the edges of the 2D layout
     */
    public record Diagram(int id, String fileName, List<DiagramNode> nodes, List<DiagramEdge> edges) {
    }

    private final String entryId;
    private final List<Image> images;
    private final List<Diagram> diagrams;

    private ThumbnailSpec(String entryId, List<Image> images, List<Diagram> diagrams) {
        this.entryId = entryId;
        this.images = images;
        this.diagrams = diagrams;
    }

    public String getEntryId() {
        return entryId;
    }

    /**
     * @return the PyMOL images: interfaces and assemblies
     */
    public List<Image> getImages() {
        return images;
    }

    /**
     * @return the assembly diagrams
     */
    public List<Diagram> getDiagrams() {
        return diagrams;
    }

    /**
     * @return the number of pngs: images and diagrams
     */
    public int getNumPngs() {
        return images.size() + diagrams.size();
    }

    /**
     * Builds the spec of the given entry, which must come with its assemblies.
     * @param pdbInfo the entry
     * @return the spec
     * @throws IllegalArgumentException if the db data is inconsistent, e.g. an interface with a crystallographic
     * operator and no cell
     */
    public static ThumbnailSpec fromPdbInfo(PdbInfoDB pdbInfo) {
        String baseName = pdbInfo.getEntryId().toLowerCase(Locale.ROOT);
        List<Image> images = new ArrayList<>();
        List<Diagram> diagrams = new ArrayList<>();

        AssemblyDB unitCellAssembly = pdbInfo.isNcsOpsPresent() ? pdbInfo.getAssemblyById(UNIT_CELL_ASSEMBLY_ID) : null;
        if (pdbInfo.isNcsOpsPresent() && unitCellAssembly == null) {
            throw new IllegalArgumentException("Entry " + pdbInfo.getEntryId() + " has NCS operators but no unit cell assembly to take them from");
        }

        Set<String> auChainNames = getAsymmetricUnitChainNames(unitCellAssembly);

        if (pdbInfo.getInterfaces() != null) {
            CrystalCell cell = getCell(pdbInfo);
            for (InterfaceDB interf : pdbInfo.getInterfaces()) {
                images.add(getInterfaceImage(baseName, interf, cell, unitCellAssembly, auChainNames));
            }
        }

        if (pdbInfo.getAssemblies() != null) {
            for (AssemblyDB assembly : pdbInfo.getAssemblies()) {
                // as the CLI: only the valid assemblies get a thumbnail. The unit cell assembly and the PDB
                // assemblies that match none of ours are stored as topologically invalid
                if (!assembly.isTopologicallyValid() || assembly.isUnitCellAssembly()) {
                    continue;
                }
                images.add(getAssemblyImage(baseName, assembly, auChainNames));
                diagrams.add(getDiagram(baseName, assembly));
            }
        }

        return new ThumbnailSpec(pdbInfo.getEntryId(), images, diagrams);
    }

    private static Image getInterfaceImage(String baseName, InterfaceDB interf, CrystalCell cell, AssemblyDB unitCellAssembly, Set<String> auChainNames) {
        String chain1 = interf.getChain1();
        String chain2 = interf.getChain2();
        // as in StructureInterface.toMMCIF() and PymolRunner.queueInterfacePng()
        String chainName2 = chain1.equals(chain2) ? chain2 + "_" + interf.getOperatorId() : chain2;

        Matrix4d ncsOp1 = unitCellAssembly == null ? null : findNcsOp(unitCellAssembly, chain1);
        Matrix4d ncsOp2 = unitCellAssembly == null ? null : findNcsOp(unitCellAssembly, chain2);

        Matrix4d op2 = null;
        Matrix4d xtalOp = SpaceGroup.getMatrixFromAlgebraic(interf.getOperator());
        if (!isIdentity(xtalOp)) {
            if (cell == null) {
                throw new IllegalArgumentException("Interface " + interf.getInterfaceId() + " has operator " + interf.getOperator() + " but the entry has no crystal cell");
            }
            op2 = cell.transfToOrthonormal(xtalOp);
        }
        if (ncsOp2 != null) {
            // the NCS op makes the copy in the expanded asymmetric unit first, then the crystal op applies
            if (op2 == null) {
                op2 = new Matrix4d(ncsOp2);
            } else {
                op2.mul(ncsOp2);
            }
        }

        List<ChainCopy> copies = List.of(
                new ChainCopy(fixChainNameForNcsEntry(chain1, auChainNames), chain1, MolViewersHelper.getHexChainColor(chain1, false), toArray(ncsOp1)),
                new ChainCopy(fixChainNameForNcsEntry(chain2, auChainNames), chainName2, MolViewersHelper.getHexChainColor(chainName2, false), toArray(op2)));

        String fileName = getPngFileName(baseName, EppicParams.INTERFACES_COORD_FILES_SUFFIX, interf.getInterfaceId());
        return new Image(INTERFACE_TYPE, interf.getInterfaceId(), fileName, copies);
    }

    private static Image getAssemblyImage(String baseName, AssemblyDB assembly, Set<String> auChainNames) {
        List<ChainCopy> copies = new ArrayList<>();
        for (GraphNodeDB node : assembly.getGraphNodes()) {
            if (!node.isIn3dStructure()) {
                continue;
            }
            String label = node.getLabel();
            String chain = label.split("_")[0];
            copies.add(new ChainCopy(fixChainNameForNcsEntry(chain, auChainNames), label, MolViewersHelper.getHexChainColor(label, false), toArray(getMatrix(node))));
        }
        String fileName = getPngFileName(baseName, EppicParams.ASSEMBLIES_COORD_FILES_SUFFIX, assembly.getId());
        return new Image(ASSEMBLY_TYPE, assembly.getId(), fileName, copies);
    }

    private static Diagram getDiagram(String baseName, AssemblyDB assembly) {
        List<DiagramNode> nodes = new ArrayList<>();
        for (GraphNodeDB node : assembly.getGraphNodes()) {
            if (node.isInGraph2d()) {
                nodes.add(new DiagramNode(node.getLabel(), node.getPos2dX(), node.getPos2dY(), node.getColor()));
            }
        }
        List<DiagramEdge> edges = new ArrayList<>();
        if (assembly.getGraphEdges() != null) {
            for (GraphEdgeDB edge : assembly.getGraphEdges()) {
                // an edge with more than one segment (wrapping around the cell) is stored once per segment, and
                // only the first one is flagged as in the 2D graph
                if (edge.isInGraph2d()) {
                    edges.add(new DiagramEdge(edge.getNode1Label(), edge.getNode2Label(), edge.getColor()));
                }
            }
        }
        String fileName = getPngFileName(baseName, EppicParams.ASSEMBLIES_DIAGRAM_FILES_SUFFIX, assembly.getId());
        return new Diagram(assembly.getId(), fileName, nodes, edges);
    }

    private static String getPngFileName(String baseName, String suffix, int id) {
        // as EppicParams.getOutputFile and PymolRunner.getPngFiles: <base>.<interface|assembly>.<id>.75x75.png
        return baseName + suffix + "." + id + "." + EppicParams.THUMBNAILS_SIZE + "x" + EppicParams.THUMBNAILS_SIZE + ".png";
    }

    /**
     * The cell of the entry, or null if it has none (e.g. not a crystal structure)
     */
    private static CrystalCell getCell(PdbInfoDB pdbInfo) {
        if (pdbInfo.getCellA() <= 0 || pdbInfo.getCellB() <= 0 || pdbInfo.getCellC() <= 0) {
            return null;
        }
        return new CrystalCell(pdbInfo.getCellA(), pdbInfo.getCellB(), pdbInfo.getCellC(),
                pdbInfo.getCellAlpha(), pdbInfo.getCellBeta(), pdbInfo.getCellGamma());
    }

    /**
     * The names of the chains in the deposited asymmetric unit of an NCS entry: those with operator 0 in the unit
     * cell assembly that aren't named like NCS copies. Empty if there's no unit cell assembly.
     */
    private static Set<String> getAsymmetricUnitChainNames(AssemblyDB unitCellAssembly) {
        Set<String> names = new HashSet<>();
        if (unitCellAssembly != null) {
            for (GraphNodeDB node : unitCellAssembly.getGraphNodes()) {
                String[] tokens = node.getLabel().split("_");
                if (tokens.length == 2 && tokens[1].equals("0") && !tokens[0].matches(".+\\d+n")) {
                    names.add(tokens[0]);
                }
            }
        }
        return names;
    }

    /**
     * The original chain name of an NCS copy (e.g. C for C5n), or the given name if it isn't one.
     * Chain names can have digits, as in many virus capsids: 312n is either chain 3 with operator 12 or chain 31 with
     * operator 2, so the names of the asymmetric unit chains are needed to tell.
     * @param chainName the chain name
     * @param auChainNames the names of the chains in the asymmetric unit, empty if not an NCS entry
     * @throws IllegalArgumentException if more than one asymmetric unit chain fits
     */
    static String fixChainNameForNcsEntry(String chainName, Set<String> auChainNames) {
        if (chainName.length() > 2 && chainName.endsWith("n") && !auChainNames.contains(chainName)) {
            List<String> originals = auChainNames.stream()
                    .filter(name -> chainName.startsWith(name)
                            && NCS_SUFFIX_REGEX.matcher(chainName.substring(name.length())).matches())
                    .sorted().toList();
            if (originals.size() > 1) {
                throw new IllegalArgumentException("NCS chain name " + chainName + " is ambiguous, it could be a copy of any of chains " + originals);
            }
            if (originals.size() == 1) {
                return originals.get(0);
            }
            Matcher m = NCS_CHAIN_NAME_REGEX.matcher(chainName);
            if (m.matches()) {
                return m.group(1);
            }
        }
        return chainName;
    }

    /**
     * The NCS operator of the given chain: the one of its node with operator 0 in the unit cell assembly, as
     * eppic-rest's CoordFilesAdaptor does. Null if there isn't one.
     */
    private static Matrix4d findNcsOp(AssemblyDB unitCellAssembly, String chainName) {
        for (GraphNodeDB node : unitCellAssembly.getGraphNodes()) {
            String[] tokens = node.getLabel().split("_");
            if (tokens.length == 2 && tokens[1].equals("0") && tokens[0].equals(chainName)) {
                return getMatrix(node);
            }
        }
        return null;
    }

    private static Matrix4d getMatrix(GraphNodeDB node) {
        return new Matrix4d(
                node.getRxx(), node.getRxy(), node.getRxz(), node.getTx(),
                node.getRyx(), node.getRyy(), node.getRyz(), node.getTy(),
                node.getRzx(), node.getRzy(), node.getRzz(), node.getTz(),
                0, 0, 0, 1);
    }

    private static boolean isIdentity(Matrix4d m) {
        Matrix4d identity = new Matrix4d();
        identity.setIdentity();
        return m.epsilonEquals(identity, 1e-6);
    }

    private static double[] toArray(Matrix4d m) {
        if (m == null) {
            return null;
        }
        return new double[]{
                m.m00, m.m01, m.m02, m.m03,
                m.m10, m.m11, m.m12, m.m13,
                m.m20, m.m21, m.m22, m.m23,
                m.m30, m.m31, m.m32, m.m33};
    }

    /**
     * 3 decimals, as in the coordinates, and no negative zero
     */
    private static String round(double v) {
        return String.format(Locale.ROOT, "%.3f", v + 0.0).replace("-0.000", "0.000");
    }

    /**
     * A hash of everything the images depend on: the images, their chains, colours and operators (rounded, so
     * that numerical noise doesn't count as a change), the diagrams' nodes, positions, edges and colours, the given release date of the entry, which stands for its
     * coordinates, and {@link #RENDER_VERSION}.
     * @param releaseDate the release date of the entry, as stored in the db
     * @return the hex SHA-256
     */
    public String getFingerprint(String releaseDate) {
        StringBuilder sb = new StringBuilder();
        sb.append("v").append(RENDER_VERSION).append('|').append(entryId).append('|').append(releaseDate).append('\n');
        for (Image image : images) {
            sb.append(image.fileName()).append('\n');
            for (ChainCopy copy : image.copies()) {
                sb.append(copy.source()).append(' ').append(copy.chain()).append(' ').append(copy.color());
                if (copy.matrix() != null) {
                    for (double v : copy.matrix()) {
                        sb.append(' ').append(round(v));
                    }
                }
                sb.append('\n');
            }
        }
        for (Diagram diagram : diagrams) {
            sb.append(diagram.fileName()).append('\n');
            for (DiagramNode node : diagram.nodes()) {
                sb.append(node.label()).append(' ').append(round(node.x())).append(' ').append(round(node.y()))
                        .append(' ').append(node.color()).append('\n');
            }
            for (DiagramEdge edge : diagram.edges()) {
                sb.append(edge.node1()).append('-').append(edge.node2()).append(' ').append(edge.color()).append('\n');
            }
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
