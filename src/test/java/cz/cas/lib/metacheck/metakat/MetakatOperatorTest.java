package cz.cas.lib.metacheck.metakat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import org.apache.http.client.methods.HttpEntityEnclosingRequestBase;
import org.apache.http.client.methods.HttpUriRequest;
import org.apache.http.util.EntityUtils;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

class MetakatOperatorTest {

    @Test
    void sendsAllExplicitEngineFilters() throws Exception {
        try (CapturingOperator operator = new CapturingOperator()) {
            operator.getEngines("Book engine", "v1", false, true, true);

            assertEquals("GET", operator.request.getMethod());
            assertEquals("name=Book+engine&version=v1&default=false&active=true&show_definition=true",
                    operator.request.getURI().getRawQuery());
            assertEquals("test-key", operator.request.getFirstHeader("X-API-Key").getValue());
        }
    }

    @Test
    void defaultEngineRequestOmitsAdminParameters() throws Exception {
        try (CapturingOperator operator = new CapturingOperator()) {
            operator.getEngines();

            assertEquals("http://metakat.example/v1/engines", operator.request.getURI().toString());
        }
    }

    @Test
    void sendsCompletionReportsInFinalLogFields() throws Exception {
        try (CapturingOperator operator = new CapturingOperator()) {
            operator.markJobDone("job-1", "Technical report", "User report");

            assertEquals("PATCH", operator.request.getMethod());
            assertEquals("/v1/jobs/job-1", operator.request.getURI().getPath());
            JSONObject body = new JSONObject(operator.body);
            assertEquals("done", body.getString("state"));
            assertEquals("Technical report", body.getString("final_log"));
            assertEquals("User report", body.getString("final_log_user"));
            assertFalse(body.has("log"));
            assertFalse(body.has("log_user"));
        }
    }

    private static final class CapturingOperator extends MetakatOperator {
        private HttpUriRequest request;
        private String body;

        private CapturingOperator() {
            super("http://metakat.example", "test-key");
        }

        @Override
        protected <T> T execute(HttpUriRequest request, CheckedFunction<String, T> parser) throws IOException {
            this.request = request;
            if (request instanceof HttpEntityEnclosingRequestBase enclosing) {
                body = EntityUtils.toString(enclosing.getEntity());
            }
            return parser.apply("{\"data\":[]}");
        }
    }
}
