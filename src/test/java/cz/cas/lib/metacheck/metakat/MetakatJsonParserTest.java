package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cz.cas.lib.metacheck.metakat.MetakatJsonParser.ObjectInfo;
import java.util.List;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class MetakatJsonParserTest {

    @Test
    void extractObjectsReturnsUuidAndModelOnly() {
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

        List<ObjectInfo> objects = new MetakatJsonParser().extractObjects(metakat);

        assertEquals(2, objects.size());
        assertEquals("11111111-1111-1111-1111-111111111111", objects.get(0).uuid);
        assertEquals("title", objects.get(0).model);
        assertEquals("22222222-2222-2222-2222-222222222222", objects.get(1).uuid);
        assertEquals("volume", objects.get(1).model);
    }
}
