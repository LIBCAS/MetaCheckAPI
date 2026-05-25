package cz.cas.lib.metacheck.metakat;

import cz.cas.lib.metacheck.process.AbstractHttpClient;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPatch;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.methods.HttpPut;
import org.apache.http.entity.AbstractHttpEntity;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.message.BasicHeader;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Client/operator for MetaKat API.
 */
public class MetakatOperator extends AbstractHttpClient {

    public static final String STATE_DONE = "done";

    private static final String API_KEY_HEADER = "X-API-Key";
    private static final String APPLICATION_JSON = ContentType.APPLICATION_JSON.withCharset(StandardCharsets.UTF_8).toString();

    private final String apiKey;

    public MetakatOperator(String baseUrl, String apiKey) {
        super(trimTrailingSlash(baseUrl));
        this.apiKey = Objects.requireNonNull(apiKey, "apiKey");
    }

    public JSONArray getEngines() throws IOException {
        return getEngines(null, null, null, null, false);
    }

    public JSONArray getEngines(String name, String version, Boolean defaultEngine, Boolean active, boolean showDefinition)
            throws IOException {
        StringBuilder url = new StringBuilder(baseUrl).append("/v1/engines");
        appendQueryParam(url, "name", name);
        appendQueryParam(url, "version", version);
//        appendQueryParam(url, "default", defaultEngine);
//        appendQueryParam(url, "active", active);
//        if (showDefinition) {
//            appendQueryParam(url, "show_definition", true);
//        }

        JSONObject response = execute(createGet(url.toString()), JSONObject::new);
        return response.getJSONArray("data");
    }

    public JSONObject createJob(JSONArray images, boolean metaJsonRequired, boolean altoRequired) throws IOException {
        return createJob(images, metaJsonRequired, altoRequired, null, null, null);
    }

    public JSONObject createJob(
            JSONArray images,
            boolean metaJsonRequired,
            boolean altoRequired,
            String engineName,
            String engineVersion,
            JSONObject engineSettings
    ) throws IOException {
        JSONObject definition = new JSONObject()
                .put("images", images)
                .put("meta_json_required", metaJsonRequired)
                .put("alto_required", altoRequired);

        if (engineName != null && !engineName.isBlank()) {
            definition.put("engine_name", engineName);
        }
        if (engineVersion != null && !engineVersion.isBlank()) {
            definition.put("engine_version", engineVersion);
        }
        if (engineSettings != null) {
            definition.put("engine_settings", engineSettings);
        }

        return createJob(definition);
    }

    public JSONObject createJob(JSONObject jobDefinition) throws IOException {
        HttpPost request = createPost(baseUrl + "/v1/jobs");
        request.setEntity(new StringEntity(jobDefinition.toString(), ContentType.APPLICATION_JSON));
        return unwrapData(execute(request, JSONObject::new));
    }

    public JSONObject getJob(String jobId) throws IOException {
        JSONObject response = execute(createGet(baseUrl + "/v1/jobs/" + encodePathSegment(jobId)), JSONObject::new);
        return response.getJSONObject("data");
    }

    public String getJobState(String jobId) throws IOException {
        return getJob(jobId).getString("state");
    }

    public JSONObject updateJob(String jobId, JSONObject jobUpdate) throws IOException {
        HttpPatch request = createPatch(baseUrl + "/v1/jobs/" + encodePathSegment(jobId));
        request.setEntity(new StringEntity(jobUpdate.toString(), ContentType.APPLICATION_JSON));
        return execute(request, JSONObject::new);
    }

    public JSONObject updateJobProgress(String jobId, Double progress, String log, String logUser) throws IOException {
        JSONObject update = new JSONObject();
        if (progress != null) {
            update.put("progress", progress);
        }
        if (log != null) {
            update.put("log", log);
        }
        if (logUser != null) {
            update.put("log_user", logUser);
        }
        return updateJob(jobId, update);
    }

    public JSONObject markJobDone(String jobId, String log, String logUser) throws IOException {
        JSONObject update = new JSONObject().put("state", STATE_DONE);
        if (log != null) {
            update.put("log", log);
        }
        if (logUser != null) {
            update.put("log_user", logUser);
        }
        return updateJob(jobId, update);
    }

    public JSONObject uploadImage(String jobId, String imageName, Path imagePath) throws IOException {
        return uploadMultipartFile(
                baseUrl + "/v1/jobs/" + encodePathSegment(jobId)
                        + "/images/" + encodePathSegment(imageName) + "/files/image",
                imagePath,
                probeContentType(imagePath, "application/octet-stream")
        );
    }

    public JSONObject uploadAltoXml(String jobId, String imageName, Path altoXmlPath) throws IOException {
        return uploadMultipartFile(
                baseUrl + "/v1/jobs/" + encodePathSegment(jobId)
                        + "/images/" + encodePathSegment(imageName) + "/files/alto",
                altoXmlPath,
                "application/xml"
        );
    }

    public JSONObject uploadProarcJson(String jobId, JSONObject proarcJson) throws IOException {
        return uploadProarcJson(jobId, proarcJson.toString());
    }

    public JSONObject uploadProarcJson(String jobId, JSONArray proarcJson) throws IOException {
        return uploadProarcJson(jobId, proarcJson.toString());
    }

