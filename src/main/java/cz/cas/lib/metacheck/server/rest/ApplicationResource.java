package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@Path(RestConfig.URL_API_VERSION_1 + "/" + RestConfig.URL_PATH_APPLICATION)
public class ApplicationResource {

    private static final Logger LOG = LogManager.getLogger(ApplicationResource.class);
    private final MetacheckConfiguration appConfig;
    private final Request httpRequest;
    private final HttpHeaders httpHeaders;

    public ApplicationResource(
            @Context Request request,
            @Context SecurityContext securityCtx,
            @Context HttpHeaders httpHeaders,
            @Context UriInfo uriInfo,
            @Context HttpServletRequest httpRequest
    ) throws MetacheckConfigurationException {
        this.httpRequest = request;
        this.httpHeaders = httpHeaders;
        this.appConfig = MetacheckConfigurationFactory.getInstance().defaultInstance();
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public ApplicationInfoResponse getApplicationInfo() {
        ApplicationInfoResponse applicationInfo = new ApplicationInfoResponse();
        applicationInfo.init(appConfig);
        return applicationInfo;
    }

    public class ApplicationInfoResponse{

        public String applicationName;
        public String version;
        public String database;
        public String status;

        public void init(MetacheckConfiguration applicationInfo) {
            this.applicationName = applicationInfo.getApplicationName();
            this.version = getClass().getPackage().getImplementationVersion();
            this.database = "POSTGRES";
            this.status = applicationInfo.getApplicationStatus();
        }
    }

    @GET
    @Path(RestConfig.URL_PATH_CLIENT_CONFIG)
    @Produces(MediaType.APPLICATION_JSON)
    public Response getClientConfig() throws IOException {
        java.nio.file.Path path = resolveClientConfigPath(appConfig);
        if (!Files.exists(path)) {
            throw new ApiException(
                    Response.Status.NOT_FOUND,
                    "CLIENT_CONFIG_NOT_FOUND",
                    "Client configuration file not found.",
                    Map.of("path", path.toString())
            );
        }
        if (!Files.isRegularFile(path)) {
            throw new ApiException(
                    Response.Status.BAD_REQUEST,
                    "CLIENT_CONFIG_NOT_FILE",
                    "Client configuration path is not a file.",
                    Map.of("path", path.toString())
            );
        }
        if (!Files.isReadable(path)) {
            throw new ApiException(
                    Response.Status.FORBIDDEN,
                    "CLIENT_CONFIG_NOT_READABLE",
                    "Client configuration file is not readable.",
                    Map.of("path", path.toString())
            );
        }

        return Response.ok(Files.readString(path, StandardCharsets.UTF_8), MediaType.APPLICATION_JSON_TYPE).build();
    }

    static java.nio.file.Path resolveClientConfigPath(MetacheckConfiguration config) {
        java.nio.file.Path configuredPath = java.nio.file.Path.of(config.getClientConfigPath());
        if (!configuredPath.isAbsolute()) {
            configuredPath = config.getConfigHome().resolve(configuredPath);
        }
        return configuredPath.toAbsolutePath().normalize();
    }
}
