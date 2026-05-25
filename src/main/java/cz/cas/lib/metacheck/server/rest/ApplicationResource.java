package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.manager.VersionManager;
import cz.cas.lib.metacheck.db.model.Version;
import cz.cas.lib.metacheck.server.rest.dto.ApplicationInfoResponse;
import cz.cas.lib.metacheck.server.rest.dto.ApplicationValueMapResponse;
import cz.cas.lib.metacheck.server.rest.utils.RestConfig;
import cz.cas.lib.metacheck.server.rest.utils.RestUtils;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import java.io.IOException;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_APPLICATION)
public class ApplicationResource {

    private final MetacheckConfiguration appConfig;

    public ApplicationResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.appConfig = MetacheckConfigurationFactory.getInstance().defaultInstance();
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public ApplicationInfoResponse getApplicationInfo() {
        return ApplicationInfoResponse.from(appConfig, getDatabaseSchemaVersion());
    }

    @GET
    @Path(RestConfig.URL_PATH_VALUE_MAP)
    @Produces(MediaType.APPLICATION_JSON)
    public ApplicationValueMapResponse getValueMap() {
        return ApplicationValueMapResponse.from(appConfig);
    }

    @GET
    @Path(RestConfig.URL_PATH_CLIENT_CONFIG)
    @Produces(MediaType.APPLICATION_JSON)
    public Response getClientConfig() throws IOException {
        java.nio.file.Path path = resolveClientConfigPath(appConfig);
        RestUtils.requireRegularReadableFile(path, "CLIENT_CONFIG", "Client configuration");
        return Response.ok(java.nio.file.Files.readString(path, java.nio.charset.StandardCharsets.UTF_8), MediaType.APPLICATION_JSON_TYPE).build();
    }

    static java.nio.file.Path resolveClientConfigPath(MetacheckConfiguration config) {
        java.nio.file.Path configuredPath = java.nio.file.Path.of(config.getClientConfigPath());
        if (!configuredPath.isAbsolute()) {
            configuredPath = config.getConfigHome().resolve(configuredPath);
        }
        return configuredPath.toAbsolutePath().normalize();
    }

    private static Integer getDatabaseSchemaVersion() {
        Version version = VersionManager.getInstance().getActualVersion();
        return version == null ? null : version.getVersion();
    }
}
