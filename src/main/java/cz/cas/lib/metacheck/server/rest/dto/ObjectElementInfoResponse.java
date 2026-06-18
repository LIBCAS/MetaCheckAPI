package cz.cas.lib.metacheck.server.rest.dto;

public class ObjectElementInfoResponse {
    public ElementInfoType field;
    public String value;

    public ObjectElementInfoResponse() {
    }

    public ObjectElementInfoResponse(ElementInfoType field, String value) {
        this.field = field;
        this.value = value;
    }
}
