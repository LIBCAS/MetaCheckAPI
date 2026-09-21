package cz.cas.lib.metacheck.config;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class MetacheckConfiguration {

    private static final Logger LOG = LogManager.getLogger(MetacheckConfiguration.class);

    public static final String PROPERTY_USER_HOME = "user.home";
    public static final String PROPERTY_APP_HOME = "metacheck.home";
    public static final String ENV_APP_HOME = "METACHECK_HOME";
    public static final String DEFAULT_APP_HOME_NAME = ".metacheck";
    public static final String CONFIG_FILE_NAME = "metacheck.cfg";
    public static final String TEMPLATE_FILE_NAME = CONFIG_FILE_NAME + ".template";

    public static final String PROPERTY_APPLICATION_NAME = "metacheck.application.name";
    private static final String PROPERTY_APPLICATION_STATUS = "metacheck.application.status";
    private static final String PROPERTY_PROARC_CONNECTED = "proarc.connected";
    private static final String PROPERTY_PROARC_IMPORT_FOLDER = "proarc.importFolder";

    private static final String PROPERTY_METAKAT_BASE_URL = "metakat.baseUrl";
    private static final String PROPERTY_METAKAT_API_KEY = "metakat.apiKey";
    private static final String PROPERTY_METAKAT_POLL_INTERVAL_MS = "metakat.pollIntervalMs";
    private static final String PROPERTY_METAKAT_POLL_TIMEOUT_MS = "metakat.pollTimeoutMs";

    private static final String PROPERTY_FILE_IMAGE_EXTENSION = "file.imageExtension";
    private static final String PROPERTY_FILE_PREVIEW_EXTENSION = "file.previewExtension";
    private static final String PROPERTY_FILE_THUMBNAIL_EXTENSION = "file.thumbnailExtension";
    private static final String PROPERTY_FILE_ALTO_EXTENSION = "file.altoExtension";
    private static final String PROPERTY_FILE_OCR_EXTENSION = "file.ocrExtension";

    private static final String PROPERTY_ELEMENTS_ARTICLE = "metacheck.elements.article";
    private static final String PROPERTY_ELEMENTS_CHAPTER = "metacheck.elements.chapter";
    private static final String PROPERTY_ELEMENTS_ISSUE = "metacheck.elements.issue";
    private static final String PROPERTY_ELEMENTS_PAGE = "metacheck.elements.page";
    private static final String PROPERTY_ELEMENTS_SUPPLEMENT = "metacheck.elements.supplement";
    private static final String PROPERTY_ELEMENTS_TITLE = "metacheck.elements.title";
    private static final String PROPERTY_ELEMENTS_VOLUME = "metacheck.elements.volume";

    public static final String PROPERTY_CLIENT_CONFIG_PATH = "metacheck.client.configPath";

    public static final String PROPERTY_ELEMENTS_ARTICLE_DEFAULT = "pageIndexStart, pageIndexEnd, title, author, abstract, keywords";
    public static final String PROPERTY_ELEMENTS_CHAPTER_DEFAULT = "pageIndexStart, pageIndexEnd, title, subTitle, partNumber";
    public static final String PROPERTY_ELEMENTS_ISSUE_DEFAULT = "partNumber, dateIssued, title, subTitle, placeTerm, publisher, manufacturePublisher, manufacturePlaceTerm, redaktor";
    public static final String PROPERTY_ELEMENTS_PAGE_DEFAULT = "pageIndex, pageNumber, pageType, side, genre";
    public static final String PROPERTY_ELEMENTS_SUPPLEMENT_DEFAULT = "title, subTitle, partNumber, dateIssued, author, publisher, placeTerm";
    public static final String PROPERTY_ELEMENTS_TITLE_DEFAULT = "title, subTitle";
    public static final String PROPERTY_ELEMENTS_VOLUME_DEFAULT = "partNumber, partName, dateIssued, startDate, endDate, title, subTitle, edition, placeTerm, publisher, manufacturePublisher, manufacturePlaceTerm, author, illustrator, translator, editor, seriesName, seriesNumber";

    private static final String DEFAULT_TEMPLATE_RESOURCE = "cz/cas/lib/metacheck/config/metacheck.cfg.template";

    private final Map<String, String> environment;
    private final Path configHome;
    private final Properties configuration;

    MetacheckConfiguration(Map<String, String> environment) throws IOException {
        this.environment = Map.copyOf(environment);
        this.configHome = initConfigFolder(environment.get(PROPERTY_USER_HOME), environment.get(PROPERTY_APP_HOME));
        this.configuration = loadConfiguration();
    }

    public Path getConfigHome() {
        return configHome;
    }

    public Properties asProperties() {
        Properties copy = new Properties();
        copy.putAll(configuration);
        return copy;
    }

    Map<String, String> getEnvironment() {
        return environment;
    }

    public String getString(String key) {
        return resolve(configuration.getProperty(key), new HashSet<>());
    }

    public String getString(String key, String defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : value;
    }

    public int getInt(String key, int defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : Integer.parseInt(value);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String value = getString(key);
        return value == null ? defaultValue : Boolean.parseBoolean(value);
    }

    public String getApplicationName() {
        return getString(PROPERTY_APPLICATION_NAME, "Metacheck");
    }

    public String getApplicationStatus() {
        return getString(PROPERTY_APPLICATION_STATUS, "running");
    }

    public boolean isProarcConnected() {
        return getBoolean(PROPERTY_PROARC_CONNECTED, false);
    }

    public String getProarcImportFolder() {
        return getString(PROPERTY_PROARC_IMPORT_FOLDER, "proarc_import");
    }

    public String getMetakatBaseUrl() {
        return getString(PROPERTY_METAKAT_BASE_URL, "https://metakat.smart.lib.cas.cz");
    }

    public String getMetakatApiKey() {
        return requiredString(PROPERTY_METAKAT_API_KEY);
    }

    public String getFileImageExtension() {
        return getFileExtension(PROPERTY_FILE_IMAGE_EXTENSION, ".full.jpg");
    }

    public String getFilePreviewExtension() {
        return getFileExtension(PROPERTY_FILE_PREVIEW_EXTENSION, ".preview.jpg");
    }

    public String getFileThumbnailExtension() {
        return getFileExtension(PROPERTY_FILE_THUMBNAIL_EXTENSION, ".thumbnail.jpg");
    }

    public String getFileAltoExtension() {
        return getFileExtension(PROPERTY_FILE_ALTO_EXTENSION, ".xml");
    }

    public String getFileOcrExtension() {
        return getFileExtension(PROPERTY_FILE_OCR_EXTENSION, ".txt");
    }

    public int getMetakatPollIntervalMs() {
        return getInt(PROPERTY_METAKAT_POLL_INTERVAL_MS, 10_000);
    }

    public int getMetakatPollTimeoutMs() {
        return getInt(PROPERTY_METAKAT_POLL_TIMEOUT_MS, 3_600_000);
    }

    public String getClientConfigPath() {
        return getString(PROPERTY_CLIENT_CONFIG_PATH, "./metacheckClient.json");
    }

    public List<String> getElementsArticle() {
        String value = getString(PROPERTY_ELEMENTS_ARTICLE, PROPERTY_ELEMENTS_ARTICLE_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsChapter() {
        String value = getString(PROPERTY_ELEMENTS_CHAPTER, PROPERTY_ELEMENTS_CHAPTER_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsIssue() {
        String value = getString(PROPERTY_ELEMENTS_ISSUE, PROPERTY_ELEMENTS_ISSUE_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsPage() {
        String value = getString(PROPERTY_ELEMENTS_PAGE, PROPERTY_ELEMENTS_PAGE_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsSupplement() {
        String value = getString(PROPERTY_ELEMENTS_SUPPLEMENT, PROPERTY_ELEMENTS_SUPPLEMENT_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsTitle() {
        String value = getString(PROPERTY_ELEMENTS_TITLE, PROPERTY_ELEMENTS_TITLE_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getElementsVolume() {
        String value = getString(PROPERTY_ELEMENTS_VOLUME, PROPERTY_ELEMENTS_VOLUME_DEFAULT);
        return getValuesAsList(value);
    }

    public List<String> getValuesAsList(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split(","))
                .map(String::trim)
                .filter(element -> !element.isEmpty())
                .toList();
    }

    public void copyConfigTemplate() throws MetacheckConfigurationException {
        try {
            copyConfigTemplateImpl();
        } catch (IOException ex) {
            throw new MetacheckConfigurationException(String.valueOf(configHome), ex);
        }
    }

    private Properties loadConfiguration() throws IOException {
        Properties result = new Properties();
        loadTemplateProperties(result);

        Path userConfigPath = configHome.resolve(CONFIG_FILE_NAME);
        if (Files.exists(userConfigPath)) {
            checkFile(userConfigPath, true, false, true, null);
            LOG.info("Loading Metacheck configuration: {}", userConfigPath);
            loadProperties(result, userConfigPath);
        }

        result.setProperty(PROPERTY_USER_HOME, environment.getOrDefault(PROPERTY_USER_HOME, System.getProperty(PROPERTY_USER_HOME)));
        result.setProperty(PROPERTY_APP_HOME, configHome.toString());
        return result;
    }

    private static void loadTemplateProperties(Properties properties) throws IOException {
        try (InputStream resource = getTemplateResource()) {
            try (Reader reader = new InputStreamReader(resource, StandardCharsets.UTF_8)) {
                properties.load(reader);
            }
        }
    }

    private static void loadProperties(Properties properties, Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
    }

    private void copyConfigTemplateImpl() throws IOException {
        Files.createDirectories(configHome);
        Path target = configHome.resolve(TEMPLATE_FILE_NAME);
        if (Files.exists(target) && (!Files.isRegularFile(target) || !Files.isWritable(target))) {
            return;
        }
        try (InputStream resource = getTemplateResource()) {
            Files.copy(resource, target, StandardCopyOption.REPLACE_EXISTING);
        }
        LOG.info("Metacheck configuration template copied: {}", target);
    }

    private static InputStream getTemplateResource() {
        InputStream resource = MetacheckConfiguration.class.getClassLoader()
                .getResourceAsStream(DEFAULT_TEMPLATE_RESOURCE);
        if (resource == null) {
            throw new IllegalStateException(DEFAULT_TEMPLATE_RESOURCE);
        }
        return resource;
    }

    private String resolve(String value, Set<String> seen) {
        if (value == null) {
            return null;
        }
        int start = value.indexOf("${");
        while (start >= 0) {
            int end = value.indexOf('}', start + 2);
            if (end < 0) {
                return value;
            }
            String key = value.substring(start + 2, end);
            if (!seen.add(key)) {
                return value;
            }
            String replacement = findReplacement(key);
            if (replacement != null) {
                replacement = resolve(replacement, seen);
            } else {
                seen.remove(key);
                start = value.indexOf("${", end + 1);
                continue;
            }
            value = value.substring(0, start) + replacement + value.substring(end + 1);
            seen.remove(key);
            start = value.indexOf("${", start + replacement.length());
        }
        return value;
    }

    private String findReplacement(String key) {
        String replacement = configuration.getProperty(key);
        if (replacement != null) {
            return replacement;
        }
        if (key.startsWith("sys:")) {
            return System.getProperty(key.substring("sys:".length()));
        }
        return System.getProperty(key);
    }

    private String requiredString(String key) {
        String value = getString(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing configuration: " + key);
        }
        return value;
    }

    private String getFileExtension(String key, String defaultValue) {
        String extension = getString(key, defaultValue);
        if (extension == null || extension.isBlank()) {
            throw new IllegalArgumentException("File extension must not be blank: " + key);
        }
        String normalized = extension.trim().toLowerCase(Locale.ROOT);
        return normalized.startsWith(".") ? normalized : "." + normalized;
    }

    public static Path initConfigFolder(String userHome, String configPath) throws IOException {
        Path config;
        if (configPath != null && !configPath.isBlank()) {
            config = Paths.get(configPath);
        } else {
            Path home = initHome(userHome);
            config = home.resolve(DEFAULT_APP_HOME_NAME);
        }
        if (!Files.exists(config)) {
            Files.createDirectories(config);
        }
        checkFile(config, true, true, true, true);
        Path normalized = config.toAbsolutePath().normalize();
        LOG.debug("Metacheck config folder: {}", normalized);
        return normalized;
    }

    public static Path initHome(String home) throws IOException {
        String resolvedHome = home;
        if (resolvedHome == null || resolvedHome.isBlank()) {
            resolvedHome = System.getProperty(PROPERTY_USER_HOME);
        }
        Path homePath = Paths.get(resolvedHome);
        checkFile(homePath, true, true, true, true);
        return homePath.toAbsolutePath().normalize();
    }

    private static void checkFile(
            Path path,
            boolean mustExist,
            Boolean expectDirectory,
            Boolean expectCanRead,
            Boolean expectCanWrite
    ) throws IOException {
        if (Files.exists(path)) {
            if (expectDirectory != null) {
                if (expectDirectory && !Files.isDirectory(path)) {
                    throw new IOException("Not a folder: '" + path + "'");
                } else if (!expectDirectory && Files.isDirectory(path)) {
                    throw new IOException("Not a file: '" + path + "'");
                }
            }
            if (expectCanRead != null && expectCanRead != Files.isReadable(path)) {
                throw new IOException("Invalid read permission for: '" + path + "'");
            }
            if (expectCanWrite != null && expectCanWrite != Files.isWritable(path)) {
                throw new IOException("Invalid write permission for: '" + path + "'");
            }
        } else if (mustExist) {
            throw new IOException("Path not found: '" + path + "'");
        }
    }

    public File getAppHome() {
        return getConfigHome().toFile();
    }
}
