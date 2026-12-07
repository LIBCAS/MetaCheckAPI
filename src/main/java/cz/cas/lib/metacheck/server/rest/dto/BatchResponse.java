package cz.cas.lib.metacheck.server.rest.dto;

import cz.cas.lib.metacheck.db.model.Batch;
import java.sql.Timestamp;

public class BatchResponse {
    public Integer batchId;
    public Timestamp createDate;
    public Timestamp updateDate;
    public Batch.State state;
    public Integer proarcBatchId;
    public String engine;
    public String path;
    public String log;
    public String metakatJobId;
    public Batch.ProcessingStep processingStep;

    public BatchResponse() {
    }

    public static BatchResponse from(Batch batch) {
        BatchResponse response = new BatchResponse();
        response.batchId = batch.getId();
        response.createDate = batch.getCreateDate();
        response.updateDate = batch.getUpdateDate();
        response.state = batch.getState();
        response.proarcBatchId = batch.getProarcBatchId();
        response.path = batch.getPath();
        response.log = batch.getLog();
        response.engine = batch.getEngine();
        response.metakatJobId = batch.getMetakatJobId();
        response.processingStep = batch.getProcessingStep();
        return response;
    }
}
