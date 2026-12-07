package cz.cas.lib.metacheck.db.empireDb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cz.cas.lib.metacheck.db.dao.BatchDao;
import cz.cas.lib.metacheck.db.dao.Transaction;
import cz.cas.lib.metacheck.db.filter.BatchFilter;
import cz.cas.lib.metacheck.db.manager.VersionManager;
import cz.cas.lib.metacheck.db.model.Batch;
import cz.cas.lib.metacheck.db.model.Version;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

class EmpireDbIntegrationTest {

    @Test
    void initCreatesCurrentSchema() throws Exception {
        JdbcDataSource dataSource = createDataSource();
        EmpireDaoFactory factory = initFactory(dataSource);

        try (Connection connection = dataSource.getConnection()) {
            assertTrue(tableExists(connection, "metacheck_version"));
            assertTrue(tableExists(connection, "metacheck_batch"));
            assertTrue(columnExists(connection, "metacheck_batch", "proarc_batch_id"));
            assertEquals(MetacheckDatabase.VERSION, newestSchemaVersion(connection));
        }
        assertNotNull(factory.getDb());
    }

    @Test
    void batchDaoCreatesFindsFiltersAndDeletesBatch() throws Exception {
        JdbcDataSource dataSource = createDataSource();
        EmpireDaoFactory factory = initFactory(dataSource);

        Batch created = new Batch();
        created.setState(Batch.State.PLANNED);
        created.setPath("/data/batch-1");
        created.setLog("created");
        created.setProarcBatchId(42);
        created.setMetakatJobId("existing-job");
        created.setProcessingStep(Batch.ProcessingStep.DOWNLOADING);

        withTransactionVoid(factory, dao -> dao.update(created));

        assertNotNull(created.getId());
        assertNotNull(created.getCreateDate());
        assertNotNull(created.getUpdateDate());

        Optional<Batch> found = withTransactionResult(factory, dao -> dao.findById(created.getId()));
        assertTrue(found.isPresent());
        assertEquals(Batch.State.PLANNED, found.get().getState());
        assertEquals("/data/batch-1", found.get().getPath());
        assertEquals(Integer.valueOf(42), found.get().getProarcBatchId());
        assertEquals("existing-job", found.get().getMetakatJobId());
        assertEquals(Batch.ProcessingStep.DOWNLOADING, found.get().getProcessingStep());

        BatchFilter filter = BatchFilter.builder()
                .state(Batch.State.PLANNED)
                .proarcBatchId(42)
                .path("%batch-1")
                .build();

        List<Batch> filtered = withTransactionResult(factory, dao -> dao.findByFilter(filter));
        assertEquals(1, filtered.size());
        assertEquals("existing-job", filtered.getFirst().getMetakatJobId());
        assertEquals(Batch.ProcessingStep.DOWNLOADING, filtered.getFirst().getProcessingStep());
        assertEquals(Integer.valueOf(1), withTransactionResult(factory, dao -> Integer.valueOf(dao.countByFilter(filter))));

        withTransactionVoid(factory, dao -> dao.deleteById(created.getId()));
        assertTrue(withTransactionResult(factory, dao -> dao.findById(created.getId())).isEmpty());
    }

    @Test
    void batchDaoFiltersAndDeletesByMultipleIdsAndStates() throws Exception {
        JdbcDataSource dataSource = createDataSource();
        EmpireDaoFactory factory = initFactory(dataSource);

        Batch planned = batch("/data/planned", Batch.State.PLANNED, 10);
        Batch failed = batch("/data/failed", Batch.State.FAILED, 10);
        Batch generated = batch("/data/generated", Batch.State.GENERATED, 10);

        withTransactionVoid(factory, dao -> {
            dao.update(planned);
            dao.update(failed);
            dao.update(generated);
        });

        BatchFilter filter = BatchFilter.builder()
                .id(List.of(planned.getId(), failed.getId(), generated.getId()))
                .states(List.of(Batch.State.PLANNED, Batch.State.FAILED))
                .proarcBatchId(10)
                .build();

        List<Batch> filtered = withTransactionResult(factory, dao -> dao.findByFilter(filter));
        assertEquals(2, filtered.size());
        assertTrue(filtered.stream().anyMatch(batch -> planned.getId().equals(batch.getId())));
        assertTrue(filtered.stream().anyMatch(batch -> failed.getId().equals(batch.getId())));
        assertFalse(filtered.stream().anyMatch(batch -> generated.getId().equals(batch.getId())));
        assertEquals(Integer.valueOf(2), withTransactionResult(factory, dao -> Integer.valueOf(dao.countByFilter(filter))));

        withTransactionVoid(factory, dao -> dao.deleteByFilter(filter));

        assertTrue(withTransactionResult(factory, dao -> dao.findById(planned.getId())).isEmpty());
        assertTrue(withTransactionResult(factory, dao -> dao.findById(failed.getId())).isEmpty());
        assertTrue(withTransactionResult(factory, dao -> dao.findById(generated.getId())).isPresent());
    }

