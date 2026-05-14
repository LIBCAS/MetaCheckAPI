package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.json.JsonParser;
import cz.cas.lib.metacheck.server.rest.ObjectResource;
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
                      "side": ["single_page", 0.88]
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

        List<ObjectResource.ObjectInfoResponse> objects = new JsonParser(config()).extractObjects(metakat);

        assertEquals(3, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
        assertEquals("33333333-3333-3333-3333-333333333333", objects.get(2).uuid);
        assertEquals("page", objects.get(2).model);
        assertEquals(0.76, objects.get(2).percentage);
    }

    @Test
    void extractObjectsUsesZeroPercentageForPageWithMissingPageFieldValue() throws Exception {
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

        List<ObjectResource.ObjectInfoResponse> objects = new JsonParser(config()).extractObjects(metakat);

        assertEquals(1, objects.size());
        assertEquals(0.0, objects.get(0).percentage);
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

        List<ObjectResource.ObjectInfoResponse> objects = new JsonParser(config()).extractObjects(metakat);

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

        List<ObjectResource.ObjectInfoResponse> objects = new JsonParser(config()).extractObjects(metakat);

        assertEquals(2, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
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

        ObjectResource.MetadataResponse metadata = new JsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );

        assertEquals("33333333-3333-3333-3333-333333333333", metadata.uuid);
        assertEquals("page", metadata.model);
        assertEquals(4, metadata.elementsInfoResponse.size());
        assertElement(metadata, ObjectResource.ElementInfoType.pageIndex, "1", null);
        assertElement(metadata, ObjectResource.ElementInfoType.pageNumber, "1", "0.82");
        assertElement(metadata, ObjectResource.ElementInfoType.pageType, "NormalPage", "0.76");
        assertElement(metadata, ObjectResource.ElementInfoType.side, null, null);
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

        String filename = new JsonParser(config()).getImageFilename(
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

        ObjectResource.MetadataResponse metadata = new JsonParser(config()).getMetadata(
                metakat,
                "22222222-2222-2222-2222-222222222222"
        );

        assertEquals("volume", metadata.model);
        assertElement(metadata, ObjectResource.ElementInfoType.author, "Author A", "0.91");
        assertElement(metadata, ObjectResource.ElementInfoType.author, "Author B", "0.86");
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

        ObjectResource.MetadataResponse metadata = new JsonParser(config()).getMetadata(
                metakat,
                "44444444-4444-4444-4444-444444444444"
        );

        assertElement(metadata, ObjectResource.ElementInfoType.abstrakt, "Summary", "0.71");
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

        ObjectResource.MetadataResponse metadata = new JsonParser(config()).getMetadata(
                metakat,
                "33333333-3333-3333-3333-333333333333"
        );

        assertElement(metadata, ObjectResource.ElementInfoType.pageNumber, "1", "2", "0.82");
        assertElement(metadata, ObjectResource.ElementInfoType.side, "single_page", null, "0.88");
        assertElement(metadata, ObjectResource.ElementInfoType.pageType, "NormalPage", null, "0.76");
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

        boolean replaced = new JsonParser(config()).replaceMetadata(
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
        assertEquals("Edited Author A", editedByMetacheck.getJSONArray("author").getString(0));
        assertEquals("Edited Author B", editedByMetacheck.getJSONArray("author").getString(1));
    }

    @Test
    void replaceMetadataSkipsNullEditedValuesButWritesEmptyValues() throws Exception {
        JSONObject metakat = new JSONObject("""
                {
                  "elements": [
                    {
                      "type": "page",
                      "id": "33333333-3333-3333-3333-333333333333",
                      "batch_id": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                      "batch_index": 0,
                      "pageIndex": 1,
                      "pageNumber": ["1", 0.82, "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa"]
                    }
                  ]
                }
                """);

        new JsonParser(config()).replaceMetadata(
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
                              "editedValue": null
                            },
                            {
                              "field": "pageNumber",
                              "originalValue": "1",
                              "editedValue": ""
                            }
                          ]
                        }
                        """
        );

        JSONObject editedByMetacheck = metakat.getJSONArray("elements").getJSONObject(0).getJSONObject("editedByMetacheck");
        assertFalse(editedByMetacheck.has("pageIndex"));
        assertTrue(editedByMetacheck.has("pageNumber"));
        assertEquals("", editedByMetacheck.getString("pageNumber"));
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

        new JsonParser(config()).replaceMetadata(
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

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> new JsonParser(config()).replaceMetadata(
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

    private static void assertElement(
            ObjectResource.MetadataResponse metadata,
            ObjectResource.ElementInfoType field,
            String originalValue,
            String percentage
    ) {
        assertElement(metadata, field, originalValue, null, percentage);
    }

    private static void assertElement(
            ObjectResource.MetadataResponse metadata,
            ObjectResource.ElementInfoType field,
            String originalValue,
            String editedValue,
            String percentage
    ) {
        boolean found = metadata.elementsInfoResponse.stream().anyMatch(element ->
                element.field == field
                        && java.util.Objects.equals(originalValue, element.originalValue)
                        && java.util.Objects.equals(editedValue, element.editedValue)
                        && java.util.Objects.equals(percentage, element.percentage));
        assertEquals(true, found, "Missing metadata field: " + field);
    }

    private MetacheckConfiguration config() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.requiredPageElements=pageIndex,pageNumber,pageType,side\n");
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));
    }
}
