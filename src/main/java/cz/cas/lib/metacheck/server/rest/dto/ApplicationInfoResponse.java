package cz.cas.lib.metacheck.server.rest.dto;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;

public class ApplicationInfoResponse {
    public String applicationName;
    public String version;
    public String database;
    public String status;

    public ApplicationInfoResponse() {
    }

    public static ApplicationInfoResponse from(MetacheckConfiguration config) {
        ApplicationInfoResponse response = new ApplicationInfoResponse();
        response.applicationName = config.getApplicationName();
        response.version = ApplicationInfoResponse.class.getPackage().getImplementationVersion();
        response.database = "POSTGRES";
        response.status = config.getApplicationStatus();
        return response;
    }
}
