package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.server.rest.dto.ElementInfoResponse;
import cz.cas.lib.metacheck.server.rest.dto.ElementInfoType;
import cz.cas.lib.metacheck.server.rest.dto.MetadataResponse;
import cz.cas.lib.metacheck.server.rest.dto.ObjectElementInfoResponse;
import cz.cas.lib.metacheck.server.rest.dto.ObjectInfoResponse;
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

public class MetakatJsonParser {

    public static final String RESULT_ZIP = "metakat-result.zip";
    public static final String RESULT_JSON = "metakat.json";
    public static final String EDITED_RESULT_JSON = "metakat_edited.json";
    public static final String FIELD_ELEMENTS_INFO_RESPONSE = "elementsInfoResponse";
    public static final String FIELD_METADATA_FIELD = "field";
    public static final String FIELD_METADATA_EDITED = "edited";
    public static final String FIELD_METADATA_EDITED_VALUE = "editedValue";
    private static final String FIELD_ELEMENTS = "elements";
    private static final String FIELD_ELEMENT_ID = "id";
    private static final String FIELD_ELEMENT_TYPE = "type";
    private static final String FIELD_UUID_RESPONSE = "uuid";
    private static final String FIELD_EDITED_BY_METACHECK = "editedByMetacheck";
    private static final String FIELD_PAGE_TO_IMAGE_MAPPING = "page_to_image_mapping";
    private static final String FIELD_ABSTRACT_JSON = "abstract";
    private static final String FIELD_ABSTRACT_RESPONSE = "abstrakt";
    private static final String FIELD_PAGE_INDEX = "pageIndex";
    private static final String FIELD_PAGE_INDEX_START = "pageIndexStart";
    private static final String FIELD_PAGE_INDEX_END = "pageIndexEnd";
    private static final String FIELD_PAGE_TYPE = "pageType";
    private static final String FIELD_SIDE = "side";
    private static final String FIELD_GENRE = "genre";
    private static final Set<String> GENRE_VALUES = Set.of("page", "reprePage");
    private static final String DEF_PAGE_TYPE = "PageType";
    private static final String DEF_PAGE_SIDE_TYPE = "PageSideType";
    private static final String METAKAT_JSON_SCHEMA = "cz/cas/lib/metacheck/metakat/metakat_jsonschema.json";
    private static final double GENERATED_PERCENTAGE = 1.5;
    private static final double EDITED_PERCENTAGE = 2.0;
    private static final Map<String, Set<String>> METAKAT_ENUM_VALUES = loadMetakatEnumValues();

    private final MetacheckConfiguration appConfig;

    public MetakatJsonParser(MetacheckConfiguration appConfig) {
        this.appConfig = appConfig;
    }

    public static Map<String, List<String>> getMetakatEnumValues() {
        Map<String, List<String>> values = new LinkedHashMap<>();
        values.put(FIELD_PAGE_TYPE, sortedValues(METAKAT_ENUM_VALUES.get(DEF_PAGE_TYPE)));
        values.put(FIELD_SIDE, sortedValues(METAKAT_ENUM_VALUES.get(DEF_PAGE_SIDE_TYPE)));
        values.put(FIELD_GENRE, sortedValues(GENRE_VALUES));
        return values;
    }

    public List<ObjectInfoResponse> extractObjects(JSONObject metakat) {
        JSONArray elements = metakat.optJSONArray(FIELD_ELEMENTS);
        if (elements != null) {
            return extractElements(elements);
        }

        Map<String, ObjectInfoResponse> result = new LinkedHashMap<>();
        collectObjects(metakat, result);
        return new ArrayList<>(result.values());
    }

    public MetadataResponse getMetadata(JSONObject metakat, String uuid) {
        JSONObject element = findElement(metakat, uuid);
        if (element == null) {
            return null;
        }

        String normalizedUuid = normalizeUuid(element.optString(FIELD_ELEMENT_ID, null));
        String model = element.optString(FIELD_ELEMENT_TYPE, null);
        if (normalizedUuid == null || model == null || model.isBlank()) {
            return null;
        }

        List<ElementInfoResponse> metadata = new ArrayList<>();
        JSONObject editedByMetacheck = element.optJSONObject(FIELD_EDITED_BY_METACHECK);
        addMetadataField(metadata, FIELD_ELEMENT_ID, element.opt(FIELD_ELEMENT_ID), editedByMetacheck);
        for (String field : allElementsForModel(model)) {
            addMetadataField(metadata, field, element.opt(field), editedByMetacheck);
        }
        return new MetadataResponse(normalizedUuid, model, metadata);
    }

