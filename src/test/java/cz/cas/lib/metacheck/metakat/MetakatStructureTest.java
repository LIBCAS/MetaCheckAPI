package cz.cas.lib.metacheck.metakat;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class MetakatStructureTest {
    private JSONObject source() {
        return new JSONObject("""
                {"elements":[
                  {"id":"root","type":"title","mods":"preserved"},
                  {"id":"chapter","type":"supplement","parent_id":"root"},
                  {"id":"page","type":"page","parent_id":"root","batch_index":0}],
                 "page_to_image_mapping":{"page":"image.tif"}}
                """);
    }

    @Test
    void roundTripAndReparentPreserveMetadataAndMappings() throws Exception {
        JSONObject source = source();
        JSONObject structure = new JSONObject(new com.fasterxml.jackson.databind.ObjectMapper()
                .writeValueAsString(MetakatStructure.read(source)));
        MetakatStructure.replace(source, structure);
        structure.getJSONArray("elements").getJSONObject(2).put("parent_id", "chapter");
        var nodes = structure.getJSONArray("elements");
        structure.put("elements", new org.json.JSONArray().put(nodes.get(2)).put(nodes.get(0)).put(nodes.get(1)));
        MetakatStructure.replace(source, structure);
        assertEquals("page", source.getJSONArray("elements").getJSONObject(0).getString("id"));
        assertEquals("chapter", source.getJSONArray("elements").getJSONObject(0).getString("parent_id"));
        assertEquals("preserved", source.getJSONArray("elements").getJSONObject(1).getString("mods"));
        assertEquals("image.tif", source.getJSONObject("page_to_image_mapping").getString("page"));
    }

    @Test
    void invalidGraphsAndMetadataChangesLeaveSourceUntouched() {
        for (String nodes : java.util.List.of(
                "[{id:root,parent_id:chapter},{id:chapter,parent_id:root},{id:page,parent_id:root}]",
                "[{id:root,parent_id:root},{id:chapter,parent_id:root},{id:page,parent_id:root}]",
                "[{id:root,parent_id:null},{id:chapter,parent_id:missing},{id:page,parent_id:root}]",
                "[{id:root,parent_id:null},{id:root,parent_id:null},{id:page,parent_id:root}]",
                "[{id:root,parent_id:null}]",
                "[{id:root,parent_id:null,mods:changed},{id:chapter,parent_id:root},{id:page,parent_id:root}]")) {
            JSONObject source = source();
            String before = source.toString();
            assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source,
                    new JSONObject().put("elements", new org.json.JSONArray(nodes))));
            assertEquals(before, source.toString());
        }
    }

    @Test
    void createsLogicalObjectWithValidModsAndManualProvenance() throws Exception {
        JSONObject source = source();
        JSONObject update = projection(source);
        String id = java.util.UUID.randomUUID().toString();
        update.getJSONArray("elements").put(new JSONObject().put("id", id).put("type", "chapter")
                .put("parent_id", "root").put("title", "Kapitola & poznámky"));
        MetakatStructure.replace(source, update);
        var metadata = new MetakatJsonParser(null).getMetadata(source, id);
        assertEquals("chapter", metadata.model);
        ModsValidator.validate(metadata.mods);
        assertTrue(metadata.mods.contains("Kapitola &amp; poznámky"));
        assertTrue(metadata.mods.contains(id));
        assertTrue(metadata.mods.contains("action=\"annotate\""));
        assertFalse(source.getJSONArray("elements").getJSONObject(3).has("title"));
    }

    @Test
    void enforcesProarcModelsForMonographsAndPeriodicals() throws Exception {
        JSONObject source = source();
        JSONObject update = projection(source);
        update.getJSONArray("elements").put(new JSONObject().put("id", java.util.UUID.randomUUID().toString())
                .put("type", "article").put("parent_id", "root").put("title", "Article"));
        assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
        source.getJSONArray("elements").getJSONObject(0).put("type", "issue");
        JSONObject periodic = projection(source);
        periodic.getJSONArray("elements").put(new JSONObject().put("id", java.util.UUID.randomUUID().toString())
                .put("type", "article").put("parent_id", "root").put("title", "Article"));
        MetakatStructure.replace(source, periodic);
        assertEquals(4, source.getJSONArray("elements").length());
        assertEquals(java.util.List.of(), projection(source).getJSONArray("elements").getJSONObject(3)
                .getJSONArray("allowedChildren").toList());
    }

    @Test
    void refusesCreatingOrDeletingScannedPagesAndDeletingRoots() throws Exception {
        for (String type : java.util.List.of("page", "title", "unknown")) {
            JSONObject source = source();
            JSONObject update = projection(source);
            update.getJSONArray("elements").put(new JSONObject().put("id", java.util.UUID.randomUUID().toString())
                    .put("type", type).put("parent_id", "root").put("title", "New"));
            assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
        }
        for (int removed : new int[]{0, 2}) {
            JSONObject source = source();
            JSONObject update = projection(source);
            update.getJSONArray("elements").remove(removed);
            assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
        }
    }

    @Test
    void deletesLogicalParentOnlyWhenChildrenRemainValidAndKeepsScanMappings() throws Exception {
        JSONObject source = source();
        source.getJSONArray("elements").getJSONObject(2).put("parent_id", "chapter");
        JSONObject update = projection(source);
        update.getJSONArray("elements").remove(1);
        String before = source.toString();
        assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
        assertEquals(before, source.toString());
        update.getJSONArray("elements").getJSONObject(1).put("parent_id", "root");
        MetakatStructure.replace(source, update);
        assertEquals(2, source.getJSONArray("elements").length());
        assertEquals("image.tif", source.getJSONObject("page_to_image_mapping").getString("page"));
    }

    @Test
    void rejectsPageAsAChildOfAChapterAndDetectsStaleRevision() throws Exception {
        JSONObject source = source();
        source.getJSONArray("elements").getJSONObject(1).put("type", "chapter");
        JSONObject update = projection(source);
        update.getJSONArray("elements").getJSONObject(2).put("parent_id", "chapter");
        assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
        JSONObject stale = projection(source);
        JSONObject fresh = projection(source);
        fresh.getJSONArray("elements").remove(1);
        MetakatStructure.replace(source, fresh);
        assertThrows(java.util.ConcurrentModificationException.class, () -> MetakatStructure.replace(source, stale));
    }

    private JSONObject projection(JSONObject source) throws Exception {
        return new JSONObject(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(MetakatStructure.read(source)));
    }

    @Test
    void preventsChangingAMonographVolumeIntoAPeriodicalVolumeByMovingIt() throws Exception {
        JSONObject source = new JSONObject("""
                {"elements":[
                  {"id":"books","type":"title","hierarchy":"multipart","parent_id":null},
                  {"id":"journal","type":"title","hierarchy":"periodical","parent_id":null},
                  {"id":"unit","type":"volume","hierarchy":"monograph","parent_id":"books"}
                ]}
                """);
        JSONObject update = projection(source);
        update.getJSONArray("elements").getJSONObject(2).put("parent_id", "journal");
        assertThrows(IllegalArgumentException.class, () -> MetakatStructure.replace(source, update));
    }

    @Test
    void createsPeriodicalVolumeAndIssueWithInheritedHierarchy() throws Exception {
        JSONObject source = new JSONObject("{elements:[{id:journal,type:title,hierarchy:periodical,parent_id:null}]}");
        JSONObject update = projection(source);
        String volume = java.util.UUID.randomUUID().toString();
        update.getJSONArray("elements").put(new JSONObject().put("id", volume).put("type", "volume")
                .put("parent_id", "journal").put("title", "Ročník 2026"));
        MetakatStructure.replace(source, update);
        assertEquals("periodical", source.getJSONArray("elements").getJSONObject(1).getString("hierarchy"));
        JSONObject next = projection(source);
        assertEquals(java.util.List.of("issue", "supplement"), next.getJSONArray("elements").getJSONObject(1)
                .getJSONArray("allowedChildren").toList());
        String issue = java.util.UUID.randomUUID().toString();
        next.getJSONArray("elements").put(new JSONObject().put("id", issue).put("type", "issue")
                .put("parent_id", volume).put("title", "Číslo 1"));
        MetakatStructure.replace(source, next);
        assertEquals(3, source.getJSONArray("elements").length());
        ModsValidator.validate(new MetakatJsonParser(null).getMetadata(source, issue).mods);
    }
}
