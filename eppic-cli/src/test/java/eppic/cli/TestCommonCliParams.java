package eppic.cli;

import eppic.EppicException;
import eppic.EppicParams;
import org.junit.Test;
import picocli.CommandLine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

public class TestCommonCliParams {

    private static final String URI = "mongodb+srv://%s:%s@host.svc.cluster.local/admin?replicaSet=rs&ssl=false";

    private static EppicParams parse(String... args) throws EppicException {
        CommonCliParams params = new CommonCliParams();
        new CommandLine(params).parseArgs(args);
        return params.toEppicParams();
    }

    @Test
    public void testDbOptions() throws EppicException {
        EppicParams params = parse("-i", "1smt", "-M", "-U", "-B", "--db-connection-uri", URI, "--db-name", "eppic");
        assertEquals(URI, params.getDbConnectionUri());
        assertEquals("eppic", params.getDbName());
    }

    @Test
    public void testNoDb() throws EppicException {
        assertNull(parse("-i", "1smt").getDbConnectionUri());
    }

    @Test
    public void testDbOptionsMustBeTogether() {
        assertThrows(EppicException.class, () -> parse("-i", "1smt", "--db-connection-uri", URI));
        assertThrows(EppicException.class, () -> parse("-i", "1smt", "--db-name", "eppic"));
    }

    @Test
    public void testOptionsThatNeedDb() {
        for (String option : new String[] {"-M", "-U", "-B"}) {
            assertThrows(option, EppicException.class, () -> parse("-i", "1smt", option));
        }
    }
}
