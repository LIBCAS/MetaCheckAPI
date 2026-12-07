package cz.cas.lib.metacheck.server.rest.utils;

import cz.cas.lib.metacheck.metakat.ModsValidator;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import org.json.JSONException;
import org.json.JSONObject;

public final class MetadataRequestValidator {

    private MetadataRequestValidator() {
    }

    public static void validateMetadataJson(String json) {
        JSONObject metadata;
        try {
            metadata = new JSONObject(json);
        } catch (JSONException ex) {
            throw new WebApplicationException("Parameter " + RestConfig.OBJECT_JSON_METADATA_PARAM
                    + " must be a valid JSON object.", Response.Status.BAD_REQUEST);
        }
        try {
            ModsValidator.requireMods(metadata);
        } catch (IllegalArgumentException ex) {
            throw new WebApplicationException(ex.getMessage(), Response.Status.BAD_REQUEST);
        }
    }
}
