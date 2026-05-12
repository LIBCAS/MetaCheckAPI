package cz.cas.lib.metacheck.server.rest;

public class RestConfig {

    public static final String TYPE_APPLICATION_JSON = "application/json";
    public static final String TYPE_APPLICATION_XML = "application/xml";

    public static final String URL_API_VERSION_1 = "v1";

    public static final String URL_PATH_APPLICATION = "application";
    public static final String URL_PATH_BATCH = "batch";
    public static final String URL_PATH_OPENAPI = "openapi";

    public static final String URL_PATH_FOLDER = "folder";
    public static final String IMPORT_FOLDER_PARENT_PARAM = "parentFolder";

    public static final String BATCH_ID = "id";
    public static final String BATCH_STATE = "state";
    public static final String BATCH_PATH = "path";
    public static final String BATCH_LOG = "log";
    public static final String BATCH_PROARC_BATCH_ID = "proarcBatchId";
    public static final String BATCH_CREATE_FROM = "createDateFrom";
    public static final String BATCH_CREATE_TO = "createDateTo";
    public static final String BATCH_UPDATED_FROM = "updateDateFrom";
    public static final String BATCH_UPDATED_TO = "updateDateTo";

    public static final String PAGE_START_ROW = "_startRow";
    public static final String PAGE_SIZE = "_size";
    public static final String SORT_BY = "_sortBy";
    public static final String SORT_ORDER = "_sort";
}
