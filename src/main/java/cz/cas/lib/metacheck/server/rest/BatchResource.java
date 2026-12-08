package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metakat.MetakatOperator;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser;
import cz.cas.lib.metacheck.metakat.MetakatStructure;
import cz.cas.lib.metacheck.process.Process;
import cz.cas.lib.metacheck.process.ProcessDispatcher;
import cz.cas.lib.metacheck.server.rest.dto.BatchListResponse;
import cz.cas.lib.metacheck.server.rest.dto.BatchResponse;
import cz.cas.lib.metacheck.server.rest.dto.EngineResponse;
import cz.cas.lib.metacheck.server.rest.utils.RestConfig;
import cz.cas.lib.metacheck.utils.Utils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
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
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Collection;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

import static cz.cas.lib.metacheck.utils.Utils.parseTimestamp;
import static cz.cas.lib.metacheck.server.rest.utils.RestUtils.requireNonBlankFormParam;
import static cz.cas.lib.metacheck.utils.Utils.resolveFolderPath;
import static cz.cas.lib.metacheck.utils.Utils.toLikePattern;
import static cz.cas.lib.metacheck.utils.Utils.toResponsePath;
import static cz.cas.lib.metacheck.utils.Utils.validateParentPath;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_BATCH)
public class BatchResource {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 1000;

    private final MetacheckConfiguration config;
    private final BatchManager batchManager;