    public String getImageFilename(JSONObject metakat, String uuid) {
        JSONObject pageToImageMapping = metakat.optJSONObject(FIELD_PAGE_TO_IMAGE_MAPPING);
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
        JSONArray elementsInfoResponse = metadata.optJSONArray(FIELD_ELEMENTS_INFO_RESPONSE);
        if (elementsInfoResponse == null) {
            return true;
        }

        JSONObject editedByMetacheck = element.optJSONObject(FIELD_EDITED_BY_METACHECK);
        if (editedByMetacheck == null) {
            editedByMetacheck = new JSONObject();
            element.put(FIELD_EDITED_BY_METACHECK, editedByMetacheck);
        }

        Map<String, List<MetadataEdit>> edits = new LinkedHashMap<>();
        for (int i = 0; i < elementsInfoResponse.length(); i++) {
            Object item = elementsInfoResponse.get(i);
            if (item instanceof JSONObject elementInfo) {
                String field = responseFieldToJsonField(elementInfo.optString(FIELD_METADATA_FIELD, null));
                if (field != null) {
                    boolean edited = isEditedRequest(elementInfo);
                    boolean hasEditedValue = elementInfo.has(FIELD_METADATA_EDITED_VALUE);
                    Object editedValue = hasEditedValue
                            ? elementInfo.get(FIELD_METADATA_EDITED_VALUE)
                            : JSONObject.NULL;
                    validateEditedRequestValue(edited, hasEditedValue, editedValue);
                    Object originalValue = elementInfo.has("originalValue")
                            ? elementInfo.get("originalValue")
                            : JSONObject.NULL;
                    edits.computeIfAbsent(field, ignored -> new ArrayList<>())
                            .add(new MetadataEdit(edited, editedValue, originalValue));
                }
            }
        }

        for (Map.Entry<String, List<MetadataEdit>> entry : edits.entrySet()) {
            String field = entry.getKey();
            List<MetadataEdit> fieldEdits = entry.getValue();
            if (fieldEdits.stream().noneMatch(MetadataEdit::edited)) {
                continue;
            } else if (fieldEdits.size() == 1 && !containsMetadataValues(element.optJSONArray(field))) {
                editedByMetacheck.put(field, editedValueForJson(field, fieldEdits.get(0).value()));
            } else {
                JSONArray array = new JSONArray();
                for (MetadataEdit edit : fieldEdits) {
                    Object value = edit.edited() ? edit.value() : edit.originalValue();
                    array.put(editedValueForJson(field, value));
                }
                editedByMetacheck.put(field, array);
            }
        }
        return true;
    }

    private static boolean isEditedRequest(JSONObject elementInfo) {
        if (elementInfo.has(FIELD_METADATA_EDITED)) {
            return elementInfo.optBoolean(FIELD_METADATA_EDITED, false);
        }
        return elementInfo.has(FIELD_METADATA_EDITED_VALUE) && !elementInfo.isNull(FIELD_METADATA_EDITED_VALUE);
    }

    private static void validateEditedRequestValue(boolean edited, boolean hasValue, Object value) {
        if (edited && !hasValue) {
            throw new IllegalArgumentException("Edited value is required when edited is true.");
        }
        if (edited && "".equals(value)) {
            throw new IllegalArgumentException("Edited value must be null or a non-empty string.");
        }
    }

