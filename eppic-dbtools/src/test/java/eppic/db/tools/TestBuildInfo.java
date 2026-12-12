package eppic.db.tools;

import org.junit.Test;

import static org.junit.Assert.*;

public class TestBuildInfo {

    /**
     * Maven expands the resource when building, so the version is there in the tests too
     */
    @Test
    public void testVersion() {
        assertNotEquals(BuildInfo.NOT_AVAILABLE, BuildInfo.VERSION);
        assertTrue(BuildInfo.VERSION, BuildInfo.VERSION.matches("\\d+\\.\\d+\\.\\d+.*"));
        assertFalse(BuildInfo.GIT_SHA.startsWith("${"));
    }

    @Test
    public void testUnexpandedValues() {
        assertEquals(BuildInfo.NOT_AVAILABLE, BuildInfo.valueOrNa("${buildNumber}"));
        assertEquals(BuildInfo.NOT_AVAILABLE, BuildInfo.valueOrNa(null));
        assertEquals("3.5.9", BuildInfo.valueOrNa("3.5.9"));
    }
}
