package cz.cas.lib.metacheck.metakat;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipInputStream;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ModsEvidenceTest {
    private static String mods(String evidence, String action) {
        return """
                <mods xmlns="http://www.loc.gov/mods/v3" xmlns:p="https://github.com/DCGM/MetaKat/ns/provenance/1.0">
                  <extension type="metakatProvenance"><p:provenance><p:assertion>
                    <p:event id="detection" action="%s">%s</p:event>
                  </p:assertion></p:provenance></extension>
                </mods>
                """.formatted(action, evidence);
    }

    private JSONObject metakat() {
        return new JSONObject().put("elements", new JSONArray().put(new JSONObject()
                .put("id", "page").put("type", "page")
                .put("imageDim", new JSONObject().put("width", 1000).put("height", 2000))));
    }

    @Test
    void normalizesPixelAndPercentEvidenceAndKeepsPageOnlySources() {
        for (String xywh : java.util.List.of("pixel:100,400,200,600", "percent:10,20,20,30")) {
            var source = ModsEvidence.extract(metakat(), mods(
                    "<p:evidence page='urn:uuid:page' xywh='" + xywh + "'/>", "extract")).getFirst();
            assertEquals("detection", source.eventId());
            assertEquals("page", source.pageId());
            assertEquals(0.1, source.x(), 0.000001);
            assertEquals(0.2, source.y(), 0.000001);
            assertEquals(0.2, source.width(), 0.000001);
            assertEquals(0.3, source.height(), 0.000001);
        }
        var source = ModsEvidence.extract(metakat(), mods("<p:evidence page='uuid:page'/>", "classify")).getFirst();
        assertNull(source.x());
        assertNull(source.width());
        assertTrue(ModsEvidence.extract(metakat(), mods("<p:evidence page='page'/>", "annotate")).isEmpty());
        assertTrue(ModsEvidence.extract(metakat(), mods("<p:evidence page='missing'/>", "extract")).isEmpty());
    }

    @Test
    void resolvesDetectionMappingOnlyWithKnownCoordinateConventionAndDimensions() {
        JSONObject data = metakat()
                .put("bbox_coordinates", new JSONObject("{unit:px,origin:'top-left',format:xywh,reference:image}"))
                .put("detection_to_page_mapping", new JSONObject().put("detection", "page"))
                .put("detection_to_bbox", new JSONObject().put("detection", new JSONArray("[100,400,200,600]")));
        assertEquals(0.1, ModsEvidence.extract(data, mods("", "extract")).getFirst().x());
        data.getJSONObject("bbox_coordinates").put("format", "xyxy");
        assertNull(ModsEvidence.extract(data, mods("", "extract")).getFirst().x());
        for (String invalid : java.util.List.of("pixel:NaN,0,20,20", "pixel:-1,0,20,20", "pixel:0,0,0,20", "unknown:1,2,3,4")) {
            assertNull(ModsEvidence.extract(metakat(), mods("<p:evidence page='page' xywh='" + invalid + "'/>", "extract"))
                    .getFirst().x());
        }
    }

    @Test
    void exposesEvidenceFromRealMetakatZipThroughMetadataResponse() throws Exception {
        Map<String, String> files = new LinkedHashMap<>();
        try (var resource = getClass().getResourceAsStream("e6b80357-c265-42fb-9080-88f64098682f.zip");
                var zip = new ZipInputStream(resource)) {
            java.util.zip.ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                files.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        JSONObject data = new JSONObject(files.get("metakat.json"));
        for (Object item : data.getJSONArray("elements")) {
            JSONObject element = (JSONObject) item;
            element.put("mods", files.get("mods/" + element.getString("id") + ".xml"));
        }
        var metadata = new MetakatJsonParser(null).getMetadata(data, "58ffe866-d3c3-49bf-85a4-9cd786ea6759");
        var source = metadata.evidence.stream().filter(e -> e.eventId().equals("418b22d8-41d6-4609-8645-db30143704ce"))
                .findFirst().orElseThrow();
        assertEquals(metadata.uuid, source.pageId());
        assertTrue(source.x() > 0 && source.x() < 1);
        assertTrue(source.y() > 0.8 && source.y() < 1);
        assertTrue(metadata.evidence.stream().anyMatch(e -> e.x() == null));
    }
}
