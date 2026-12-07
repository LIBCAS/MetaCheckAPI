package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.server.rest.dto.SourceEvidenceResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Element;

/** Resolves AI event evidence without guessing coordinate units or a source page. */
final class ModsEvidence {
    private static final String NS = "https://github.com/DCGM/MetaKat/ns/provenance/1.0";

    private ModsEvidence() {
    }

    static List<SourceEvidenceResponse> extract(JSONObject metakat, String mods) {
        if (mods == null || mods.isBlank()) {
            return List.of();
        }
        Map<String, JSONObject> pages = new LinkedHashMap<>();
        JSONArray elements = metakat.optJSONArray("elements");
        if (elements != null) {
            for (Object item : elements) {
                if (item instanceof JSONObject page && "page".equals(page.optString("type"))) {
                    pages.put(normalize(page.optString("id")), page);
                }
            }
        }
        List<SourceEvidenceResponse> result = new ArrayList<>();
        try {
            var events = ModsProvenance.parse(mods).getElementsByTagNameNS(NS, "event");
            for (int i = 0; i < events.getLength(); i++) {
                Element event = (Element) events.item(i);
                String action = event.getAttribute("action");
                String eventId = event.getAttribute("id");
                if ((!"extract".equals(action) && !"classify".equals(action)) || eventId.isBlank()) {
                    continue;
                }
                var evidence = event.getElementsByTagNameNS(NS, "evidence");
                boolean resolved = false;
                for (int j = 0; j < evidence.getLength(); j++) {
                    Element source = (Element) evidence.item(j);
                    String pageId = normalize(source.getAttribute("page"));
                    JSONObject page = pages.get(pageId);
                    if (page == null) {
                        continue;
                    }
                    double[] box = xmlBox(source.getAttribute("xywh"), page);
                    if (box == null) {
                        box = mappedBox(metakat, eventId, pageId, page);
                    }
                    result.add(response(eventId, pageId, box));
                    resolved = true;
                }
                if (!resolved) {
                    JSONObject mapping = metakat.optJSONObject("detection_to_page_mapping");
                    String pageId = mapping == null ? "" : normalize(mapping.optString(eventId));
                    JSONObject page = pages.get(pageId);
                    if (page != null) {
                        result.add(response(eventId, pageId, mappedBox(metakat, eventId, pageId, page)));
                    }
                }
            }
        } catch (Exception ex) {
            // Legacy or invalid MODS must remain readable; never return a guessed location.
            return List.of();
        }
        return result;
    }

    private static SourceEvidenceResponse response(String event, String page, double[] box) {
        return box == null ? new SourceEvidenceResponse(event, page, null, null, null, null)
                : new SourceEvidenceResponse(event, page, box[0], box[1], box[2], box[3]);
    }

    private static double[] xmlBox(String xywh, JSONObject page) {
        String[] parts = xywh.split(":", 2);
        if (parts.length != 2 || (!"pixel".equals(parts[0]) && !"percent".equals(parts[0]))) {
            return null;
        }
        String[] values = parts[1].split(",", -1);
        if (values.length != 4) {
            return null;
        }
        try {
            double[] box = new double[4];
            for (int i = 0; i < 4; i++) {
                box[i] = Double.parseDouble(values[i].trim());
            }
            return normalized(box, page, "percent".equals(parts[0]));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static double[] mappedBox(JSONObject metakat, String eventId, String pageId, JSONObject page) {
        JSONObject coordinates = metakat.optJSONObject("bbox_coordinates");
        JSONObject mapping = metakat.optJSONObject("detection_to_page_mapping");
        JSONObject boxes = metakat.optJSONObject("detection_to_bbox");
        if (coordinates == null || mapping == null || boxes == null
                || !pageId.equals(normalize(mapping.optString(eventId)))
                || !"px".equals(coordinates.optString("unit"))
                || !"top-left".equals(coordinates.optString("origin"))
                || !"xywh".equals(coordinates.optString("format"))
                || !"image".equals(coordinates.optString("reference"))) {
            return null;
        }
        JSONArray values = boxes.optJSONArray(eventId);
        if (values == null || values.length() != 4) {
            return null;
        }
        return normalized(new double[]{values.optDouble(0, Double.NaN), values.optDouble(1, Double.NaN),
                values.optDouble(2, Double.NaN), values.optDouble(3, Double.NaN)}, page, false);
    }

    private static double[] normalized(double[] box, JSONObject page, boolean percent) {
        JSONObject dimensions = page.optJSONObject("imageDim");
        double width = percent ? 100 : dimensions == null ? Double.NaN : dimensions.optDouble("width", Double.NaN);
        double height = percent ? 100 : dimensions == null ? Double.NaN : dimensions.optDouble("height", Double.NaN);
        if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0 || height <= 0) {
            return null;
        }
        for (double value : box) {
            if (!Double.isFinite(value)) {
                return null;
            }
        }
        if (box[0] < 0 || box[1] < 0 || box[2] <= 0 || box[3] <= 0
                || box[0] >= width || box[1] >= height) {
            return null;
        }
        return new double[]{box[0] / width, box[1] / height,
                Math.min(box[2], width - box[0]) / width, Math.min(box[3], height - box[1]) / height};
    }

    private static String normalize(String id) {
        return id.trim().replaceFirst("^(urn:uuid:|uuid:)", "");
    }
}
