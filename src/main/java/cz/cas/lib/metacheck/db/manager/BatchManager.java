package cz.cas.lib.metacheck.db.manager;

import cz.cas.lib.metacheck.db.dao.BatchDao;
import cz.cas.lib.metacheck.db.dao.DaoFactory;
import cz.cas.lib.metacheck.db.dao.Transaction;
import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.model.Batch;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * The BatchManager class is responsible for managing Batch entities, including creation,
 * updating, and querying batches. It acts as a service layer to interact with the underlying
 * data access layer, ensuring transactional integrity and logging.
 *
 * This class implements a singleton design pattern with a required initialization method to
 * provide an instance of {@code DaoFactory}, facilitating the creation and management of
 * DAOs and transactions.
 */
public class BatchManager {

    private static final Logger LOG = LogManager.getLogger(BatchManager.class.getName());
    private static final DateTimeFormatter LOG_TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static BatchManager INSTANCE;

    private final DaoFactory daos;

    public static void setInstance(DaoFactory daos) {
        INSTANCE = new BatchManager(daos);
    }

    public static BatchManager getInstance() {
        if (INSTANCE == null) {
            throw new IllegalStateException("set instance first!");
        }
        return INSTANCE;
    }

    public BatchManager(DaoFactory daos) {
        if (daos == null) {
            throw new NullPointerException("daos");
        }
        this.daos = daos;
    }

    public Batch addNewBatch(String path, Integer proarcBatchId, String engine) {
        Batch batch = new Batch();
        batch.setPath(path);
        batch.setProarcBatchId(proarcBatchId);
        batch.setEngine(engine);
        batch.setState(Batch.State.PLANNED);

        return updateBatch(batch);
    }

    public Batch updateBatch(Batch batch) {
        Objects.requireNonNull(batch, "batch must not be null");

        return withBatchDaoInTransaction((batchDao, tx) -> {
            LOG.info("Batch " + batch.getId() + " state " + batch.getState() + " - " + batch.getLog());
            batchDao.update(batch);
            tx.commit();
            return batchDao.findById(batch.getId()).orElseThrow(() -> new IllegalStateException("Batch not found after update, id=" + batch.getId()));
        }, t -> {
            LOG.error("Failed to update batch: " + batch, t);
            return new IllegalStateException(String.valueOf(batch), t);
        });
    }

    public List<Batch> findBatches(BatchFilter filter) {
        Objects.requireNonNull(filter, "filter must not be null");

        return withBatchDao(dao -> {
            return dao.findByFilter(filter);
        });
    }

    public Batch findBatch(Integer batchId) {
        List<Batch> batches = findBatches(BatchFilter.builder()
                .id(List.of(batchId))
                .limit(1)
                .build());
        if (batches.isEmpty()) {
            throw new WebApplicationException("Batch not found: " + batchId, Response.Status.NOT_FOUND);
        }
        return batches.get(0);
    }

    public int getBatchesCount(BatchFilter filter) {
        Objects.requireNonNull(filter, "filter must not be null");

        return withBatchDao(dao -> {
            return dao.countByFilter(filter);
        });
    }

    public synchronized Batch startWaitingBatch(Batch batch) {
        Objects.requireNonNull(batch, "batch must not be null");
        Batch current = findBatch(batch.getId());
        if (current.getState() == Batch.State.STOPPED) {
            return current;
        }
        if (current.getState() != Batch.State.PLANNED && current.getState() != Batch.State.GENERATING) {
            throw new WebApplicationException("Batch cannot be started from state " + current.getState(), Response.Status.CONFLICT);
        }
        current.setState(Batch.State.GENERATING);

        return updateBatch(current);
    }

    public synchronized Batch updateRunningLog(Batch batch, String log) {
        Objects.requireNonNull(batch, "batch must not be null");

        Batch current = findBatch(batch.getId());
        if (current.getState() == Batch.State.STOPPED) {
            return current;
        }
        current.setState(Batch.State.GENERATING);
        current.setLog(appendLogLine(current.getLog(), log));

        Batch updated = updateBatch(current);
        batch.setLog(updated.getLog());
        batch.setState(updated.getState());
        batch.setUpdateDate(updated.getUpdateDate());
        return updated;
    }

    private static String appendLogLine(String existingLog, String message) {
        String line = LOG_TIMESTAMP.format(LocalDateTime.now()) + " " + String.valueOf(message);
        if (existingLog == null || existingLog.isBlank()) {
            return line;
        }
        return existingLog + System.lineSeparator() + line;
    }

