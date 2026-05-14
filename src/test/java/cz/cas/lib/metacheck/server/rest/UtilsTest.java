package cz.cas.lib.metacheck.server.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

import cz.cas.lib.metacheck.utils.Utils;
import jakarta.ws.rs.WebApplicationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UtilsTest {

    @TempDir
    Path tempDir;

    @Test
    void validateParentPathNormalizesAllowedValues() {
        assertNull(Utils.validateParentPath(null));
        assertNull(Utils.validateParentPath(""));
        assertNull(Utils.validateParentPath("null"));
        assertNull(Utils.validateParentPath("/"));
        assertEquals("folder", Utils.validateParentPath("/folder"));
        assertEquals("folder/subfolder", Utils.validateParentPath("folder/subfolder"));
    }

    @Test
    void validateParentPathRejectsTraversalAndDoubleSlash() {
        assertThrows(IllegalArgumentException.class, () -> Utils.validateParentPath("../outside"));
        assertThrows(IllegalArgumentException.class, () -> Utils.validateParentPath("folder//child"));
    }

    @Test
    void toLikePatternTrimsAndWrapsValue() {
        assertNull(Utils.toLikePattern(null));
        assertNull(Utils.toLikePattern("   "));
        assertEquals("%batch%", Utils.toLikePattern(" batch "));
    }

    @Test
    void parseTimestampSupportsSqlAndIsoLocalDateTimeFormats() {
        Timestamp expected = Timestamp.valueOf("2026-05-12 10:15:30");

        assertEquals(expected, Utils.parseTimestamp("2026-05-12 10:15:30", "date"));
        assertEquals(expected, Utils.parseTimestamp("2026-05-12T10:15:30", "date"));
        assertNull(Utils.parseTimestamp(null, "date"));
        assertNull(Utils.parseTimestamp(" ", "date"));
    }

    @Test
    void parseTimestampRejectsInvalidValue() {
        assertThrows(WebApplicationException.class, () -> Utils.parseTimestamp("not-a-date", "date"));
    }

    @Test
    void folderDetectionTreatsDirectoryAsFolderAndFileAsNotFolder() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("folder"));
        Path file = Files.createFile(tempDir.resolve("file.txt"));

        assertTrue(Utils.isFolderOrFolderLink(folder));
        assertFalse(Utils.isFolderOrFolderLink(file));
    }

    @Test
    void resolveFolderLinkReturnsRegularPathWhenNoShortcutIsPresent() throws IOException {
        Path folder = Files.createDirectory(tempDir.resolve("folder"));

        assertEquals(folder, Utils.resolveFolderLink(folder));
    }

    @Test
    void toResponsePathBuildsRelativeFolderPath() {
        assertEquals("child", Utils.toResponsePath(null, Path.of("child")));
        assertEquals("parent/child", Utils.toResponsePath("parent", Path.of("child")));
        assertEquals("parent/child", Utils.toResponsePath("parent", Path.of("child")));
    }
}
