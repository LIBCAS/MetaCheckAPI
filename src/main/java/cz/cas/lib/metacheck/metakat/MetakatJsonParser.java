package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public class MetakatJsonParser {

    protected static final String RESULT_ZIP = "metakat-result.zip";
    public static final String RESULT_JSON = "metakat.json";

    private final MetacheckConfiguration appConfig;

    public MetakatJsonParser(MetacheckConfiguration appConfig) {
        this.appConfig = appConfig;
    }

    public List<ObjectInfo> extractObjects(JSONObject metakat) {
        JSONArray elements = metakat.optJSONArray("elements");
        if (elements != null) {
            return extractElements(elements);
        }

        Map<String, ObjectInfo> result = new LinkedHashMap<>();
        collectObjects(metakat, result);
        return new ArrayList<>(result.values());
    }

    private List<ObjectInfo> extractElements(JSONArray elements) {
        Map<String, ObjectInfo> result = new LinkedHashMap<>();
        for (int i = 0; i < elements.length(); i++) {
            Object item = elements.get(i);
            if (item instanceof JSONObject element) {
                addElementInfo(element, result);
            }
        }
        return new ArrayList<>(result.values());
    }

    private void addElementInfo(JSONObject element, Map<String, ObjectInfo> result) {
        String uuid = normalizeUuid(element.optString("id", null));
        String model = element.optString("type", null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }

        double percentage = 0.0;

        switch (model) {
            case "article":
                percentage = countPercentage(element, appConfig.getRequiredArticleElements());
                break;
            case "chapter":
                percentage = countPercentage(element, appConfig.getRequiredChapterElements());
                break;
            case "issue":
                percentage = countPercentage(element, appConfig.getRequiredIssueElements());
                break;
            case "page":
                percentage = countPercentage(element, appConfig.getRequiredPageElements());
                break;
            case "supplement":
                percentage = countPercentage(element, appConfig.getRequiredSupplementElements());
                break;
            case "title":
                percentage = countPercentage(element, appConfig.getRequiredTitleElements());
                break;
            case "volume":
                percentage = countPercentage(element, appConfig.getRequiredVolumeElements());
                break;
            default:
                percentage = 0.0;
        }
        result.putIfAbsent(uuid, new ObjectInfo(uuid, model, percentage));
    }

    private double countPercentage(JSONObject element, List<String> keys) {
        Double result = null;
        for (String key : keys) {
            Object value = element.opt(key);
            if (!(value instanceof JSONArray array)) {
                return 0.0;
            }
            if (array.length() < 2 || array.isNull(1)) {
                return 0.0;
            }
            double percentage = array.optDouble(1, Double.NaN);
            if (Double.isNaN(percentage)) {
                return 0.0;
            }
            result = result == null ? percentage : Math.min(result, percentage);
        }
        return result == null ? 0.0 : result;
    }

    private static void collectObjects(Object value, Map<String, ObjectInfo> result) {
        if (value instanceof JSONObject jsonObject) {
            addObjectInfo(jsonObject, result);
            for (String key : jsonObject.keySet()) {
                collectObjects(jsonObject.get(key), result);
            }
        } else if (value instanceof JSONArray jsonArray) {
            for (int i = 0; i < jsonArray.length(); i++) {
                collectObjects(jsonArray.get(i), result);
            }
        }
    }

    private static void addObjectInfo(JSONObject jsonObject, Map<String, ObjectInfo> result) {
        String uuid = normalizeUuid(jsonObject.optString("uuid", null));
        if (uuid == null) {
            uuid = normalizeUuid(jsonObject.optString("pid", null));
        }
        String model = jsonObject.optString("model", null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }
        result.putIfAbsent(uuid, new ObjectInfo(uuid, model, 0.0));
    }

    private static String normalizeUuid(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.startsWith("uuid:")) {
            normalized = normalized.substring("uuid:".length());
        }
        return normalized.isBlank() ? null : normalized;
    }

    public static class ObjectInfo {
        public String uuid;
        public String model;
        public double percentage;

        public ObjectInfo() {
        }

        public ObjectInfo(String uuid, String model, double percentage) {
            this.uuid = uuid;
            this.model = model;
            this.percentage = percentage;
        }
    }
}
