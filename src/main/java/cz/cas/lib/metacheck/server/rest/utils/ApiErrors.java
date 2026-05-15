package cz.cas.lib.metacheck.server.rest.utils;

import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import java.util.Map;

final class ApiErrors {

    private ApiErrors() {
    }

    static ApiErrorResponse error(int status, String code, String message, UriInfo uriInfo, Map<String, Object> details) {
        return new ApiErrorResponse(
                status,
                code,
                message,
                uriInfo == null ? null : uriInfo.getPath(),
                details
        );
    }

    static Response.ResponseBuilder jsonResponse(int status, ApiErrorResponse error) {
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(error);
    }

    static Response jsonResponse(Response.Status status, ApiErrorResponse error) {
        return Response.status(status)
                .type(MediaType.APPLICATION_JSON_TYPE)
                .entity(error)
                .build();
    }
}
