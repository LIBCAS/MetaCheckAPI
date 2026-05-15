package cz.cas.lib.metacheck.server.rest.dto;

public class ObjectInfoResponse {
    public String uuid;
    public String model;
    public double percentage;

    public ObjectInfoResponse() {
    }

    public ObjectInfoResponse(String uuid, String model, double percentage) {
        this.uuid = uuid;
        this.model = model;
        this.percentage = percentage;
    }
}
