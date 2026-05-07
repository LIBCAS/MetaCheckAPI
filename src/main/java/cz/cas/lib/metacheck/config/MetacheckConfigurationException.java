package cz.cas.lib.metacheck.config;

public class MetacheckConfigurationException extends Exception {

    public MetacheckConfigurationException(String message) {
        super(message);
    }

    public MetacheckConfigurationException(Throwable cause) {
        super(cause);
    }

    public MetacheckConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}
