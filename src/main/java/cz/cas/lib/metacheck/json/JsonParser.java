package cz.cas.lib.metacheck.json;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.server.rest.ObjectResource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

public class JsonParser {

    public static final String RESULT_ZIP = "metakat-result.zip";
    public static final String RESULT_JSON = "metakat.json";
    private static final String METAKAT_JSON_SCHEMA = "cz/cas/lib/metacheck/metakat/metakat_jsonschema.json";
    private static final Map<String, Set<String>> METAKAT_ENUM_VALUES = loadMetakatEnumValues();

    private final MetacheckConfiguration appConfig;

    public JsonParser(MetacheckConfiguration appConfig) {
        this.appConfig = appConfig;
    }

    public List<ObjectResource.ObjectInfoResponse> extractObjects(JSONObject metakat) {
        JSONArray elements = metakat.optJSONArray("elements");
        if (elements != null) {
            return extractElements(elements);
        }

        Map<String, ObjectResource.ObjectInfoResponse> result = new LinkedHashMap<>();
        collectObjects(metakat, result);
        return new ArrayList<>(result.values());
    }

    public ObjectResource.MetadataResponse getMetadata(JSONObject metakat, String uuid) {
        JSONObject element = findElement(metakat, uuid);
        if (element == null) {
            return null;
        }

        String normalizedUuid = normalizeUuid(element.optString("id", null));
        String model = element.optString("type", null);
        if (normalizedUuid == null || model == null || model.isBlank()) {
            return null;
        }

        List<ObjectResource.ElementInfoResponse> metadata = new ArrayList<>();
        JSONObject editedByMetacheck = element.optJSONObject("editedByMetacheck");
        for (String field : allElementsForModel(model)) {
            addMetadataField(metadata, field, element.opt(field), editedByMetacheck);
        }
        return new ObjectResource.MetadataResponse(normalizedUuid, model, metadata);
    }

    public String getImageFilename(JSONObject metakat, String uuid) {
        JSONObject pageToImageMapping = metakat.optJSONObject("page_to_image_mapping");
        if (pageToImageMapping == null) {
            return null;
        }

        String imageFilename = pageToImageMapping.optString(uuid, null);
        return imageFilename == null || imageFilename.isBlank() ? null : imageFilename;
    }

    public boolean replaceMetadata(JSONObject metakat, String uuid, String json) {
        JSONObject element = findElement(metakat, uuid);
        if (element == null) {
            return false;
        }

        JSONObject metadata = new JSONObject(json);
        JSONArray elementsInfoResponse = metadata.optJSONArray("elementsInfoResponse");
        if (elementsInfoResponse == null) {
            return true;
        }

        JSONObject editedByMetacheck = element.optJSONObject("editedByMetacheck");
        if (editedByMetacheck == null) {
            editedByMetacheck = new JSONObject();
            element.put("editedByMetacheck", editedByMetacheck);
        }

        Map<String, List<Object>> editedValues = new LinkedHashMap<>();
        for (int i = 0; i < elementsInfoResponse.length(); i++) {
            Object item = elementsInfoResponse.get(i);
            if (item instanceof JSONObject elementInfo && elementInfo.has("editedValue")) {
                String field = responseFieldToJsonField(elementInfo.optString("field", null));
                Object editedValue = elementInfo.opt("editedValue");
                if (field != null && editedValue != null && editedValue != JSONObject.NULL) {
                    editedValues.computeIfAbsent(field, ignored -> new ArrayList<>())
                            .add(editedValue);
                }
            }
        }

        for (Map.Entry<String, List<Object>> entry : editedValues.entrySet()) {
            String field = entry.getKey();
            List<Object> values = entry.getValue();
            if (values.size() == 1 && !containsMetadataValues(element.optJSONArray(field))) {
                editedByMetacheck.put(field, editedValueForJson(field, values.get(0)));
            } else {
                JSONArray array = new JSONArray();
                for (Object value : values) {
                    array.put(editedValueForJson(field, value));
                }
                editedByMetacheck.put(field, array);
            }
        }
        return true;
    }

