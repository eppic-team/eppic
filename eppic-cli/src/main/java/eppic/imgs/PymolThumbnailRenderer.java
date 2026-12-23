package eppic.imgs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Renders all the thumbnails of an entry with a single PyMOL process, running render_thumbnails.py (a
 * resource of this package) over a json spec written from a {@link ThumbnailSpec}.
 */
public class PymolThumbnailRenderer {

    private static final Logger logger = LoggerFactory.getLogger(PymolThumbnailRenderer.class);

    private static final String SCRIPT_RESOURCE = "/eppic/imgs/render_thumbnails.py";
    private static final String SPEC_ENV_VAR = "EPPIC_THUMBNAIL_SPEC";
    private static final int LOG_TAIL_LINES = 5;

    private final File pymolExe;
    private final File script;
    private final long timeoutMinutes;

    /**
     * @param pymolExe the PyMOL executable (3.1+, for BinaryCIF)
     * @param workDir a dir to extract the render script to
     * @param timeoutMinutes how long PyMOL may take for one entry before it is killed
     * @throws IOException if the script can't be extracted
     */
    public PymolThumbnailRenderer(File pymolExe, File workDir, long timeoutMinutes) throws IOException {
        this.pymolExe = pymolExe;
        this.timeoutMinutes = timeoutMinutes;
        this.script = new File(workDir, "render_thumbnails.py");
        try (InputStream is = PymolThumbnailRenderer.class.getResourceAsStream(SCRIPT_RESOURCE)) {
            if (is == null) {
                throw new IOException("Resource " + SCRIPT_RESOURCE + " not found");
            }
            Files.copy(is, script.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /**
     * Renders the thumbnails of the given spec into outDir.
     * @param spec the spec
     * @param coordFile the BinaryCIF file of the entry's asymmetric unit
     * @param outDir the dir for the pngs, which also gets the json spec
     * @return the png files, one per image of the spec
     * @throws IOException if PyMOL fails, times out or doesn't write all the pngs
     * @throws InterruptedException
     */
    public List<File> render(ThumbnailSpec spec, File coordFile, File outDir) throws IOException, InterruptedException {
        List<File> pngFiles = new ArrayList<>();
        List<Map<String, Object>> images = new ArrayList<>();
        for (ThumbnailSpec.Image image : spec.getImages()) {
            File pngFile = new File(outDir, image.fileName());
            // so that a stale file is never taken as output
            Files.deleteIfExists(pngFile.toPath());
            pngFiles.add(pngFile);

            List<Map<String, Object>> copies = new ArrayList<>();
            for (ThumbnailSpec.ChainCopy copy : image.copies()) {
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("source", copy.source());
                c.put("chain", copy.chain());
                c.put("color", copy.color());
                c.put("matrix", copy.matrix());
                copies.add(c);
            }
            Map<String, Object> img = new LinkedHashMap<>();
            img.put("type", image.type());
            img.put("id", image.id());
            img.put("fileName", image.fileName());
            img.put("copies", copies);
            images.add(img);
        }

        if (images.isEmpty()) {
            return pngFiles;
        }

        Map<String, Object> json = new LinkedHashMap<>();
        json.put("entryId", spec.getEntryId());
        json.put("coordFile", coordFile.getAbsolutePath());
        json.put("outDir", outDir.getAbsolutePath());
        json.put("images", images);
        File specFile = new File(outDir, spec.getEntryId() + ".thumbnails.json");
        new ObjectMapper().writeValue(specFile, json);

        ProcessBuilder pb = new ProcessBuilder(pymolExe.getAbsolutePath(), "-c", "-q", script.getAbsolutePath());
        pb.environment().put(SPEC_ENV_VAR, specFile.getAbsolutePath());
        // to a file, so that PyMOL can't block on a full pipe and its error can be reported if it fails
        File logFile = new File(outDir, spec.getEntryId() + ".pymol.log");
        pb.redirectErrorStream(true);
        pb.redirectOutput(logFile);
        long start = System.currentTimeMillis();
        Process process = pb.start();
        if (!process.waitFor(timeoutMinutes, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IOException("PyMOL took more than " + timeoutMinutes + " minutes for " + spec.getEntryId() + ", killed. " + getLogTail(logFile));
        }
        int exit = process.exitValue();
        if (exit != 0) {
            throw new IOException("PyMOL exited with status " + exit + " for " + spec.getEntryId() + ". " + getLogTail(logFile));
        }
        for (File f : pngFiles) {
            if (!f.exists()) {
                throw new IOException("PyMOL did not write " + f + ". " + getLogTail(logFile));
            }
        }
        logger.info("Rendered {} thumbnails of {} with one PyMOL process in {} ms",
                pngFiles.size(), spec.getEntryId(), System.currentTimeMillis() - start);
        return pngFiles;
    }

    /**
     * The last lines of PyMOL's output, where the error is if it failed
     */
    private static String getLogTail(File logFile) {
        try {
            // decoded this way because it never fails, whatever PyMOL wrote
            List<String> lines = new String(Files.readAllBytes(logFile.toPath()), StandardCharsets.UTF_8)
                    .lines().filter(l -> !l.isBlank()).toList();
            return "Last lines of its output: " + String.join(" | ", lines.subList(Math.max(0, lines.size() - LOG_TAIL_LINES), lines.size()));
        } catch (IOException e) {
            return "Its output could not be read: " + e.getMessage();
        }
    }
}
