package cz.cas.lib.metacheck.db.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Timestamp;
import org.junit.jupiter.api.Test;

class VersionFilterTest {

    @Test
    void builderKeepsConfiguredValues() {
        Timestamp from = Timestamp.valueOf("2026-05-12 10:00:00");
        Timestamp to = Timestamp.valueOf("2026-05-12 11:00:00");

        VersionFilter filter = VersionFilter.builder()
                .id(1)
                .version(2)
                .datum(from)
                .datumFrom(from)
                .datumTo(to)
                .orderBy("version")
                .orderSort("asc")
                .limit(50)
                .offset(5)
                .build();

        assertEquals(Integer.valueOf(1), filter.getId());
        assertEquals(Integer.valueOf(2), filter.getVersion());
        assertEquals(from, filter.getDatum());
        assertEquals(from, filter.getDatumFrom());
        assertEquals(to, filter.getDatumTo());
        assertEquals("version", filter.getOrderBy());
        assertEquals("asc", filter.getOrderSort());
        assertEquals(Integer.valueOf(50), filter.getLimit());
        assertEquals(Integer.valueOf(5), filter.getOffset());
    }

    @Test
    void nullLimitAndOffsetUseDefaults() {
        VersionFilter filter = VersionFilter.builder()
                .limit(null)
                .offset(null)
                .build();

        assertEquals(Integer.valueOf(VersionFilter.DEFAULT_LIMIT), filter.getLimit());
        assertEquals(Integer.valueOf(VersionFilter.DEFAULT_OFFSET), filter.getOffset());
    }

    @Test
    void rejectsNegativeLimitAndOffset() {
        assertThrows(IllegalArgumentException.class, () -> VersionFilter.builder().limit(-1));
        assertThrows(IllegalArgumentException.class, () -> VersionFilter.builder().offset(-1));
    }

    @Test
    void emptyBuilderUsesDefaults() {
        VersionFilter filter = VersionFilter.builder().build();

        assertNull(filter.getId());
        assertNull(filter.getVersion());
        assertEquals(Integer.valueOf(VersionFilter.DEFAULT_LIMIT), filter.getLimit());
        assertEquals(Integer.valueOf(VersionFilter.DEFAULT_OFFSET), filter.getOffset());
    }
}
