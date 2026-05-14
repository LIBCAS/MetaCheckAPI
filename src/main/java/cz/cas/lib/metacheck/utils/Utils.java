package cz.cas.lib.metacheck.utils;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Utils {

    private static final Logger LOG = LogManager.getLogger(Utils.class);
    private static final String WINDOWS_SHORTCUT_SUFFIX = ".lnk";
    private static final Pattern INVALID_PATH_CONTENT = Pattern.compile("\\.\\.|//");

    public static String validateParentPath(String parent) {
        if (parent == null || parent.length() == 0) {
            return null;
        }

        if ("null".equals(parent)) { // XXX fix parent param on client side
            return null;
        }

        // stop on dangerous chars; it could introduce vulnerability
        if (INVALID_PATH_CONTENT.matcher(parent).find()) {
            throw new IllegalArgumentException("Invalid 'parent' param! " + parent);
        }

        // parent must not be absolute path
        if (parent.charAt(0) == '/') {
            parent = (parent.length() == 1) ? null : parent.substring(1);
        }
        return parent;

    }

    public static String toLikePattern(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return "%" + value.trim() + "%";
    }

    public static Timestamp parseTimestamp(String value, String paramName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return Timestamp.valueOf(trimmed);
        } catch (IllegalArgumentException ex) {
            try {
                return Timestamp.valueOf(LocalDateTime.parse(trimmed));
            } catch (DateTimeParseException parseEx) {
                throw new WebApplicationException(
                        "Invalid '" + paramName + "' param. Expected 'yyyy-MM-dd HH:mm:ss' or ISO local date-time.",
                        Response.Status.BAD_REQUEST
                );
            }
        }
    }

    public static boolean isFolderOrFolderLink(java.nio.file.Path path) {
        if (Files.isDirectory(path)) {
            return true;
        }
        try {
            return isWindowsShortcut(path) && Files.isDirectory(resolveWindowsShortcut(path));
        } catch (IOException | RuntimeException ex) {
            LOG.debug("Cannot resolve folder shortcut: {}", path, ex);
            return false;
        }
    }

    public static Path resolveFolderPath(String customPath) throws IOException {
        MetacheckConfiguration config = defaultConfiguration();
        return resolveFolderPath(config, customPath);
    }

    public static Path resolveFolderPath(MetacheckConfiguration config, String customPath) throws IOException {
        Path appHome = config.getConfigHome().toAbsolutePath().normalize();
        Path folder;
        if (customPath == null) {
            folder = appHome;
        } else {
            Path configuredPath = Paths.get(customPath);
            folder = configuredPath.isAbsolute()
                    ? configuredPath.toAbsolutePath().normalize()
                    : appHome.resolve(configuredPath).normalize();
        }

        if (!folder.startsWith(appHome)) {
            throw new IOException("Folder must be inside appHome: " + folder);
        }
        return Utils.resolveFolderLink(folder);
    }

    public static Path resolveImageFolderPath(Path batchFolder) throws IOException {
        MetacheckConfiguration config = defaultConfiguration();
        return resolveImageFolderPath(config, batchFolder);
    }

    public static Path resolveImageFolderPath(MetacheckConfiguration config, Path batchFolder) throws IOException {
        if (!config.isProarcConnected()) {
            LOG.info("ProArc is not connected, processing directly in batch folder: {}", batchFolder);
            return batchFolder;
        }

        Path configured = Paths.get(config.getProarcImportFolder());
        Path importFolder = configured.isAbsolute()
                ? configured.toAbsolutePath().normalize()
                : batchFolder.resolve(configured).normalize();
        importFolder = Utils.resolveFolderLink(importFolder);
        if (!Files.isDirectory(importFolder)) {
            LOG.info("ProArc import folder not found, processing images directly in batch folder: {}", importFolder);
            return batchFolder;
        }
        LOG.info("Processing images from ProArc import folder: {}", importFolder);
        return importFolder;
    }

    private static MetacheckConfiguration defaultConfiguration() throws IOException {
        try {
            return MetacheckConfigurationFactory.getInstance().defaultInstance();
        } catch (MetacheckConfigurationException ex) {
            LOG.error("Cannot get configuration: {}", ex);
            ex.printStackTrace();
            throw new IOException(ex.getMessage(), ex);
        }
    }

    public static java.nio.file.Path resolveFolderLink(java.nio.file.Path path) throws IOException {
        java.nio.file.Path current = path.getRoot();
        for (java.nio.file.Path part : path) {
            current = current == null ? part : current.resolve(part);
            if (isWindowsShortcut(current)) {
                java.nio.file.Path target = resolveWindowsShortcut(current);
                if (target != null && Files.isDirectory(target)) {
                    current = target.toAbsolutePath().normalize();
                }
            }
        }
        return current;
    }

    private static boolean isWindowsShortcut(java.nio.file.Path path) {
        String fileName = path.getFileName() == null ? "" : path.getFileName().toString();
        return fileName.toLowerCase().endsWith(WINDOWS_SHORTCUT_SUFFIX) && Files.isRegularFile(path);
    }

    private static java.nio.file.Path resolveWindowsShortcut(java.nio.file.Path shortcut) throws IOException {
        byte[] bytes = Files.readAllBytes(shortcut);
        if (bytes.length < 0x4c || readInt(bytes, 0) != 0x4c) {
            return null;
        }

        int linkFlags = readInt(bytes, 0x14);
        int offset = 0x4c;
        if ((linkFlags & 0x00000001) != 0) {
            if (bytes.length < offset + 2) {
                return null;
            }
            offset += Short.toUnsignedInt(readShort(bytes, offset)) + 2;
        }

        if ((linkFlags & 0x00000002) == 0 || bytes.length < offset + 0x1c) {
            return null;
        }

        int linkInfoSize = readInt(bytes, offset);
        int linkInfoHeaderSize = readInt(bytes, offset + 4);
        if (linkInfoSize <= 0 || bytes.length < offset + linkInfoSize) {
            return null;
        }

        String localBasePath = null;
        String commonPathSuffix = null;
        if (linkInfoHeaderSize >= 0x24) {
            localBasePath = readNullTerminatedString(bytes, offset + readInt(bytes, offset + 0x1c), offset + linkInfoSize, StandardCharsets.UTF_16LE);
            commonPathSuffix = readNullTerminatedString(bytes, offset + readInt(bytes, offset + 0x24), offset + linkInfoSize, StandardCharsets.UTF_16LE);
        }
        if (localBasePath == null) {
            localBasePath = readNullTerminatedString(bytes, offset + readInt(bytes, offset + 0x10), offset + linkInfoSize, Charset.defaultCharset());
        }
        if (commonPathSuffix == null) {
            commonPathSuffix = readNullTerminatedString(bytes, offset + readInt(bytes, offset + 0x18), offset + linkInfoSize, Charset.defaultCharset());
        }

        if (localBasePath == null || localBasePath.isBlank()) {
            return null;
        }
        String target = appendPath(localBasePath, commonPathSuffix);
        return java.nio.file.Path.of(target).toAbsolutePath().normalize();
    }

    private static short readShort(byte[] bytes, int offset) {
        return ByteBuffer.wrap(bytes, offset, Short.BYTES).order(ByteOrder.LITTLE_ENDIAN).getShort();
    }

    private static int readInt(byte[] bytes, int offset) {
        return ByteBuffer.wrap(bytes, offset, Integer.BYTES).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    private static String readNullTerminatedString(byte[] bytes, int offset, int limit, Charset charset) {
        if (offset <= 0 || offset >= limit || offset >= bytes.length) {
            return null;
        }
        int end = offset;
        if (StandardCharsets.UTF_16LE.equals(charset)) {
            while (end + 1 < limit && end + 1 < bytes.length) {
                if (bytes[end] == 0 && bytes[end + 1] == 0) {
                    break;
                }
                end += 2;
            }
        } else {
            while (end < limit && end < bytes.length && bytes[end] != 0) {
                end++;
            }
        }
        if (end <= offset) {
            return null;
        }
        return new String(bytes, offset, end - offset, charset);
    }

    private static String appendPath(String base, String suffix) {
        if (suffix == null || suffix.isBlank() || base.endsWith(suffix)) {
            return base;
        }
        if (base.endsWith("\\") || base.endsWith("/") || suffix.startsWith("\\") || suffix.startsWith("/")) {
            return base + suffix;
        }
        return base + File.separator + suffix;
    }

    public static String toResponsePath(String parentPath, java.nio.file.Path childPath) {
        String childName = childPath.getFileName().toString();
        if (parentPath == null || parentPath.isBlank()) {
            return childName;
        }
        return parentPath.replace(File.separatorChar, '/') + "/" + childName;
    }
}
