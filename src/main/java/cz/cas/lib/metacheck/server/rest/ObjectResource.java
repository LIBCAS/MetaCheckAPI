package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.json.JsonParser;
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
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_OBJECT)
public class ObjectResource {

    private final MetacheckConfiguration appConfig;
    private final BatchManager batchManager;
    private final JsonParser metakatJsonParser;

    public ObjectResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.appConfig = MetacheckConfigurationFactory.getInstance().defaultInstance();
        this.batchManager = BatchManager.getInstance();
        this.metakatJsonParser = new JsonParser(appConfig);
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public List<ObjectInfoResponse> listObjects(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId
    ) throws IOException {
        if (batchId == null) {
            throw new WebApplicationException("Missing required query parameter: batchId", Response.Status.BAD_REQUEST);
        }

        Batch batch = batchManager.findBatch(batchId);
        if (!isAllowedState(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING or EDITED state.",
                    Response.Status.CONFLICT
            );
        }

        java.nio.file.Path metakatJson = resolveBatchFolder(batch).resolve(JsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
        return metakatJsonParser.extractObjects(metakat);
    }

    @GET
    @Path(RestConfig.URL_PATH_METADATA)
    @Produces(MediaType.APPLICATION_JSON)
    public MetadataResponse getObjectMetadata(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        if (batchId == null) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.BATCH_ID_PARAM,  Response.Status.BAD_REQUEST);
        }

