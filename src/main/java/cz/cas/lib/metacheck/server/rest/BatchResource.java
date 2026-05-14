package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.process.Process;
import cz.cas.lib.metacheck.process.ProcessDispatcher;
import cz.cas.lib.metacheck.utils.Utils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.ServerErrorException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import static cz.cas.lib.metacheck.utils.Utils.parseTimestamp;
import static cz.cas.lib.metacheck.utils.Utils.resolveFolderLink;
import static cz.cas.lib.metacheck.utils.Utils.resolveFolderPath;
import static cz.cas.lib.metacheck.utils.Utils.toLikePattern;
import static cz.cas.lib.metacheck.utils.Utils.toResponsePath;
import static cz.cas.lib.metacheck.utils.Utils.validateParentPath;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_BATCH)
public class BatchResource {

    private static final Logger LOG = LogManager.getLogger(BatchResource.class);

    private final MetacheckConfiguration appConfig;
    private final Request httpRequest;
    private final HttpHeaders httpHeaders;
    private final BatchManager batchManager;

    public BatchResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.httpRequest = request;
        this.httpHeaders = httpHeaders;
        this.appConfig = MetacheckConfigurationFactory.getInstance().defaultInstance();
        this.batchManager = BatchManager.getInstance();
    }

    @GET
    @Path(RestConfig.URL_PATH_FOLDER)
    @Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    public List<String> listFolder(
            @QueryParam(RestConfig.PARENT_FOLDER_PARAM) @DefaultValue("") String parent

    ) throws IOException {

        String parentPath = validateParentPath(parent);

        java.nio.file.Path folderPath = resolveFolderPath(parentPath);
        if (!Files.exists(folderPath)) {
            throw new WebApplicationException("Parent folder not found: " + parent, Response.Status.NOT_FOUND);
        }
        if (!Files.isDirectory(folderPath)) {
            throw new WebApplicationException("Parent path is not a folder: " + parent, Response.Status.BAD_REQUEST);
        }

        try (Stream<java.nio.file.Path> children = Files.list(folderPath)) {
            return children
                    .filter(Utils::isFolderOrFolderLink)
                    .sorted(Comparator.comparing(path -> path.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                    .map(path -> toResponsePath(parentPath, path))
                    .collect(Collectors.toList());
        }
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public BatchListResponse listBatches(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.STATE_PARAM) Batch.State batchState,
            @QueryParam(RestConfig.FOLDER_PARAM) String folder,
            @QueryParam(RestConfig.LOG_PARAM) String log,
            @QueryParam(RestConfig.PROARC_BATCH_ID_PARAM) Integer proarcBatchId,
            @QueryParam(RestConfig.CREATE_FROM_PARAM) String createFrom,
            @QueryParam(RestConfig.CREATE_TO_PARAM) String createTo,
            @QueryParam(RestConfig.UPDATED_FROM_PARAM) String updatedFrom,
            @QueryParam(RestConfig.UPDATED_TO_PARAM) String updatedTo,
            @QueryParam(RestConfig.PAGE_START_ROW) @DefaultValue("0") int startRow,
            @QueryParam(RestConfig.PAGE_SIZE) @DefaultValue("100") int size,
            @QueryParam(RestConfig.SORT_BY) String sortBy,
            @QueryParam(RestConfig.SORT_ORDER) String sort
    ) {
        int normalizedStartRow = Math.max(startRow, 0);
        int normalizedSize = normalizeBatchListSize(size);

        BatchFilter countFilter = createBatchFilter(
                batchId == null ? null : Collections.singletonList(batchId),
                batchState == null ? null : Collections.singletonList(batchState),
                folder, log, proarcBatchId, createFrom, createTo, updatedFrom, updatedTo,
                0, BatchFilter.DEFAULT_LIMIT, sortBy, sort
        );
        int total = batchManager.getBatchesCount(countFilter);

        BatchFilter filter = createBatchFilter(
                batchId == null ? null : Collections.singletonList(batchId),
                batchState == null ? null : Collections.singletonList(batchState),
                folder, log, proarcBatchId, createFrom, createTo, updatedFrom, updatedTo,
                normalizedStartRow, normalizedSize, sortBy, sort
        );
        List<Batch> batches = batchManager.findBatches(filter);
        int batchSize = batches.size();
        int endRow = batchSize == 0 ? normalizedStartRow : normalizedStartRow + batchSize - 1;
        return new BatchListResponse(normalizedStartRow, endRow, total, batches);
    }

    @DELETE
    @Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    public BatchListResponse deleteBatches(
            @QueryParam(RestConfig.BATCH_ID_PARAM) List<Integer> batchIds,
            @QueryParam(RestConfig.STATE_PARAM) Set<Batch.State> batchState,
            @QueryParam(RestConfig.PROARC_BATCH_ID_PARAM) Integer proarcBatchId
    ) {
        if ((batchIds == null || batchIds.isEmpty()) && (batchState == null || batchState.isEmpty()) && proarcBatchId == null) {
            throw new WebApplicationException("Missing values in parameters.", Response.Status.BAD_REQUEST);
        }

        BatchFilter filter = createBatchFilter(
                batchIds, batchState, null, null, proarcBatchId, null, null, null, null,
                0, BatchFilter.DEFAULT_LIMIT, null, null
        );
        List<Batch> batches2Delete = batchManager.findBatches(filter);

        if (!batches2Delete.isEmpty()) {
            batchManager.deleteByFilter(filter);
        }
        int batchSize = batches2Delete.size();
        int endRow = batchSize - 1;
        int total = batches2Delete.size();
        return new BatchListResponse(0, endRow, total, batches2Delete);
    }

    @POST
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    public Response addNewBatch(
            @FormParam(RestConfig.FOLDER_PARAM) @DefaultValue("") String path,
            @FormParam(RestConfig.PROARC_BATCH_ID_PARAM) Integer proarcBatchId
    ) {
        if (path == null || path.isBlank()) {
            throw new WebApplicationException("Batch path must not be blank.", Response.Status.BAD_REQUEST);
        }

        Process process = Process.prepare(path, proarcBatchId, batchManager);
        Batch batch = process.getBatch();

        try {
            ProcessDispatcher.getDefault().addProcess(process);
        } catch (RuntimeException ex) {
            batchManager.finishedWithError(batch, ex);
            throw new ServerErrorException("Batch was created, but process scheduling failed.", Response.Status.SERVICE_UNAVAILABLE, ex);
        }

        return Response.accepted(BatchResponse.from(batch))
                .location(URI.create(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_BATCH + "/" + batch.getId()))
                .build();
    }

    private static BatchFilter createBatchFilter(
            List<Integer> batchIds, Collection<Batch.State> batchStates, String path, String log, Integer proarcBatchId,
            String createFrom, String createTo, String updatedFrom, String updatedTo,
            int offset, int limit, String sortBy, String sort
    ) {
        return BatchFilter.builder()
                .id(batchIds)
                .states(batchStates)
                .path(toLikePattern(path))
                .log(toLikePattern(log))
                .proarcBatchId(proarcBatchId)
                .createDateFrom(parseTimestamp(createFrom, RestConfig.CREATE_FROM_PARAM))
                .createDateTo(parseTimestamp(createTo, RestConfig.CREATE_TO_PARAM))
                .updateDateFrom(parseTimestamp(updatedFrom, RestConfig.UPDATED_FROM_PARAM))
                .updateDateTo(parseTimestamp(updatedTo, RestConfig.UPDATED_TO_PARAM))
                .offset(offset)
                .limit(limit)
                .orderBy(sortBy)
                .orderSort(sort)
                .build();
    }

    private static int normalizeBatchListSize(int size) {
        if (size <= 0 || size > 1000) {
            return 100;
        }
        return size;
    }

    public static class BatchListResponse {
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

    public static class BatchResponse {
        public Integer batchId;
        public java.sql.Timestamp createDate;
        public java.sql.Timestamp updateDate;
        public Batch.State state;
        public Integer proarcBatchId;
        public String path;
        public String log;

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
            return response;
        }
    }

}
