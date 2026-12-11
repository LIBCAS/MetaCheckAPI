package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.server.rest.dto.MetadataResponse;
import cz.cas.lib.metacheck.server.rest.dto.ObjectInfoResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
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
    private static final String FIELD_ELEMENTS = "elements";
    private static final String FIELD_ELEMENT_ID = "id";
    private static final String FIELD_ELEMENT_TYPE = "type";
    private static final String FIELD_PAGE_TO_IMAGE_MAPPING = "page_to_image_mapping";
    private static final String FIELD_PAGE_TYPE = "pageType";
    private static final String FIELD_SIDE = "side";
    private static final String FIELD_GENRE = "genre";
    private static final Set<String> GENRE_VALUES = Set.of("page", "reprePage");
    private static final String DEF_PAGE_TYPE = "PageType";
    private static final String DEF_PAGE_SIDE_TYPE = "PageSideType";
    private static final String METAKAT_JSON_SCHEMA = "cz/cas/lib/metacheck/metakat/metakat_jsonschema.json";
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

        MetadataResponse response = new MetadataResponse(normalizedUuid, model, element.optString("mods", null));
        response.evidence = ModsEvidence.extract(metakat, response.mods);
        return response;
    }

    /** Returns null for an unknown object, otherwise its pages in physical index order. */
    public List<ObjectInfoResponse> getPages(JSONObject metakat, String uuid) {
        JSONObject object = findElement(metakat, uuid);
        if (object == null) {
            return null;
        }
        String type = object.optString(FIELD_ELEMENT_TYPE);
        if (!"chapter".equals(type) && !"article".equals(type)) {
            throw new IllegalArgumentException("Pages can only be requested for a chapter or article.");
        }
        String objectId = normalizeUuid(object.optString(FIELD_ELEMENT_ID, null));
        String parentId = normalizeUuid(object.optString("parent_id", null));
        Integer start = pageIndex(object.opt("pageIndexStart"));
        Integer end = pageIndex(object.opt("pageIndexEnd"));
        boolean hasRange = start != null && end != null && start <= end;
        List<JSONObject> pages = new ArrayList<>();
        JSONArray elements = metakat.optJSONArray(FIELD_ELEMENTS);
        for (int i = 0; i < elements.length(); i++) {
            if (!(elements.opt(i) instanceof JSONObject page) || !"page".equals(page.optString(FIELD_ELEMENT_TYPE))) {
                continue;
            }
            String pageParent = normalizeUuid(page.optString("parent_id", null));
            Integer index = pageIndex(page.opt("pageIndex"));
            if (objectId.equals(pageParent) || (hasRange && parentId != null && parentId.equals(pageParent)
                    && index != null && index >= start && index <= end)) {
                pages.add(page);
            }
        }
        pages.sort(Comparator.comparing(page -> pageIndex(page.opt("pageIndex")),
                Comparator.nullsLast(Comparator.naturalOrder())));
        Map<String, ObjectInfoResponse> result = new LinkedHashMap<>();
        for (JSONObject page : pages) {
            addElementInfo(page, result);
        }
        return new ArrayList<>(result.values());
    }

    // MetaKat exports both scalar indexes and detection tuples, including [[index, detectionId]].
    private static Integer pageIndex(Object value) {
        while (value instanceof JSONArray array) {
            value = array.opt(0);
        }
        if (value instanceof Number number && number.doubleValue() == number.intValue()) {
            return number.intValue();
        }
        return null;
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

        String mods = ModsValidator.requireMods(new JSONObject(json));
        String annotated = ModsProvenance.annotate(element.optString("mods", null), mods);
        ModsValidator.validate(annotated);
        element.put("mods", annotated);
        return true;
    }

    public boolean updateMetadataField(JSONObject metakat, String uuid, String field, String value) {
        JSONObject element = findElement(metakat, uuid);
        if (element == null) {
            return false;
        }
        String mods = ModsFieldEditor.update(element.optString("mods", null),
                element.optString(FIELD_ELEMENT_TYPE, null), field, value);
        ModsValidator.validate(mods);
        element.put("mods", mods);
        return true;
    }

    public static void validateMetadataFieldUpdates(JSONObject metadata) {
        JSONArray fields = metadata.optJSONArray("elementsInfoResponse");
        if (fields == null || fields.isEmpty()) {
            throw new IllegalArgumentException("metadata must contain mods or a non-empty elementsInfoResponse array.");
        }
        Set<String> unique = new HashSet<>();
        for (int i = 0; i < fields.length(); i++) {
            if (!(fields.opt(i) instanceof JSONObject edit) || !(edit.opt("field") instanceof String field)
                    || field.isBlank() || !unique.add(field)) {
                throw new IllegalArgumentException("Each field edit must have a unique, non-empty field.");
            }
            if (edit.has("edited") && !(edit.opt("edited") instanceof Boolean)) {
                throw new IllegalArgumentException("edited must be a boolean.");
            }
            if (edit.optBoolean("edited", edit.has("editedValue"))
                    && (!(edit.opt("editedValue") instanceof String value) || value.isBlank())) {
                throw new IllegalArgumentException("editedValue must be a non-empty string for an edited field.");
            }
        }
    }

    public boolean updateMetadataFields(JSONObject metakat, String uuid, String json) {
        JSONObject metadata = new JSONObject(json);
        validateMetadataFieldUpdates(metadata);
        if (findElement(metakat, uuid) == null) {
            return false;
        }
        JSONArray fields = metadata.getJSONArray("elementsInfoResponse");
        for (int i = 0; i < fields.length(); i++) {
            JSONObject edit = fields.getJSONObject(i);
            if (edit.optBoolean("edited", edit.has("editedValue"))) {
                updateMetadataField(metakat, uuid, edit.getString("field"), edit.getString("editedValue"));
            }
        }
        return true;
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

        List<String> fields = "page".equals(model) ? appConfig.getElementsPage() : null;
        ModsObjectMetadata.Summary summary = ModsObjectMetadata.extract(element.optString("mods", null), model, fields);
        ObjectInfoResponse response = new ObjectInfoResponse(uuid, model, summary.percentage(), summary.metadata());
        response.provenanceCounts = summary.provenanceCounts();
        result.putIfAbsent(uuid, response);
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
        result.putIfAbsent(uuid, new ObjectInfoResponse(uuid, model, null));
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
