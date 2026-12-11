package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.server.rest.dto.ElementInfoType;
import cz.cas.lib.metacheck.server.rest.dto.MetadataResponse;
import cz.cas.lib.metacheck.server.rest.dto.ObjectInfoResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MetakatJsonParserTest {

    @Test
    void pagesUseInclusivePhysicalRangeWithinTheSameParentForChaptersAndArticles() throws Exception {
        MetakatJsonParser parser = new MetakatJsonParser(config());
        JSONObject data = new JSONObject("""
                {"elements":[
                  {"id":"logical","type":"chapter","parent_id":"uuid:volume",
                   "pageIndexStart":[[5,"start-detection"]],"pageIndexEnd":[[6,"end-detection"]]},
                  {"id":"after","type":"page","parent_id":"volume","pageIndex":7},
                  {"id":"last","type":"page","parent_id":"volume","pageIndex":6},
                  {"id":"foreign","type":"page","parent_id":"another-volume","pageIndex":5},
                  {"id":"before","type":"page","parent_id":"volume","pageIndex":4},
                  {"id":"uuid:first","type":"page","parent_id":"volume","pageIndex":5},
                  {"id":"other-object","type":"chapter","parent_id":"volume","pageIndex":5}
                ]}
                """);
        assertEquals(List.of("first", "last"), parser.getPages(data, "uuid:logical").stream().map(p -> p.uuid).toList());
        assertTrue(parser.getPages(data, "logical").stream().allMatch(p -> "page".equals(p.model)));
        JSONObject object = data.getJSONArray("elements").getJSONObject(0);
        object.put("type", "article").put("pageIndexStart", 5).put("pageIndexEnd", 5);
        assertEquals(List.of("first"), parser.getPages(data, "logical").stream().map(p -> p.uuid).toList());
        object.put("pageIndexEnd", 4);
        assertTrue(parser.getPages(data, "logical").isEmpty());
        object.remove("pageIndexStart");
        assertTrue(parser.getPages(data, "logical").isEmpty());
        assertNull(parser.getPages(data, "missing"));
        assertThrows(IllegalArgumentException.class, () -> parser.getPages(data, "first"));
    }

    @Test
    void pagesAlsoSupportDirectParentLinksWithoutARange() throws Exception {
        JSONObject data = new JSONObject("""
                {"elements":[
                  {"id":"article","type":"article"},
                  {"id":"second","type":"page","parent_id":"uuid:article","pageIndex":[2,0.9]},
                  {"id":"first","type":"page","parent_id":"article","pageIndex":1},
                  {"id":"unrelated","type":"page","parent_id":"other","pageIndex":1}
                ]}
                """);
        assertEquals(List.of("first", "second"), new MetakatJsonParser(config()).getPages(data, "article")
                .stream().map(p -> p.uuid).toList());
    }

    @TempDir
    private Path tempDir;

    @Test
    void extractObjectsReadsMetakatElementsFromSchemaStructure() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                  "elements": [
                    {
                      "type": "title",
                      "id": "11111111-1111-1111-1111-111111111111",
                      "title": ["Main title", 0.98, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"]
                    },
                    {
                      "type": "volume",
                      "id": "22222222-2222-2222-2222-222222222222",
                      "parent_id": "11111111-1111-1111-1111-111111111111"
                    },
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": [1, 0.91],
                      "pageNumber": ["1", 0.82, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                      "pageType": ["NormalPage", 0.76],
                      "side": ["single_page", 0.88],
                      "editedByMetacheck": {
                        "pageNumber": "2",
                        "side": null
                      }
                    },
                    {
                      "type": "title",
                      "id": "11111111-1111-1111-1111-111111111111"
                    },
                    {
                      "type": "article"
                    }
                  ]
                }
                """);

        List<ObjectInfoResponse> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(3, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
        assertEquals("33333333-3333-3333-3333-333333333333", objects.get(2).uuid);
        assertEquals("page", objects.get(2).model);
        assertNull(objects.get(2).percentage);
        assertEquals(1, objects.get(0).elementsInfoResponse.size());
        assertObjectElement(objects.get(0), ElementInfoType.title, null);
        assertEquals(6, objects.get(2).elementsInfoResponse.size());
        assertObjectElement(objects.get(2), ElementInfoType.uuid, null);
        assertObjectElement(objects.get(2), ElementInfoType.pageIndex, null);
        assertObjectElement(objects.get(2), ElementInfoType.pageNumber, null);
        assertObjectElement(objects.get(2), ElementInfoType.pageType, null);
        assertObjectElement(objects.get(2), ElementInfoType.side, null);
        assertObjectElement(objects.get(2), ElementInfoType.genre, null);
    }

    @Test
    void extractObjectsReadsPageSummaryFromModsInsteadOfJson() throws Exception {
        JSONObject page = new JSONObject("""
                {"id":"page-id","type":"page","pageNumber":["JSON number",0.8],
                 "editedByMetacheck":{"pageNumber":"Edited number"}}
                """);
        page.put("mods", """
                <mods:mods xmlns:mods="http://www.loc.gov/mods/v3">
                  <mods:identifier type="uuid">mods-page-id</mods:identifier>
                  <mods:genre type="normalPage">page</mods:genre>
                  <mods:note>left</mods:note>
                  <mods:part type="normalPage">
                    <mods:detail type="pageNumber"><mods:number>4</mods:number></mods:detail>
                    <mods:extent unit="pages"><mods:start>4</mods:start></mods:extent>
                  </mods:part>
                  <mods:part>
                    <mods:detail type="pageIndex"><mods:number>240</mods:number></mods:detail>
                  </mods:part>
                </mods:mods>
                """);
        JSONObject metakat = new JSONObject().put("elements", List.of(page));

        ObjectInfoResponse object = new MetakatJsonParser(config()).extractObjects(metakat).get(0);

        assertEquals("page-id", object.uuid);
        assertEquals(List.of(ElementInfoType.uuid, ElementInfoType.pageIndex, ElementInfoType.pageNumber,
                        ElementInfoType.pageType, ElementInfoType.side, ElementInfoType.genre),
                object.elementsInfoResponse.stream().map(field -> field.field).toList());
        assertObjectElement(object, ElementInfoType.uuid, "mods-page-id");
        assertObjectElement(object, ElementInfoType.pageIndex, "240");
        assertObjectElement(object, ElementInfoType.pageNumber, "4");
        assertObjectElement(object, ElementInfoType.pageType, "normalPage");
        assertObjectElement(object, ElementInfoType.side, "left");
        assertObjectElement(object, ElementInfoType.genre, "page");
    }

    @Test
    void extractObjectsReadsOnlyDirectTitleFromModsForOtherModels() throws Exception {
        for (String model : List.of("article", "chapter", "issue", "supplement", "title", "volume", "other")) {
            JSONObject element = new JSONObject().put("id", "object-id").put("type", model)
                    .put("title", "JSON title").put("mods", """
                            <mods xmlns="http://www.loc.gov/mods/v3">
                              <relatedItem><titleInfo><title>Related title</title></titleInfo></relatedItem>
                              <titleInfo><title>Příliš &amp; žluťoučký</title><subTitle>Subtitle</subTitle></titleInfo>
                              <titleInfo type="alternative"><title>Alternative</title></titleInfo>
                            </mods>
                            """);
            ObjectInfoResponse object = new MetakatJsonParser(config())
                    .extractObjects(new JSONObject().put("elements", List.of(element))).get(0);

            assertEquals(1, object.elementsInfoResponse.size());
            assertObjectElement(object, ElementInfoType.title, "Příliš & žluťoučký");
        }
    }

    @Test
    void extractObjectsUsesNullPercentageForPageWithMissingPageFieldValue() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": [1, 0.91],
                      "pageNumber": null,
                      "pageType": ["NormalPage", 0.76],
                      "side": ["single_page", 0.88]
                    }
                  ]
                }
                """);

        List<ObjectInfoResponse> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(1, objects.size());
        assertNull(objects.get(0).percentage);
    }

    @Test
    void extractObjectsDoesNotUseJsonConfidenceOrEditsWithoutMods() throws Exception {
        JSONObject element = new JSONObject("""
                {"type":"page","id":"page-id","pageIndex":[1,0.99],
                 "pageNumber":["1",0.7],"pageType":["NormalPage",0.8],"side":["left",0.9],
                 "editedByMetacheck":{"pageIndex":2,"pageNumber":"2","pageType":"TitlePage","side":"right"}}
                """);
        ObjectInfoResponse object = new MetakatJsonParser(config())
                .extractObjects(new JSONObject().put("elements", List.of(element))).get(0);

        assertNull(object.percentage);
    }
    @Test
    void extractObjectsKeepsLegacyObjectFallback() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "objects": [
                    {
                      "pid": "uuid:11111111-1111-1111-1111-111111111111",
                      "model": "title",
                      "metadata": {
                        "title": "Ignored metadata"
                      }
                    },
                    {
                      "uuid": "22222222-2222-2222-2222-222222222222",
                      "model": "volume",
                      "ignored": true
                    },
                    {
                      "pid": "uuid:11111111-1111-1111-1111-111111111111",
                      "model": "title"
                    },
                    {
                      "pid": "uuid:33333333-3333-3333-3333-333333333333"
                    }
                  ]
                }
                """);

        List<ObjectInfoResponse> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(2, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
        assertTrue(objects.get(0).elementsInfoResponse.isEmpty());
    }

    @Test
    void getMetadataReturnsCompleteModsWithoutInterpretingOrChangingIt() throws Exception {
        String mods = """
                <?xml version="1.0" encoding="UTF-8"?>
                <mods:mods xmlns:mods="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <mods:titleInfo><mods:title>Příliš &amp; žluťoučký</mods:title></mods:titleInfo>
                  <mods:extension type="metakatProvenance"><p:provenance version="1.0">
                    <p:assertion selectedEvent="event"><p:event id="event">
                      <p:confidence>0.91</p:confidence>
                    </p:event></p:assertion>
                  </p:provenance></mods:extension>
                </mods:mods>
                """;
        JSONObject element = new JSONObject().put("id", "uuid:object-id").put("type", "volume")
                .put("mods", mods).put("title", "Ignored JSON title")
                .put("editedByMetacheck", new JSONObject().put("title", "Ignored override"));
        JSONObject metakat = new JSONObject().put("elements", List.of(element));

        MetadataResponse metadata = new MetakatJsonParser(config()).getMetadata(metakat, "uuid:object-id");

        assertEquals("object-id", metadata.uuid);
        assertEquals("volume", metadata.model);
        assertEquals(mods, metadata.mods);
        JSONObject serialized = new JSONObject(new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(metadata));
        assertEquals(java.util.Set.of("uuid", "model", "mods", "evidence"), serialized.keySet());
        assertTrue(serialized.getJSONArray("evidence").isEmpty());
        assertEquals(mods, serialized.getString("mods"));
    }

    @Test
    void getMetadataDistinguishesMissingModsFromMissingObject() throws Exception {
        JSONObject element = new JSONObject().put("id", "object-id").put("type", "page");
        JSONObject metakat = new JSONObject().put("elements", List.of(element));
        MetakatJsonParser parser = new MetakatJsonParser(config());

        assertNull(parser.getMetadata(metakat, "object-id").mods);
        element.put("mods", JSONObject.NULL);
        assertNull(parser.getMetadata(metakat, "object-id").mods);
        assertNull(parser.getMetadata(metakat, "unknown"));
    }
    @Test
    void getImageFilenameReadsPageToImageMappingForElementId() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333"
                    }
                  ],
                  "page_to_image_mapping": {
                    "33333333-3333-3333-3333-333333333333": "page0001.full.jpg"
                  }
                }
                """);

        String filename = new MetakatJsonParser(config()).getImageFilename(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );

        assertEquals("page0001.full.jpg", filename);
    }

    @Test
    void replaceMetadataReplacesOnlyTargetModsAndReturnsNewXml() throws Exception {
        String original = "<mods xmlns='http://www.loc.gov/mods/v3'><genre>page</genre></mods>";
        String edited = "<mods xmlns='http://www.loc.gov/mods/v3'><note>left</note><genre>reprePage</genre></mods>";
        JSONObject first = new JSONObject().put("id", "first").put("type", "page").put("mods", original)
                .put("pageIndex", 1).put("editedByMetacheck", new JSONObject().put("pageNumber", "old override"));
        JSONObject second = new JSONObject().put("id", "second").put("type", "page").put("mods", original);
        JSONObject metakat = new JSONObject().put("elements", List.of(first, second));
        MetakatJsonParser parser = new MetakatJsonParser(config());

        assertTrue(parser.replaceMetadata(metakat, "uuid:first", new JSONObject().put("mods", edited).toString()));

        String annotated = parser.getMetadata(metakat, "first").mods;
        ModsValidator.validate(annotated);
        assertTrue(annotated.contains(">left</note>"));
        assertTrue(annotated.contains(">reprePage</genre>"));
        assertTrue(annotated.contains("action=\"annotate\""));
        assertEquals(original, second.getString("mods"));
        assertEquals(1, first.getInt("pageIndex"));
        assertEquals("old override", first.getJSONObject("editedByMetacheck").getString("pageNumber"));
        assertFalse(parser.replaceMetadata(metakat, "missing", new JSONObject().put("mods", edited).toString()));
    }

    @Test
    void replaceMetadataRejectsInvalidModsWithoutChangingObject() throws Exception {
        JSONObject element = new JSONObject().put("id", "page-id").put("type", "page").put("mods", "original");
        JSONObject metakat = new JSONObject().put("elements", List.of(element));
        String before = metakat.toString();
        MetakatJsonParser parser = new MetakatJsonParser(config());

        assertThrows(IllegalArgumentException.class, () -> parser.replaceMetadata(metakat, "page-id",
                new JSONObject().put("mods", "<mods xmlns='http://www.loc.gov/mods/v3'><unknown/></mods>").toString()));
        assertEquals(before, metakat.toString());
        assertThrows(IllegalArgumentException.class, () -> parser.replaceMetadata(metakat, "page-id", "{}"));
        assertEquals(before, metakat.toString());
    }
    private static void assertObjectElement(
            ObjectInfoResponse object,
            ElementInfoType field,
            String value
    ) {
        boolean found = object.elementsInfoResponse.stream().anyMatch(element ->
                element.field == field
                        && java.util.Objects.equals(value, element.value));
        assertEquals(true, found, "Missing object metadata field: " + field);
    }

    private MetacheckConfiguration config() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.requiredPageElements=pageIndex,pageNumber,pageType,side\n");
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));
    }
}
