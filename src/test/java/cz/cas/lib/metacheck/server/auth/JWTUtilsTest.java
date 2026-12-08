package cz.cas.lib.metacheck.server.auth;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JWTUtilsTest {
    // Deliberately the same kid in two independent realms.
    private static final RSAKey KEY = key("test");
    private static final RSAKey OTHER_KEY = key("test");
    private HttpServer server;
    private Realm primary;
    private Realm other;
    private Properties config;
    @TempDir Path tempDir;
    private JWTUtils validator;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        primary = new Realm("kramerius", KEY);
        other = new Realm("other", OTHER_KEY);
        server.start();
        config = new Properties();
        config.setProperty("keycloak.issuer", primary.issuer);
        config.setProperty("keycloak.clientId", "proarc");
        config.setProperty("keycloak.trustedIssuers", primary.issuer);
        validator = new JWTUtils(configuration()); // One public client, no secret; audience defaults to clientId.
    }

    @AfterEach
    void stop() { server.stop(0); }

    @Test
    void checksSessionOnEveryRequestAndRejectsOldTokenAfterLogout() throws Exception {
        String token = sign(claims(primary), KEY);
        assertEquals("subject", validator.getClaims(token).get("sub"));
        validator.getClaims(token);
        assertEquals(1, primary.keyRequests.get());
        assertEquals(2, primary.userinfoRequests.get());
        assertEquals("Bearer " + token, primary.authorization);
        primary.active = false;
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
        assertEquals(3, primary.userinfoRequests.get());
    }

    @Test
    void acceptsFalseOrMissingEmailVerified() throws Exception {
        assertEquals(false, validator.getClaims(sign(claims(primary).claim("email_verified", false), KEY))
                .get("email_verified"));
        assertNotNull(validator.getClaims(sign(claims(primary), KEY)));
    }

    @Test
    void rejectsUntrustedIssuersBeforeAnyNetworkAccess() throws Exception {
        for (String issuer : List.of(other.issuer, primary.issuer + "/evil",
                "https://attacker.example/realms/evil")) {
            String token = sign(claims(primary).issuer(issuer), KEY);
            assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
        }
        assertEquals(0, primary.keyRequests.get());
        assertEquals(0, other.keyRequests.get());
        assertEquals(0, primary.userinfoRequests.get());
        assertEquals(0, other.userinfoRequests.get());
    }

    @Test
    void rejectsAudienceClientExpiryNotBeforeTypeAndScopeBeforeNetworkAccess() throws Exception {
        for (JWTClaimsSet.Builder invalid : List.of(
                claims(primary).issuer(null),
                claims(primary).audience("kramerius"),
                claims(primary).claim("azp", "other-client"),
                claims(primary).claim("azp", null),
                claims(primary).expirationTime(Date.from(Instant.now().minusSeconds(1))),
                claims(primary).expirationTime(null),
                claims(primary).notBeforeTime(Date.from(Instant.now().plusSeconds(60))),
                claims(primary).claim("typ", "ID"), claims(primary).subject(""),
                claims(primary).claim("scope", "email"),
                claims(primary).claim("scope", "openid offline_access"))) {
            String token = sign(invalid, KEY);
            assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
        }
        assertEquals(0, primary.keyRequests.get());
        assertEquals(0, primary.userinfoRequests.get());
    }

    @Test
    void rejectsInvalidSignatureAndUnknownKeyWithoutUserinfo() throws Exception {
        String badSignature = sign(claims(primary), OTHER_KEY);
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(badSignature));
        String unknownKey = sign(claims(primary), key("unknown"));
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(unknownKey));
        assertEquals(0, primary.userinfoRequests.get());
    }

    @Test
    void trustsMultipleRealmsWithIndependentKeysEvenWithTheSameKid() throws Exception {
        config.setProperty("keycloak.trustedIssuers", primary.issuer + "," + other.issuer);
        validator = new JWTUtils(configuration());
        validator.getClaims(sign(claims(primary), KEY));
        validator.getClaims(sign(claims(other), OTHER_KEY));
        validator.getClaims(sign(claims(primary), KEY));
        assertEquals(1, primary.keyRequests.get());
        assertEquals(1, other.keyRequests.get());
        assertEquals(2, primary.userinfoRequests.get());
        assertEquals(1, other.userinfoRequests.get());
        String wrongRealmKey = sign(claims(primary), OTHER_KEY);
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(wrongRealmKey));
    }

    @Test
    void appliesClientAndAudienceOverridesOnlyToTheConfiguredIssuer() throws Exception {
        config.setProperty("keycloak.trustedIssuers", primary.issuer + "," + other.issuer);
        config.setProperty("keycloak.issuerProfiles", "library");
        config.setProperty("keycloak.issuerProfiles.library.issuer", other.issuer);
        config.setProperty("keycloak.issuerProfiles.library.clientId", "other-proarc");
        config.setProperty("keycloak.issuerProfiles.library.audience", "other-api");
        validator = new JWTUtils(configuration());
        validator.getClaims(sign(claims(other).claim("azp", "other-proarc").audience("other-api"), OTHER_KEY));
        validator.getClaims(sign(claims(primary), KEY));
        String wrongClient = sign(claims(other).audience("other-api"), OTHER_KEY);
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(wrongClient));
    }

    @Test
    void requiresPrimaryIssuerInWhitelistAndRejectsUntrustedProfileOverrides() {
        config.remove("keycloak.trustedIssuers");
        assertThrows(IllegalArgumentException.class, () -> new JWTUtils(configuration()));
        config.setProperty("keycloak.trustedIssuers", primary.issuer);
        config.setProperty("keycloak.issuerProfiles", "untrusted");
        config.setProperty("keycloak.issuerProfiles.untrusted.issuer", other.issuer);
        assertThrows(IllegalArgumentException.class, () -> new JWTUtils(configuration()));
    }

    @Test
    void rejectsMalformedIssuerConfiguration() throws Exception {
        config.setProperty("keycloak.trustedIssuers", primary.issuer + ",https://example.org/realm/");
        assertThrows(IllegalArgumentException.class, () -> new JWTUtils(configuration()));
        config.setProperty("keycloak.trustedIssuers", primary.issuer + ",http://example.org/realm");
        assertThrows(IllegalArgumentException.class, () -> new JWTUtils(configuration()));
    }

    @Test
    void neverAcceptsMalformedOrUnsignedTokens() {
        for (String token : List.of("", "not-a-jwt", "eyJhbGciOiJub25lIn0.eyJzdWIiOiJhZG1pbiJ9.")) {
            assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
        }
    }

    @Test
    void failsClosedOnUserinfoFailureOrRedirect() throws Exception {
        String token = sign(claims(primary), KEY);
        for (int status : List.of(503, 302)) {
            primary.status = status;
            assertThrows(IOException.class, () -> validator.getClaims(token));
        }
    }

    @Test
    void rejectsUserinfoDenialAndMismatchedSubject() throws Exception {
        String token = sign(claims(primary), KEY);
        primary.status = 403;
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
        primary.status = 200;
        primary.subject = "another-user";
        assertThrows(JWTUtils.InvalidTokenException.class, () -> validator.getClaims(token));
    }

    @Test
    void onlyExactRealmRoleGrantsEntry() {
        assertTrue(hasDefaultRole(Map.of("realm_access", Map.of("roles", List.of("proarc")))));
        assertFalse(hasDefaultRole(Map.of("realm_access", Map.of("roles", List.of("PROARC_USER")))));
        assertFalse(hasDefaultRole(Map.of("resource_access", Map.of("proarc", Map.of("roles", List.of("proarc"))))));
        assertFalse(hasDefaultRole(Map.of()));
    }

    private static boolean hasDefaultRole(Map<String, Object> claims) {
        return JWTUtils.hasRealmRole(claims, "proarc");
    }

    @Test
    void filterEnforcesRoleAndSessionAndReloadsRoleConfiguration() throws Exception {
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(configuration());
        KeycloakAuthFilter filter = new KeycloakAuthFilter();
        String token = sign(claims(primary), KEY);
        assertEquals(200, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + token)));
        assertEquals(200, filterRequest(filter, "/isLogged", List.of("Bearer " + token)));
        assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of()));
        assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + token, "Bearer " + token)));
        assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of("Bearer bad token")));
        config.setProperty("keycloak.requiredRole", "metacheck");
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(configuration());
        assertEquals(403, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + token)));
        String custom = sign(claims(primary).claim("realm_access", Map.of("roles", List.of("metacheck"))), KEY);
        assertEquals(200, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + custom)));
        primary.active = false;
        assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + custom)));
        primary.active = true;
        primary.status = 503;
        assertEquals(503, filterRequest(filter, "/rest/v1/batch", List.of("Bearer " + custom)));
        assertEquals(200, filterRequest(filter, "/auth/config", List.of()));
    }

    @Test
    void applicationInfoAndEngineListArePublicButOtherResourcesAndMethodsRequireAuthentication() throws Exception {
        config.setProperty("proarc.connected", "true");
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(configuration());
        KeycloakAuthFilter filter = new KeycloakAuthFilter();
        assertEquals(200, filterRequest(filter, "/rest/v1/application", List.of()));
        assertEquals(200, filterRequest(filter, "/rest/v1/application/", List.of()));
        assertEquals(200, filterRequest(filter, "/rest/v1/application", List.of(), "HEAD"));
        assertEquals(200, filterRequest(filter, "/rest/v1/batch/engines", List.of()));
        assertEquals(200, filterRequest(filter, "/rest/v1/batch/engines/", List.of()));
        assertEquals(200, filterRequest(filter, "/rest/v1/batch/engines", List.of(), "HEAD"));
        assertEquals(200, filterRequest(filter, "/rest/v1/batch/engines/", List.of(), "HEAD"));
        for (String method : List.of("POST", "PUT", "PATCH", "DELETE")) {
            assertEquals(401, filterRequest(filter, "/rest/v1/batch/engines", List.of(), method));
        }
        assertEquals(401, filterRequest(filter, "/rest/v1/batch/engines/private", List.of()));
        assertEquals(401, filterRequest(filter, "/rest/v1/batch/enginesOther", List.of()));
        assertEquals(401, filterRequest(filter, "/rest/v1/application", List.of(), "POST"));
        assertEquals(401, filterRequest(filter, "/rest/v1/application/clientConfig", List.of()));
        assertEquals(401, filterRequest(filter, "/rest/v1/application/valuemap", List.of()));
        assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of()));
        assertEquals(401, filterRequest(filter, "/isLogged", List.of()));
        assertEquals(0, primary.keyRequests.get());
        assertEquals(0, primary.userinfoRequests.get());
    }

    @Test
    void batchCreationIsPublicButOtherBatchOperationsRequireAuthentication() throws Exception {
        config.setProperty("proarc.connected", "true");
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(configuration());
        KeycloakAuthFilter filter = new KeycloakAuthFilter();
        for (String path : List.of("/rest/v1/batch", "/rest/v1/batch/")) {
            assertEquals(200, filterRequest(filter, path, List.of(), "POST"));
            assertEquals(200, filterRequest(filter, path, List.of("Bearer expired"), "POST"));
            for (String method : List.of("GET", "HEAD", "PUT", "PATCH", "DELETE")) {
                assertEquals(401, filterRequest(filter, path, List.of(), method));
            }
        }
        for (String path : List.of("/rest/v1/batch/1/stop", "/rest/v1/batch/1/restart",
                "/rest/v1/batch/folder", "/rest/v1/batchOther")) {
            assertEquals(401, filterRequest(filter, path, List.of(), "POST"));
        }
        assertEquals(0, primary.keyRequests.get());
        assertEquals(0, primary.userinfoRequests.get());
    }

    @Test
    void proarcAnonymousAccessFollowsConfigurationAndDefaultsToProtected() throws Exception {
        KeycloakAuthFilter filter = new KeycloakAuthFilter();
        String token = sign(claims(primary), KEY);
        for (String connected : List.of("missing", "false", "true", "false")) {
            if (connected.equals("missing")) config.remove("proarc.connected");
            else config.setProperty("proarc.connected", connected);
            MetacheckConfigurationFactory.getInstance().setDefaultInstance(configuration());
            int anonymousStatus = connected.equals("true") ? 200 : 401;
            for (String path : List.of("/rest/v1/batch/engines", "/rest/v1/batch/engines/")) {
                for (String method : List.of("GET", "HEAD")) {
                    assertEquals(anonymousStatus, filterRequest(filter, path, List.of(), method));
                    assertEquals(200, filterRequest(filter, path, List.of("Bearer " + token), method));
                }
            }
            for (String path : List.of("/rest/v1/batch", "/rest/v1/batch/")) {
                assertEquals(anonymousStatus, filterRequest(filter, path, List.of(), "POST"));
                assertEquals(200, filterRequest(filter, path, List.of("Bearer " + token), "POST"));
            }
            assertEquals(200, filterRequest(filter, "/rest/v1/application", List.of()));
            assertEquals(401, filterRequest(filter, "/rest/v1/batch", List.of()));
        }
    }

    private int filterRequest(KeycloakAuthFilter filter, String path, List<String> headers) throws Exception {
        return filterRequest(filter, path, headers, "GET");
    }

    private int filterRequest(KeycloakAuthFilter filter, String path, List<String> headers, String httpMethod) throws Exception {
        var attributes = new java.util.HashMap<String, Object>();
        var request = (jakarta.servlet.http.HttpServletRequest) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{jakarta.servlet.http.HttpServletRequest.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMethod" -> httpMethod;
                    case "getRequestURI" -> "/metacheck" + path;
                    case "getContextPath" -> "/metacheck";
                    case "getServletPath" -> path.startsWith("/rest") ? "/rest" : path;
                    case "getHeaders" -> java.util.Collections.enumeration(headers);
                    case "setAttribute" -> attributes.put((String) args[0], args[1]);
                    case "getAttribute" -> attributes.get(args[0]);
                    case "getSession" -> throw new AssertionError("Authentication must not use a local session");
                    default -> null;
                });
        int[] status = {200};
        var output = new java.io.StringWriter();
        var response = (jakarta.servlet.http.HttpServletResponse) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[]{jakarta.servlet.http.HttpServletResponse.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("setStatus")) status[0] = (Integer) args[0];
                    if (method.getName().equals("getWriter")) return new java.io.PrintWriter(output);
                    return null;
                });
        boolean[] called = {false};
        filter.doFilter(request, response, (req, resp) -> {
            called[0] = true;
            boolean anonymousProarc = Boolean.parseBoolean(config.getProperty("proarc.connected"))
                    && (path.equals("/rest/v1/batch/engines") || path.equals("/rest/v1/batch/engines/")
                    || (httpMethod.equals("POST")
                    && (path.equals("/rest/v1/batch") || path.equals("/rest/v1/batch/"))));
            if (!path.equals("/auth/config") && !path.equals("/rest/v1/application")
                    && !path.equals("/rest/v1/application/") && !anonymousProarc) {
                var authenticated = (jakarta.servlet.http.HttpServletRequest) req;
                assertEquals("subject", authenticated.getUserPrincipal().getName());
                assertEquals("Bearer", authenticated.getAuthType());
                assertNotNull(authenticated.getAttribute(KeycloakAuthFilter.KEYCLOAK_CLAIMS));
            }
        });
        assertEquals(status[0] == 200, called[0]);
        if (status[0] != 200) assertTrue(output.toString().contains("\"error\""));
        return status[0];
    }

    @Test
    void acceptsOnlyConfiguredRealmRole() {
        Map<String, Object> claims = Map.of("realm_access", Map.of("roles", List.of("metacheck")));
        assertTrue(JWTUtils.hasRealmRole(claims, "metacheck"));
        assertFalse(JWTUtils.hasRealmRole(claims, "proarc"));
    }

    private MetacheckConfiguration configuration() throws Exception {
        Path path = tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME);
        try (var writer = Files.newBufferedWriter(path)) {
            config.store(writer, null);
        }
        return MetacheckConfigurationFactory.getInstance().create(
                Map.of(MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()));
    }

    private JWTClaimsSet.Builder claims(Realm realm) {
        return new JWTClaimsSet.Builder().issuer(realm.issuer).subject("subject").audience("proarc")
                .expirationTime(Date.from(Instant.now().plusSeconds(120))).claim("typ", "Bearer")
                .claim("azp", "proarc").claim("scope", "openid email")
                .claim("email", "user@example.org").claim("realm_access", Map.of("roles", List.of("proarc")));
    }

    private static String sign(JWTClaimsSet.Builder claims, RSAKey key) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims.build());
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static RSAKey key(String id) {
        try { return new RSAKeyGenerator(2048).keyID(id).generate(); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }

    private final class Realm {
        final String issuer;
        final AtomicInteger keyRequests = new AtomicInteger();
        final AtomicInteger userinfoRequests = new AtomicInteger();
        boolean active = true;
        int status = 200;
        String subject = "subject";
        String authorization;

        Realm(String name, RSAKey key) {
            String path = "/realms/" + name;
            issuer = "http://127.0.0.1:" + server.getAddress().getPort() + path;
            server.createContext(path + "/protocol/openid-connect/certs", exchange -> {
                keyRequests.incrementAndGet();
                byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.createContext(path + "/protocol/openid-connect/userinfo", exchange -> {
                userinfoRequests.incrementAndGet();
                authorization = exchange.getRequestHeaders().getFirst("Authorization");
                byte[] body = ("{\"sub\":\"" + subject + "\"}").getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(active ? status : 401, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
        }
    }
}
