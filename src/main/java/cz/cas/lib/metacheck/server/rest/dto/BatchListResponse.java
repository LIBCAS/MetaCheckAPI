package cz.cas.lib.metacheck.server.rest.dto;

import cz.cas.lib.metacheck.db.model.Batch;
import java.util.List;
import java.util.stream.Collectors;

public class BatchListResponse {
    public static final int STATUS_SUCCESS = 0;

    public int status;
    public int startRow;
    public int endRow;
    public int total;
    public List<BatchResponse> data;

    public BatchListResponse() {
    }

    public BatchListResponse(int startRow, int endRow, int total, List<Batch> data) {
        this.status = STATUS_SUCCESS;
        this.startRow = startRow;
        this.endRow = endRow;
        this.total = total;
        this.data = data.stream()
                .map(BatchResponse::from)
                .collect(Collectors.toList());
    }
}
