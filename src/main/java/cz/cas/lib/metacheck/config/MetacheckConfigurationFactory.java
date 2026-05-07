package cz.cas.lib.metacheck.config;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class MetacheckConfigurationFactory {

    private static final Logger LOG = LogManager.getLogger(MetacheckConfigurationFactory.class);
    private static final MetacheckConfigurationFactory INSTANCE = new MetacheckConfigurationFactory();

    private MetacheckConfiguration defaultInstance;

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
        try {
            return new MetacheckConfiguration(environment);
        } catch (IOException ex) {
            throw new MetacheckConfigurationException(ex);
        }
    }

    public MetacheckConfiguration defaultInstance() throws MetacheckConfigurationException {
        if (defaultInstance == null) {
            defaultInstance = create();
        }
        return defaultInstance;
    }

    public void setDefaultInstance(MetacheckConfiguration config) {
        this.defaultInstance = config;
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
