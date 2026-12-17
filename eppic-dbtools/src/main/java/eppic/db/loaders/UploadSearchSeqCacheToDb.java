package eppic.db.loaders;

import com.mongodb.client.MongoDatabase;
import eppic.db.dao.DaoException;
import eppic.db.dao.HitHspDAO;
import eppic.db.dao.UniProtMetadataDAO;
import eppic.db.dao.mongo.HitHspDAOMongo;
import eppic.db.dao.mongo.UniProtMetadataDAOMongo;
import eppic.db.mongoutils.DbCliParams;
import eppic.model.db.HitHspDB;
import eppic.model.db.UniProtMetadataDB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

/**
 *
 *
 * @author Jose Duarte
 * @since 3.2.0
 */
@Command(name = "UploadSearchSeqCacheToDb", mixinStandardHelpOptions = true,
        description = "Loads the hits of a sequence search to the sequence search cache in the db")
public class UploadSearchSeqCacheToDb implements Callable<Integer> {

    private static final Logger logger = LoggerFactory.getLogger(UploadSearchSeqCacheToDb.class);

    private static final int BATCH_SIZE = 1000;

    private static int couldntInsert = 0;
    private static int alreadyPresent = 0;

    @Option(names = "-f", required = true, paramLabel = "<file>",
            description = "The blast tabular format file containing all hits")
    private File blastTabFile;

    @Option(names = "-r", paramLabel = "<string>",
            description = "UniRef type to be written to db, e.g. UniRef90. If not provided null is written")
    private String uniRefType;

    @Option(names = "-v", paramLabel = "<string>",
            description = "Version of UniProt to be written to db, e.g. 2018_08. If not provided, null is written")
    private String uniProtVersion;

    @Option(names = "-F",
            description = "Use FULL mode, otherwise INCREMENTAL mode. In FULL the collection is dropped and indexes reset. " +
                    "FULL is much faster because it uses Mongo batch insert")
    private boolean full;

    @Mixin
    private DbCliParams dbCliParams;

    public static void main(String[] args) {
        System.exit(new CommandLine(new UploadSearchSeqCacheToDb()).execute(args));
    }

    @Override
    public Integer call() throws IOException {

        if (uniRefType == null) {
            logger.warn("UniRef type not passed with -r option. UniRef type won't be available in db.");
        }

        if (uniProtVersion == null) {
            logger.warn("UniRef version not passed with -v option. Will not write a UniRef version to db.");
        }

        MongoDatabase mongoDb = dbCliParams.getMongoDatabase();

        HitHspDAO hitHspDAO = new HitHspDAOMongo(mongoDb);

        if (full) {
            logger.info("FULL mode: will write all entries to db and will not check for presence (this assumes the DB is already empty)");
        } else {
            logger.info("INCREMENTAL mode: will respect existing data and check presence before inserting");
        }

        long start = System.currentTimeMillis();

        List<HitHspDB> list = new ArrayList<>();

        try (BufferedReader br = new BufferedReader(new FileReader(blastTabFile));) {

            String line;
            int lineNum = 0;
            int cantParse = 0;
            int cantPersist = 0;
            while ((line = br.readLine()) != null) {
                lineNum++;
                if (line.isEmpty()) continue;
                String[] tokens = line.split("\t");
                if (tokens.length != 12) {
                    logger.warn("Line {} of file {} does not have 12 fields. Ignoring line.", lineNum, blastTabFile);
                    continue;
                }
                // qseqid sseqid pident length mismatch gapopen qstart qend sstart send evalue bitscore

                String queryId = tokens[0];
                String subjectId = tokens[1];
                try {
                    double identity = Double.parseDouble(tokens[2]);
                    int length = Integer.parseInt(tokens[3]);
                    int mismatches = Integer.parseInt(tokens[4]);
                    int gapOpenings = Integer.parseInt(tokens[5]);
                    int qStart = Integer.parseInt(tokens[6]);
                    int qEnd = Integer.parseInt(tokens[7]);
                    int sStart = Integer.parseInt(tokens[8]);
                    int sEnd = Integer.parseInt(tokens[9]);
                    double eValue = Double.parseDouble(tokens[10]);
                    int bitScore = Integer.parseInt(tokens[11]);

                    HitHspDB hitHspDB = new HitHspDB();
                    hitHspDB.setQueryId(queryId);
                    hitHspDB.setSubjectId(subjectId);
                    hitHspDB.setPercentIdentity(identity);
                    hitHspDB.setAliLength(length);
                    hitHspDB.setNumMismatches(mismatches);
                    hitHspDB.setNumGapOpenings(gapOpenings);
                    hitHspDB.setQueryStart(qStart);
                    hitHspDB.setQueryEnd(qEnd);
                    hitHspDB.setSubjectStart(sStart);
                    hitHspDB.setSubjectEnd(sEnd);
                    hitHspDB.seteValue(eValue);
                    hitHspDB.setBitScore(bitScore);

                    list.add(hitHspDB);

                } catch (NumberFormatException e) {
                    logger.warn("Wrong number format for line {} of file {}. Query id is {}. Will ignore line. Error: {}", lineNum, blastTabFile, queryId, e.getMessage());
                    cantParse++;
                }

                if (lineNum % BATCH_SIZE == 0) {
                    persistWrapper(hitHspDAO, list);
                    list = new ArrayList<>();
                }

                if (lineNum % 10000 == 0) {
                    logger.info("Done processing {} lines.", lineNum);
                }

            }

            // persist the final chunk
            if (!list.isEmpty()) {
                persistWrapper(hitHspDAO, list);
            }

            logger.info("File {} fully processed", blastTabFile);

            long end = System.currentTimeMillis();

            logger.info("Processed a total of {} lines in file {}. Time taken: {} s", lineNum, blastTabFile, (end-start)/1000.0);
            if (!full) {
                logger.info("We were in INCREMENTAL mode. {} entries were not persisted again because they were already present in db", alreadyPresent);
            }
            if (cantParse!=0) {
                logger.info("Could not parse {} lines", cantParse);
            }
            if (couldntInsert!=0) {
                logger.info("Could not persist {} lines", cantPersist);
            }

            // a rough way of guessing that the insertion of records was successful
            if (lineNum - couldntInsert > 1000) {
                if (uniProtVersion!=null)
                    persistUniprotMetadata(mongoDb, uniRefType, uniProtVersion);
                else
                    logger.info("Will not persist any uniprot metadata, because a UniProt version wasn't provided");
            } else {
                logger.info("It does not look like the insertion of records was successful. Will not try to add UniProtMetadata record.");
            }
        }

        return 0;
    }

