package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.server.rest.utils.ApiErrorResponse;
import cz.cas.lib.metacheck.server.rest.utils.ApiException;
import cz.cas.lib.metacheck.server.rest.utils.ApiExceptionMapper;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ApiExceptionMapperTest {

    private final ApiExceptionMapper mapper = new ApiExceptionMapper();

    @Test
    void mapsPlainWebApplicationExceptionToJsonErrorResponse() {
        Response response = mapper.toResponse(new WebApplicationException(
                "Missing required query parameter: batchId",
                Response.Status.BAD_REQUEST
        ));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), response.getStatus());
        assertEquals(MediaType.APPLICATION_JSON_TYPE, response.getMediaType());

        ApiErrorResponse error = (ApiErrorResponse) response.getEntity();
        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), error.status);
        assertEquals(Response.Status.BAD_REQUEST.name(), error.code);
        assertEquals("Missing required query parameter: batchId", error.message);
        assertTrue(error.timestamp.endsWith("Z"));
        assertTrue(error.details.isEmpty());
    }

    @Test
    void mapsApiExceptionCodeAndDetailsToJsonErrorResponse() {
        Response response = mapper.toResponse(new ApiException(
                Response.Status.NOT_FOUND,
                "BATCH_NOT_FOUND",
                "Batch not found.",
                Map.of("batchId", 10)
        ));

        ApiErrorResponse error = (ApiErrorResponse) response.getEntity();
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), error.status);
        assertEquals("BATCH_NOT_FOUND", error.code);
        assertEquals("Batch not found.", error.message);
        assertEquals(10, error.details.get("batchId"));
    }
}
