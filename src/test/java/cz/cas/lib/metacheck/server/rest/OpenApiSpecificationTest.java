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
    void objectPagesDocumentsParametersAndPageSummaryList() throws Exception {
        JSONObject get = loadSpec().getJSONObject("paths").getJSONObject("/object/pages").getJSONObject("get");
        assertEquals("getObjectPages", get.getString("operationId"));
        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("ObjectBatchId"));
        assertTrue(parameters.contains("ObjectPid"));
        JSONObject schema = get.getJSONObject("responses").getJSONObject("200").getJSONObject("content")
                .getJSONObject("application/json").getJSONObject("schema");
        assertEquals("array", schema.getString("type"));
        assertEquals("#/components/schemas/ObjectInfo", schema.getJSONObject("items").getString("$ref"));
        assertTrue(loadSpec().getJSONObject("components").getJSONObject("schemas").has("ObjectInfo"));
        for (String status : java.util.List.of("400", "404", "409")) {
            assertTrue(get.getJSONObject("responses").has(status));
        }
    }

    @Test
    void metacheckOpenApiDocumentsCurrentPublicContract() throws Exception {
        JSONObject spec = loadSpec();

        assertEquals("3.1.0", spec.getString("openapi"));
        assertEquals("../rest/v1", spec.getJSONArray("servers").getJSONObject(0).getString("url"));

        JSONObject paths = spec.getJSONObject("paths");
        assertTrue(paths.has("/application"));
        assertTrue(paths.has("/application/clientConfig"));
        assertTrue(paths.has("/application/valuemap"));
        assertTrue(paths.has("/batch"));
        assertTrue(paths.has("/batch/folder"));
        assertTrue(paths.has("/batch/engines"));
        assertTrue(paths.has("/object"));
        assertTrue(paths.has("/object/alto"));
        assertTrue(paths.has("/object/image"));
        assertFalse(paths.has("/rest/v1/batch"));
        assertFalse(paths.has("/swagger/openapi.json"));
    }

    @Test
    void applicationInfoDocumentsDatabaseSchemaVersion() throws Exception {
        JSONObject applicationInfo = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("ApplicationInfo");

        assertTrue(applicationInfo.getJSONObject("properties").has("databaseSchemaVersion"));
        assertTrue(applicationInfo.getJSONObject("properties")
                .getJSONObject("databaseSchemaVersion")
                .getJSONArray("type")
                .toString()
                .contains("string"));
    }

    @Test
    void publicOperationsOverrideRequiredAuthentication() throws Exception {
        JSONObject spec = loadSpec();
        assertFalse(spec.getJSONArray("security").isEmpty());
        JSONObject paths = spec.getJSONObject("paths");
        assertTrue(paths.getJSONObject("/application").getJSONObject("get").getJSONArray("security").isEmpty());
        for (JSONObject operation : java.util.List.of(
                paths.getJSONObject("/batch/engines").getJSONObject("get"),
                paths.getJSONObject("/batch").getJSONObject("post"))) {
            assertEquals(2, operation.getJSONArray("security").length());
            assertTrue(operation.getJSONArray("security").getJSONObject(0).has("bearerAuth"));
            assertTrue(operation.getJSONArray("security").getJSONObject(1).isEmpty());
            assertTrue(operation.getString("description").contains("proarc.connected=true"));
        }
        assertFalse(paths.getJSONObject("/batch").getJSONObject("get").has("security"));
        assertFalse(paths.getJSONObject("/batch").getJSONObject("delete").has("security"));
        assertFalse(paths.getJSONObject("/batch/{batchId}/restart").getJSONObject("post").has("security"));
        assertFalse(paths.getJSONObject("/application/clientConfig").getJSONObject("get").has("security"));
        assertFalse(paths.getJSONObject("/application/valuemap").getJSONObject("get").has("security"));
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
        assertEquals("#/components/schemas/Batch", post.getJSONObject("responses")
                .getJSONObject("202")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));

        JSONObject form = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("AddBatchForm");
        assertTrue(form.getJSONArray("required").toString().contains("folder"));
        assertTrue(form.getJSONObject("properties").getJSONObject("folder").getString("description").contains("appHome"));
        assertTrue(form.getJSONObject("properties").has("engine"));
    }

    @Test
    void batchEnginesDocumentsEngineList() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch/engines")
                .getJSONObject("get");

        assertEquals("listEngines", get.getString("operationId"));
        assertEquals("#/components/schemas/Engine", get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getJSONObject("items")
                .getString("$ref"));

        JSONObject engine = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("Engine");
        assertTrue(engine.getJSONObject("properties").has("name"));
        assertTrue(engine.getJSONObject("properties").has("description"));
        assertTrue(engine.getJSONObject("properties").has("version"));
    }

    @Test
    void applicationClientConfigDocumentsJsonFileResponse() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/application/clientConfig")
                .getJSONObject("get");

        assertEquals("getClientConfig", get.getString("operationId"));
        assertTrue(get.getString("description").contains("metacheck.client.configPath"));
        assertEquals("object", get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("type"));
        assertEquals("#/components/responses/NotFound", get.getJSONObject("responses")
                .getJSONObject("404")
                .getString("$ref"));
    }

    @Test
    void applicationValueMapDocumentsValueLists() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/application/valuemap")
                .getJSONObject("get");

        assertEquals("getValueMap", get.getString("operationId"));
        assertEquals("#/components/schemas/ApplicationValueMap", get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));

        JSONObject valueMap = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("ApplicationValueMap");
        assertTrue(valueMap.getJSONObject("properties").has("values"));
        assertTrue(valueMap.getJSONObject("properties").has("elementsByModel"));
    }

    @Test
    void batchListDocumentsJsonResponseOnly() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch")
                .getJSONObject("get");

        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("BatchFolder"));
        assertFalse(parameters.contains("BatchPath"));

        JSONObject content = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/batch")
                .getJSONObject("get")
                .getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content");

        assertTrue(content.has("application/json"));
        assertFalse(content.has("application/xml"));

        JSONObject batch = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("Batch");
        assertTrue(batch.getJSONObject("properties").has("batchId"));
        assertFalse(batch.getJSONObject("properties").has("id"));

        JSONObject batchFolder = loadSpec()
                .getJSONObject("components")
                .getJSONObject("parameters")
                .getJSONObject("BatchFolder");
        assertEquals("folder", batchFolder.getString("name"));
        assertFalse(loadSpec()
                .getJSONObject("components")
                .getJSONObject("parameters")
                .has("BatchPath"));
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

        JSONObject batchIds = loadSpec()
                .getJSONObject("components")
                .getJSONObject("parameters")
                .getJSONObject("BatchIds");
        assertEquals("batchId", batchIds.getString("name"));
    }

    @Test
    void objectListDocumentsRequiredBatchIdAndObjectInfoResponse() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object")
                .getJSONObject("get");

        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("ObjectBatchId"));

        JSONObject responseSchema = get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema");

        assertEquals("array", responseSchema.getString("type"));
        assertEquals("#/components/schemas/ObjectInfo", responseSchema.getJSONObject("items").getString("$ref"));

        JSONObject objectInfo = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("ObjectInfo");
        assertTrue(objectInfo.getJSONObject("properties").has("elementsInfoResponse"));
        assertEquals("#/components/schemas/ObjectElementInfo", objectInfo.getJSONObject("properties")
                .getJSONObject("elementsInfoResponse")
                .getJSONObject("items")
                .getString("$ref"));
    }

    @Test
    void objectPostDocumentsMarkAsDoneResponse() throws Exception {
        JSONObject post = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object")
                .getJSONObject("post");

        assertEquals("markAsDone", post.getString("operationId"));
        assertTrue(post.getString("description").contains("metakat_edited.json"));
        assertEquals("#/components/schemas/MarkAsDoneForm", post.getJSONObject("requestBody")
                .getJSONObject("content")
                .getJSONObject("application/x-www-form-urlencoded")
                .getJSONObject("schema")
                .getString("$ref"));
        assertEquals("#/components/schemas/MessageResponse", post.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));
    }

    @Test
    void objectMetadataDocumentsRequiredParametersAndMetadataResponse() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object/metadata")
                .getJSONObject("get");

        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("ObjectBatchId"));
        assertTrue(parameters.contains("ObjectPid"));

        assertEquals("#/components/schemas/MetadataResponse", get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));

        JSONObject schemas = loadSpec().getJSONObject("components").getJSONObject("schemas");
        assertTrue(schemas.has("MetadataResponse"));
        JSONObject metadata = schemas.getJSONObject("MetadataResponse");
        assertEquals(java.util.Set.of("uuid", "model", "mods", "evidence"), metadata.getJSONObject("properties").keySet());
        assertEquals("#/components/schemas/SourceEvidence", metadata.getJSONObject("properties")
                .getJSONObject("evidence").getJSONObject("items").getString("$ref"));
        assertTrue(metadata.getJSONArray("required").toList().contains("mods"));
        assertEquals(java.util.List.of("string", "null"), metadata.getJSONObject("properties")
                .getJSONObject("mods").getJSONArray("type").toList());
        assertTrue(schemas.has("ElementInfo"));
        assertTrue(schemas.has("ElementInfoType"));
        assertTrue(schemas.getJSONObject("ElementInfoType").getJSONArray("enum").toString().contains("pageNumber"));
        assertTrue(schemas.getJSONObject("ElementInfoType").getJSONArray("enum").toString().contains("genre"));

        JSONObject pid = loadSpec()
                .getJSONObject("components")
                .getJSONObject("parameters")
                .getJSONObject("ObjectPid");
        assertEquals("pid", pid.getString("name"));
    }

    @Test
    void objectMetadataPostDocumentsFormEncodedMetadataResponse() throws Exception {
        JSONObject post = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object/metadata")
                .getJSONObject("post");

        assertEquals("updateObjectMetadata", post.getString("operationId"));
        assertTrue(post.getString("description").contains("metadata.mods"));
        assertTrue(post.getString("description").contains("MODS 3.8"));
        assertEquals("#/components/schemas/UpdateObjectMetadataForm", post.getJSONObject("requestBody")
                .getJSONObject("content")
                .getJSONObject("application/x-www-form-urlencoded")
                .getJSONObject("schema")
                .getString("$ref"));
        assertEquals("#/components/schemas/MetadataResponse", post.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));

        JSONObject form = loadSpec()
                .getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("UpdateObjectMetadataForm");
        assertTrue(form.getJSONArray("required").toString().contains("metadata"));
        assertEquals("#/components/schemas/MetadataUpdate", form.getJSONObject("properties")
                .getJSONObject("metadata")
                .getJSONObject("contentSchema")
                .getString("$ref"));
        JSONObject update = loadSpec().getJSONObject("components").getJSONObject("schemas")
                .getJSONObject("MetadataUpdate");
        assertEquals(java.util.List.of("mods"), update.getJSONArray("required").toList());
        assertEquals("string", update.getJSONObject("properties").getJSONObject("mods").getString("type"));
        assertFalse(update.getJSONObject("properties").has("elementsInfoResponse"));
    }

    @Test
    void objectBulkMetadataPostDocumentsAtomicUpdates() throws Exception {
        JSONObject post = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object/metadata/bulk")
                .getJSONObject("post");

        assertEquals("updateObjectMetadataBulk", post.getString("operationId"));
        assertEquals("#/components/schemas/BulkMetadataUpdateForm", post.getJSONObject("requestBody")
                .getJSONObject("content")
                .getJSONObject("application/x-www-form-urlencoded")
                .getJSONObject("schema")
                .getString("$ref"));
        assertEquals("array", post.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("type"));
        JSONObject schemas = loadSpec().getJSONObject("components").getJSONObject("schemas");
        JSONObject form = schemas.getJSONObject("BulkMetadataUpdateForm");
        assertEquals("array", form.getJSONObject("properties").getJSONObject("pid").getString("type"));
        assertTrue(form.getJSONObject("properties").has("field"));
        assertTrue(form.getJSONObject("properties").has("value"));
        assertEquals(2, form.getJSONArray("oneOf").length());
        assertTrue(schemas.getJSONObject("BulkMetadataField").getJSONArray("enum").toList().contains("pageIndex"));
        assertEquals(2, schemas.getJSONObject("BulkMetadataUpdate").getJSONObject("properties")
                .getJSONObject("metadata").getJSONArray("oneOf").length());
    }

    @Test
    void objectAltoDocumentsPidParameterAndXmlResponse() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object/alto")
                .getJSONObject("get");

        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("ObjectBatchId"));
        assertTrue(parameters.contains("ObjectPid"));
        assertEquals("getObjectAlto", get.getString("operationId"));

        assertTrue(get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content")
                .has("application/xml"));

        JSONObject pid = loadSpec()
                .getJSONObject("components")
                .getJSONObject("parameters")
                .getJSONObject("ObjectPid");
        assertEquals("pid", pid.getString("name"));
    }

    @Test
    void objectImageDocumentsPidParameterAndBinaryResponse() throws Exception {
        JSONObject get = loadSpec()
                .getJSONObject("paths")
                .getJSONObject("/object/image")
                .getJSONObject("get");

        String parameters = get.getJSONArray("parameters").toString();
        assertTrue(parameters.contains("ObjectBatchId"));
        assertTrue(parameters.contains("ObjectPid"));
        assertTrue(parameters.contains("ObjectImageType"));
        assertEquals("getObjectImage", get.getString("operationId"));

        JSONObject content = get.getJSONObject("responses")
                .getJSONObject("200")
                .getJSONObject("content");
        assertTrue(content.has("image/jpeg"));
        assertEquals("binary", content.getJSONObject("image/jpeg")
                .getJSONObject("schema")
                .getString("format"));
    }

    @Test
    void errorResponsesDocumentJsonApiErrorResponse() throws Exception {
        JSONObject spec = loadSpec();
        JSONObject error = spec.getJSONObject("components")
                .getJSONObject("schemas")
                .getJSONObject("ErrorResponse");

        assertTrue(error.getJSONArray("required").toString().contains("code"));
        assertTrue(error.getJSONArray("required").toString().contains("details"));
        assertTrue(error.getJSONObject("properties").has("timestamp"));

        JSONObject responses = spec.getJSONObject("components").getJSONObject("responses");
        assertEquals("#/components/schemas/ErrorResponse", responses.getJSONObject("BadRequest")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));
        assertEquals("#/components/schemas/ErrorResponse", responses.getJSONObject("InternalServerError")
                .getJSONObject("content")
                .getJSONObject("application/json")
                .getJSONObject("schema")
                .getString("$ref"));

        JSONObject objectResponses = spec.getJSONObject("paths")
                .getJSONObject("/object")
                .getJSONObject("get")
                .getJSONObject("responses");
        assertEquals("#/components/responses/InternalServerError", objectResponses.getJSONObject("500").getString("$ref"));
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