    private void persistWrapper(HitHspDAO dao, List<HitHspDB> list) {
        if (full) {
            persistList(dao, list);
        } else {
            list.forEach(h -> persistOne(dao, h));
        }

    }

    private static void persistOne(HitHspDAO hitHspDAO, HitHspDB hit) {

        try {

            HitHspDB hitInDb = hitHspDAO.getHitHsp(hit.getQueryId(), hit.getSubjectId(), hit.getQueryStart(), hit.getQueryEnd(), hit.getSubjectStart(), hit.getSubjectEnd());
            if (hitInDb != null) {
                logger.debug("Hit already present for queryId {}, subjectId {}, qStart {}, qEnd {}, sStart {}, sEnd {}",
                        hit.getQueryId(), hit.getSubjectId(), hit.getQueryStart(), hit.getQueryEnd(), hit.getSubjectStart(), hit.getSubjectEnd());
                alreadyPresent++;
            } else {

                //logger.debug("Persisting {}--{}", queryId, subjectId);
                hitHspDAO.insertHitHsp(hit.getQueryId(), hit.getSubjectId(), hit.getPercentIdentity(), hit.getAliLength(), hit.getNumMismatches(), hit.getNumGapOpenings(),
                        hit.getQueryStart(), hit.getQueryEnd(), hit.getSubjectStart(), hit.getSubjectEnd(), hit.geteValue(), hit.getBitScore());

            }

        } catch (DaoException e) {
            logger.error("Could not persist HitHsp for query {}, subject {}. Error: {}", hit.getQueryId(), hit.getSubjectId(), e.getMessage());
            couldntInsert++;
        }
    }

    private static void persistList(HitHspDAO hitHspDAO, List<HitHspDB> list) {

        try {
            //logger.debug("Persisting {}--{}", queryId, subjectId);
            hitHspDAO.insertHitHsps(list);

        } catch (DaoException e) {
            logger.error("Could not persist HitHsps with first query {}, first subject {}. Error: {}", list.get(0).getQueryId(), list.get(0).getSubjectId(), e.getMessage());
            couldntInsert++;
        }
    }

    private static void persistUniprotMetadata(MongoDatabase mongoDb, String uniRefType, String uniProtVersion) {
        UniProtMetadataDAO dao = new UniProtMetadataDAOMongo(mongoDb);

        UniProtMetadataDB uniProtMetadata = null;
        try {
            uniProtMetadata = dao.getUniProtMetadata();
        } catch (DaoException e) {
            logger.warn("Could not retrieve UniProtMetadata");
        }
        if (uniProtMetadata != null) {
            logger.info("UniProtMetadata present in database with uniRefType={}, version={}. Will not persist a new one.",
                    uniProtMetadata.getUniRefType(), uniProtMetadata.getVersion());
        } else {
            logger.info("UniProtMetadata could not be found in database. We will persist a new one: {} -- {}.", uniRefType, uniProtVersion);
            try {
                dao.insertUniProtMetadata(uniRefType, uniProtVersion);
            } catch (DaoException ex) {
                logger.warn("Could not persist the UniProt metadata (UniRef type and version). " +
                        "Things could fail downstream. Error: {}", ex.getMessage());
            }
        }

    }

}
