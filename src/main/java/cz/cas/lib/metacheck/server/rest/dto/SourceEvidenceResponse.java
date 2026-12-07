package cz.cas.lib.metacheck.server.rest.dto;

/** Bounding box coordinates are fractions of the source image, or all null for page-only evidence. */
public record SourceEvidenceResponse(String eventId, String pageId, Double x, Double y, Double width, Double height) {
}
