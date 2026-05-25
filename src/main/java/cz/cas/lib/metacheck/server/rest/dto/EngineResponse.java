package cz.cas.lib.metacheck.server.rest.dto;

import org.json.JSONObject;

public class EngineResponse {
    public String name;
    public String description;
    public String version;
    public Boolean defaultEngine;
    public Boolean active;

    public EngineResponse() {
    }

    public static EngineResponse from(JSONObject engine) {
        EngineResponse response = new EngineResponse();
        response.name = engine.optString("name", null);
        response.description = engine.optString("description", null);
        response.version = engine.optString("version", null);
        response.defaultEngine = engine.has("default") && !engine.isNull("default") ? engine.getBoolean("default") : null;
        response.active = engine.has("active") && !engine.isNull("active") ? engine.getBoolean("active") : null;
        return response;
    }
}