    private JSONObject findElement(JSONObject metakat, String uuid) {
        String normalizedUuid = normalizeUuid(uuid);
        if (normalizedUuid == null) {
            return null;
        }

        JSONArray elements = metakat.optJSONArray("elements");
        if (elements == null) {
            return null;
        }
        for (int i = 0; i < elements.length(); i++) {
            Object item = elements.get(i);
            if (item instanceof JSONObject element
                    && normalizedUuid.equals(normalizeUuid(element.optString("id", null)))) {
                return element;
            }
        }
        return null;
    }

    private List<String> allElementsForModel(String model) {
        return switch (model) {
            case "article" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_ARTICLE_DEFAULT);
            case "chapter" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_CHAPTER_DEFAULT);
            case "issue" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_ISSUE_DEFAULT);
            case "page" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_PAGE_DEFAULT);
            case "supplement" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_SUPPLEMENT_DEFAULT);
            case "title" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_TITLE_DEFAULT);
            case "volume" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_VOLUME_DEFAULT);
            default -> List.of();
        };
    }

    private static void addMetadataField(
            List<ObjectResource.ElementInfoResponse> metadata,
            String field,
            Object value,
            JSONObject editedByMetacheck
    ) {
        Object editedValue = editedByMetacheck == null ? null : editedByMetacheck.opt(field);
        if (value instanceof JSONArray array && containsMetadataValues(array)) {
            for (int i = 0; i < array.length(); i++) {
                Object item = array.get(i);
                if (item instanceof JSONArray itemArray) {
                    Object itemEditedValue = editedValueAt(editedValue, i);
                    metadata.add(createElementInfo(field, itemArray, itemEditedValue));
                }
            }
            return;
        }

        if (value instanceof JSONArray array) {
            metadata.add(createElementInfo(field, array, editedValue));
            return;
        }

        metadata.add(createElementInfo(field, value, editedValue));
    }

    private static boolean containsMetadataValues(JSONArray array) {
        if (array == null) {
            return false;
        }
        for (int i = 0; i < array.length(); i++) {
            if (array.get(i) instanceof JSONArray) {
                return true;
            }
        }
        return false;
    }

    private static Object editedValueAt(Object editedValue, int index) {
        if (editedValue instanceof JSONArray array && index < array.length()) {
            Object value = array.get(index);
            return value == JSONObject.NULL ? null : value;
        }
        return editedValue;
    }

    private static Object editedValueForJson(String field, Object value) {
        if (value == null || value == JSONObject.NULL) {
            return JSONObject.NULL;
        }
        String stringValue = String.valueOf(value);
        validateEditedEnumValue(field, stringValue);
        if (isIntegerField(field)) {
            try {
                return Integer.parseInt(stringValue);
            } catch (NumberFormatException ex) {
                return stringValue;
            }
        }
        return stringValue;
    }

    private static boolean isIntegerField(String field) {
        return "pageIndex".equals(field) || "pageIndexStart".equals(field) || "pageIndexEnd".equals(field);
    }

    private static void validateEditedEnumValue(String field, String value) {
        if (value.isEmpty()) {
            return;
        }
        Set<String> allowedValues = switch (field) {
            case "pageType" -> METAKAT_ENUM_VALUES.get("PageType");
            case "side" -> METAKAT_ENUM_VALUES.get("PageSideType");
            default -> null;
        };
        if (allowedValues != null && !allowedValues.contains(value)) {
            throw new IllegalArgumentException("Invalid value for " + field + ": " + value);
        }
    }

    private static Map<String, Set<String>> loadMetakatEnumValues() {
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(METAKAT_JSON_SCHEMA)) {
            if (stream == null) {
                throw new IllegalStateException("Resource not found: " + METAKAT_JSON_SCHEMA);
            }
            JSONObject schema = new JSONObject(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            JSONObject defs = schema.getJSONObject("$defs");
            return Map.of(
                    "PageType", enumValues(defs.getJSONObject("PageType")),
                    "PageSideType", enumValues(defs.getJSONObject("PageSideType"))
            );
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot read resource: " + METAKAT_JSON_SCHEMA, ex);
        }
    }

    private static Set<String> enumValues(JSONObject definition) {
        Set<String> values = new HashSet<>();
        JSONArray array = definition.getJSONArray("enum");
        for (int i = 0; i < array.length(); i++) {
            values.add(array.getString(i));
        }
        return values;
    }

    private static ObjectResource.ElementInfoResponse createElementInfo(String field, JSONArray value, Object editedValue) {
        ObjectResource.ElementInfoResponse response = createElementInfo(field);
        if (value.length() > 0 && !value.isNull(0)) {
            response.originalValue = String.valueOf(value.get(0));
        }
        if (value.length() > 1 && !value.isNull(1)) {
            response.percentage = String.valueOf(value.get(1));
        }
        response.editedValue = stringValue(editedValue);
        return response;
    }

    private static ObjectResource.ElementInfoResponse createElementInfo(String field, Object value, Object editedValue) {
        ObjectResource.ElementInfoResponse response = createElementInfo(field);
        if (value != null && value != JSONObject.NULL) {
            response.originalValue = String.valueOf(value);
        }
        response.editedValue = stringValue(editedValue);
        return response;
    }

    private static String stringValue(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return null;
        }
        return String.valueOf(value);
    }

    private static ObjectResource.ElementInfoResponse createElementInfo(String field) {
        ObjectResource.ElementInfoResponse response = new ObjectResource.ElementInfoResponse();
        response.field = ObjectResource.ElementInfoType.valueOf("abstract".equals(field) ? "abstrakt" : field);
        return response;
    }

    private static String responseFieldToJsonField(String field) {
        if (field == null || field.isBlank()) {
            return null;
        }
        return "abstrakt".equals(field) ? "abstract" : field;
    }

    private List<ObjectResource.ObjectInfoResponse> extractElements(JSONArray elements) {
        Map<String, ObjectResource.ObjectInfoResponse> result = new LinkedHashMap<>();
        for (int i = 0; i < elements.length(); i++) {
            Object item = elements.get(i);
            if (item instanceof JSONObject element) {
                addElementInfo(element, result);
            }
        }
        return new ArrayList<>(result.values());
    }

    private void addElementInfo(JSONObject element, Map<String, ObjectResource.ObjectInfoResponse> result) {
        String uuid = normalizeUuid(element.optString("id", null));
        String model = element.optString("type", null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }

        double percentage = 0.0;

        percentage = switch (model) {
            case "article" -> countPercentage(element, appConfig.getElementsArticle());
            case "chapter" -> countPercentage(element, appConfig.getElementsChapter());
            case "issue" -> countPercentage(element, appConfig.getElementsIssue());
            case "page" -> countPercentage(element, appConfig.getElementsPage());
            case "supplement" -> countPercentage(element, appConfig.getElementsSupplement());
            case "title" -> countPercentage(element, appConfig.getElementsTitle());
            case "volume" -> countPercentage(element, appConfig.getElementsVolume());
            default -> 0.0;
        };
        result.putIfAbsent(uuid, new ObjectResource.ObjectInfoResponse(uuid, model, percentage));
    }

    private double countPercentage(JSONObject element, List<String> keys) {
        Double result = null;
        JSONObject editedByMetacheck = element.optJSONObject("editedByMetacheck");
        for (String key : keys) {
            if (hasEditedValue(editedByMetacheck, key)) {
                result = result == null ? 1.0 : Math.min(result, 1.0);
                continue;
            }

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

    private static boolean hasEditedValue(JSONObject editedByMetacheck, String key) {
        return editedByMetacheck != null && editedByMetacheck.has(key) && !editedByMetacheck.isNull(key);
    }

    private static void collectObjects(Object value, Map<String, ObjectResource.ObjectInfoResponse> result) {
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

    private static void addObjectInfo(JSONObject jsonObject, Map<String, ObjectResource.ObjectInfoResponse> result) {
        String uuid = normalizeUuid(jsonObject.optString("uuid", null));
        if (uuid == null) {
            uuid = normalizeUuid(jsonObject.optString("pid", null));
        }
        String model = jsonObject.optString("model", null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }
        result.putIfAbsent(uuid, new ObjectResource.ObjectInfoResponse(uuid, model, 0.0));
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
}
