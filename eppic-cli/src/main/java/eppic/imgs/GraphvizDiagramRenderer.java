package eppic.imgs;

import eppic.EppicParams;
import eppic.commons.util.StreamGobbler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Renders the assembly diagram thumbnails of an entry with graphviz, from the 2D layout stored in the db
 * ({@link ThumbnailSpec.Diagram}). The dot input is the one the CLI writes for {@code -P}, from the template
 * AssemblyDiagramThumb.dot.mustache (eppic.assembly.gui.LatticeGUIMustache), and dot runs as the CLI's
 * GraphvizRunner runs it: neato with the positions given (-n2).
 */
public class GraphvizDiagramRenderer {

    private static final Logger logger = LoggerFactory.getLogger(GraphvizDiagramRenderer.class);

    /**
     * As Main.doWriteAssemblyDiagrams: 72 dpi, and the size in inches
     */
    private static final int DPI = 72;
    private static final String SIZE = String.valueOf((double) EppicParams.THUMBNAILS_SIZE / (double) DPI);

    private static final long TIMEOUT_SECONDS = 60;

    private final File dotExe;

    public GraphvizDiagramRenderer(File dotExe) {
        this.dotExe = dotExe;
    }

    /**
     * Renders the diagrams of the given spec into outDir.
     * @param spec the spec
     * @param outDir the dir for the pngs
     * @return the png files, one per diagram of the spec
     * @throws IOException if dot fails, times out or doesn't write a png
     * @throws InterruptedException
     */
    public List<File> render(ThumbnailSpec spec, File outDir) throws IOException, InterruptedException {
        List<File> pngFiles = new ArrayList<>();
        long start = System.currentTimeMillis();
        for (ThumbnailSpec.Diagram diagram : spec.getDiagrams()) {
            File pngFile = new File(outDir, diagram.fileName());
            Files.deleteIfExists(pngFile.toPath());
            runDot(getDot(diagram), pngFile);
            pngFiles.add(pngFile);
        }
        if (!pngFiles.isEmpty()) {
            logger.info("Rendered {} assembly diagrams of {} in {} ms",
                    pngFiles.size(), spec.getEntryId(), System.currentTimeMillis() - start);
        }
        return pngFiles;
    }

    /**
     * The dot input for the diagram, as AssemblyDiagramThumb.dot.mustache renders it
     */
    static String getDot(ThumbnailSpec.Diagram diagram) {
        StringBuilder sb = new StringBuilder();
        sb.append("digraph \"Assembly ").append(diagram.id()).append("\" {\n");
        sb.append("\tgraph [\n");
        sb.append("\t\tsplines=\"line\"\n");
        sb.append("\t\tsize=\"").append(SIZE).append(',').append(SIZE).append("!\"\n");
        sb.append("\t\tdpi=\"").append(DPI).append("\"\n");
        sb.append("\t\tratio=\"fill\"\n");
        sb.append("\t\tbgcolor=\"transparent\"\n");
        sb.append("\t]\n");
        sb.append("\tnode [\n");
        sb.append("\t\tstyle=\"filled\"\n");
        sb.append("\t\tfillcolor=\"#a6cee3\"\n");
        sb.append("\t\tcolor=\"#a6cee3\"\n");
        sb.append("\t\twidth=\"1.5\"\n");
        sb.append("\t\tregular=\"true\"\n");
        sb.append("\t\tlabel=\"\"\n");
        sb.append("\t]\n");
        sb.append("\tedge [\n");
        sb.append("\t\tdir=\"none\"\n");
        sb.append("\t\tpenwidth=\"10\"\n");
        sb.append("\t]\n\n");
        for (ThumbnailSpec.DiagramNode node : diagram.nodes()) {
            sb.append("\t\"").append(node.label()).append("\" [ pos=\"").append(node.x()).append(',').append(node.y()).append('"');
            if (node.color() != null && !node.color().isEmpty()) {
                sb.append(" color=\"#").append(node.color()).append("\" fillcolor=\"#").append(node.color()).append('"');
            }
            sb.append("]\n");
        }
        sb.append('\n');
        for (ThumbnailSpec.DiagramEdge edge : diagram.edges()) {
            sb.append("\t\"").append(edge.node1()).append("\" -> \"").append(edge.node2()).append("\" ");
            if (edge.color() != null && !edge.color().isEmpty()) {
                sb.append("[ color=\"#").append(edge.color()).append("\" ]");
            }
            sb.append('\n');
        }
        sb.append("}\n");
        return sb.toString();
    }

    private void runDot(String dot, File pngFile) throws IOException, InterruptedException {
        Process process = new ProcessBuilder(dotExe.getAbsolutePath(), "-Kneato", "-n2", "-T", "png", "-o", pngFile.getAbsolutePath()).start();
        StreamGobbler out = new StreamGobbler("stdout", process.getInputStream());
        StreamGobbler err = new StreamGobbler("stderr", process.getErrorStream());
        out.start();
        err.start();
        try (OutputStream os = process.getOutputStream()) {
            os.write(dot.getBytes(StandardCharsets.UTF_8));
        }
        if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IOException("Graphviz took more than " + TIMEOUT_SECONDS + " s for " + pngFile.getName() + ", killed");
        }
        if (process.exitValue() != 0) {
            throw new IOException("Graphviz exited with status " + process.exitValue() + " for " + pngFile.getName());
        }
        if (!pngFile.exists()) {
            throw new IOException("Graphviz did not write " + pngFile);
        }
    }
}
