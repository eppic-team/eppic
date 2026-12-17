package eppic.db.mongoutils;

import com.mongodb.client.MongoDatabase;
import picocli.CommandLine.Option;

/**
 * The CLI options of the tools that use the EPPIC db, to be added to them as a {@link picocli.CommandLine.Mixin}.
 */
public class DbCliParams {

    @Option(names = "--db-connection-uri", required = true, paramLabel = "<uri>",
            description = "Connection URI of the EPPIC MongoDB, with %%s:%%s in place of the user and password, e.g. " +
                    "mongodb://%%s:%%s@localhost:27017/admin. They are filled in from the env variables " +
                    MongoUtils.MONGO_USER_ENV_VAR + " and " + MongoUtils.MONGO_PASSWORD_ENV_VAR)
    private String connectionUri;

    @Option(names = "--db-name", required = true, paramLabel = "<string>",
            description = "Name of the EPPIC database")
    private String dbName;

    public MongoDatabase getMongoDatabase() {
        return MongoUtils.getMongoDatabase(dbName, connectionUri, MongoUtils.MONGO_USER_ENV_VAR, MongoUtils.MONGO_PASSWORD_ENV_VAR);
    }

    public String getDbName() {
        return dbName;
    }
}
