package cz.cas.lib.metacheck.process;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Future;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class ProcessTest {

    @Test
    void processUpdatesBatchState() {
        BatchManager batchManager = new BatchManager(initFactory());
        Batch batch = batchManager.addNewBatch("/data/batch-1", 42, "monograph");

        Batch result = new Process(batch, batchManager, processed -> assertEquals(batch.getId(), processed.getId())).start();

        assertEquals(Batch.State.GENERATED, result.getState());
    }

    @Test
    void stoppedBatchIsNotProcessed() {
        BatchManager batchManager = new BatchManager(initFactory());
        Batch batch = batchManager.addNewBatch("/data/batch-1", 42, "monograph");
        batchManager.stopBatch(batch.getId());

        Batch result = new Process(batch, batchManager, processed -> {
            throw new AssertionError("Stopped batch must not be processed.");
        }).start();

        assertEquals(Batch.State.STOPPED, result.getState());
    }

    @Test
    void stoppedBatchCanBeRestartedFromBeginning() {
        BatchManager batchManager = new BatchManager(initFactory());
        Batch batch = batchManager.addNewBatch("/data/batch-1", 42, "monograph");
        batchManager.stopBatch(batch.getId());

        Batch restarted = batchManager.restartBatch(batch.getId());
        Batch result = new Process(restarted, batchManager, processed -> assertEquals(batch.getId(), processed.getId())).start();

        assertEquals(Batch.State.GENERATED, result.getState());
        assertTrue(restarted.getLog().contains("Batch restarted by API request."));
    }

    @Test
    void dispatcherRunsScheduledProcess() throws Exception {
        BatchManager batchManager = new BatchManager(initFactory());
        Batch batch = batchManager.addNewBatch("/data/batch-1", 42, "monograph");
        ProcessDispatcher dispatcher = new ProcessDispatcher();
        dispatcher.init();

        try {
            Future<Process> future = dispatcher.addProcess(new Process(batch, batchManager, processed -> {
            }));
            future.get();
            assertFalse(dispatcher.cancelProcess(batch.getId()));
        } finally {
            dispatcher.stopNow();
        }

        List<Batch> generated = batchManager.findBatches(BatchFilter.builder()
                .state(Batch.State.GENERATED)
                .build());
        assertTrue(generated.stream().anyMatch(found -> batch.getId().equals(found.getId())));
    }

    private static EmpireDaoFactory initFactory() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        EmpireDaoFactory factory = new EmpireDaoFactory(EmpireConfiguration.postgres(dataSource));
        factory.init();
        return factory;
    }
}
