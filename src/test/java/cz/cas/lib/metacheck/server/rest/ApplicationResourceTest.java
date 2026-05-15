package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.server.rest.utils.ApiException;
import jakarta.ws.rs.core.Response;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplicationResourceTest {

    @TempDir
    private Path tempDir;

    @Test
    void clientConfigPathCanBeRelativeToAppHome() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                MetacheckConfiguration.PROPERTY_CLIENT_CONFIG_PATH + "=client/config.json\n");

        MetacheckConfiguration config = createConfig();

        assertEquals(tempDir.resolve("client/config.json").toAbsolutePath().normalize(),
                ApplicationResource.resolveClientConfigPath(config));
    }

    @Test
    void clientConfigPathCanBeAbsolute() throws Exception {
        Path clientConfig = tempDir.resolve("absolute-config.json").toAbsolutePath().normalize();
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                MetacheckConfiguration.PROPERTY_CLIENT_CONFIG_PATH + "=" + clientConfig.toString().replace('\\', '/') + "\n");

        MetacheckConfiguration config = createConfig();

        assertEquals(clientConfig, ApplicationResource.resolveClientConfigPath(config));
    }

    @Test
    void getClientConfigReturnsJsonFileContent() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                MetacheckConfiguration.PROPERTY_CLIENT_CONFIG_PATH + "=client-config.json\n");
        Files.writeString(tempDir.resolve("client-config.json"), "{\"apiUrl\":\"/rest/v1\"}");
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(createConfig());

        Response response = new ApplicationResource(null, null, null, null, null).getClientConfig();

        assertEquals(Response.Status.OK.getStatusCode(), response.getStatus());
        assertEquals("{\"apiUrl\":\"/rest/v1\"}", response.getEntity());
    }

    @Test
    void getClientConfigThrowsNotFoundForMissingFile() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                MetacheckConfiguration.PROPERTY_CLIENT_CONFIG_PATH + "=missing.json\n");
        MetacheckConfigurationFactory.getInstance().setDefaultInstance(createConfig());

        ApiException ex = assertThrows(ApiException.class,
                () -> new ApplicationResource(null, null, null, null, null).getClientConfig());

        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), ex.getResponse().getStatus());
        assertEquals("CLIENT_CONFIG_NOT_FOUND", ex.getCode());
    }

    private MetacheckConfiguration createConfig() throws Exception {
        return MetacheckConfigurationFactory.getInstance().create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));
    }
}
