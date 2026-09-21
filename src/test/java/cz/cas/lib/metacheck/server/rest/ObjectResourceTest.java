package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser;
import cz.cas.lib.metacheck.server.rest.dto.MessageResponse;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ObjectResourceTest {

    @TempDir
    private Path tempDir;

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
                      "edited": true,
                      "editedValue": "2",
                      "percentage": "0.82"
                    },
                    {
                      "field": "pageType",
                      "originalValue": "NormalPage",
                      "edited": true,
                      "editedValue": null,
                      "percentage": "0.76"
                    },
                    {
                      "field": "uuid",
                      "originalValue": "33333333-3333-3333-3333-333333333333",
                      "editedValue": "44444444-4444-4444-4444-444444444444"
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

    @Test
    void validateMetadataJsonRejectsNonBooleanEditedFlag() {
        WebApplicationException ex = assertThrows(WebApplicationException.class, () -> ObjectResource.validateMetadataJson("""
                {
                  "elementsInfoResponse": [
                    {
                      "field": "pageNumber",
                      "edited": "true",
                      "editedValue": null
                    }
                  ]
                }
                """));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), ex.getResponse().getStatus());
    }

    @Test
    void validateMetadataJsonRejectsEmptyEditedValue() {
        WebApplicationException ex = assertThrows(WebApplicationException.class, () -> ObjectResource.validateMetadataJson("""
                {
                  "elementsInfoResponse": [
                    {
                      "field": "pageNumber",
                      "edited": true,
                      "editedValue": ""
                    }
                  ]
                }
                """));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), ex.getResponse().getStatus());
    }

    @Test
    void parseMetadataUpdatesAcceptsMultipleUniqueObjects() {
        var updates = ObjectResource.parseMetadataUpdates("""
                [
                  {
                    "pid": "11111111-1111-1111-1111-111111111111",
                    "metadata": {
                      "elementsInfoResponse": [
                        {"field": "pageNumber", "edited": true, "editedValue": "1"}
                      ]
                    }
                  },
                  {
                    "pid": "22222222-2222-2222-2222-222222222222",
                    "metadata": {
                      "elementsInfoResponse": [
                        {"field": "pageNumber", "edited": true, "editedValue": "2"}
                      ]
                    }
                  }
                ]
                """);

        assertEquals(2, updates.size());
        assertEquals("22222222-2222-2222-2222-222222222222", updates.get(1).pid());
        assertTrue(updates.get(1).metadata().contains("\"editedValue\":\"2\""));
    }

    @Test
    void parseMetadataUpdatesRejectsDuplicatePid() {
        WebApplicationException ex = assertThrows(WebApplicationException.class, () ->
                ObjectResource.parseMetadataUpdates("""
                        [
                          {"pid": "same", "metadata": {"elementsInfoResponse": []}},
                          {"pid": "same", "metadata": {"elementsInfoResponse": []}}
                        ]
                        """));

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), ex.getResponse().getStatus());
        assertTrue(ex.getMessage().contains("unique"));
    }

    @Test
    void parseMetadataUpdatesRejectsEmptyArray() {
        WebApplicationException ex = assertThrows(
                WebApplicationException.class,
                () -> ObjectResource.parseMetadataUpdates("[]")
        );

        assertEquals(Response.Status.BAD_REQUEST.getStatusCode(), ex.getResponse().getStatus());
    }

    @Test
    void updateObjectMetadataBulkWritesAllPageOverridesAndChangesBatchState() throws Exception {
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        )));
        BatchManager.setInstance(initFactory());
        BatchManager batchManager = BatchManager.getInstance();

        Path batchFolder = tempDir.resolve("batch-bulk");
        Files.createDirectories(batchFolder);
        Files.writeString(batchFolder.resolve(MetakatJsonParser.RESULT_JSON), """
                {
                  "elements": [
                    {"id": "11111111-1111-1111-1111-111111111111", "type": "page", "pageNumber": ["1", 0.8]},
                    {"id": "22222222-2222-2222-2222-222222222222", "type": "page", "pageNumber": ["2", 0.8]}
                  ]
                }
                """);
        Batch batch = batchManager.addNewBatch("batch-bulk", null, "monograph");
        batch.setState(Batch.State.GENERATED);
        batch = batchManager.updateBatch(batch);

        var response = new ObjectResource(null, null, null, null, null).updateObjectMetadataBulk(
                batch.getId(),
                """
                        [
                          {
                            "pid": "11111111-1111-1111-1111-111111111111",
                            "metadata": {"elementsInfoResponse": [
                              {"field": "pageNumber", "edited": true, "editedValue": "10"}
                            ]}
                          },
                          {
                            "pid": "22222222-2222-2222-2222-222222222222",
                            "metadata": {"elementsInfoResponse": [
                              {"field": "pageNumber", "edited": true, "editedValue": "11"}
                            ]}
                          }
                        ]
                        """
        );

        assertEquals(2, response.size());
        JSONObject saved = new JSONObject(Files.readString(batchFolder.resolve(MetakatJsonParser.RESULT_JSON)));
        assertEquals("10", saved.getJSONArray("elements").getJSONObject(0)
                .getJSONObject("editedByMetacheck").getString("pageNumber"));
        assertEquals("11", saved.getJSONArray("elements").getJSONObject(1)
                .getJSONObject("editedByMetacheck").getString("pageNumber"));
        assertEquals(Batch.State.EDITING, batchManager.findBatch(batch.getId()).getState());
    }

    @Test
    void markAsDoneRenamesMetakatJsonAndMarksBatchEdited() throws Exception {
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        )));
        BatchManager.setInstance(initFactory());
        BatchManager batchManager = BatchManager.getInstance();

        Path batchFolder = tempDir.resolve("batch-1");
        Files.createDirectories(batchFolder);
        Files.writeString(batchFolder.resolve(MetakatJsonParser.RESULT_JSON), "{}");
        Batch batch = batchManager.addNewBatch("batch-1", null, "monograph");
        batch.setState(Batch.State.GENERATED);
        batch = batchManager.updateBatch(batch);

        MessageResponse response = new ObjectResource(null, null, null, null, null).markAsDone(batch.getId());

        assertEquals("Batch was marked as done.", response.message);
        assertFalse(Files.exists(batchFolder.resolve(MetakatJsonParser.RESULT_JSON)));
        assertTrue(Files.isRegularFile(batchFolder.resolve(MetakatJsonParser.EDITED_RESULT_JSON)));
        assertEquals(Batch.State.EDITED, batchManager.findBatch(batch.getId()).getState());
    }

    private static EmpireDaoFactory initFactory() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");

        EmpireDaoFactory factory = new EmpireDaoFactory(EmpireConfiguration.postgres(dataSource));
        factory.init();
        return factory;
    }
}
