package cz.cas.lib.metacheck.server.rest.utils;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import java.util.Collections;
import java.util.Map;

@Provider
public class ApiExceptionMapper implements ExceptionMapper<WebApplicationException> {

    @Context
    private UriInfo uriInfo;

    @Override
    public Response toResponse(WebApplicationException exception) {
        Response source = exception.getResponse();
        int status = source == null
                ? Response.Status.INTERNAL_SERVER_ERROR.getStatusCode()
                : source.getStatus();

        ApiErrorResponse error = ApiErrors.error(
                status,
                code(exception, status),
                message(exception, status),
                uriInfo,
                details(exception)
        );

        Response.ResponseBuilder builder = ApiErrors.jsonResponse(status, error);

        if (source != null) {
            source.getHeaders().forEach((name, values) -> {
                if (!"Content-Type".equalsIgnoreCase(name) && !"Content-Length".equalsIgnoreCase(name)) {
                    values.forEach(value -> builder.header(name, value));
                }
            });
        }

        return builder.build();
    }

    private static String code(WebApplicationException exception, int status) {
        if (exception instanceof ApiException apiException) {
            return apiException.getCode();
        }
        Response.Status statusType = Response.Status.fromStatusCode(status);
        return statusType == null ? "HTTP_" + status : statusType.name();
    }

    private static String message(WebApplicationException exception, int status) {
        String message = exception.getMessage();
        if (message != null && !message.isBlank()) {
            return message;
        }
        Response.Status statusType = Response.Status.fromStatusCode(status);
        return statusType == null ? "HTTP " + status : statusType.getReasonPhrase();
    }

    private static Map<String, Object> details(WebApplicationException exception) {
        if (exception instanceof ApiException apiException) {
            return apiException.getDetails();
        }
        return Collections.emptyMap();
    }
}
