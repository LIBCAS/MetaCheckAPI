package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser.ObjectInfo;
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
import java.util.List;
import org.json.JSONObject;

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
    public List<ObjectInfo> listObjects(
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

        java.nio.file.Path metakatJson = resolveBatchFolder(batch).resolve(MetakatJsonParser.RESULT_JSON);
        if (!Files.isRegularFile(metakatJson)) {
            throw new WebApplicationException("metakat.json not found for batchId=" + batchId, Response.Status.NOT_FOUND);
        }

        JSONObject metakat = new JSONObject(Files.readString(metakatJson, StandardCharsets.UTF_8));
        return metakatJsonParser.extractObjects(metakat);
    }

    private java.nio.file.Path resolveBatchFolder(Batch batch) throws IOException {
        String batchPath = batch.getPath();
        if (batchPath == null || batchPath.isBlank()) {
            throw new WebApplicationException("Batch path is empty, id=" + batch.getId(), Response.Status.CONFLICT);
        }

        return Utils.resolveFolderPath(batchPath);
    }

    private static boolean isAllowedState(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING || state == Batch.State.EDITED;
    }

    private static boolean isAllowedState4Editing(Batch.State state) {
        return state == Batch.State.GENERATED || state == Batch.State.EDITING;
    }
}
