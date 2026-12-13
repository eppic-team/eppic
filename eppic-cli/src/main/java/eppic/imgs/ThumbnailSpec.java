package eppic.imgs;

import eppic.EppicParams;
import eppic.MolViewersHelper;
import eppic.model.db.AssemblyDB;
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
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the thumbnails of one entry are made of, built from the db data only: for every interface and every
 * topologically valid assembly, the chains of the asymmetric unit to copy, the Cartesian operator to apply to
 * each copy, and the chain name and colour each copy gets. This is all that
 * {@code render_thumbnails.py} needs, besides the asymmetric unit coordinates.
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

    /**
     * The NCS chain names given by biojava, e.g. C5n: original chain name C, NCS operator 5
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

    private final String entryId;
    private final List<Image> images;

    private ThumbnailSpec(String entryId, List<Image> images) {
        this.entryId = entryId;
        this.images = images;
    }

    public String getEntryId() {
        return entryId;
    }

    public List<Image> getImages() {
        return images;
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

        AssemblyDB unitCellAssembly = pdbInfo.isNcsOpsPresent() ? pdbInfo.getAssemblyById(UNIT_CELL_ASSEMBLY_ID) : null;
        if (pdbInfo.isNcsOpsPresent() && unitCellAssembly == null) {
            throw new IllegalArgumentException("Entry " + pdbInfo.getEntryId() + " has NCS operators but no unit cell assembly to take them from");
        }

        if (pdbInfo.getInterfaces() != null) {
            CrystalCell cell = getCell(pdbInfo);
            for (InterfaceDB interf : pdbInfo.getInterfaces()) {
                images.add(getInterfaceImage(baseName, interf, cell, unitCellAssembly));
            }
        }

        if (pdbInfo.getAssemblies() != null) {
            for (AssemblyDB assembly : pdbInfo.getAssemblies()) {
                // as the CLI: only the valid assemblies get a thumbnail. The unit cell assembly and the PDB
                // assemblies that match none of ours are stored as topologically invalid
                if (!assembly.isTopologicallyValid() || assembly.isUnitCellAssembly()) {
                    continue;
                }
                images.add(getAssemblyImage(baseName, assembly));
            }
        }

        return new ThumbnailSpec(pdbInfo.getEntryId(), images);
    }

    private static Image getInterfaceImage(String baseName, InterfaceDB interf, CrystalCell cell, AssemblyDB unitCellAssembly) {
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
                new ChainCopy(fixChainNameForNcsEntry(chain1), chain1, MolViewersHelper.getHexChainColor(chain1, false), toArray(ncsOp1)),
                new ChainCopy(fixChainNameForNcsEntry(chain2), chainName2, MolViewersHelper.getHexChainColor(chainName2, false), toArray(op2)));

        String fileName = getPngFileName(baseName, EppicParams.INTERFACES_COORD_FILES_SUFFIX, interf.getInterfaceId());
        return new Image(INTERFACE_TYPE, interf.getInterfaceId(), fileName, copies);
    }

    private static Image getAssemblyImage(String baseName, AssemblyDB assembly) {
        List<ChainCopy> copies = new ArrayList<>();
        for (GraphNodeDB node : assembly.getGraphNodes()) {
            if (!node.isIn3dStructure()) {
                continue;
            }
            String label = node.getLabel();
            String chain = label.split("_")[0];
            copies.add(new ChainCopy(fixChainNameForNcsEntry(chain), label, MolViewersHelper.getHexChainColor(label, false), toArray(getMatrix(node))));
        }
        String fileName = getPngFileName(baseName, EppicParams.ASSEMBLIES_COORD_FILES_SUFFIX, assembly.getId());
        return new Image(ASSEMBLY_TYPE, assembly.getId(), fileName, copies);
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
     * The original chain name of an NCS copy (e.g. C for C5n), or the given name if it isn't one
     */
    static String fixChainNameForNcsEntry(String chainName) {
        if (chainName.length() > 2 && chainName.endsWith("n")) {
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
     * A hash of everything the images depend on: the images, their chains, colours and operators (rounded, so
     * that numerical noise doesn't count as a change), the given release date of the entry, which stands for its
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
                        // 3 decimals, as in the coordinates, and no negative zero
                        sb.append(' ').append(String.format(Locale.ROOT, "%.3f", v + 0.0).replace("-0.000", "0.000"));
                    }
                }
                sb.append('\n');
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
