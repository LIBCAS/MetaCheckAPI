package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.junit.jupiter.api.Test;

class ObjectResourceTest {

    @Test
    void validateMetadataJsonAcceptsMetadataResponseStructure() {
        assertDoesNotThrow(() -> ObjectResource.validateMetadataJson("""
                {
                  "uuid": "33333333-3333-3333-3333-333333333333",
                  "model": "page",
                  "elementsInfoResponse": [
                    {
                      "field": "pageNumber",
                      "originalValue": "1",
                      "editedValue": "",
                      "percentage": "0.82"
                    },
                    {
                      "field": "pageType",
                      "originalValue": "NormalPage",
                      "editedValue": null,
                      "percentage": "0.76"
                    }
                  ]
                }
                """));
    }

    @Test
    void validateMetadataJsonRejectsInvalidMetadataResponseStructure() {
        WebApplicationException ex = assertThrows(WebApplicationException.class, () -> ObjectResource.validateMetadataJson("""
                {
                  "uuid": "33333333-3333-3333-3333-333333333333",
                  "model": "page",
                  "elementsInfoResponse": [
                    {
                      "field": "unknown",
                      "editedValue": "value"
                    }
                  ]
                }
                """));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), ex.getResponse().getStatus());
    }
}
