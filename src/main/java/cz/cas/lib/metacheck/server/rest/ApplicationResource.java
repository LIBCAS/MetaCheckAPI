package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.server.MetacheckInitializer;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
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
}
