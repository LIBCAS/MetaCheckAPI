package cz.cas.lib.metacheck.server.rest;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;

public class ApplicationInfo{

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
