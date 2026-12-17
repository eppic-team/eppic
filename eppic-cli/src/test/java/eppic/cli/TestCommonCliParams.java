package eppic.cli;

import eppic.EppicException;
import eppic.EppicParams;
import org.junit.Test;
import picocli.CommandLine;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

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

    @Test
    public void testCifRepositoryTemplateUrl() throws EppicException, IOException {
        String cliUrl = "http://cli/{middle}/{id}.cif.gz";
        String fileUrl = "http://file/{middle}/{id}.cif.gz";
        File withUrl = writeConfigFile("CIF_REPOSITORY_TEMPLATE_URL=" + fileUrl);
        File withoutUrl = writeConfigFile("USE_SIFTS=true");

        // the option works with a config file that doesn't have the setting, and overrides one that does
        for (File configFile : new File[] {withUrl, withoutUrl}) {
            EppicParams params = parse("-i", "1smt", "--cif-repository-template-url", cliUrl);
            params.readConfigFile(configFile);
            assertEquals(cliUrl, params.getCifRepositoryTemplateUrl());
        }

        // without the option, the config file setting is still used
        EppicParams params = parse("-i", "1smt");
        params.readConfigFile(withUrl);
        assertEquals(fileUrl, params.getCifRepositoryTemplateUrl());

        params = parse("-i", "1smt");
        params.readConfigFile(withoutUrl);
        assertNull(params.getCifRepositoryTemplateUrl());
    }

    @Test
    public void testCifRepositoryTemplateUrlNeedsIdPlaceholder() {
        for (String url : new String[] {"", "http://host/structures/"}) {
            assertThrows(EppicException.class, () -> parse("-i", "1smt", "--cif-repository-template-url", url));
        }
    }

    private static File writeConfigFile(String content) throws IOException {
        File file = File.createTempFile("eppic", ".conf");
        file.deleteOnExit();
        Files.writeString(file.toPath(), content);
        return file;
    }
}
