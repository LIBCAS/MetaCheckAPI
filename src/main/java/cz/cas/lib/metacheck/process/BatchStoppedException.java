package cz.cas.lib.metacheck.process;

/**
 * Signals that processing was stopped by an API request.
 */
public class BatchStoppedException extends RuntimeException {

    public BatchStoppedException(Integer batchId) {
        super("Batch processing was stopped, id=" + batchId);
    }
}
