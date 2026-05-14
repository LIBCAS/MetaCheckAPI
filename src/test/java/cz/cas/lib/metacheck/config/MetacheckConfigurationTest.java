package cz.cas.lib.metacheck.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MetacheckConfigurationTest {

    @TempDir
    private Path tempDir;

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
                        + "file.imageExtension=full.JPG\n");

        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        assertEquals("running", config.getApplicationStatus());
        assertEquals(".full.jpg", config.getFileImageExtension());
        assertEquals(".xml", config.getFileAltoExtension());
        assertEquals(".txt", config.getFileOcrExtension());
        assertEquals(10_000, config.getMetakatPollIntervalMs());
        assertEquals(3_600_000, config.getMetakatPollTimeoutMs());
        assertEquals("http://metakat.example", config.getMetakatBaseUrl());
        assertEquals("test-key", config.getMetakatApiKey());
    }

    @Test
    void pageRequiredElementsAreParsedFromCommaSeparatedConfiguration() throws Exception {
        Files.writeString(tempDir.resolve(MetacheckConfiguration.CONFIG_FILE_NAME),
                "metacheck.requiredPageElements=pageIndex, pageNumber ,pageType, side,,\n");

        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_APP_HOME, tempDir.toString()
        ));

        assertEquals(List.of("pageIndex", "pageNumber", "pageType", "side"),
                config.getRequiredPageElements());
    }

    @Test
    void defaultConfigurationHomeUsesUserHome() throws Exception {
        MetacheckConfiguration config = new MetacheckConfiguration(Map.of(
                MetacheckConfiguration.PROPERTY_USER_HOME, tempDir.toString()
        ));

        assertEquals(tempDir.resolve(MetacheckConfiguration.DEFAULT_APP_HOME_NAME).toAbsolutePath().normalize(),
                config.getConfigHome());
    }
}