    public synchronized Batch finishedWithError(Batch batch, Throwable t) {
        Objects.requireNonNull(batch, "batch must not be null");
        Batch current = findBatch(batch.getId());
        if (current.getState() == Batch.State.STOPPED) {
            return current;
        }

        current.setState(Batch.State.FAILED);
        current.setLog(appendLogLine(batch.getLog(), toString(t)));

        return updateBatch(current);
    }

    public synchronized Batch finishedSuccesfully(Batch batch) {
        Batch current = findBatch(batch.getId());
        if (current.getState() == Batch.State.STOPPED) {
            return current;
        }
        current.setState(Batch.State.GENERATED);

        return updateBatch(current);
    }

    public synchronized Batch stopBatch(Integer batchId) {
        Objects.requireNonNull(batchId, "batchId must not be null");

        Batch batch = findBatch(batchId);
        if (batch.getState() != Batch.State.PLANNED && batch.getState() != Batch.State.GENERATING) {
            throw new WebApplicationException("Batch cannot be stopped from state " + batch.getState(), Response.Status.CONFLICT);
        }
        batch.setState(Batch.State.STOPPED);
        batch.setLog(appendLogLine(batch.getLog(), "Batch stopped by API request."));
        return updateBatch(batch);
    }

    public synchronized Batch restartBatch(Integer batchId) {
        Objects.requireNonNull(batchId, "batchId must not be null");

        Batch batch = findBatch(batchId);
        if (batch.getState() != Batch.State.STOPPED && batch.getState() != Batch.State.FAILED) {
            throw new WebApplicationException("Batch cannot be restarted from state " + batch.getState(), Response.Status.CONFLICT);
        }
        batch.setState(Batch.State.PLANNED);
        batch.setLog(appendLogLine(batch.getLog(), "Batch restarted by API request. Resuming step "
                + (batch.getProcessingStep() == null ? Batch.ProcessingStep.PREPARING : batch.getProcessingStep()) + "."));
        return updateBatch(batch);
    }

    public synchronized void checkpoint(Batch batch, Batch.ProcessingStep step, String jobId) {
        Batch current = findBatch(batch.getId());
        if (current.getState() == Batch.State.STOPPED) {
            throw new cz.cas.lib.metacheck.process.BatchStoppedException(batch.getId());
        }
        current.setProcessingStep(step);
        current.setMetakatJobId(jobId);
        Batch updated = updateBatch(current);
        batch.setProcessingStep(updated.getProcessingStep());
        batch.setMetakatJobId(updated.getMetakatJobId());
    }

    public boolean isStopRequested(Integer batchId) {
        return findBatch(batchId).getState() == Batch.State.STOPPED;
    }

    private static String toString(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw, true));
        String exception = sw.toString();
        if (exception.length() > 240) {
            exception = exception.substring(0, 239);
        }
        return exception;
    }

    public void deleteById(Integer batchId) {
        Objects.requireNonNull(batchId, "batchId must not be null");

        withBatchDaoInTransaction((dao, tx) -> {
            dao.deleteById(batchId);
            tx.commit();
            return null;
        });
    }

    public void deleteByFilter(BatchFilter filter) {
        Objects.requireNonNull(filter, "filter must not be null");

        withBatchDaoInTransaction((dao, tx) -> {
            dao.deleteByFilter(filter);
            tx.commit();
            return null;
        });
    }

    private <T> T withBatchDao(DaoOperation<T> operation) {
        BatchDao dao = daos.createBatchDao();
        Transaction tx = daos.createTransaction();
        dao.setTransaction(tx);

        try {
            return operation.run(dao);
        } finally {
            tx.close();
        }
    }

    private <T> T withBatchDaoInTransaction(TransactionOperation<T> operation) {
        return withBatchDaoInTransaction(operation, IllegalStateException::new);
    }

    private <T> T withBatchDaoInTransaction(TransactionOperation<T> operation, ExceptionMapper mapper) {
        BatchDao dao = daos.createBatchDao();
        Transaction tx = daos.createTransaction();
        dao.setTransaction(tx);

        try {
            return operation.run(dao, tx);
        } catch (Throwable t) {
            tx.rollback();
            throw mapper.map(t);
        } finally {
            tx.close();
        }
    }

    @FunctionalInterface
    private interface DaoOperation<T> {
        T run(BatchDao dao);
    }

    @FunctionalInterface
    private interface TransactionOperation<T> {
        T run(BatchDao dao, Transaction tx);
    }

    @FunctionalInterface
    private interface ExceptionMapper {
        RuntimeException map(Throwable throwable);
    }
}
