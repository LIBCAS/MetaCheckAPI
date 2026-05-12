package cz.cas.lib.metacheck.db.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cz.cas.lib.metacheck.db.model.Batch;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class BatchFilterTest {

    @Test
    void builderKeepsConfiguredValues() {
        Timestamp from = Timestamp.valueOf("2026-05-12 10:00:00");
        Timestamp to = Timestamp.valueOf("2026-05-12 11:00:00");
        List<Integer> ids = List.of(1, 2);
        List<Batch.State> states = List.of(Batch.State.PLANNED, Batch.State.FAILED);

        BatchFilter filter = BatchFilter.builder()
                .id(ids)
                .states(states)
                .path("%batch%")
                .log("%error%")
                .proarcBatchId(42)
                .createDateFrom(from)
                .createDateTo(to)
                .updateDateFrom(from)
                .updateDateTo(to)
                .orderBy("createDate")
                .orderSort("desc")
                .limit(25)
                .offset(10)
                .build();

        assertEquals(ids, filter.getId());
        assertEquals(states, filter.getStates());
        assertEquals("%batch%", filter.getPath());
        assertEquals("%error%", filter.getLog());
        assertEquals(Integer.valueOf(42), filter.getProarcBatchId());
        assertEquals(from, filter.getCreateDateFrom());
        assertEquals(to, filter.getCreateDateTo());
        assertEquals(from, filter.getUpdateDateFrom());
        assertEquals(to, filter.getUpdateDateTo());
        assertEquals("createDate", filter.getOrderBy());
        assertEquals("desc", filter.getOrderSort());
        assertEquals(Integer.valueOf(25), filter.getLimit());
        assertEquals(Integer.valueOf(10), filter.getOffset());
    }

    @Test
    void stateShortcutCreatesSingleStateFilter() {
        BatchFilter filter = BatchFilter.builder()
                .state(Batch.State.GENERATED)
                .build();

        assertEquals(List.of(Batch.State.GENERATED), filter.getStates());
    }

    @Test
    void statesAreCopiedFromMutableInput() {
        ArrayList<Batch.State> states = new ArrayList<>();
        states.add(Batch.State.PLANNED);

        BatchFilter filter = BatchFilter.builder()
                .states(states)
                .build();
        states.add(Batch.State.FAILED);

        assertNotSame(states, filter.getStates());
        assertEquals(List.of(Batch.State.PLANNED), filter.getStates());
    }

    @Test
    void nullLimitAndOffsetUseDefaults() {
        BatchFilter filter = BatchFilter.builder()
                .limit(null)
                .offset(null)
                .build();

        assertEquals(Integer.valueOf(BatchFilter.DEFAULT_LIMIT), filter.getLimit());
        assertEquals(Integer.valueOf(BatchFilter.DEFAULT_OFFSET), filter.getOffset());
    }

    @Test
    void rejectsNegativeLimitAndOffset() {
        assertThrows(IllegalArgumentException.class, () -> BatchFilter.builder().limit(-1));
        assertThrows(IllegalArgumentException.class, () -> BatchFilter.builder().offset(-1));
    }

    @Test
    void emptyBuilderUsesDefaults() {
        BatchFilter filter = BatchFilter.builder().build();

        assertNull(filter.getId());
        assertNull(filter.getStates());
        assertEquals(Integer.valueOf(BatchFilter.DEFAULT_LIMIT), filter.getLimit());
        assertEquals(Integer.valueOf(BatchFilter.DEFAULT_OFFSET), filter.getOffset());
    }
}
