package cz.cas.lib.metacheck.server.rest.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class EngineResponseTest {

    @Test
    void mapsMetakatEngineKeys() {
        JSONObject engine = new JSONObject()
                .put("default", true)
                .put("name", "monograph")
                .put("description", "Detects bibliographic metadata.")
                .put("version", "v1.0.0");

        EngineResponse response = EngineResponse.from(engine);

        assertEquals("monograph", response.name);
        assertEquals("Detects bibliographic metadata.", response.description);
        assertEquals("v1.0.0", response.version);
        assertTrue(response.defaultEngine);
    }
}
