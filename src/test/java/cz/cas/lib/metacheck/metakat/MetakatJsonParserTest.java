package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        assertEquals(0.76, objects.get(2).percentage);
        assertObjectElement(objects.get(2), ElementInfoType.pageIndex, "1");
        assertObjectElement(objects.get(2), ElementInfoType.pageNumber, "2");
        assertObjectElement(objects.get(2), ElementInfoType.pageType, "NormalPage");
        assertObjectElement(objects.get(2), ElementInfoType.side, null);
        assertObjectElement(objects.get(2), ElementInfoType.genre, null);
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
    void extractObjectsDistinguishesGeneratedEditedAndCertainValues() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "11111111-1111-1111-1111-111111111111",
                      "pageIndex": 1,
                      "pageNumber": "1",
                      "pageType": "NormalPage",
                      "side": "single_page"
                    },
                    {
                      "type": "page",
                      "id": "22222222-2222-2222-2222-222222222222",
                      "pageIndex": [1, 0.5],
                      "pageNumber": ["1", 0.5],
                      "pageType": ["NormalPage", 0.5],
                      "side": ["single_page", 0.5],
                      "editedByMetacheck": {
                        "pageIndex": 2,
                        "pageNumber": "2",
                        "pageType": "TitlePage",
                        "side": "left"
                      }
                    },
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "pageIndex": [1, 1.0],
                      "pageNumber": ["1", 1.0],
                      "pageType": ["NormalPage", 1.0],
                      "side": ["single_page", 1.0]
                    },
                    {
                      "type": "page",
                      "id": "44444444-4444-4444-4444-444444444444",
                      "pageIndex": [1, 0.0],
                      "pageNumber": ["1", 0.0],
                      "pageType": ["NormalPage", 0.0],
                      "side": ["single_page", 0.0]
                    }
                  ]
                }
                """);

        List<ObjectInfoResponse> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(1.5, objects.get(0).percentage);
        assertEquals(2.0, objects.get(1).percentage);
        assertEquals(1.0, objects.get(2).percentage);
        assertEquals(0.0, objects.get(3).percentage);
    }

    @Test
    void extractObjectsUsesFullPercentageForEditedRequiredFields() throws Exception {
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
                      "side": ["single_page", 0.88],
                      "editedByMetacheck": {
                        "pageIndex": 2,
                        "pageNumber": ""
                      }
                    }
                  ]
                }
                """);

        List<ObjectInfoResponse> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(1, objects.size());
        assertEquals(0.76, objects.get(0).percentage);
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
    void getMetadataReadsConfiguredFieldsForObjectModel() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": 1,
                      "pageNumber": ["1", 0.82, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                      "pageType": ["NormalPage", 0.76],
                      "side": null
                    }
                  ]
                }
                """);

        MetadataResponse metadata = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );

        assertEquals("33333333-3333-3333-3333-333333333333", metadata.uuid);
        assertEquals("page", metadata.model);
        assertEquals(6, metadata.elementsInfoResponse.size());
        assertElement(metadata, ElementInfoType.uuid, "33333333-3333-3333-3333-333333333333", null);
        assertElement(metadata, ElementInfoType.pageIndex, "1", null);
        assertElement(metadata, ElementInfoType.pageNumber, "1", "0.82");
        assertElement(metadata, ElementInfoType.pageType, "NormalPage", "0.76");
        assertElement(metadata, ElementInfoType.side, null, null);
        assertElement(metadata, ElementInfoType.genre, null, null);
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
    void getMetadataCreatesOneResponseForEachMultiValueItem() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "volume",
                      "id": "22222222-2222-2222-2222-222222222222",
                      "author": [
                        ["Author A", 0.91, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                        ["Author B", 0.86, "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"]
                      ]
                    }
                  ]
                }
                """);

        MetadataResponse metadata = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "22222222-2222-2222-2222-222222222222"
        );

        assertEquals("volume", metadata.model);
        assertElement(metadata, ElementInfoType.author, "Author A", "0.91");
        assertElement(metadata, ElementInfoType.author, "Author B", "0.86");
    }

    @Test
    void getMetadataMapsJsonAbstractFieldToResponseEnum() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "article",
                      "id": "44444444-4444-4444-4444-444444444444",
                      "parent_id": "11111111-1111-1111-1111-111111111111",
                      "abstract": ["Summary", 0.71, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"]
                    }
                  ]
                }
                """);

        MetadataResponse metadata = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "44444444-4444-4444-4444-444444444444"
        );

        assertElement(metadata, ElementInfoType.abstrakt, "Summary", "0.71");
    }

    @Test
    void getMetadataReadsEditedValuesFromEditedByMetacheck() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": 1,
                      "pageNumber": ["1", 0.82, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                      "pageType": ["NormalPage", 0.76],
                      "side": ["single_page", 0.88],
                      "editedByMetacheck": {
                        "pageNumber": "2",
                        "side": null
                      }
                    }
                  ]
                }
                """);

        MetadataResponse metadata = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );

        assertElement(metadata, ElementInfoType.pageNumber, "1", true, "2", "0.82");
        assertElement(metadata, ElementInfoType.side, "single_page", true, null, "0.88");
        assertElement(metadata, ElementInfoType.pageType, "NormalPage", false, null, "0.76");
    }

    @Test
    void replaceMetadataWritesEditedValuesToEditedByMetacheck() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "article",
                      "id": "44444444-4444-4444-4444-444444444444",
                      "parent_id": "11111111-1111-1111-1111-111111111111",
                      "abstract": ["Summary", 0.71, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                      "author": [
                        ["Author A", 0.91, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                        ["Author B", 0.86, "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"]
                      ]
                    }
                  ]
                }
                """);

        boolean replaced = new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "44444444-4444-4444-4444-444444444444",
                """
                        {
                          "uuid": "44444444-4444-4444-4444-444444444444",
                          "model": "article",
                          "elementsInfoResponse": [
                            {
                              "field": "abstrakt",
                              "originalValue": "Summary",
                              "editedValue": "Edited summary",
                              "percentage": "0.71"
                            },
                            {
                              "field": "uuid",
                              "originalValue": "44444444-4444-4444-4444-444444444444",
                              "editedValue": "55555555-5555-5555-5555-555555555555"
                            },
                            {
                              "field": "author",
                              "originalValue": "Author A",
                              "editedValue": "Edited Author A",
                              "percentage": "0.91"
                            },
                            {
                              "field": "author",
                              "originalValue": "Author B",
                              "editedValue": "Edited Author B",
                              "percentage": "0.86"
                            }
                          ]
                        }
                        """
        );

        JSONObject editedByMetacheck = metakat.getJSONArray("elements").getJSONObject(0).getJSONObject("editedByMetacheck");
        assertTrue(replaced);
        assertEquals("Edited summary", editedByMetacheck.getString("abstract"));
        assertEquals("55555555-5555-5555-5555-555555555555", editedByMetacheck.getString("id"));
        assertEquals("Edited Author A", editedByMetacheck.getJSONArray("author").getString(0));
        assertEquals("Edited Author B", editedByMetacheck.getJSONArray("author").getString(1));
    }

    @Test
    void replaceMetadataDistinguishesNullValueAndPreservesExistingEdits() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": 1,
                      "pageNumber": ["1", 0.82, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"],
                      "pageType": ["NormalPage", 0.76],
                      "editedByMetacheck": {
                        "pageType": "TitlePage"
                      }
                    }
                  ]
                }
                """);

        new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333",
                """
                        {
                          "uuid": "33333333-3333-3333-3333-333333333333",
                          "model": "page",
                          "elementsInfoResponse": [
                            {
                              "field": "pageIndex",
                              "originalValue": "1",
                              "edited": true,
                              "editedValue": null
                            },
                            {
                              "field": "pageNumber",
                              "originalValue": "1",
                              "edited": true,
                              "editedValue": "2"
                            },
                            {
                              "field": "pageType",
                              "originalValue": "NormalPage",
                              "edited": false,
                              "editedValue": null
                            }
                          ]
                        }
                        """
        );

        JSONObject editedByMetacheck = metakat.getJSONArray("elements").getJSONObject(0).getJSONObject("editedByMetacheck");
        assertTrue(editedByMetacheck.has("pageIndex"));
        assertTrue(editedByMetacheck.isNull("pageIndex"));
        assertTrue(editedByMetacheck.has("pageNumber"));
        assertEquals("2", editedByMetacheck.getString("pageNumber"));
        assertEquals("TitlePage", editedByMetacheck.getString("pageType"));
    }

    @Test
    void replaceMetadataRejectsEmptyEditedValue() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageNumber": ["1", 0.82]
                    }
                  ]
                }
                """);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333",
                """
                        {
                          "elementsInfoResponse": [
                            {
                              "field": "pageNumber",
                              "edited": true,
                              "editedValue": ""
                            }
                          ]
                        }
                        """
        ));

        assertTrue(ex.getMessage().contains("non-empty"));
    }

    @Test
    void replaceMetadataValidatesPageTypeAndSideEditedValuesAgainstMetakatSchema() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageType": ["NormalPage", 0.76],
                      "side": ["single_page", 0.88]
                    }
                  ]
                }
                """);

        new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333",
                """
                        {
                          "elementsInfoResponse": [
                            {
                              "field": "pageType",
                              "editedValue": "TitlePage"
                            },
                            {
                              "field": "side",
                              "editedValue": "left"
                            }
                          ]
                        }
                        """
        );

        JSONObject editedByMetacheck = metakat.getJSONArray("elements").getJSONObject(0).getJSONObject("editedByMetacheck");
        assertEquals("TitlePage", editedByMetacheck.getString("pageType"));
        assertEquals("left", editedByMetacheck.getString("side"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333",
                """
                        {
                          "elementsInfoResponse": [
                            {
                              "field": "pageType",
                              "editedValue": "InvalidPageType"
                            }
                          ]
                        }
                        """
        ));
        assertTrue(ex.getMessage().contains("pageType"));
    }

    @Test
    void replaceMetadataCreatesRepresentativePageOverrideMissingFromMetakat() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "pageIndex": 1
                    }
                  ]
                }
                """);

        MetadataResponse original = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );
        assertElement(original, ElementInfoType.genre, null, false, null, null);

        new MetakatJsonParser(config()).replaceMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333",
                """
                        {
                          "elementsInfoResponse": [
                            {
                              "field": "genre",
                              "edited": true,
                              "editedValue": "reprePage"
                            }
                          ]
                        }
                        """
        );

        JSONObject edited = metakat.getJSONArray("elements").getJSONObject(0)
                .getJSONObject("editedByMetacheck");
        assertEquals("reprePage", edited.getString("genre"));

        MetadataResponse updated = new MetakatJsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );
        assertElement(updated, ElementInfoType.genre, null, true, "reprePage", null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                new MetakatJsonParser(config()).replaceMetadata(
                        metakat,
                        "33333333-3333-3333-3333-333333333333",
                        """
                                {
                                  "elementsInfoResponse": [
                                    {
                                      "field": "genre",
                                      "edited": true,
                                      "editedValue": "cover"
                                    }
                                  ]
                                }
                                """
                ));
        assertTrue(ex.getMessage().contains("genre"));
    }

    private static void assertElement(
            MetadataResponse metadata,
            ElementInfoType field,
            String originalValue,
            String percentage
    ) {
        assertElement(metadata, field, originalValue, false, null, percentage);
    }

    private static void assertElement(
            MetadataResponse metadata,
            ElementInfoType field,
            String originalValue,
            boolean edited,
            String editedValue,
            String percentage
    ) {
        boolean found = metadata.elementsInfoResponse.stream().anyMatch(element ->
                element.field == field
                        && java.util.Objects.equals(originalValue, element.originalValue)
                        && edited == element.edited
                        && java.util.Objects.equals(editedValue, element.editedValue)
                        && java.util.Objects.equals(percentage, element.percentage));
        assertEquals(true, found, "Missing metadata field: " + field);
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