    @Test
    void initUpgradesVersionOneSchemaToCurrentSchema() throws Exception {
        JdbcDataSource dataSource = createDataSource();
        createVersionOneSchema(dataSource);

        EmpireDaoFactory factory = initFactory(dataSource);

        try (Connection connection = dataSource.getConnection()) {
            assertTrue(tableExists(connection, "metacheck_version"));
            assertTrue(tableExists(connection, "metacheck_batch"));
            assertTrue(columnExists(connection, "metacheck_batch", "proarc_batch_id"));
            assertEquals(MetacheckDatabase.VERSION, newestSchemaVersion(connection));
        }
        assertNotNull(factory.getDb());
    }

    @Test
    void versionManagerReturnsActualSchemaVersion() {
        JdbcDataSource dataSource = createDataSource();
        EmpireDaoFactory factory = initFactory(dataSource);
        VersionManager manager = new VersionManager(factory);

        Version actualVersion = manager.getActualVersion();

        assertNotNull(actualVersion);
        assertEquals(MetacheckDatabase.VERSION, actualVersion.getVersion());
    }

    @Test
    void upgradesVersionThreeWithoutLosingExistingBatchesAndCanInitializeAgain() throws Exception {
        JdbcDataSource dataSource = createDataSource();
        createVersionOneSchema(dataSource);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE metacheck_batch ADD COLUMN proarc_batch_id INTEGER");
            statement.execute("ALTER TABLE metacheck_batch ADD COLUMN engine VARCHAR(50)");
            statement.execute("INSERT INTO metacheck_version (datum, version) VALUES (CURRENT_TIMESTAMP, 3)");
            statement.execute("INSERT INTO metacheck_batch (create_date, update_date, state, path) "
                    + "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'FAILED', 'legacy-batch')");
        }
        EmpireDaoFactory factory = initFactory(dataSource);
        Batch batch = withTransactionResult(factory, dao -> dao.findByFilter(BatchFilter.builder().build())).getFirst();
        assertEquals("legacy-batch", batch.getPath());
        assertEquals(Batch.State.FAILED, batch.getState());
        org.junit.jupiter.api.Assertions.assertNull(batch.getMetakatJobId());
        org.junit.jupiter.api.Assertions.assertNull(batch.getProcessingStep());
        initFactory(dataSource);
        try (Connection connection = dataSource.getConnection()) {
            assertTrue(columnExists(connection, "metacheck_batch", "metakat_job_id"));
            assertTrue(columnExists(connection, "metacheck_batch", "processing_step"));
            assertEquals(4, newestSchemaVersion(connection));
        }
    }

    private static EmpireDaoFactory initFactory(DataSource dataSource) {
        EmpireDaoFactory factory = new EmpireDaoFactory(EmpireConfiguration.postgres(dataSource));
        factory.init();
        return factory;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {0, 1, 3})
    void versionThreeMigrationMustDisableAutoCommitBeforeCommitting(int existingColumns) throws Exception {
        JdbcDataSource dataSource = createDataSource();
        createVersionOneSchema(dataSource);
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("ALTER TABLE metacheck_batch ADD COLUMN proarc_batch_id INTEGER");
            statement.execute("ALTER TABLE metacheck_batch ADD COLUMN engine VARCHAR(50)");
            statement.execute("INSERT INTO metacheck_version (datum, version) VALUES (CURRENT_TIMESTAMP, 3)");
            if ((existingColumns & 1) != 0) {
                statement.execute("ALTER TABLE metacheck_batch ADD COLUMN metakat_job_id VARCHAR(200)");
            }
            if ((existingColumns & 2) != 0) {
                statement.execute("ALTER TABLE metacheck_batch ADD COLUMN processing_step VARCHAR(30)");
            }
        }
        initFactory(strictTransactions(dataSource));
        try (Connection connection = dataSource.getConnection()) {
            assertEquals(4, newestSchemaVersion(connection));
            assertTrue(columnExists(connection, "metacheck_batch", "metakat_job_id"));
            assertTrue(columnExists(connection, "metacheck_batch", "processing_step"));
        }
        initFactory(strictTransactions(dataSource));
    }

    /** H2 permits commit in auto-commit mode; PostgreSQL correctly rejects it. */
    private static DataSource strictTransactions(DataSource delegate) {
        return (DataSource) java.lang.reflect.Proxy.newProxyInstance(DataSource.class.getClassLoader(),
                new Class<?>[]{DataSource.class}, (proxy, method, args) -> {
                    Object value;
                    try {
                        value = method.invoke(delegate, args);
                    } catch (java.lang.reflect.InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                    if (!(value instanceof Connection connection)) {
                        return value;
                    }
                    return java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),
                            new Class<?>[]{Connection.class}, (connectionProxy, connectionMethod, connectionArgs) -> {
                                if (("commit".equals(connectionMethod.getName()) || "rollback".equals(connectionMethod.getName()))
                                        && connection.getAutoCommit()) {
                                    throw new SQLException("Cannot commit when autoCommit is enabled.");
                                }
                                try {
                                    return connectionMethod.invoke(connection, connectionArgs);
                                } catch (java.lang.reflect.InvocationTargetException ex) {
                                    throw ex.getCause();
                                }
                            });
                });
    }

    private static JdbcDataSource createDataSource() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("");
        return dataSource;
    }

    private static Batch batch(String path, Batch.State state, Integer proarcBatchId) {
        Batch batch = new Batch();
        batch.setPath(path);
        batch.setState(state);
        batch.setProarcBatchId(proarcBatchId);
        return batch;
    }

    private static void createVersionOneSchema(DataSource dataSource) throws SQLException {
        try (Connection connection = dataSource.getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE SEQUENCE IF NOT EXISTS VERSION_ID_SEQ");
            statement.execute("CREATE SEQUENCE IF NOT EXISTS METACHECKBATCH_ID_SEQ");
            statement.execute("""
                    CREATE TABLE metacheck_version (
                        id INTEGER DEFAULT nextval('VERSION_ID_SEQ') NOT NULL,
                        datum TIMESTAMP NOT NULL,
                        version INTEGER NOT NULL,
                        CONSTRAINT metacheck_version_pkey PRIMARY KEY (id)
                    )
                    """);
            statement.execute("""
                    CREATE TABLE metacheck_batch (
                        id INTEGER DEFAULT nextval('METACHECKBATCH_ID_SEQ') NOT NULL,
                        create_date TIMESTAMP NOT NULL,
                        update_date TIMESTAMP NOT NULL,
                        state VARCHAR(20) NOT NULL,
                        log TEXT,
                        path VARCHAR(2000),
                        CONSTRAINT metacheck_batch_pkey PRIMARY KEY (id)
                    )
                    """);
            statement.execute("INSERT INTO metacheck_version (datum, version) VALUES (CURRENT_TIMESTAMP, 1)");
        }
    }

    private static <T> T withTransactionResult(EmpireDaoFactory factory, DaoWork<T> work) {
        BatchDao dao = factory.createBatchDao();
        Transaction transaction = factory.createTransaction();
        dao.setTransaction(transaction);
        try {
            T result = work.execute(dao);
            transaction.commit();
            return result;
        } finally {
            transaction.close();
        }
    }

    private static void withTransactionVoid(EmpireDaoFactory factory, VoidDaoWork work) {
        BatchDao dao = factory.createBatchDao();
        Transaction transaction = factory.createTransaction();
        dao.setTransaction(transaction);
        try {
            work.execute(dao);
            transaction.commit();
        } finally {
            transaction.close();
        }
    }

    private static boolean tableExists(Connection connection, String tableName) throws SQLException {
        try (ResultSet tables = connection.getMetaData().getTables(null, null, null, new String[] {"TABLE"})) {
            while (tables.next()) {
                if (tableName.equalsIgnoreCase(tables.getString("TABLE_NAME"))) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean columnExists(Connection connection, String tableName, String columnName) throws SQLException {
        try (ResultSet columns = connection.getMetaData().getColumns(null, null, null, null)) {
            while (columns.next()) {
                if (tableName.equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && columnName.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return true;
                }
            }
            return false;
        }
    }

    private static int newestSchemaVersion(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT version FROM metacheck_version ORDER BY version DESC LIMIT 1")) {
            assertTrue(resultSet.next());
            return resultSet.getInt(1);
        }
    }

    @FunctionalInterface
    private interface DaoWork<T> {
        T execute(BatchDao dao);
    }

    @FunctionalInterface
    private interface VoidDaoWork {
        void execute(BatchDao dao);
    }
}
