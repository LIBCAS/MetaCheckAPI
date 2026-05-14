package cz.cas.lib.metacheck.metakat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public class MetakatJsonParser {

    protected static final String RESULT_ZIP = "metakat-result.zip";
    public static final String RESULT_JSON = "metakat.json";

    public List<ObjectInfo> extractObjects(JSONObject metakat) {
        Map<String, ObjectInfo> result = new LinkedHashMap<>();
        collectObjects(metakat, result);
        return new ArrayList<>(result.values());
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
        result.putIfAbsent(uuid, new ObjectInfo(uuid, model));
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

        public ObjectInfo() {
        }

        public ObjectInfo(String uuid, String model) {
            this.uuid = uuid;
            this.model = model;
        }
    }
}
