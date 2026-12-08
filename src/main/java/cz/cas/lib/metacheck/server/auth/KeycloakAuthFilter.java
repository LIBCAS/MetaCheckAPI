package cz.cas.lib.metacheck.server.auth;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.security.Principal;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** ProArc bearer authentication, with a configurable required realm role. */
public final class KeycloakAuthFilter implements Filter {
    public static final String KEYCLOAK_CLAIMS = "metacheck.keycloak.claims";
    private volatile Settings settings;

    private record Settings(MetacheckConfiguration config, JWTUtils validator, String role) {}

    private synchronized Settings settings() throws ServletException {
        try {
            MetacheckConfiguration config = MetacheckConfigurationFactory.getInstance().defaultInstance();
            if (settings == null || settings.config() != config) {
                settings = new Settings(config, new JWTUtils(config), config.getKeycloakRequiredRole());
            }
            return settings;
        } catch (MetacheckConfigurationException | IllegalArgumentException | IllegalStateException e) {
            throw new ServletException("Invalid Keycloak configuration", e);
        }
    }

    @Override
    public void init(FilterConfig config) throws ServletException {
        settings();
    }

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        HttpServletRequest req = (HttpServletRequest) request;
        HttpServletResponse resp = (HttpServletResponse) response;
        String path = req.getRequestURI().substring(req.getContextPath().length());
        if (!("/rest".equals(req.getServletPath()) || path.equals("/rest")
                || path.startsWith("/rest/") || path.equals("/isLogged"))) {
            chain.doFilter(req, resp);
            return;
        }
        resp.setHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        resp.setHeader("Pragma", "no-cache");
        resp.setDateHeader("Expires", 0);
        // Basic application information is always public.
        if (("GET".equals(req.getMethod()) || "HEAD".equals(req.getMethod()))
                && (path.equals("/rest/v1/application") || path.equals("/rest/v1/application/"))) {
            chain.doFilter(req, resp);
            return;
        }
        // Anonymous ProArc integration is available only when explicitly enabled.
        boolean proarcOperation = (("GET".equals(req.getMethod()) || "HEAD".equals(req.getMethod()))
                && (path.equals("/rest/v1/batch/engines") || path.equals("/rest/v1/batch/engines/")))
                || ("POST".equals(req.getMethod())
                && (path.equals("/rest/v1/batch") || path.equals("/rest/v1/batch/")));
        if (proarcOperation && settings().config().isProarcConnected()) {
            chain.doFilter(req, resp);
            return;
        }
        List<String> headers = Collections.list(req.getHeaders("Authorization"));
        String header = headers.size() == 1 ? headers.get(0) : null;
        if (header == null || header.length() < 8 || !header.regionMatches(true, 0, "Bearer ", 0, 7)
                || header.substring(7).isBlank() || header.substring(7).chars().anyMatch(Character::isWhitespace)) {
            sendError(resp, 401, "invalid_token");
            return;
        }
        Settings current = settings();
        Map<String, Object> claims;
        try {
            claims = current.validator().getClaims(header.substring(7));
        } catch (JWTUtils.InvalidTokenException e) {
            sendError(resp, 401, "invalid_token");
            return;
        } catch (IOException e) {
            sendError(resp, 503, "identity_provider_unavailable");
            return;
        }
        if (!JWTUtils.hasRealmRole(claims, current.role())) {
            sendError(resp, 403, "missing_realm_role");
            return;
        }
        req.setAttribute(KEYCLOAK_CLAIMS, claims);
        // Request scope only; never create or trust a local HTTP session.
        Principal principal = () -> (String) claims.get("sub");
        chain.doFilter(new HttpServletRequestWrapper(req) {
            @Override public Principal getUserPrincipal() { return principal; }
            @Override public String getRemoteUser() { return principal.getName(); }
            @Override public String getAuthType() { return "Bearer"; }
            @Override public boolean isUserInRole(String role) {
                return JWTUtils.hasRealmRole(claims, role);
            }
        }, resp);
    }

    static void sendError(HttpServletResponse resp, int status, String error) throws IOException {
        resp.setStatus(status);
        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        resp.setHeader("Cache-Control", "no-store");
        if (status == 401) {
            resp.setHeader("WWW-Authenticate", "Bearer realm=\"metacheck\"");
        }
        resp.getWriter().write("{\"error\":\"" + error + "\"}");
    }
}
