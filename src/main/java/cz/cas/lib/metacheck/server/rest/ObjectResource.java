package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser;
import cz.cas.lib.metacheck.server.rest.dto.MessageResponse;
import cz.cas.lib.metacheck.server.rest.dto.MetadataResponse;
import cz.cas.lib.metacheck.server.rest.dto.ObjectInfoResponse;
import cz.cas.lib.metacheck.server.rest.utils.ApiException;
import cz.cas.lib.metacheck.server.rest.utils.MetadataRequestValidator;
import cz.cas.lib.metacheck.server.rest.utils.RestConfig;
import cz.cas.lib.metacheck.utils.Utils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static cz.cas.lib.metacheck.server.rest.utils.RestUtils.requireFormParam;
import static cz.cas.lib.metacheck.server.rest.utils.RestUtils.requireQueryParam;
import static cz.cas.lib.metacheck.server.rest.utils.RestUtils.readJsonObject;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_OBJECT)
public class ObjectResource {

    private final MetacheckConfiguration appConfig;
    private final BatchManager batchManager;
    private final MetakatJsonParser metakatJsonParser;

    public ObjectResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.appConfig = MetacheckConfigurationFactory.getInstance().defaultInstance();
        this.batchManager = BatchManager.getInstance();
        this.metakatJsonParser = new MetakatJsonParser(appConfig);
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public List<ObjectInfoResponse> listObjects(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId
    ) throws IOException {
        requireQueryParam(batchId, RestConfig.BATCH_ID_PARAM);

        JSONObject metakat = readMetakatJson(loadReadableBatch(batchId).folder(), batchId);
        return metakatJsonParser.extractObjects(metakat);
    }

    @GET
    @Path(RestConfig.URL_PATH_PAGES)
    @Produces(MediaType.APPLICATION_JSON)
    public List<ObjectInfoResponse> getObjectPages(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        requireQueryParam(batchId, RestConfig.BATCH_ID_PARAM);
        requireQueryParam(pid, RestConfig.OBJECT_PID_PARAM);

        JSONObject metakat = readMetakatJson(loadReadableBatch(batchId).folder(), batchId);
        List<ObjectInfoResponse> pages;
        try {
            pages = metakatJsonParser.getPages(metakat, pid);
        } catch (IllegalArgumentException ex) {
            throw new WebApplicationException(ex.getMessage(), Response.Status.BAD_REQUEST);
        }
        if (pages == null) {
            throw new WebApplicationException("Object not found for pid=" + pid, Response.Status.NOT_FOUND);
        }
        return pages;
    }