        if (pid == null || pid.isBlank()) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.OBJECT_PID_PARAM, Response.Status.BAD_REQUEST);
        }

        Batch batch = batchManager.findBatch(batchId);
        if (!isAllowedState(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING or EDITED state.",
                    Response.Status.CONFLICT
            );
        }

        java.nio.file.Path metakatJson = resolveBatchFolder(batch).resolve(JsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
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
        if (batchId == null) {
            throw new WebApplicationException("Missing required parameter: " + RestConfig.BATCH_ID_PARAM,  Response.Status.BAD_REQUEST);
        }

        if (pid == null || pid.isBlank()) {
            throw new WebApplicationException("Missing required parameter: " + RestConfig.OBJECT_PID_PARAM, Response.Status.BAD_REQUEST);
        }

        if (json == null || json.isBlank()) {
            throw new WebApplicationException("Missing required parameter: " + RestConfig.OBJECT_JSON_METADATA_PARAM, Response.Status.BAD_REQUEST);
        }
        validateMetadataJson(json);

        Batch batch = batchManager.findBatch(batchId);
        if (!isAllowedState4Editing(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING.",
                    Response.Status.CONFLICT
            );
        }

        java.nio.file.Path metakatJson = resolveBatchFolder(batch).resolve(JsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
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
        return metadata;
    }

    @GET
    @Path(RestConfig.URL_PATH_ALTO)
    @Produces(MediaType.APPLICATION_XML)
    public String getObjectAlto(
            @QueryParam(RestConfig.BATCH_ID_PARAM) Integer batchId,
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        if (batchId == null) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.BATCH_ID_PARAM,  Response.Status.BAD_REQUEST);
        }

        if (pid == null || pid.isBlank()) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.OBJECT_PID_PARAM, Response.Status.BAD_REQUEST);
        }

        Batch batch = batchManager.findBatch(batchId);
        if (!isAllowedState(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING or EDITED state.",
                    Response.Status.CONFLICT
            );
        }

        java.nio.file.Path batchFolder = resolveBatchFolder(batch);
        java.nio.file.Path metakatJson = batchFolder.resolve(JsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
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
            @QueryParam(RestConfig.OBJECT_PID_PARAM) String pid
    ) throws IOException {
        if (batchId == null) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.BATCH_ID_PARAM,  Response.Status.BAD_REQUEST);
        }

        if (pid == null || pid.isBlank()) {
            throw new WebApplicationException("Missing required query parameter: " + RestConfig.OBJECT_PID_PARAM, Response.Status.BAD_REQUEST);
        }

        Batch batch = batchManager.findBatch(batchId);
        if (!isAllowedState(batch.getState())) {
            throw new WebApplicationException(
                    "Batch must be in GENERATED, EDITING or EDITED state.",
                    Response.Status.CONFLICT
            );
        }

        java.nio.file.Path batchFolder = resolveBatchFolder(batch);
        java.nio.file.Path metakatJson = batchFolder.resolve(JsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
        String imageFilename = metakatJsonParser.getImageFilename(metakat, pid);
        if (imageFilename == null) {
            throw new WebApplicationException("Image mapping not found for pid=" + pid, Response.Status.NOT_FOUND);
        }

        java.nio.file.Path imageFolder = resolveImageFolderForRead(batchFolder);
        java.nio.file.Path imagePath = imageFolder.resolve(imageFilename).normalize();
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

    private static boolean isAllowedState(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING || state == Batch.State.EDITED;
    }

    private static boolean isAllowedState4Editing(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING;
    }

    static void validateMetadataJson(String json) {
        JSONObject metadata;
        try {
            metadata = new JSONObject(json);
        } catch (JSONException ex) {
            throw new WebApplicationException("Parameter " + RestConfig.OBJECT_JSON_METADATA_PARAM + " must be a valid JSON object.", Response.Status.BAD_REQUEST);
        }

//        requireString(metadata, "uuid");
//        requireString(metadata, "model");

        JSONArray elementsInfoResponse = metadata.optJSONArray("elementsInfoResponse");
        if (elementsInfoResponse == null) {
            throw new WebApplicationException("Parameter " + RestConfig.OBJECT_JSON_METADATA_PARAM + " must contain array elementsInfoResponse.", Response.Status.BAD_REQUEST);
        }

        for (int i = 0; i < elementsInfoResponse.length(); i++) {
            Object item = elementsInfoResponse.opt(i);
            if (!(item instanceof JSONObject elementInfo)) {
                throw new WebApplicationException("elementsInfoResponse[" + i + "] must be an object.", Response.Status.BAD_REQUEST);
            }

            String field = requireString(elementInfo, "field", "elementsInfoResponse[" + i + "].field");
            if (Arrays.stream(ElementInfoType.values()).noneMatch(type -> type.name().equals(field))) {
                throw new WebApplicationException("Invalid elementsInfoResponse[" + i + "].field: " + field, Response.Status.BAD_REQUEST);
            }

//            requireOptionalString(elementInfo, "originalValue", "elementsInfoResponse[" + i + "].originalValue");
            requireOptionalString(elementInfo, "editedValue", "elementsInfoResponse[" + i + "].editedValue");
//            requireOptionalString(elementInfo, "percentage", "elementsInfoResponse[" + i + "].percentage");
        }
    }

    private static String requireString(JSONObject object, String key) {
        return requireString(object, key, key);
    }

    private static String requireString(JSONObject object, String key, String path) {
        if (!object.has(key) || object.isNull(key) || !(object.opt(key) instanceof String value) || value.isBlank()) {
            throw new WebApplicationException(path + " must be a non-empty string.", Response.Status.BAD_REQUEST);
        }
        return value;
    }

    private static void requireOptionalString(JSONObject object, String key, String path) {
        Object value = object.opt(key);
        if (value != null && value != JSONObject.NULL && !(value instanceof String)) {
            throw new WebApplicationException(path + " must be a string or null.", Response.Status.BAD_REQUEST);
        }
    }

    public static class ObjectInfoResponse {
        public String uuid;
        public String model;
        public double percentage;

        public ObjectInfoResponse() {
        }

        public ObjectInfoResponse(String uuid, String model, double percentage) {
            this.uuid = uuid;
            this.model = model;
            this.percentage = percentage;
        }
    }

    public static class MetadataResponse {
        public String uuid;
        public String model;
        public List<ElementInfoResponse> elementsInfoResponse = new ArrayList<>();

        public MetadataResponse() {
        }

        public MetadataResponse(String uuid, String model, List<ElementInfoResponse> list) {
            this.uuid = uuid;
            this.model = model;
            this.elementsInfoResponse = list;
        }
    }

    public static class ElementInfoResponse {
        public ElementInfoType field;
        public String originalValue;
        public String editedValue;
        public String percentage;
    }

    public enum ElementInfoType {
        abstrakt, author, dateIssued, edition, editor, endDate, illustrator, keywords, manufacturePlaceTerm, manufacturePublisher,
        pageIndex, pageIndexEnd, pageIndexStart, pageNumber, pageType, partName, partNumber, placeTerm, publisher, redaktor,
        seriesName, seriesNumber, side, startDate, subTitle, title, translator
    }
}
