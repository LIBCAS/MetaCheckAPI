package cz.cas.lib.metacheck.server.rest.dto;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;

public class ApplicationInfoResponse {
    public String applicationName;
    public String version;
    public String database;
    public String databaseSchemaVersion;
    public String status;

    public ApplicationInfoResponse() {
    }

    public static ApplicationInfoResponse from(MetacheckConfiguration config, Integer databaseSchemaVersion) {
        ApplicationInfoResponse response = new ApplicationInfoResponse();
        response.applicationName = config.getApplicationName();
        response.version = ApplicationInfoResponse.class.getPackage().getImplementationVersion();
        response.database = "POSTGRES";
        response.databaseSchemaVersion = databaseSchemaVersion == null ? null : String.valueOf(databaseSchemaVersion);
        response.status = config.getApplicationStatus();
        return response;
    }
}
