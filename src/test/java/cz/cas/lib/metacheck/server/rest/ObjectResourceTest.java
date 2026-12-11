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

    private static void assertAnnotatedNote(String expected, String xml) throws Exception {
        cz.cas.lib.metacheck.metakat.ModsValidator.validate(xml);
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)));
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals(expected, xpath.evaluate("string(//*[local-name()='note'])", document));
        assertEquals("1", xpath.evaluate("count(//*[local-name()='event'][@action='annotate'])", document));
    }

    @TempDir
    private Path tempDir;

    @Test
    void validateMetadataJsonAcceptsCompleteMods() {
        assertDoesNotThrow(() -> ObjectResource.validateMetadataJson(metadata("left").toString()));
    }

    @Test
    void validateMetadataJsonRejectsMissingInvalidAndLegacyMetadata() {
        for (String json : java.util.List.of("not json", "[]", "{}", "{\"mods\":null}",
                "{\"mods\":1}", "{\"mods\":\"\"}", "{\"elementsInfoResponse\":[]}",
                new JSONObject().put("mods", "<mods xmlns='http://www.loc.gov/mods/v3'><unknown/></mods>").toString())) {
            WebApplicationException ex = assertThrows(WebApplicationException.class,
                    () -> ObjectResource.validateMetadataJson(json));
            assertEquals(400, ex.getResponse().getStatus());
        }
    }

    @Test
    void parseMetadataUpdatesAcceptsMultipleUniqueObjects() {
        var updates = ObjectResource.parseMetadataUpdates(new org.json.JSONArray()
                .put(update("first", "left")).put(update("second", "right")).toString());
        assertEquals(2, updates.size());
        assertEquals("second", updates.get(1).pid());
        assertEquals(mods("right"), new JSONObject(updates.get(1).metadata()).getString("mods"));
    }

    @Test
    void parseMetadataUpdatesRejectsDuplicatePidAndEmptyArray() {
        WebApplicationException duplicate = assertThrows(WebApplicationException.class, () ->
                ObjectResource.parseMetadataUpdates(new org.json.JSONArray()
                        .put(update("same", "left")).put(update("same", "right")).toString()));
        assertEquals(400, duplicate.getResponse().getStatus());
        assertTrue(duplicate.getMessage().contains("unique"));
        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> ObjectResource.parseMetadataUpdates("[]")).getResponse().getStatus());
    }

    @Test
    void updateObjectMetadataReplacesModsAndChangesBatchState() throws Exception {
        Batch batch = prepareBatch();
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        var response = resource.updateObjectMetadata(batch.getId(), "first", metadata("left").toString());

        assertEquals("first", response.uuid);
        assertEquals("page", response.model);
        assertAnnotatedNote("left", response.mods);
        var summary = resource.listObjects(batch.getId()).stream()
                .filter(object -> "first".equals(object.uuid)).findFirst().orElseThrow();
        // The note supplies side; pageIndex, pageNumber and pageType are still missing.
        assertEquals(Map.of("annotate", 1, "unknown", 3), summary.provenanceCounts);
        org.junit.jupiter.api.Assertions.assertNull(summary.percentage);
        assertEquals(response.mods, resource.getObjectMetadata(batch.getId(), "first").mods);
        JSONObject saved = new JSONObject(Files.readString(batchFile()));
        assertEquals(response.mods, saved.getJSONArray("elements").getJSONObject(0).getString("mods"));
        assertEquals(mods("original"), saved.getJSONArray("elements").getJSONObject(1).getString("mods"));
        assertFalse(saved.getJSONArray("elements").getJSONObject(0).has("editedByMetacheck"));
        assertEquals(Batch.State.EDITING, BatchManager.getInstance().findBatch(batch.getId()).getState());
    }

    @Test
    void updateObjectMetadataBulkReplacesAllMods() throws Exception {
        Batch batch = prepareBatch();
        var response = new ObjectResource(null, null, null, null, null).updateObjectMetadataBulk(batch.getId(),
                new org.json.JSONArray().put(update("first", "left")).put(update("second", "right")).toString());

        assertEquals(2, response.size());
        assertAnnotatedNote("left", response.get(0).mods);
        assertAnnotatedNote("right", response.get(1).mods);
        JSONObject saved = new JSONObject(Files.readString(batchFile()));
        assertEquals(response.get(0).mods, saved.getJSONArray("elements").getJSONObject(0).getString("mods"));
        assertEquals(response.get(1).mods, saved.getJSONArray("elements").getJSONObject(1).getString("mods"));
        assertEquals(Batch.State.EDITING, BatchManager.getInstance().findBatch(batch.getId()).getState());
    }

    @Test
    void bulkFieldChangeEditsStoredModsWithoutReceivingXml() throws Exception {
        Batch batch = prepareBatch();
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        var result = resource.updateObjectMetadataBulk(batch.getId(), java.util.List.of("uuid:first", "second"),
                "pageIndex", "7", null);
        assertEquals(2, result.size());
        for (var response : result) {
            assertFieldAnnotation(response.mods, "7");
            assertTrue(response.mods.contains("original"));
        }
        var saved = new JSONObject(Files.readString(batchFile())).getJSONArray("elements");
        assertEquals(result.get(0).mods, saved.getJSONObject(0).getString("mods"));
        assertEquals(result.get(1).mods, saved.getJSONObject(1).getString("mods"));
        assertEquals(Batch.State.EDITING, BatchManager.getInstance().findBatch(batch.getId()).getState());
    }

    @Test
    void legacyBulkFieldPayloadEditsModsAndAppendsToExistingAssertion() throws Exception {
        Batch batch = prepareBatch();
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        for (String value : java.util.List.of("3", "4")) {
            JSONObject metadata = new JSONObject().put("elementsInfoResponse", new org.json.JSONArray()
                    .put(new JSONObject().put("field", "pageIndex").put("edited", true).put("editedValue", value)));
            String updates = new org.json.JSONArray().put(new JSONObject().put("pid", "first").put("metadata", metadata))
                    .put(new JSONObject().put("pid", "second").put("metadata", metadata)).toString();
            var result = resource.updateObjectMetadataBulk(batch.getId(), updates);
            for (var response : result) {
                assertFieldAnnotation(response.mods, value);
                assertEquals("3".equals(value) ? 1 : 2, response.mods.split("action=\"annotate\"", -1).length - 1);
            }
        }
    }

    @Test
    void bulkFieldErrorsDoNotSaveAnyObject() throws Exception {
        Batch batch = prepareBatch();
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        String before = Files.readString(batchFile());
        assertEquals(404, assertThrows(WebApplicationException.class, () ->
                resource.updateObjectMetadataBulk(batch.getId(), java.util.List.of("first", "missing"), "pageIndex", "2", null))
                .getResponse().getStatus());
        assertEquals(before, Files.readString(batchFile()));
        for (String field : java.util.List.of("uuid", "pageIndex")) {
            assertEquals(400, assertThrows(WebApplicationException.class, () ->
                    resource.updateObjectMetadataBulk(batch.getId(), java.util.List.of("first", "second"), field, "invalid", null))
                    .getResponse().getStatus());
            assertEquals(before, Files.readString(batchFile()));
        }
        assertEquals(400, assertThrows(WebApplicationException.class, () ->
                resource.updateObjectMetadataBulk(batch.getId(), java.util.List.of("first", "uuid:first"), "pageIndex", "2", null))
                .getResponse().getStatus());
        assertEquals(before, Files.readString(batchFile()));
        assertEquals(Batch.State.GENERATED, BatchManager.getInstance().findBatch(batch.getId()).getState());
    }

    private static void assertFieldAnnotation(String xml, String expected) throws Exception {
        cz.cas.lib.metacheck.metakat.ModsValidator.validate(xml);
        var factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var document = factory.newDocumentBuilder().parse(new org.xml.sax.InputSource(new java.io.StringReader(xml)));
        var xpath = javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals(expected, xpath.evaluate("string(//*[local-name()='detail'][@type='pageIndex']/*[local-name()='number'])", document));
        assertEquals("1", xpath.evaluate("count(//*[local-name()='assertion'])", document));
        String selected = xpath.evaluate("string(//*[local-name()='assertion']/@selectedEvent)", document);
        assertFalse(selected.isBlank());
        assertEquals("annotate", xpath.evaluate("string(//*[local-name()='event'][@id='" + selected + "']/@action)", document));
        assertEquals(expected, xpath.evaluate("string(//*[local-name()='event'][@id='" + selected
                + "']/*[local-name()='observedValue'])", document));
    }

    @Test
    void invalidModsOrMissingObjectLeavesStoredBatchUnchanged() throws Exception {
        Batch batch = prepareBatch();
        String original = Files.readString(batchFile());
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        String invalid = new JSONObject().put("mods", "<mods xmlns='http://www.loc.gov/mods/v3'><unknown/></mods>").toString();

        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> resource.updateObjectMetadata(batch.getId(), "first", invalid)).getResponse().getStatus());
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.updateObjectMetadata(batch.getId(), "missing", metadata("left").toString())).getResponse().getStatus());
        for (JSONObject second : java.util.List.of(
                new JSONObject().put("pid", "second").put("metadata", new JSONObject(invalid)),
                update("missing", "right"))) {
            assertThrows(WebApplicationException.class, () -> resource.updateObjectMetadataBulk(batch.getId(),
                    new org.json.JSONArray().put(update("first", "left")).put(second).toString()));
            assertEquals(original, Files.readString(batchFile()));
            assertEquals(Batch.State.GENERATED, BatchManager.getInstance().findBatch(batch.getId()).getState());
        }
    }

    private Batch prepareBatch() throws Exception {
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString())));
        BatchManager.setInstance(initFactory());
        Files.createDirectories(batchFile().getParent());
        Files.writeString(batchFile(), new JSONObject().put("elements", new org.json.JSONArray()
                .put(new JSONObject().put("id", "first").put("type", "page").put("mods", mods("original")))
                .put(new JSONObject().put("id", "second").put("type", "page").put("mods", mods("original")))).toString());
        Batch batch = BatchManager.getInstance().addNewBatch("batch-bulk", null, "monograph");
        batch.setState(Batch.State.GENERATED);
        return BatchManager.getInstance().updateBatch(batch);
    }

    @Test
    void batchStructurePersistsOrderAndParentsAndHonorsEditingLifecycle() throws Exception {
        Batch batch = prepareBatch();
        JSONObject initial = new JSONObject(Files.readString(batchFile()));
        initial.getJSONArray("elements").getJSONObject(0).put("parent_id", "root");
        initial.getJSONArray("elements").getJSONObject(1).put("parent_id", "root");
        initial.getJSONArray("elements").put(new JSONObject().put("id", "root").put("type", "volume").put("parent_id", JSONObject.NULL));
        initial.getJSONArray("elements").put(new JSONObject().put("id", "folder").put("type", "supplement").put("parent_id", "root"));
        Files.writeString(batchFile(), initial.toString());
        BatchResource resource = new BatchResource(null, null, null, null, null);
        JSONObject structure = new JSONObject(new com.fasterxml.jackson.databind.ObjectMapper()
                .writeValueAsString(resource.getStructure(batch.getId())));
        var elements = structure.getJSONArray("elements");
        elements.getJSONObject(0).put("parent_id", "folder");
        structure.put("elements", new org.json.JSONArray().put(elements.get(1)).put(elements.get(0)).put(elements.get(2)).put(elements.get(3)));
        resource.updateStructure(batch.getId(), structure.toString());
        assertEquals("second", new JSONObject(resource.getStructure(batch.getId()))
                .getJSONArray("elements").getJSONObject(0).getString("id"));
        assertEquals(Batch.State.EDITING, BatchManager.getInstance().findBatch(batch.getId()).getState());
        JSONObject saved = new JSONObject(Files.readString(batchFile()));
        assertEquals("folder", saved.getJSONArray("elements").getJSONObject(1).getString("parent_id"));
        assertEquals(mods("original"), saved.getJSONArray("elements").getJSONObject(1).getString("mods"));
        String before = Files.readString(batchFile());
        assertEquals(409, assertThrows(WebApplicationException.class,
                () -> resource.updateStructure(batch.getId(), structure.toString())).getResponse().getStatus());
        JSONObject invalid = new JSONObject(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(resource.getStructure(batch.getId())));
        invalid.getJSONArray("elements").getJSONObject(3).put("parent_id", "first");
        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> resource.updateStructure(batch.getId(), invalid.toString())).getResponse().getStatus());
        assertEquals(before, Files.readString(batchFile()));
        new ObjectResource(null, null, null, null, null).markAsDone(batch.getId());
        assertEquals(4, new JSONObject(resource.getStructure(batch.getId())).getJSONArray("elements").length());
        assertEquals(409, assertThrows(WebApplicationException.class,
                () -> resource.updateStructure(batch.getId(), structure.toString())).getResponse().getStatus());
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.getStructure(Integer.MAX_VALUE)).getResponse().getStatus());
    }

    @Test
    void downloadsEntireSavedDocumentBeforeAndAfterFinishing() throws Exception {
        Batch batch = prepareBatch();
        JSONObject document = new JSONObject(Files.readString(batchFile()));
        document.put("custom_export_field", new JSONObject().put("preserved", true));
        String original = document.toString(2);
        Files.writeString(batchFile(), original);
        BatchResource resource = new BatchResource(null, null, null, null, null);
        try (Response response = resource.downloadBatch(batch.getId())) {
            assertEquals(200, response.getStatus());
            assertEquals(original, new String((byte[]) response.getEntity(), java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(response.getHeaderString("Content-Disposition").contains("metakat.json"));
            assertEquals("no-store", response.getHeaderString("Cache-Control"));
        }
        ObjectResource objects = new ObjectResource(null, null, null, null, null);
        objects.updateObjectMetadata(batch.getId(), "first", metadata("saved edit").toString());
        String edited = Files.readString(batchFile());
        try (Response response = resource.downloadBatch(batch.getId())) {
            assertEquals(edited, new String((byte[]) response.getEntity(), java.nio.charset.StandardCharsets.UTF_8));
        }
        objects.markAsDone(batch.getId());
        try (Response response = resource.downloadBatch(batch.getId())) {
            assertEquals(edited, new String((byte[]) response.getEntity(), java.nio.charset.StandardCharsets.UTF_8));
            assertTrue(response.getHeaderString("Content-Disposition").contains("metakat_edited.json"));
        }
    }

    @Test
    void downloadRejectsUnknownUnfinishedOrMissingBatchResults() throws Exception {
        Batch batch = prepareBatch();
        BatchResource resource = new BatchResource(null, null, null, null, null);
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.downloadBatch(Integer.MAX_VALUE)).getResponse().getStatus());
        batch.setState(Batch.State.GENERATING);
        BatchManager.getInstance().updateBatch(batch);
        assertEquals(409, assertThrows(WebApplicationException.class,
                () -> resource.downloadBatch(batch.getId())).getResponse().getStatus());
        batch.setState(Batch.State.GENERATED);
        BatchManager.getInstance().updateBatch(batch);
        Files.delete(batchFile());
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.downloadBatch(batch.getId())).getResponse().getStatus());
    }
    @Test
    void objectPagesValidateRequestsAndReadBothCurrentAndFinishedResults() throws Exception {
        Batch batch = prepareBatch();
        JSONObject data = new JSONObject(Files.readString(batchFile()));
        var elements = data.getJSONArray("elements");
        elements.getJSONObject(0).put("parent_id", "root").put("pageIndex", 1);
        elements.getJSONObject(1).put("parent_id", "root").put("pageIndex", 2);
        elements.put(new JSONObject().put("id", "chapter").put("type", "chapter").put("parent_id", "root")
                .put("pageIndexStart", 1).put("pageIndexEnd", 2));
        Files.writeString(batchFile(), data.toString());
        ObjectResource resource = new ObjectResource(null, null, null, null, null);
        assertEquals(java.util.List.of("first", "second"), resource.getObjectPages(batch.getId(), "uuid:chapter")
                .stream().map(p -> p.uuid).toList());
        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(null, "chapter")).getResponse().getStatus());
        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(batch.getId(), " ")).getResponse().getStatus());
        assertEquals(400, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(batch.getId(), "first")).getResponse().getStatus());
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(batch.getId(), "missing")).getResponse().getStatus());
        assertEquals(404, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(Integer.MAX_VALUE, "chapter")).getResponse().getStatus());
        assertEquals(Batch.State.GENERATED, BatchManager.getInstance().findBatch(batch.getId()).getState());
        batch.setState(Batch.State.GENERATING);
        BatchManager.getInstance().updateBatch(batch);
        assertEquals(409, assertThrows(WebApplicationException.class,
                () -> resource.getObjectPages(batch.getId(), "chapter")).getResponse().getStatus());
        batch.setState(Batch.State.EDITING);
        BatchManager.getInstance().updateBatch(batch);
        assertEquals(2, resource.getObjectPages(batch.getId(), "chapter").size());
        resource.markAsDone(batch.getId());
        assertEquals(2, resource.getObjectPages(batch.getId(), "chapter").size());
    }

    private Path batchFile() {
        return tempDir.resolve("batch-bulk").resolve(MetakatJsonParser.RESULT_JSON);
    }

    @Test
    void structureCreatesAndDeletesLogicalObjectsWithEditableMetadata() throws Exception {
        Batch batch = prepareBatch();
        JSONObject data = new JSONObject(Files.readString(batchFile()));
        for (Object item : data.getJSONArray("elements")) ((JSONObject) item).put("parent_id", "root");
        data.getJSONArray("elements").put(new JSONObject().put("id", "root").put("type", "volume").put("parent_id", JSONObject.NULL));
        data.put("page_to_image_mapping", new JSONObject().put("first", "first.jpg").put("second", "second.jpg"));
        Files.writeString(batchFile(), data.toString());
        var resource = new BatchResource(null, null, null, null, null);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        JSONObject update = new JSONObject(mapper.writeValueAsString(resource.getStructure(batch.getId())));
        String id = UUID.randomUUID().toString();
        update.getJSONArray("elements").put(new JSONObject().put("id", id).put("type", "supplement")
                .put("parent_id", "root").put("title", "Appendix"));
        var created = resource.updateStructure(batch.getId(), update.toString());
        var objects = new ObjectResource(null, null, null, null, null);
        assertTrue(objects.getObjectMetadata(batch.getId(), id).mods.contains("Appendix"));
        assertTrue(objects.listObjects(batch.getId()).stream().anyMatch(object -> id.equals(object.uuid)));
        JSONObject moved = new JSONObject(mapper.writeValueAsString(created));
        moved.getJSONArray("elements").getJSONObject(0).put("parent_id", id);
        JSONObject removing = new JSONObject(mapper.writeValueAsString(resource.updateStructure(batch.getId(), moved.toString())));
        removing.getJSONArray("elements").getJSONObject(0).put("parent_id", "root");
        removing.getJSONArray("elements").remove(3);
        resource.updateStructure(batch.getId(), removing.toString());
        JSONObject saved = new JSONObject(Files.readString(batchFile()));
        assertEquals(3, saved.getJSONArray("elements").length());
        assertEquals("first.jpg", saved.getJSONObject("page_to_image_mapping").getString("first"));
        assertEquals(mods("original"), saved.getJSONArray("elements").getJSONObject(0).getString("mods"));
    }

    private static JSONObject update(String pid, String note) {
        return new JSONObject().put("pid", pid).put("metadata", metadata(note));
    }

    private static JSONObject metadata(String note) {
        return new JSONObject().put("mods", mods(note));
    }

    private static String mods(String note) {
        return "<mods xmlns='http://www.loc.gov/mods/v3' xmlns:p='urn:custom'><note>" + note
                + "</note><extension><p:custom>Preserved</p:custom></extension></mods>";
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