    public JSONObject uploadProarcJson(String jobId, String proarcJson) throws IOException {
        HttpPut request = createPut(baseUrl + "/v1/jobs/" + encodePathSegment(jobId) + "/files/metadata", APPLICATION_JSON);
        request.setEntity(new StringEntity(proarcJson, ContentType.APPLICATION_JSON));
        return execute(request, JSONObject::new);
    }

    public java.io.InputStream downloadResult(String jobId) throws IOException {
        return executeForStream(createGet(baseUrl + "/v1/jobs/" + encodePathSegment(jobId) + "/result"));
    }

    public java.io.InputStream downloadResultIfDone(String jobId) throws IOException {
        String state = getJobState(jobId);
        if (!STATE_DONE.equals(state)) {
            throw new IOException("Job " + jobId + " is not done. Current state: " + state);
        }
        return downloadResult(jobId);
    }

    public static JSONArray images(String... imageNames) {
        JSONArray images = new JSONArray();
        for (int i = 0; i < imageNames.length; i++) {
            images.put(image(imageNames[i], i));
        }
        return images;
    }

    public static JSONObject image(String name, int order) {
        return new JSONObject()
                .put("name", name)
                .put("order", order);
    }

    private JSONObject uploadMultipartFile(String url, Path file, String contentType) throws IOException {
        HttpPut request = createPut(url, null);
        request.setEntity(new MultipartFileEntity(file, contentType));
        return execute(request, JSONObject::new);
    }

    private HttpGet createGet(String url) {
        HttpGet request = new HttpGet(url);
        addCommonHeaders(request, null);
        return request;
    }

    private HttpPost createPost(String url) {
        HttpPost request = new HttpPost(url);
        addCommonHeaders(request, APPLICATION_JSON);
        return request;
    }

    private HttpPut createPut(String url, String contentType) {
        HttpPut request = new HttpPut(url);
        addCommonHeaders(request, contentType);
        return request;
    }

    private HttpPatch createPatch(String url) {
        HttpPatch request = new HttpPatch(url);
        addCommonHeaders(request, APPLICATION_JSON);
        return request;
    }

    private void addCommonHeaders(org.apache.http.HttpRequest request, String contentType) {
        request.setHeader(new BasicHeader(API_KEY_HEADER, apiKey));
        request.setHeader(new BasicHeader("Accept", "application/json"));
        request.setHeader(new BasicHeader("Accept-Language", "cs,en;q=0.9"));
        if (contentType != null && !contentType.isBlank()) {
            request.setHeader(new BasicHeader("Content-Type", contentType));
        }
    }

    private JSONObject unwrapData(JSONObject response) {
        return response.getJSONObject("data");
    }

    private static void appendQueryParam(StringBuilder url, String name, Object value) {
        if (value == null) {
            return;
        }
        url.append(url.indexOf("?") < 0 ? '?' : '&')
                .append(encodeQueryParam(name))
                .append('=')
                .append(encodeQueryParam(String.valueOf(value)));
    }

    private static String encodePathSegment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String encodeQueryParam(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String trimTrailingSlash(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("baseUrl must not be blank");
        }
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String probeContentType(Path path, String fallback) throws IOException {
        String contentType = Files.probeContentType(path);
        return contentType == null ? fallback : contentType;
    }

    private static final class MultipartFileEntity extends AbstractHttpEntity {

        private static final byte[] CRLF = "\r\n".getBytes(StandardCharsets.UTF_8);

        private final Path file;
        private final byte[] prefix;
        private final byte[] suffix;
        private final long contentLength;

        private MultipartFileEntity(Path file, String fileContentType) throws IOException {
            this.file = Objects.requireNonNull(file, "file");

            if (!Files.isRegularFile(file)) {
                throw new IOException("File does not exist or is not a regular file: " + file);
            }

            String boundary = "----MetakatBoundary" + UUID.randomUUID().toString().replace("-", "");
            String filename = file.getFileName().toString();
            this.prefix = List.of(
                    "--" + boundary,
                    "Content-Disposition: form-data; name=\"file\"; filename=\"" + escapeQuoted(filename) + "\"",
                    "Content-Type: " + fileContentType,
                    "",
                    ""
            ).stream().reduce((left, right) -> left + "\r\n" + right).orElseThrow().getBytes(StandardCharsets.UTF_8);
            this.suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
            this.contentLength = prefix.length + Files.size(file) + suffix.length;
            setContentType("multipart/form-data; boundary=" + boundary);
        }

        @Override
        public boolean isRepeatable() {
            return true;
        }

        @Override
        public long getContentLength() {
            return contentLength;
        }

        @Override
        public InputStream getContent() throws IOException {
            return new SequenceInputStream(Collections.enumeration(List.of(
                    new ByteArrayInputStream(prefix),
                    Files.newInputStream(file),
                    new ByteArrayInputStream(suffix)
            )));
        }

        @Override
        public boolean isStreaming() {
            return false;
        }

        @Override
        public void writeTo(OutputStream out) throws IOException {
            Objects.requireNonNull(out, "out");
            out.write(prefix);
            Files.copy(file, out);
            out.write(suffix);
        }

        private static String escapeQuoted(String value) {
            return value.replace("\\", "\\\\").replace("\"", "\\\"");
        }
    }
}