    @POST
    @Produces(MediaType.APPLICATION_JSON)
    public MessageResponse markAsDone(
            @FormParam(RestConfig.BATCH_ID_PARAM) Integer batchId
    ) throws IOException {
        requireFormParam(batchId, RestConfig.BATCH_ID_PARAM);

        BatchContext context = loadEditableBatch(batchId);
        Batch batch = context.batch();
        java.nio.file.Path batchFolder = context.folder();
        java.nio.file.Path metakatJson = batchFolder.resolve(MetakatJsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        java.nio.file.Path editedMetakatJson = batchFolder.resolve(MetakatJsonParser.EDITED_RESULT_JSON);
        if (Files.exists(editedMetakatJson)) {
            throw new ApiException(
                    Response.Status.CONFLICT,
                    "EDITED_METAKAT_ALREADY_EXISTS",
                    "metakat_edited.json already exists for batchId=" + batchId,
                    Map.of("batchId", batchId, "path", editedMetakatJson.toString())
            );
        }

        Files.move(metakatJson, editedMetakatJson);
        batch.setState(Batch.State.EDITED);
        batchManager.updateBatch(batch);

        return new MessageResponse("Batch was marked as done.");
    }

    @GET
    @Path(RestConfig.URL_PATH_METADATA)
    @Produces(MediaType.APPLICATION_JSON)
    public MetadataResponse getObjectMetadata(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        requireQueryParam(batchId, RestConfig.BATCH_ID_PARAM);
        requireQueryParam(pid, RestConfig.OBJECT_PID_PARAM);

        JSONObject metakat = readMetakatJson(loadReadableBatch(batchId).folder(), batchId);
        MetadataResponse metadata = metakatJsonParser.getMetadata(metakat, pid);
        if (metadata == null) {
            throw new WebApplicationException("Object not found for pid=" + pid, Response.Status.NOT_FOUND);
        }
        return metadata;
    }

    @POST
    @Path(RestConfig.URL_PATH_METADATA)
    @Produces(MediaType.APPLICATION_JSON)
    public MetadataResponse updateObjectMetadata(
            @FormParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @FormParam(RestConfig.OBJECT_PID_PARAM) String pid,
            @FormParam(RestConfig.OBJECT_JSON_METADATA_PARAM) String json
    ) throws IOException {
        requireFormParam(batchId, RestConfig.BATCH_ID_PARAM);
        requireFormParam(pid, RestConfig.OBJECT_PID_PARAM);
        requireFormParam(json, RestConfig.OBJECT_JSON_METADATA_PARAM);
        MetadataRequestValidator.validateMetadataJson(json);

        BatchContext context = loadEditableBatch(batchId);
        Batch batch = context.batch();
        java.nio.file.Path metakatJson = requireMetakatJson(context.folder(), batchId);

        JSONObject metakat = readJsonObject(metakatJson);
        boolean replaced;
        try {
            replaced = metakatJsonParser.replaceMetadata(metakat, pid, json);
        } catch (IllegalArgumentException ex) {
            throw new WebApplicationException(ex.getMessage(), Response.Status.BAD_REQUEST);
        }
        if (!replaced) {
            throw new WebApplicationException("Object not found for pid=" + pid, Response.Status.NOT_FOUND);
        }
        Files.writeString(metakatJson, metakat.toString(2), StandardCharsets.UTF_8);
        MetadataResponse metadata = metakatJsonParser.getMetadata(metakat, pid);
        if (metadata == null) {
            throw new WebApplicationException("Object not found for pid=" + pid, Response.Status.NOT_FOUND);
        }
        if (Batch.State.GENERATED.equals(batch.getState())) {
            batch.setState(Batch.State.EDITING);
            batchManager.updateBatch(batch);
        }
        return metadata;
    }

    @POST
    @Path(RestConfig.URL_PATH_METADATA + "/" + RestConfig.URL_PATH_BULK)
    @Produces(MediaType.APPLICATION_JSON)
    public List<MetadataResponse> updateObjectMetadataBulk(
            @FormParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @FormParam(RestConfig.OBJECT_PID_PARAM) List<String> pids,
            @FormParam("field") String field,
            @FormParam("value") String value,
            @FormParam(RestConfig.OBJECT_JSON_UPDATES_PARAM) String updatesJson
    ) throws IOException {
        requireFormParam(batchId, RestConfig.BATCH_ID_PARAM);
        List<MetadataUpdate> updates;
        if (updatesJson != null) {
            if ((pids != null && !pids.isEmpty()) || field != null || value != null) {
                throw new WebApplicationException("Use either updates or pid/field/value.", Response.Status.BAD_REQUEST);
            }
            updates = parseMetadataUpdates(updatesJson);
        } else {
            requireFormParam(field, "field");
            requireFormParam(value, "value");
            if (pids == null || pids.isEmpty()) {
                throw new WebApplicationException("At least one pid is required.", Response.Status.BAD_REQUEST);
            }
            updates = new ArrayList<>(pids.size());
            Set<String> unique = new HashSet<>();
            for (String pid : pids) {
                if (pid == null || pid.isBlank()) {
                    throw new WebApplicationException("pid must not be blank.", Response.Status.BAD_REQUEST);
                }
                String normalized = pid.trim().replaceFirst("^uuid:", "");
                if (normalized.isBlank() || !unique.add(normalized)) {
                    throw new WebApplicationException("PIDs must be non-empty and unique.", Response.Status.BAD_REQUEST);
                }
                updates.add(new MetadataUpdate(normalized, null));
            }
        }
        BatchContext context = loadEditableBatch(batchId);
        Batch batch = context.batch();
        java.nio.file.Path metakatJson = requireMetakatJson(context.folder(), batchId);
        JSONObject metakat = readJsonObject(metakatJson);

        for (MetadataUpdate update : updates) {
            boolean replaced;
            try {
                if (updatesJson == null) {
                    replaced = metakatJsonParser.updateMetadataField(metakat, update.pid(), field, value);
                } else if (new JSONObject(update.metadata()).has("mods")) {
                    replaced = metakatJsonParser.replaceMetadata(metakat, update.pid(), update.metadata());
                } else {
                    replaced = metakatJsonParser.updateMetadataFields(metakat, update.pid(), update.metadata());
                }
            } catch (IllegalArgumentException ex) {
                throw new WebApplicationException(ex.getMessage(), Response.Status.BAD_REQUEST);
            }
            if (!replaced) {
                throw new WebApplicationException("Object not found for pid=" + update.pid(), Response.Status.NOT_FOUND);
            }
        }

        Files.writeString(metakatJson, metakat.toString(2), StandardCharsets.UTF_8);
        if (Batch.State.GENERATED.equals(batch.getState())) {
            batch.setState(Batch.State.EDITING);
            batchManager.updateBatch(batch);
        }

        List<MetadataResponse> result = new ArrayList<>(updates.size());
        for (MetadataUpdate update : updates) {
            MetadataResponse metadata = metakatJsonParser.getMetadata(metakat, update.pid());
            if (metadata != null) {
                result.add(metadata);
            }
        }
        return result;
    }

    public List<MetadataResponse> updateObjectMetadataBulk(Integer batchId, String updatesJson) throws IOException {
        return updateObjectMetadataBulk(batchId, null, null, null, updatesJson);
    }

    static List<MetadataUpdate> parseMetadataUpdates(String json) {
        JSONArray input;
        try {
            input = new JSONArray(json);
        } catch (JSONException ex) {
            throw new WebApplicationException(
                    "Parameter " + RestConfig.OBJECT_JSON_UPDATES_PARAM + " must be a valid JSON array.",
                    Response.Status.BAD_REQUEST
            );
        }
        if (input.isEmpty()) {
            throw new WebApplicationException(
                    "Parameter " + RestConfig.OBJECT_JSON_UPDATES_PARAM + " must not be empty.",
                    Response.Status.BAD_REQUEST
            );
        }

        List<MetadataUpdate> updates = new ArrayList<>(input.length());
        Set<String> pids = new HashSet<>();
        for (int i = 0; i < input.length(); i++) {
            Object item = input.opt(i);
            if (!(item instanceof JSONObject update)) {
                throw invalidUpdate(i, "must be an object.");
            }
            Object pidValue = update.opt(RestConfig.OBJECT_PID_PARAM);
            if (!(pidValue instanceof String pid) || pid.isBlank()) {
                throw invalidUpdate(i, ".pid must be a non-empty string.");
            }
            String normalized = pid.trim().replaceFirst("^uuid:", "");
            if (normalized.isBlank() || !pids.add(normalized)) {
                throw invalidUpdate(i, ".pid must be unique.");
            }
            Object metadataValue = update.opt(RestConfig.OBJECT_JSON_METADATA_PARAM);
            if (!(metadataValue instanceof JSONObject metadata)) {
                throw invalidUpdate(i, ".metadata must be an object.");
            }
            String metadataJson = metadata.toString();
            if (metadata.has("mods")) {
                MetadataRequestValidator.validateMetadataJson(metadataJson);
            } else {
                try {
                    MetakatJsonParser.validateMetadataFieldUpdates(metadata);
                } catch (IllegalArgumentException ex) {
                    throw invalidUpdate(i, ".metadata: " + ex.getMessage());
                }
            }
            updates.add(new MetadataUpdate(normalized, metadataJson));
        }
        return updates;
    }

    private static WebApplicationException invalidUpdate(int index, String message) {
        return new WebApplicationException(
                RestConfig.OBJECT_JSON_UPDATES_PARAM + "[" + index + "]" + message,
                Response.Status.BAD_REQUEST
        );
    }

    @GET
    @Path(RestConfig.URL_PATH_ALTO)
    @Produces(MediaType.APPLICATION_XML)
    public String getObjectAlto(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        requireQueryParam(batchId, RestConfig.BATCH_ID_PARAM);
        requireQueryParam(pid, RestConfig.OBJECT_PID_PARAM);

        BatchContext context = loadReadableBatch(batchId);
        java.nio.file.Path batchFolder = context.folder();
        JSONObject metakat = readMetakatJson(batchFolder, batchId);
        String imageFilename = metakatJsonParser.getImageFilename(metakat, pid);
        if (imageFilename == null) {
            throw new WebApplicationException("Image mapping not found for uuid=" + pid, Response.Status.NOT_FOUND);
        }

        String altoFilename = toAltoFilename(imageFilename);
        java.nio.file.Path altoPath = batchFolder.resolve(altoFilename).normalize();
        if (!altoPath.startsWith(batchFolder.normalize())) {
            throw new WebApplicationException("Invalid ALTO filename for uuid=" + pid, Response.Status.BAD_REQUEST);
        }
        if (!Files.isRegularFile(altoPath)) {
            throw new WebApplicationException("ALTO file not found for uuid=" + pid, Response.Status.NOT_FOUND);
        }
        return Files.readString(altoPath, StandardCharsets.UTF_8);
    }

    @GET
    @Path(RestConfig.URL_PATH_IMAGE)
    @Produces({"image/jpeg", "image/png", "image/tiff", MediaType.APPLICATION_OCTET_STREAM})
    public Response getObjectImage(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid,
            @QueryParam(RestConfig.OBJECT_IMAGE_TYPE_PARAM) String type
    ) throws IOException {
        requireQueryParam(batchId, RestConfig.BATCH_ID_PARAM);
        requireQueryParam(pid, RestConfig.OBJECT_PID_PARAM);

        BatchContext context = loadReadableBatch(batchId);
        java.nio.file.Path batchFolder = context.folder();
        JSONObject metakat = readMetakatJson(batchFolder, batchId);
        String imageFilename = metakatJsonParser.getImageFilename(metakat, pid);
        if (imageFilename == null) {
            throw new WebApplicationException("Image mapping not found for pid=" + pid, Response.Status.NOT_FOUND);
        }

        java.nio.file.Path imageFolder = resolveImageFolderForRead(batchFolder);
        String requestedImageFilename = toRequestedImageFilename(imageFilename, type);
        java.nio.file.Path imagePath = imageFolder.resolve(requestedImageFilename).normalize();
        if (!imagePath.startsWith(imageFolder.normalize())) {
            throw new WebApplicationException("Invalid image filename for pid=" + pid, Response.Status.BAD_REQUEST);
        }
        if (!Files.isRegularFile(imagePath)) {
            throw new WebApplicationException("Image file not found for pid=" + pid, Response.Status.NOT_FOUND);
        }

        String mediaType = Files.probeContentType(imagePath);
        if (mediaType == null || mediaType.isBlank()) {
            mediaType = MediaType.APPLICATION_OCTET_STREAM;
        }
        return Response.ok(Files.readAllBytes(imagePath), mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + imagePath.getFileName() + "\"")
                .build();
    }

    private java.nio.file.Path resolveBatchFolder(Batch batch) throws IOException {
        String batchPath = batch.getPath();
        if (batchPath == null || batchPath.isBlank()) {
            throw new WebApplicationException("Batch path is empty, id=" + batch.getId(), Response.Status.CONFLICT);
        }

        return Utils.resolveFolderPath(batchPath);
    }

    private BatchContext loadReadableBatch(Integer batchId) throws IOException {
        Batch batch = batchManager.findBatch(batchId);
        requireReadableState(batch);
        return new BatchContext(batch, resolveBatchFolder(batch));
    }

    private BatchContext loadEditableBatch(Integer batchId) throws IOException {
        Batch batch = batchManager.findBatch(batchId);
        requireEditableState(batch);
        return new BatchContext(batch, resolveBatchFolder(batch));
    }

    private static void requireReadableState(Batch batch) {
        if (!isAllowedState(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING or EDITED state.",
                    Response.Status.CONFLICT
            );
        }
    }

    private static void requireEditableState(Batch batch) {
        if (!isAllowedState4Editing(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED or EDITING state.",
                    Response.Status.CONFLICT
            );
        }
    }

    private static JSONObject readMetakatJson(java.nio.file.Path batchFolder, Integer batchId) throws IOException {
        return readJsonObject(requireMetakatJson(batchFolder, batchId));
    }

    private static java.nio.file.Path requireMetakatJson(java.nio.file.Path batchFolder, Integer batchId) {
        java.nio.file.Path metakatJson = batchFolder.resolve(MetakatJsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            metakatJson = batchFolder.resolve(MetakatJsonParser.EDITED_RESULT_JSON);
            if (!Files.isRegularFile(metakatJson)) {
                throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
            }
        }
        return metakatJson;
    }

    private java.nio.file.Path resolveImageFolderForRead(java.nio.file.Path batchFolder) throws IOException {
        if (!appConfig.isProarcConnected()) {
            return batchFolder;
        }

        java.nio.file.Path configured = java.nio.file.Paths.get(appConfig.getProarcImportFolder());
        java.nio.file.Path imageFolder = configured.isAbsolute()
                ? configured.toAbsolutePath().normalize()
                : batchFolder.resolve(configured).normalize();
        return Utils.resolveFolderLink(imageFolder);
    }

    private String toAltoFilename(String imageFilename) {
        String imageExtension = appConfig.getFileImageExtension();
        String altoExtension = appConfig.getFileAltoExtension();
        if (!imageFilename.toLowerCase(java.util.Locale.ROOT).endsWith(imageExtension)) {
            throw new WebApplicationException("Image filename does not end with configured extension: " + imageExtension, Response.Status.CONFLICT);
        }
        return imageFilename.substring(0, imageFilename.length() - imageExtension.length()) + altoExtension;
    }

    private String toRequestedImageFilename(String imageFilename, String type) {
        String sourceExtension = appConfig.getFileImageExtension();
        String targetExtension = switch (normalizeImageType(type)) {
            case "original" -> sourceExtension;
            case "preview" -> appConfig.getFilePreviewExtension();
            case "thumbnail" -> appConfig.getFileThumbnailExtension();
            default -> throw new WebApplicationException(
                    "Unsupported image type: " + type,
                    Response.Status.BAD_REQUEST
            );
        };
        if (!imageFilename.toLowerCase(java.util.Locale.ROOT).endsWith(sourceExtension)) {
            throw new WebApplicationException("Image filename does not end with configured extension: " + sourceExtension, Response.Status.CONFLICT);
        }
        return imageFilename.substring(0, imageFilename.length() - sourceExtension.length()) + targetExtension;
    }

    private static String normalizeImageType(String type) {
        if (type == null || type.isBlank()) {
            return "original";
        }
        return type.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static boolean isAllowedState(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING || state == Batch.State.EDITED;
    }

    private static boolean isAllowedState4Editing(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING;
    }

    static void validateMetadataJson(String json) {
        MetadataRequestValidator.validateMetadataJson(json);
    }

    private record BatchContext(Batch batch, java.nio.file.Path folder) {
    }

    record MetadataUpdate(String pid, String metadata) {
    }
}
