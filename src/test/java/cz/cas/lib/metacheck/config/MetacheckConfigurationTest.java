package cz.cas.lib.metacheck.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MetacheckConfigurationTest {

    @TempDir
    private Path tempDir;

    @Test
    void keycloakRoleDefaultsToProarcAndCanBeOverridden() throws Exception {
        var factory = MetacheckConfigurationFactory.getInstance();
        var env = Map.of(MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString());
        assertEquals("proarc", factory.create(env).getKeycloakRequiredRole());
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "keycloak.requiredRole=metacheck\n");
        assertEquals("metacheck", factory.create(env).getKeycloakRequiredRole());
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "keycloak.requiredRole=  \n");
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> factory.create(env).getKeycloakRequiredRole());
    }

    @Test
    void copiesTemplateToConfigurationHome() throws Exception {
        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        config.copyConfigTemplate();

        Path template = tempDir.resolve(MetacheckConfiguration.TEMPLATE_FILE_NAME);
        assertTrue(Files.exists(template));
        assertTrue(Files.readString(template).contains("metacheck.application.name=Metacheck"));
    }

    @Test
    void userConfigurationOverridesDefaults() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.application.name=Custom Metacheck\n"
                        + "metacheck.test.path=${metacheck.home}/data\n"
                        + "metacheck.test.unknown=${unknown}/data\n");

        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        assertEquals("Custom Metacheck", config.getString(MetacheckConfiguration.PROPERTY_APPLICATION_NAME));
        assertEquals("Custom Metacheck", config.getApplicationName());
        assertEquals(tempDir.toAbsolutePath().normalize() + "/data", config.getString("metacheck.test.path"));
        assertEquals("${unknown}/data", config.getString("metacheck.test.unknown"));
    }

    @Test
    void typedGettersUseSharedDefaultsAndNormalizeExtensions() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metakat.baseUrl=http://metakat.example\n"
                        + "metakat.apiKey=test-key\n"
                        + "file.imageExtension=full.JPG\n"
                        + "file.previewExtension=preview.JPG\n"
                        + "file.thumbnailExtension=thumbnail.JPG\n");

        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        assertEquals("running", config.getApplicationStatus());
        assertEquals(".full.jpg", config.getFileImageExtension());
        assertEquals(".preview.jpg", config.getFilePreviewExtension());
        assertEquals(".thumbnail.jpg", config.getFileThumbnailExtension());
        assertEquals(".xml", config.getFileAltoExtension());
        assertEquals(".txt", config.getFileOcrExtension());
        assertEquals(10_000, config.getMetakatPollIntervalMs());
        assertEquals(3_600_000, config.getMetakatPollTimeoutMs());
        assertEquals("http://metakat.example", config.getMetakatBaseUrl());
        assertEquals("test-key", config.getMetakatApiKey());
    }

    @Test
    void pageAllElementsAreParsedFromCommaSeparatedConfiguration() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.elements.page=pageIndex, pageNumber ,pageType, side,,\n");

        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        assertEquals(List.of("pageIndex", "pageNumber", "pageType", "side"),
                config.getElementsPage());
    }

    @Test
    void defaultConfigurationHomeUsesUserHome() throws Exception {
        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_USER_HOME, tempDir.toString()
        ));

        assertEquals(tempDir.resolve(MetacheckConfiguration.DEFAULT_APP_HOME_NAME).toAbsolutePath().normalize(),
                config.getConfigHome());
    }

    @Test
    void defaultConfigurationReloadsWhenUserConfigurationChanges() throws Exception {
        Path configPath = tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME);
        Files.writeString(configPath, "metacheck.application.name=Original\n");

        MetacheckConfigurationFactory factory = MetacheckConfigurationFactory.getInstance();
        factory.setDefaultInstance(factory.create(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        )));

        assertEquals("Original", factory.defaultInstance().getApplicationName());

        Files.writeString(configPath, "metacheck.application.name=Changed\n");
        Files.setLastModifiedTime(configPath, FileTime.fromMillis(System.currentTimeMillis() + 2_000));

        assertEquals("Changed", factory.defaultInstance().getApplicationName());
    }
}
