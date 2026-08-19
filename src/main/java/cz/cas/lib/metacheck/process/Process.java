package cz.cas.lib.metacheck.process;

import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.metakat.MetakatBatchProcessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Batch process equivalent to ProArc's import process.
 *
 * <p>The process is created from a row in {@code METACHECK_BATCH}, switches it
 * to {@code running}, delegates the actual work to {@link BatchProcessor}, and
 * then stores the final state in the batch table.</p>
 */
public final class Process implements Runnable {

    private static final Logger LOG = LogManager.getLogger(Process.class);

    private final Batch batch;
    private final BatchManager batchManager;
    private final BatchProcessor processor;

    public Process(Batch batch, BatchManager batchManager) {
        this(batch, batchManager, defaultProcessor(batchManager));
    }

    public Process(Batch batch, BatchManager batchManager, BatchProcessor processor) {
        this.batch = Objects.requireNonNull(batch, "batch must not be null");
        this.batchManager = Objects.requireNonNull(batchManager, "batchManager must not be null");
        this.processor = Objects.requireNonNull(processor, "processor must not be null");
    }

    public static Process resume(Batch batch, BatchManager batchManager) {
        return new Process(batch, batchManager);
    }

    public static Process prepare(String path, Integer proarcBatchId, String engine, BatchManager batchManager) {
        Batch batch = batchManager.addNewBatch(path, proarcBatchId, engine);
        return new Process(batch, batchManager);
    }

    public static void resumeAll(BatchManager batchManager, ProcessDispatcher dispatcher) {
        List<Batch> batchesToSchedule = new ArrayList<>();
        batchesToSchedule.addAll(findBatches(batchManager, Batch.State.PLANNED));
        batchesToSchedule.addAll(findBatches(batchManager, Batch.State.GENERATING));

        for (Batch batch : batchesToSchedule) {
            try {
                dispatcher.addProcess(Process.resume(batch, batchManager));
            } catch (RuntimeException ex) {
                LOG.error("Cannot schedule batch id={}", batch.getId(), ex);
                batchManager.finishedWithError(batch, ex);
            }
        }
    }

    private static List<Batch> findBatches(BatchManager batchManager, Batch.State state) {
        BatchFilter filter = BatchFilter.builder()
                .state(state)
                .orderBy("createDate")
                .orderSort("asc")
                .build();
        return batchManager.findBatches(filter);
    }

    @Override
    public void run() {
        start();
    }

    public Batch start() {
        Batch runningBatch = batchManager.startWaitingBatch(batch);
        if (runningBatch.getState() == Batch.State.STOPPED) {
            return runningBatch;
        }
        try {
            processor.process(runningBatch);
            return batchManager.finishedSuccesfully(runningBatch);
        } catch (BatchStoppedException ex) {
            LOG.info("Batch processing stopped, id={}", runningBatch.getId());
            return batchManager.findBatch(runningBatch.getId());
        } catch (Throwable t) {
            LOG.error("Batch processing failed, id={}", runningBatch.getId(), t);
            return batchManager.finishedWithError(runningBatch, t);
        }
    }

    public Batch getBatch() {
        return batch;
    }

    private static BatchProcessor defaultProcessor(BatchManager batchManager) {
        try {
            return new MetakatBatchProcessor(
                    MetacheckConfigurationFactory.getInstance().defaultInstance(),
                    batchManager
            );
        } catch (Exception ex) {
            throw new IllegalStateException("Cannot create default batch processor.", ex);
        }
    }
}