    private JSONObject findElement(JSONObject metakat, String uuid) {
        String normalizedUuid = normalizeUuid(uuid);
        if (normalizedUuid == null) {
            return null;
        }

        JSONArray elements = metakat.optJSONArray(FIELD_ELEMENTS);
        if (elements == null) {
            return null;
        }
        for (int i = 0; i < elements.length(); i++) {
            Object item = elements.get(i);
            if (item instanceof JSONObject element
                    && normalizedUuid.equals(normalizeUuid(element.optString(FIELD_ELEMENT_ID, null)))) {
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
            case "page" -> withAdditionalField(
                    appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_PAGE_DEFAULT),
                    FIELD_GENRE
            );
            case "supplement" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_SUPPLEMENT_DEFAULT);
            case "title" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_TITLE_DEFAULT);
            case "volume" -> appConfig.getValuesAsList(MetacheckConfiguration.PROPERTY_ELEMENTS_VOLUME_DEFAULT);
            default -> List.of();
        };
    }

    private static List<String> withAdditionalField(List<String> fields, String field) {
        if (fields.contains(field)) {
            return fields;
        }
        List<String> result = new ArrayList<>(fields);
        result.add(field);
        return result;
    }

    private static void addMetadataField(
            List<ElementInfoResponse> metadata,
            String field,
            Object value,
            JSONObject editedByMetacheck
    ) {
        boolean fieldEdited = hasEditedValue(editedByMetacheck, field);
        Object editedValue = fieldEdited ? editedByMetacheck.get(field) : null;
        if (value instanceof JSONArray array && containsMetadataValues(array)) {
            for (int i = 0; i < array.length(); i++) {
                Object item = array.get(i);
                if (item instanceof JSONArray itemArray) {
                    Object itemEditedValue = editedValueAt(editedValue, i);
                    boolean itemEdited = fieldEdited && editedValueExistsAt(editedValue, i);
                    metadata.add(createElementInfo(field, itemArray, itemEditedValue, itemEdited));
                }
            }
            return;
        }

        if (value instanceof JSONArray array) {
            metadata.add(createElementInfo(field, array, editedValue, fieldEdited));
            return;
        }

        metadata.add(createElementInfo(field, value, editedValue, fieldEdited));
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
            return array.get(index);
        }
        return editedValue;
    }

    private static boolean editedValueExistsAt(Object editedValue, int index) {
        return !(editedValue instanceof JSONArray array) || index < array.length();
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
        return FIELD_PAGE_INDEX.equals(field) || FIELD_PAGE_INDEX_START.equals(field) || FIELD_PAGE_INDEX_END.equals(field);
    }

    private static void validateEditedEnumValue(String field, String value) {
        Set<String> allowedValues = switch (field) {
            case FIELD_PAGE_TYPE -> METAKAT_ENUM_VALUES.get(DEF_PAGE_TYPE);
            case FIELD_SIDE -> METAKAT_ENUM_VALUES.get(DEF_PAGE_SIDE_TYPE);
            case FIELD_GENRE -> GENRE_VALUES;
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
                    DEF_PAGE_TYPE, enumValues(defs.getJSONObject(DEF_PAGE_TYPE)),
                    DEF_PAGE_SIDE_TYPE, enumValues(defs.getJSONObject(DEF_PAGE_SIDE_TYPE))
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

    private static List<String> sortedValues(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream().sorted().toList();
    }

    private static ElementInfoResponse createElementInfo(String field, JSONArray value, Object editedValue, boolean edited) {
        ElementInfoResponse response = createElementInfo(field);
        if (value.length() > 0 && !value.isNull(0)) {
            response.originalValue = String.valueOf(value.get(0));
        }
        if (value.length() > 1 && !value.isNull(1)) {
            response.percentage = String.valueOf(value.get(1));
        }
        response.edited = edited;
        response.editedValue = stringValue(editedValue);
        return response;
    }

    private static ElementInfoResponse createElementInfo(String field, Object value, Object editedValue, boolean edited) {
        ElementInfoResponse response = createElementInfo(field);
        if (value != null && value != JSONObject.NULL) {
            response.originalValue = String.valueOf(value);
        }
        response.edited = edited;
        response.editedValue = stringValue(editedValue);
        return response;
    }

    private static String stringValue(Object value) {
        if (value == null || value == JSONObject.NULL) {
            return null;
        }
        return String.valueOf(value);
    }

    private static ElementInfoResponse createElementInfo(String field) {
        ElementInfoResponse response = new ElementInfoResponse();
        response.field = responseField(field);
        return response;
    }

    private static ElementInfoType responseField(String field) {
        if (FIELD_ABSTRACT_JSON.equals(field)) {
            return ElementInfoType.valueOf(FIELD_ABSTRACT_RESPONSE);
        }
        if (FIELD_ELEMENT_ID.equals(field)) {
            return ElementInfoType.valueOf(FIELD_UUID_RESPONSE);
        }
        return ElementInfoType.valueOf(field);
    }

    private static String responseFieldToJsonField(String field) {
        if (field == null || field.isBlank()) {
            return null;
        }
        if (FIELD_ABSTRACT_RESPONSE.equals(field)) {
            return FIELD_ABSTRACT_JSON;
        }
        if (FIELD_UUID_RESPONSE.equals(field)) {
            return FIELD_ELEMENT_ID;
        }
        return field;
    }

    private List<ObjectInfoResponse> extractElements(JSONArray elements) {
        Map<String, ObjectInfoResponse> result = new LinkedHashMap<>();
        for (int i = 0; i < elements.length(); i++) {
            Object item = elements.get(i);
            if (item instanceof JSONObject element) {
                addElementInfo(element, result);
            }
        }
        return new ArrayList<>(result.values());
    }

    private void addElementInfo(JSONObject element, Map<String, ObjectInfoResponse> result) {
        String uuid = normalizeUuid(element.optString(FIELD_ELEMENT_ID, null));
        String model = element.optString(FIELD_ELEMENT_TYPE, null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }

        Double percentage = GENERATED_PERCENTAGE;

        percentage = switch (model) {
            case "article" -> countPercentage(element, appConfig.getElementsArticle());
            case "chapter" -> countPercentage(element, appConfig.getElementsChapter());
            case "issue" -> countPercentage(element, appConfig.getElementsIssue());
            case "page" -> countPercentage(element, appConfig.getElementsPage());
            case "supplement" -> countPercentage(element, appConfig.getElementsSupplement());
            case "title" -> countPercentage(element, appConfig.getElementsTitle());
            case "volume" -> countPercentage(element, appConfig.getElementsVolume());
            default -> GENERATED_PERCENTAGE;
        };
        result.putIfAbsent(uuid, new ObjectInfoResponse(uuid, model, percentage, objectMetadata(model, element)));
    }

    private List<ObjectElementInfoResponse> objectMetadata(String model, JSONObject element) {
        List<ObjectElementInfoResponse> metadata = new ArrayList<>();
        JSONObject editedByMetacheck = element.optJSONObject(FIELD_EDITED_BY_METACHECK);
        addObjectMetadataField(metadata, FIELD_ELEMENT_ID, element.opt(FIELD_ELEMENT_ID), editedByMetacheck);
        for (String field : allElementsForModel(model)) {
            addObjectMetadataField(metadata, field, element.opt(field), editedByMetacheck);
        }
        return metadata;
    }

    private static void addObjectMetadataField(
            List<ObjectElementInfoResponse> metadata,
            String field,
            Object value,
            JSONObject editedByMetacheck
    ) {
        boolean fieldEdited = hasEditedValue(editedByMetacheck, field);
        Object editedValue = fieldEdited ? editedByMetacheck.get(field) : null;
        if (value instanceof JSONArray array && containsMetadataValues(array)) {
            for (int i = 0; i < array.length(); i++) {
                Object item = array.get(i);
                if (item instanceof JSONArray itemArray) {
                    boolean itemEdited = fieldEdited && editedValueExistsAt(editedValue, i);
                    metadata.add(createObjectElementInfo(field, itemArray, editedValueAt(editedValue, i), itemEdited));
                }
            }
            return;
        }

        metadata.add(createObjectElementInfo(field, value, editedValue, fieldEdited));
    }

    private static ObjectElementInfoResponse createObjectElementInfo(String field, Object value, Object editedValue, boolean edited) {
        String responseValue = edited ? stringValue(editedValue) : originalValue(value);
        return new ObjectElementInfoResponse(responseField(field), responseValue);
    }

    private static String originalValue(Object value) {
        if (value instanceof JSONArray array) {
            if (array.length() > 0 && !array.isNull(0)) {
                return String.valueOf(array.get(0));
            }
            return null;
        }
        return stringValue(value);
    }

    private Double countPercentage(JSONObject element, List<String> keys) {
        Double result = null;
        JSONObject editedByMetacheck = element.optJSONObject(FIELD_EDITED_BY_METACHECK);
        for (String key : keys) {
            if (hasEditedValue(editedByMetacheck, key)) {
                result = result == null ? EDITED_PERCENTAGE : Math.min(result, EDITED_PERCENTAGE);
                continue;
            }

            Object value = element.opt(key);
            if (value == null || value == JSONObject.NULL) {
                return null;
            }

            if (!(value instanceof JSONArray array)) {
                if (stringValue(value).isBlank()) {
                    return null;
                }
                result = result == null ? GENERATED_PERCENTAGE : Math.min(result, GENERATED_PERCENTAGE);
                continue;
            }
            if (array.isEmpty() || array.isNull(0) || stringValue(array.get(0)).isBlank()) {
                return null;
            }
            if (array.length() < 2 || array.isNull(1)) {
                result = result == null ? GENERATED_PERCENTAGE : Math.min(result, GENERATED_PERCENTAGE);
                continue;
            }
            double percentage = array.optDouble(1, Double.NaN);
            if (Double.isNaN(percentage)) {
                result = result == null ? GENERATED_PERCENTAGE : Math.min(result, GENERATED_PERCENTAGE);
                continue;
            }
            result = result == null ? percentage : Math.min(result, percentage);
        }
        return result == null ? GENERATED_PERCENTAGE : result;
    }

    private static boolean hasEditedValue(JSONObject editedByMetacheck, String key) {
        return editedByMetacheck != null && editedByMetacheck.has(key);
    }

    private record MetadataEdit(boolean edited, Object value, Object originalValue) {
    }

    private static void collectObjects(Object value, Map<String, ObjectInfoResponse> result) {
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

    private static void addObjectInfo(JSONObject jsonObject, Map<String, ObjectInfoResponse> result) {
        String uuid = normalizeUuid(jsonObject.optString("uuid", null));
        if (uuid == null) {
            uuid = normalizeUuid(jsonObject.optString("pid", null));
        }
        String model = jsonObject.optString("model", null);

        if (uuid == null || model == null || model.isBlank()) {
            return;
        }
        result.putIfAbsent(uuid, new ObjectInfoResponse(uuid, model, GENERATED_PERCENTAGE));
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
