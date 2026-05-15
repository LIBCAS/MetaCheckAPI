package cz.cas.lib.metacheck.server.rest.utils;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.Collections;
import java.util.Map;

public class ApiException extends WebApplicationException {

    private final String code;
    private final Map<String, Object> details;

    public ApiException(Response.Status status, String code, String message) {
        this(status, code, message, null, null);
    }

    public ApiException(Response.Status status, String code, String message, Map<String, Object> details) {
        this(status, code, message, details, null);
    }

    public ApiException(Response.Status status, String code, String message, Throwable cause) {
        this(status, code, message, null, cause);
    }

    public ApiException(
            Response.Status status,
            String code,
            String message,
            Map<String, Object> details,
            Throwable cause
    ) {
        super(message, cause, status);
        this.code = code;
        this.details = details == null ? Collections.emptyMap() : details;
    }

    public String getCode() {
        return code;
    }

    public Map<String, Object> getDetails() {
        return details;
    }
}
