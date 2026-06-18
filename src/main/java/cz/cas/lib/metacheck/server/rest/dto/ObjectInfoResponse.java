package cz.cas.lib.metacheck.server.rest.dto;

import java.util.ArrayList;
import java.util.List;

public class ObjectInfoResponse {
    public String uuid;
    public String model;
    public double percentage;
    public List<ObjectElementInfoResponse> elementsInfoResponse = new ArrayList<>();

    public ObjectInfoResponse() {
    }

    public ObjectInfoResponse(String uuid, String model, double percentage) {
        this.uuid = uuid;
        this.model = model;
        this.percentage = percentage;
    }

    public ObjectInfoResponse(
            String uuid,
            String model,
            double percentage,
            List<ObjectElementInfoResponse> elementsInfoResponse
    ) {
        this(uuid, model, percentage);
        this.elementsInfoResponse = elementsInfoResponse;
    }
}
