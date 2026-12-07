package cz.cas.lib.metacheck.server.rest.dto;

public class MetadataResponse {
    public String uuid;
    public String model;
    public String mods;
    public java.util.List<SourceEvidenceResponse> evidence = java.util.List.of();

    public MetadataResponse() {
    }

    public MetadataResponse(String uuid, String model, String mods) {
        this.uuid = uuid;
        this.model = model;
        this.mods = mods;
    }
}
