package cz.cas.lib.metacheck.db.model;

import java.sql.Timestamp;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Represents a batch entity with various attributes such as ID, state, priority, and timestamps for
 * creation and updates. This class provides getter and setter methods to retrieve and modify these
 * attributes.
 *
 * The Batch class is designed to handle information related to a batch, including metadata like
 * type, instance, and logging details. These attributes can be utilized to manage and track the
 * state and progress of a batch within a system.
 */
public class Batch {

    protected static final Logger LOGGER = LogManager.getLogger(Batch.class.getName());

    public Integer id = null;
    public Timestamp createDate = null;
    public Timestamp updateDate = null;
    public State state = null;
    public Integer proarcBatchId = null;
    public String engine = null;
    public String path = null;
    public String log = null;
    public String metakatJobId;
    public ProcessingStep processingStep;

    public String getMetakatJobId() { return metakatJobId; }
    public void setMetakatJobId(String value) { metakatJobId = value; }
    public ProcessingStep getProcessingStep() { return processingStep; }
    public void setProcessingStep(ProcessingStep value) { processingStep = value; }

    public enum ProcessingStep {
        PREPARING, UPLOADING, WAITING, DOWNLOADING, IMPORTING, COMPLETED
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public Timestamp getCreateDate() {
        return createDate;
    }

    public void setCreateDate(Timestamp createDate) {
        this.createDate = createDate;
    }

    public Timestamp getUpdateDate() {
        return updateDate;
    }

    public void setUpdateDate(Timestamp updateDate) {
        this.updateDate = updateDate;
    }

    public State getState() {
        return state;
    }

    public void setState(State state) {
        this.state = state;
    }

    public Integer getProarcBatchId() {
        return proarcBatchId;
    }

    public void setProarcBatchId(Integer proarcBatchId) {
        this.proarcBatchId = proarcBatchId;
    }

    public String getPath() {
        return path;
    }

    public void setPath(String path) {
        this.path = path;
    }

    public String getLog() {
        return log;
    }

    public void setLog(String log) {
        this.log = log;
    }

    public String getEngine() {
        return engine;
    }

    public void setEngine(String engine) {
        this.engine = engine;
    }

    public enum State {

        EMPTY, PLANNED, GENERATING, GENERATED, EDITING, EDITED, STOPPED, FAILED
    }
}
