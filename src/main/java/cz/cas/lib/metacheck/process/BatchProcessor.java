package cz.cas.lib.metacheck.process;

import cz.cas.lib.metacheck.db.model.Batch;

/**
 * Performs the domain-specific work for a metacheck batch.
 */
@FunctionalInterface
public interface BatchProcessor {

    void process(Batch batch) throws Exception;

    static BatchProcessor pathRequired() {
        return batch -> {
            if (batch.getPath() == null || batch.getPath().isBlank()) {
                throw new IllegalStateException("Batch path is empty, id=" + batch.getId());
            }
        };
    }
}
