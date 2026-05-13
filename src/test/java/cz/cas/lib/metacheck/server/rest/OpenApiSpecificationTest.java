package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class OpenApiSpecificationTest {

    @Test
    void metacheckOpenApiDocumentsCurrentPublicContract() throws Exception {
        JSONObject spec = loadSpec();

        assertEquals("3.1.0", spec.getString("openapi"));
        assertEquals("../rest/v1", spec.getJSONArray("servers").getJSONObject(0).getString("url"));

        JSONObject paths = spec.getJSONObject("paths");
        assertTrue(paths.has("/application"));
        assertTrue(paths.has("/batch"));
        assertTrue(paths.has("/batch/folder"));
        assertFalse(paths.has("/rest/v1/batch"));
        assertFalse(paths.has("/swagger/openapi.json"));
    }

    @Test
    void batchPostIsFormEncodedAndReturnsAcceptedBatch() throws Exception {
        JSONObject post = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch")
                .getJSONObject("post");

        assertTrue(post.getJSONObject("requestBody")
                .getJSONObject("content")
                .has("application/x-www-form-urlencoded"));
        assertTrue(post.getString("description").contains("appHome"));
        assertTrue(post.getJSONObject("responses").has("202"));

        JSONObject form = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("AddBatchForm");
        assertTrue(form.getJSONArray("required").toString().contains("path"));
        assertTrue(form.getJSONObject("properties").getJSONObject("path").getString("description").contains("appHome"));
    }

    @Test
    void batchListDocumentsJsonResponseOnly() throws Exception {
        JSONObject content = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch")
                .getJSONObject("get")
                .getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content");

        assertTrue(content.has("application/json"));
        assertFalse(content.has("application/xml"));
    }

    @Test
    void deleteBatchDocumentsRepeatedIdAndStateParameters() throws Exception {
        JSONObject delete = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch")
                .getJSONObject("delete");

        String parameters = delete.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("BatchIds"));
        assertTrue(parameters.contains("BatchStates"));
    }

    private static JSONObject loadSpec() throws Exception {
        String resource = "cz/cas/lib/metacheck/server/rest/metacheck_openapi.json";
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (stream == null) {
                throw new IllegalStateException(resource);
            }
            return new JSONObject(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        }
    }
}
