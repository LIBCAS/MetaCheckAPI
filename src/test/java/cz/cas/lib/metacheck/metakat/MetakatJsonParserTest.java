package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.metakat.MetakatJsonParser.ObjectInfo;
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

        List<ObjectInfo> objects = new MetakatJsonParser(config()).extractObjects(metakat);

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

        List<ObjectInfo> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(1, objects.size());
        assertEquals(0.0, objects.get(0).percentage);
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

        List<ObjectInfo> objects = new MetakatJsonParser(config()).extractObjects(metakat);

        assertEquals(2, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
    }

    private MetacheckConfiguration config() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.requiredPageElements=pageIndex,pageNumber,pageType,side\n");
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));
    }
}
