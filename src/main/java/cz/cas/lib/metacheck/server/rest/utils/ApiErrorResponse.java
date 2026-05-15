package cz.cas.lib.metacheck.server.rest.utils;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Map;

public class ApiErrorResponse {

    public int status;
    public String code;
    public String message;
    public String path;
    public String timestamp;
    public Map<String, Object> details;

    public ApiErrorResponse() {
    }

    public ApiErrorResponse(int status, String code, String message, String path, Map<String, Object> details) {
        this.status = status;
        this.code = code;
        this.message = message;
        this.path = path;
        this.timestamp = OffsetDateTime.now(ZoneOffset.UTC).toString();
        this.details = details == null ? Collections.emptyMap() : details;
    }
}
