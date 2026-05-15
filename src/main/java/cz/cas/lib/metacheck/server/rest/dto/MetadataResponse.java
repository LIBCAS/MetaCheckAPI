package cz.cas.lib.metacheck.server.rest.dto;

import java.util.ArrayList;
import java.util.List;

public class MetadataResponse {
    public String uuid;
    public String model;
    public List<ElementInfoResponse> elementsInfoResponse = new ArrayList<>();

    public MetadataResponse() {
    }

    public MetadataResponse(String uuid, String model, List<ElementInfoResponse> list) {
        this.uuid = uuid;
        this.model = model;
        this.elementsInfoResponse = list;
    }
}
