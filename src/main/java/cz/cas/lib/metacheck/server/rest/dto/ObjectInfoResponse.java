package cz.cas.lib.metacheck.server.rest.dto;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class ObjectInfoResponse {
    public String uuid;
    public String model;
    public Double percentage;
    public Map<String, Integer> provenanceCounts = Map.of();
    public List<ObjectElementInfoResponse> elementsInfoResponse = new ArrayList<>();

    public ObjectInfoResponse() {
    }

    public ObjectInfoResponse(String uuid, String model, Double percentage) {
        this.uuid = uuid;
        this.model = model;
        this.percentage = percentage;
    }

    public ObjectInfoResponse(
            String uuid,
            String model,
            Double percentage,
            List<ObjectElementInfoResponse> elementsInfoResponse
    ) {
        this(uuid, model, percentage);
        this.elementsInfoResponse = elementsInfoResponse;
    }
}
