package eppic.db.loaders;

import com.mongodb.client.MongoDatabase;
import eppic.db.dao.BlobsDao;
import eppic.db.dao.DaoException;
import eppic.db.dao.EntryDAO;
import eppic.db.dao.PDBInfoDAO;
import eppic.db.dao.mongo.BlobsDAOMongo;
import eppic.db.dao.mongo.EntryDAOMongo;
import eppic.db.dao.mongo.PDBInfoDAOMongo;
import eppic.db.mongoutils.MongoUtils;
import eppic.model.db.BlobDB;
import eppic.model.db.PdbInfoDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;


@Command(name = "RemoveUserJobs", mixinStandardHelpOptions = true,
		description = "Removes old user jobs from the user jobs db")
public class RemoveUserJobs implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(RemoveUserJobs.class);

	@Option(names = "-d", required = true, paramLabel = "<int>",
			description = "Delete jobs older than this many days")
	private int numDays;

	// not the options of DbCliParams: this tool deletes data, and from a db other than the one of all other tools
	@Option(names = "--userjobs-db-connection-uri", required = true, paramLabel = "<uri>",
			description = "Connection URI of the user jobs MongoDB, with %%s:%%s in place of the user and password. They are filled in " +
					"from the env variables " + MongoUtils.MONGO_USERJOBS_USER_ENV_VAR + " and " + MongoUtils.MONGO_USERJOBS_PASSWORD_ENV_VAR)
	private String connUri;

	@Option(names = "--userjobs-db-name", required = true, paramLabel = "<string>",
			description = "Name of the user jobs database")
	private String dbName;

	@Override
	public Integer call() throws DaoException {

		if (numDays<0) {
			throw new CommandLine.ParameterException(new CommandLine(this), "The number of days (-d) must not be negative");
		}

		LocalDate keepFromHere = LocalDate.now().minusDays(numDays);

		logger.info("Will use db name {}", dbName);
		MongoDatabase mongoDb = MongoUtils.getMongoDatabase(dbName, connUri, MongoUtils.MONGO_USERJOBS_USER_ENV_VAR, MongoUtils.MONGO_USERJOBS_PASSWORD_ENV_VAR);

		PDBInfoDAO dao = new PDBInfoDAOMongo(mongoDb);
		EntryDAO entryDao = new EntryDAOMongo(mongoDb);
		BlobsDao blobsDao = new BlobsDAOMongo(mongoDb);

		// 1st: double check that indices for blobs exist. If not, create them
		boolean indicesFound = MongoUtils.hasExpectedIndices(mongoDb, BlobDB.class);
		if (!indicesFound) {
			logger.info("Creating indices for user jobs Blob collection");
			MongoUtils.createIndices(mongoDb, BlobDB.class);
		}

		List<PdbInfoDB> list;
		try {
			list = dao.getAll();
		} catch (DaoException e) {
			logger.error("Could not get PdbInfo documents");
			throw e;
		}

		logger.info("Total of {} user jobs found", list.size());

		if (list.isEmpty()) {
			logger.info("No user jobs. Will exit now.");
			return 0;
		}

		long countAllBlobs = blobsDao.countAll();
		logger.info("Number of blobs in user job db is: {}", countAllBlobs);

		Date dateKeepFromHere = Date.from(keepFromHere.atStartOfDay().atZone(ZoneId.systemDefault()).toInstant());
		logger.info("Will remove user jobs submitted before {}", dateKeepFromHere);

		List<String> idsToRemove = list.stream().filter(pdbInfoDB -> pdbInfoDB.getUploadDate().before(dateKeepFromHere)).map(PdbInfoDB::getEntryId).toList();

		logger.info("User jobs older than {} days: {}. Will proceed to remove them", numDays, idsToRemove.size());

		for (String id : idsToRemove) {
			boolean removed = entryDao.remove(id);
			if (!removed) {
				logger.warn("Was expecting to remove entry {}, but it was not in db", id);
			}
			long removedBlob = blobsDao.remove(id);
			logger.info("Removed all data for id {}, with {} Blob objects", id, removedBlob);
		}

		long countAllPdbInfos = list.size() - idsToRemove.size();
		countAllBlobs = blobsDao.countAll();
		logger.info("There are {} user jobs remaining in db, with {} blobs", countAllPdbInfos, countAllBlobs);
		return 0;
	}

	public static void main(String[] args) {
		System.exit(new CommandLine(new RemoveUserJobs()).execute(args));
	}

}