    public BatchResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.config = MetacheckConfigurationFactory.getInstance().defaultInstance();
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
    @Path(RestConfig.URL_PATH_ENGINES)
    @Produces(MediaType.APPLICATION_JSON)
    public List<EngineResponse> listEngines() throws IOException {
        try (MetakatOperator metakat = createMetakatOperator()) {
            JSONArray engines = metakat.getEngines();
            List<EngineResponse> response = new ArrayList<>(engines.length());
            for (int i = 0; i < engines.length(); i++) {
                response.add(EngineResponse.from(engines.getJSONObject(i)));
            }
            return response;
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
        BatchQuery query = new BatchQuery(
                batchId == null ? null : List.of(batchId),
                batchState == null ? null : List.of(batchState),
                folder,
                log,
                proarcBatchId,
                createFrom,
                createTo,
                updatedFrom,
                updatedTo,
                normalizeStartRow(startRow),
                normalizeBatchListSize(size),
                sortBy,
                sort
        );

        int total = batchManager.getBatchesCount(query.toCountFilter());
        BatchFilter filter = query.toListFilter();
        List<Batch> batches = batchManager.findBatches(filter);
        int batchSize = batches.size();
        int endRow = batchSize == 0 ? query.offset() : query.offset() + batchSize - 1;
        return new BatchListResponse(query.offset(), endRow, total, batches);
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

        BatchFilter filter = BatchQuery.deleteQuery(batchIds, batchState, proarcBatchId).toListFilter();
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
            @FormParam(RestConfig.FOLDER_PARAM) @DefaultValue("") String folder,
            @FormParam(RestConfig.ENGINE_PARAM) String engine,
            @FormParam(RestConfig.PROARC_BATCH_ID_PARAM) Integer proarcBatchId
    ) {
        requireNonBlankFormParam(folder, RestConfig.FOLDER_PARAM, "Batch folder must not be blank.");

        Process process = Process.prepare(folder, proarcBatchId, engine, batchManager);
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

    protected MetakatOperator createMetakatOperator() {
        return new MetakatOperator(config.getMetakatBaseUrl(), config.getMetakatApiKey());
    }

    @GET
    @Path("{batchId}/structure")
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, Object> getStructure(@PathParam("batchId") Integer batchId) throws IOException {
        Batch batch = batchManager.findBatch(batchId);
        return MetakatStructure.read(cz.cas.lib.metacheck.server.rest.utils.RestUtils.readJsonObject(
                structureFile(batch, false)));
    }

    @PUT
    @Path("{batchId}/structure")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Map<String, Object> updateStructure(@PathParam("batchId") Integer batchId, String json) throws IOException {
        synchronized (batchManager) {
            Batch batch = batchManager.findBatch(batchId);
            java.nio.file.Path file = structureFile(batch, true);
            JSONObject metakat = cz.cas.lib.metacheck.server.rest.utils.RestUtils.readJsonObject(file);
            try {
                if (json == null || json.isBlank()) {
                    throw new IllegalArgumentException("Structure JSON is required.");
                }
                MetakatStructure.replace(metakat, new JSONObject(json));
            } catch (java.util.ConcurrentModificationException ex) {
                throw new WebApplicationException(ex.getMessage(), Response.Status.CONFLICT);
            } catch (JSONException | IllegalArgumentException ex) {
                throw new WebApplicationException(ex.getMessage(), Response.Status.BAD_REQUEST);
            }
            java.nio.file.Path pending = Files.createTempFile(file.getParent(), ".structure-", ".json");
            try {
                Files.writeString(pending, metakat.toString(2), StandardCharsets.UTF_8);
                try {
                    Files.move(pending, file, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
                    Files.move(pending, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(pending);
            }
            if (batch.getState() == Batch.State.GENERATED) {
                batch.setState(Batch.State.EDITING);
                batchManager.updateBatch(batch);
            }
            return MetakatStructure.read(metakat);
        }
    }

    @GET
    @Path("{batchId}/download")
    @Produces(MediaType.APPLICATION_JSON)
    public Response downloadBatch(@PathParam("batchId") Integer batchId) throws IOException {
        synchronized (batchManager) {
            Batch batch = batchManager.findBatch(batchId);
            java.nio.file.Path file = structureFile(batch, false);
            // Return the entire stored document, including fields not exposed by object DTOs.
            byte[] content = Files.readAllBytes(file);
            return Response.ok(content, MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"batch-" + batchId + "-" + file.getFileName() + "\"")
                    .header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .build();
        }
    }
    private java.nio.file.Path structureFile(Batch batch, boolean edit) throws IOException {
        if (batch.getState() != Batch.State.GENERATED && batch.getState() != Batch.State.EDITING
                && (edit || batch.getState() != Batch.State.EDITED)) {
            throw new WebApplicationException(edit ? "Batch must be in GENERATED or EDITING state."
                    : "Batch must be in GENERATED, EDITING or EDITED state.", Response.Status.CONFLICT);
        }
        if (batch.getPath() == null || batch.getPath().isBlank()) {
            throw new WebApplicationException("Batch path is empty.", Response.Status.CONFLICT);
        }
        java.nio.file.Path folder = resolveFolderPath(batch.getPath());
        java.nio.file.Path file = folder.resolve(MetakatJsonParser.RESULT_JSON);
        if (!edit && !Files.isRegularFile(file)) {
            file = folder.resolve(MetakatJsonParser.EDITED_RESULT_JSON);
        }
        if (!Files.isRegularFile(file)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batch.getId(), Response.Status.NOT_FOUND);
        }
        return file;
    }

    @POST
    @Path("{batchId}/stop")
    @Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    public Response stopBatch(@PathParam("batchId") Integer batchId) {
        Batch batch = batchManager.stopBatch(batchId);
        ProcessDispatcher.getDefault().cancelProcess(batchId);
        return Response.ok(BatchResponse.from(batch)).build();
    }

    @POST
    @Path("{batchId}/restart")
    @Produces({MediaType.APPLICATION_XML, MediaType.APPLICATION_JSON})
    public Response restartBatch(@PathParam("batchId") Integer batchId) {
        Batch batch = batchManager.restartBatch(batchId);
        try {
            ProcessDispatcher.getDefault().addProcess(Process.resume(batch, batchManager));
        } catch (RuntimeException ex) {
            batchManager.finishedWithError(batch, ex);
            throw new ServerErrorException("Batch was restarted, but process scheduling failed.", Response.Status.SERVICE_UNAVAILABLE, ex);
        }
        return Response.accepted(BatchResponse.from(batch))
                .location(URI.create(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_BATCH + "/" + batch.getId()))
                .build();
    }

    private static int normalizeBatchListSize(int size) {
        if (size <= 0 || size > MAX_PAGE_SIZE) {
            return DEFAULT_PAGE_SIZE;
        }
        return size;
    }

    private static int normalizeStartRow(int startRow) {
        return Math.max(startRow, 0);
    }

    private record BatchQuery(
            List<Integer> batchIds,
            Collection<Batch.State> batchStates,
            String path,
            String log,
            Integer proarcBatchId,
            String createFrom,
            String createTo,
            String updatedFrom,
            String updatedTo,
            int offset,
            int limit,
            String sortBy,
            String sort
    ) {
        private static BatchQuery deleteQuery(List<Integer> batchIds, Collection<Batch.State> batchStates, Integer proarcBatchId) {
            return new BatchQuery(
                    batchIds,
                    batchStates,
                    null,
                    null,
                    proarcBatchId,
                    null,
                    null,
                    null,
                    null,
                    0,
                    BatchFilter.DEFAULT_LIMIT,
                    null,
                    null
            );
        }

        private BatchFilter toCountFilter() {
            return toFilter(0, BatchFilter.DEFAULT_LIMIT);
        }

        private BatchFilter toListFilter() {
            return toFilter(offset, limit);
        }

        private BatchFilter toFilter(int filterOffset, int filterLimit) {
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
                    .offset(filterOffset)
                    .limit(filterLimit)
                    .orderBy(sortBy)
                    .orderSort(sort)
                    .build();
        }
    }
}
