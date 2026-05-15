package cz.cas.lib.metacheck.config;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class MetacheckConfigurationFactory {

    private static final Logger LOG = LogManager.getLogger(MetacheckConfigurationFactory.class);
    private static final MetacheckConfigurationFactory INSTANCE = new MetacheckConfigurationFactory();

    private MetacheckConfiguration defaultInstance;
    private Map<String, String> defaultEnvironment = new HashMap<>();
    private FileTime defaultConfigLastModified;

    public static MetacheckConfigurationFactory getInstance() {
        return INSTANCE;
    }

    public MetacheckConfiguration create() throws MetacheckConfigurationException {
        return create(new HashMap<>());
    }

    public MetacheckConfiguration create(Map<String, String> defaults) throws MetacheckConfigurationException {
        Map<String, String> environment = new HashMap<>(defaults);
        readParameter(MetacheckConfiguration.PROPERTY_USER_HOME, null, environment);
        readParameter(MetacheckConfiguration.PROPERTY_APP_HOME, MetacheckConfiguration.ENV_APP_HOME, environment);
        return createResolved(environment);
    }

    private MetacheckConfiguration createResolved(Map<String, String> environment) throws MetacheckConfigurationException {
        try {
            return new MetacheckConfiguration(environment);
        } catch (IOException ex) {
            throw new MetacheckConfigurationException(ex);
        }
    }

    public synchronized MetacheckConfiguration defaultInstance() throws MetacheckConfigurationException {
        if (defaultInstance == null) {
            setDefaultInstance(create());
        } else if (isDefaultConfigModified()) {
            LOG.info("Reloading Metacheck configuration.");
            setDefaultInstance(createResolved(defaultEnvironment));
        }
        return defaultInstance;
    }

    public synchronized void setDefaultInstance(MetacheckConfiguration config) {
        this.defaultInstance = config;
        this.defaultEnvironment = new HashMap<>(config.getEnvironment());
        this.defaultConfigLastModified = readLastModified(config);
    }

    private boolean isDefaultConfigModified() {
        FileTime lastModified = readLastModified(defaultInstance);
        return defaultConfigLastModified == null
                ? lastModified != null
                : !defaultConfigLastModified.equals(lastModified);
    }

    private static FileTime readLastModified(MetacheckConfiguration config) {
        Path configPath = config.getConfigHome().resolve(MetacheckConfiguration.CONFIG_FILE_NAME);
        if (!Files.exists(configPath)) {
            return null;
        }
        try {
            return Files.getLastModifiedTime(configPath);
        } catch (IOException ex) {
            LOG.warn("Cannot read Metacheck configuration timestamp: {}", configPath, ex);
            return null;
        }
    }

    private static void readParameter(String propertyName, String envName, Map<String, String> environment) {
        if (environment.get(propertyName) != null) {
            return;
        }
        String value = System.getProperty(propertyName);
        if (value == null && envName != null) {
            value = System.getenv(envName);
        }
        if (value != null) {
            environment.put(propertyName, value);
            LOG.info("Parameter {}: {}", propertyName, value);
        }
    }
}
