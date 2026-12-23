package eppic.commons.util;

import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class TestNcsChainNames {

    @Test
    public void testLetters() {
        assertEquals("C", NcsChainNames.getOriginalChainName("C5n", Set.of("C")));
        assertEquals("AB", NcsChainNames.getOriginalChainName("AB12n", Set.of()));
        assertEquals("A", NcsChainNames.getOriginalChainName("A", Set.of("A")));
        assertEquals("An", NcsChainNames.getOriginalChainName("An", Set.of("An")));
    }

    @Test
    public void testDigits() {
        // as in many virus capsids
        Set<String> capsid = Set.of("1", "2", "3", "4");
        assertEquals("1", NcsChainNames.getOriginalChainName("11n", capsid));
        assertEquals("3", NcsChainNames.getOriginalChainName("312n", capsid));
        assertEquals("31", NcsChainNames.getOriginalChainName("312n", Set.of("31", "32")));
        assertEquals("1", NcsChainNames.getOriginalChainName("1", capsid));
        assertThrows(IllegalArgumentException.class, () -> NcsChainNames.getOriginalChainName("312n", Set.of("3", "31")));
    }

    @Test
    public void testRealChainNamedLikeACopy() {
        assertEquals("A1n", NcsChainNames.getOriginalChainName("A1n", Set.of("A", "A1n")));
    }
}
