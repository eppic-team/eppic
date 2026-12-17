package eppic.db.loaders;

import eppic.db.tools.ClusterCrystalForms;
import eppic.db.tools.CompareLattices;
import org.junit.Test;
import picocli.CommandLine;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Tests that the tools get the db from the CLI, with the options that the weekly workflow passes to them
 */
public class TestDbCliParams {

    private static final String URI = "mongodb+srv://%s:%s@host.svc.cluster.local/admin?replicaSet=rs&ssl=false";

    private static final Map<Object, List<String>> TOOLS = Map.of(
            new FindIfNewUniProt(), List.of("-u", "url", "-o", "file", "-F"),
            new FindPdbIdsToLoad(), List.of("-l", "url", "-b", "url", "-B", "-o", "file", "-O", "file", "-n", "8", "-x", "3zfg,1ohg", "-F"),
            new UploadSearchSeqCacheToDb(), List.of("-f", "file", "-r", "UniRef90", "-F", "-v", "2026_04"),
            new UploadUniprotInfoToDb(), List.of("-f", "file", "-a", "file", "-F"),
            new UploadToDb(), List.of("-d", "dir", "-l"),
            new ClusterCrystalForms(), List.of("-A", "-M", "-D", "-l", "50", "-u", "url"),
            new CompareLattices(), List.of("-f", "1rvw", "-s", "2dn3"));

    @Test
    public void testDbOptions() {
        TOOLS.forEach((tool, toolArgs) -> {
            List<String> args = new ArrayList<>(toolArgs);
            args.addAll(List.of("--db-connection-uri", URI, "--db-name", "eppic"));
            CommandLine.ParseResult result = new CommandLine(tool).parseArgs(args.toArray(new String[0]));
            assertEquals(URI, result.matchedOptionValue("--db-connection-uri", null));
            assertEquals("eppic", result.matchedOptionValue("--db-name", null));
        });
    }

    @Test
    public void testDbOptionsAreRequired() {
        TOOLS.forEach((tool, toolArgs) -> {
            CommandLine.MissingParameterException e = assertThrows(CommandLine.MissingParameterException.class,
                    () -> new CommandLine(tool).parseArgs(toolArgs.toArray(new String[0])));
            assertEquals(2, e.getMissing().size());
        });
    }

    @Test
    public void testUserJobsDbHasItsOwnOptions() {
        CommandLine cmd = new CommandLine(new RemoveUserJobs());
        cmd.parseArgs("-d", "30", "--userjobs-db-connection-uri", URI, "--userjobs-db-name", "eppic_userjobs");
        assertThrows(CommandLine.ParameterException.class,
                () -> cmd.parseArgs("-d", "30", "--db-connection-uri", URI, "--db-name", "eppic"));
    }

    @Test
    public void testHelpShowsPlaceholders() {
        TOOLS.keySet().forEach(tool -> assertTrue(tool.getClass().getSimpleName(),
                new CommandLine(tool).getUsageMessage().contains("%s:%s")));
    }
}
