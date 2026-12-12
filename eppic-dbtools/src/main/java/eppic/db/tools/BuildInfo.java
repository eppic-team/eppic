package eppic.db.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/**
 * The version and git sha of the dbtools, from the about.properties that maven expands at build time
 * (as eppic.EppicParams does for the cli)
 */
public final class BuildInfo {

    private static final Logger logger = LoggerFactory.getLogger(BuildInfo.class);

    static final String RESOURCE = "/eppic/db/about.properties";
    static final String NOT_AVAILABLE = "NA";

    public static final String VERSION;
    public static final String GIT_SHA;

    static {
        String version = NOT_AVAILABLE;
        String sha = NOT_AVAILABLE;
        try (InputStream is = BuildInfo.class.getResourceAsStream(RESOURCE)) {
            if (is == null) {
                logger.warn("No {} resource: the version will be unavailable", RESOURCE);
            } else {
                Properties p = new Properties();
                p.load(is);
                version = valueOrNa(p.getProperty("project.version"));
                sha = valueOrNa(p.getProperty("build.hash"));
            }
        } catch (IOException e) {
            logger.warn("Could not read {}: the version will be unavailable. Error: {}", RESOURCE, e.getMessage());
        }
        VERSION = version;
        GIT_SHA = sha;
    }

    private BuildInfo() {}

    /**
     * A property that maven didn't expand (e.g. running from an IDE that doesn't filter resources) is not a value
     */
    static String valueOrNa(String value) {
        return value == null || value.isBlank() || value.startsWith("${") ? NOT_AVAILABLE : value;
    }
}
