package cz.cas.lib.metacheck.server.rest.utils;

import cz.cas.lib.metacheck.server.rest.dto.ElementInfoType;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.Arrays;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import static cz.cas.lib.metacheck.metakat.MetakatJsonParser.FIELD_ELEMENTS_INFO_RESPONSE;
import static cz.cas.lib.metacheck.metakat.MetakatJsonParser.FIELD_METADATA_EDITED;
import static cz.cas.lib.metacheck.metakat.MetakatJsonParser.FIELD_METADATA_EDITED_VALUE;
import static cz.cas.lib.metacheck.metakat.MetakatJsonParser.FIELD_METADATA_FIELD;

public final class MetadataRequestValidator {

    public MetadataRequestValidator() {
    }

    public static void validateMetadataJson(String json) {
        JSONObject metadata;
        try {
            metadata = new JSONObject(json);
        } catch (JSONException ex) {
            throw new WebApplicationException("Parameter " + RestConfig.OBJECT_JSON_METADATA_PARAM + " must be a valid JSON object.", Response.Status.BAD_REQUEST);
        }

        JSONArray elementsInfoResponse = metadata.optJSONArray(FIELD_ELEMENTS_INFO_RESPONSE);
        if (elementsInfoResponse == null) {
            throw new WebApplicationException("Parameter " + RestConfig.OBJECT_JSON_METADATA_PARAM + " must contain array " + FIELD_ELEMENTS_INFO_RESPONSE + ".", Response.Status.BAD_REQUEST);
        }

        for (int i = 0; i < elementsInfoResponse.length(); i++) {
            Object item = elementsInfoResponse.opt(i);
            if (!(item instanceof JSONObject elementInfo)) {
                throw new WebApplicationException("elementsInfoResponse[" + i + "] must be an object.", Response.Status.BAD_REQUEST);
            }

            String field = requireString(elementInfo, FIELD_METADATA_FIELD, FIELD_ELEMENTS_INFO_RESPONSE + "[" + i + "]." + FIELD_METADATA_FIELD);
            if (Arrays.stream(ElementInfoType.values()).noneMatch(type -> type.name().equals(field))) {
                throw new WebApplicationException("Invalid " + FIELD_ELEMENTS_INFO_RESPONSE + "[" + i + "]." + FIELD_METADATA_FIELD + ": " + field, Response.Status.BAD_REQUEST);
            }

            requireOptionalBoolean(elementInfo, FIELD_METADATA_EDITED, FIELD_ELEMENTS_INFO_RESPONSE + "[" + i + "]." + FIELD_METADATA_EDITED);
            requireOptionalString(elementInfo, FIELD_METADATA_EDITED_VALUE, FIELD_ELEMENTS_INFO_RESPONSE + "[" + i + "]." + FIELD_METADATA_EDITED_VALUE);
            requireNonEmptyEditedValue(elementInfo, FIELD_ELEMENTS_INFO_RESPONSE + "[" + i + "]." + FIELD_METADATA_EDITED_VALUE);
        }
    }

    private static String requireString(JSONObject object, String key, String path) {
        if (!object.has(key) || object.isNull(key) || !(object.opt(key) instanceof String value) || value.isBlank()) {
            throw new WebApplicationException(path + " must be a non-empty string.", Response.Status.BAD_REQUEST);
        }
        return value;
    }

    private static void requireOptionalString(JSONObject object, String key, String path) {
        Object value = object.opt(key);
        if (value != null && value != JSONObject.NULL && !(value instanceof String)) {
            throw new WebApplicationException(path + " must be a string or null.", Response.Status.BAD_REQUEST);
        }
    }

    private static void requireOptionalBoolean(JSONObject object, String key, String path) {
        Object value = object.opt(key);
        if (value != null && value != JSONObject.NULL && !(value instanceof Boolean)) {
            throw new WebApplicationException(path + " must be a boolean.", Response.Status.BAD_REQUEST);
        }
    }

    private static void requireNonEmptyEditedValue(JSONObject object, String path) {
        boolean edited = object.has(FIELD_METADATA_EDITED)
                ? object.optBoolean(FIELD_METADATA_EDITED, false)
                : object.has(FIELD_METADATA_EDITED_VALUE) && !object.isNull(FIELD_METADATA_EDITED_VALUE);
        if (edited && !object.has(FIELD_METADATA_EDITED_VALUE)) {
            throw new WebApplicationException(path + " is required when edited is true.", Response.Status.BAD_REQUEST);
        }
        if (edited && "".equals(object.opt(FIELD_METADATA_EDITED_VALUE))) {
            throw new WebApplicationException(path + " must be null or a non-empty string.", Response.Status.BAD_REQUEST);
        }
    }
}
