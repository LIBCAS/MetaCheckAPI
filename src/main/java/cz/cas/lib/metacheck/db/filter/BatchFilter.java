package cz.cas.lib.metacheck.db.filter;

import cz.cas.lib.metacheck.db.model.Batch;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Represents a filter used to apply various constraints or parameters
 * when processing batches of data. This class provides various fields
 * for filtering and sorting data and supports fluent API to customize
 * the filter configuration.
 */
public final class BatchFilter {

    public static final int DEFAULT_LIMIT = 1000;
    public static final int DEFAULT_OFFSET = 0;

    private List<Integer> id;
    private Timestamp createDateFrom;
    private Timestamp createDateTo;
    private Timestamp createDate;
    private Timestamp updateDateFrom;
    private Timestamp updateDateTo;
    private Timestamp updateDate;
    private String path;
    private List<Batch.State> states;
    private Integer proarcBatchId;
    private String engine;
    private String log;

    private String orderBy;
    private String orderSort;
    private Integer limit = DEFAULT_LIMIT;
    private Integer offset = DEFAULT_OFFSET;

    private BatchFilter() {
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<Integer> getId() {
        return id;
    }

    public String getPath() {
        return path;
    }

    public Timestamp getCreateDateFrom() {
        return createDateFrom;
    }

    public Timestamp getCreateDateTo() {
        return createDateTo;
    }

    public Timestamp getCreateDate() {
        return createDate;
    }

    public Timestamp getUpdateDateFrom() {
        return updateDateFrom;
    }

    public Timestamp getUpdateDateTo() {
        return updateDateTo;
    }

    public Timestamp getUpdateDate() {
        return updateDate;
    }

    public List<Batch.State> getStates() {
        return states;
    }

    public Integer getProarcBatchId() {
        return proarcBatchId;
    }

    public String getEngine() {
        return engine;
    }

    public String getLog() {
        return log;
    }

    public String getOrderBy() {
        return orderBy;
    }

    public String getOrderSort() {
        return orderSort;
    }

    public Integer getLimit() {
        return limit;
    }

    public Integer getOffset() {
        return offset;
    }

    public static class Builder {
        private List<Integer> id;
        private String path;
        private Timestamp createDateFrom;
        private Timestamp createDateTo;
        private Timestamp createDate;
        private Timestamp updateDateFrom;
        private Timestamp updateDateTo;
        private Timestamp updateDate;
        private List<Batch.State> states;
        private String log;
        private Integer proarcBatchId;
        private String engine;
        private String orderBy;
        private String orderSort;
        private Integer limit = DEFAULT_LIMIT;
        private Integer offset = DEFAULT_OFFSET;

        private Builder() {
        }

        public Builder id(List<Integer> id) {
            this.id = id;
            return this;
        }

        public Builder path(String path) {
            this.path = path;
            return this;
        }

        public Builder createDateFrom(Timestamp createDateFrom) {
            this.createDateFrom = createDateFrom;
            return this;
        }

        public Builder createDateTo(Timestamp createDateTo) {
            this.createDateTo = createDateTo;
            return this;
        }

        public Builder createDate(Timestamp createDate) {
            this.createDate = createDate;
            return this;
        }

        public Builder updateDateFrom(Timestamp updateDateFrom) {
            this.updateDateFrom = updateDateFrom;
            return this;
        }

        public Builder updateDateTo(Timestamp updateDateTo) {
            this.updateDateTo = updateDateTo;
            return this;
        }

        public Builder updateDate(Timestamp updateDate) {
            this.updateDate = updateDate;
            return this;
        }

        public Builder state(Batch.State state) {
            this.states = state == null ? null : Collections.singletonList(state);
            return this;
        }

        public Builder states(Collection<Batch.State> states) {
            this.states = states == null ? null : new ArrayList<>(states);
            return this;
        }

        public Builder proarcBatchId(Integer proarcBatchId) {
            this.proarcBatchId = proarcBatchId;
            return this;
        }

        public Builder log(String log) {
            this.log = log;
            return this;
        }

        public Builder engine(String engine) {
            this.engine = engine;
            return this;
        }

        public Builder orderBy(String orderBy) {
            this.orderBy = orderBy;
            return this;
        }

        public Builder orderSort(String orderSort) {
            this.orderSort = orderSort;
            return this;
        }

        public Builder limit(Integer limit) {
            if (limit == null) {
                this.limit = DEFAULT_LIMIT;
                return this;
            }
            if (limit < 0) {
                throw new IllegalArgumentException("limit must be >= 0");
            }
            this.limit = limit;
            return this;
        }

        public Builder offset(Integer offset) {
            if (offset == null) {
                this.offset = DEFAULT_OFFSET;
                return this;
            }
            if (offset < 0) {
                throw new IllegalArgumentException("offset must be >= 0");
            }
            this.offset = offset;
            return this;
        }

        public BatchFilter build() {
            BatchFilter filter = new BatchFilter();
            filter.id = this.id;
            filter.path = this.path;
            filter.createDateFrom = this.createDateFrom;
            filter.createDateTo = this.createDateTo;
            filter.createDate = this.createDate;
            filter.updateDateFrom = this.updateDateFrom;
            filter.updateDateTo = this.updateDateTo;
            filter.updateDate = this.updateDate;
            filter.states = this.states;
            filter.proarcBatchId = this.proarcBatchId;
            filter.log = this.log;
            filter.engine = this.engine;
            filter.orderBy = this.orderBy;
            filter.orderSort = this.orderSort;
            filter.limit = this.limit;
            filter.offset = this.offset;
            return filter;
        }
    }
}
