package cz.cas.lib.metacheck.server.rest.utils;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.json.JSONObject;

public final class RestUtils {

    private RestUtils() {
    }

    public static void requireQueryParam(Object value, String name) {
        requireParam(value, name, "query parameter");
    }

    public static void requireFormParam(Object value, String name) {
        requireParam(value, name, "parameter");
    }

    public static void requireParam(Object value, String name, String kind) {
        if (value == null || value instanceof String stringValue && stringValue.isBlank()) {
            throw new WebApplicationException("Missing required " + kind + ": " + name, Response.Status.BAD_REQUEST);
        }
    }

    public static void requireNonBlankFormParam(String value, String name, String message) {
        if (value == null || value.isBlank()) {
            throw new WebApplicationException(message == null ? "Missing required parameter: " + name : message, Response.Status.BAD_REQUEST);
        }
    }

    public static JSONObject readJsonObject(Path path) throws IOException {
        return new JSONObject(Files.readString(path, StandardCharsets.UTF_8));
    }

    public static void requireRegularReadableFile(Path path, String codePrefix, String label) {
        if (!Files.exists(path)) {
            throw new ApiException(
                    Response.Status.NOT_FOUND,
                    codePrefix + "_NOT_FOUND",
                    label + " file not found.",
                    Map.of("path", path.toString())
            );
        }
        if (!Files.isRegularFile(path)) {
            throw new ApiException(
                    Response.Status.BAD_REQUEST,
                    codePrefix + "_NOT_FILE",
                    label + " path is not a file.",
                    Map.of("path", path.toString())
            );
        }
        if (!Files.isReadable(path)) {
            throw new ApiException(
                    Response.Status.FORBIDDEN,
                    codePrefix + "_NOT_READABLE",
                    label + " file is not readable.",
                    Map.of("path", path.toString())
            );
        }
    }
}
