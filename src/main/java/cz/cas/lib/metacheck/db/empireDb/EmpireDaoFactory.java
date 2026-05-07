package cz.cas.lib.metacheck.db.empireDb;

import cz.cas.lib.metacheck.db.dao.BatchDao;
import cz.cas.lib.metacheck.db.dao.DaoFactory;
import cz.cas.lib.metacheck.db.dao.VersionDao;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/**
 * A concrete implementation of the {@code DaoFactory} interface for creating and managing
 * Data Access Objects (DAO) required by the Empire application. This factory provides
 * specialized implementations of DAOs and transaction handling for the application's
 * database interactions.
 *
 * This class is tightly coupled to the {@code EmpireConfiguration} and utilizes the
 * {@code AltoEditorDatabase} schema as the underlying data source.
 *
 * Responsibilities:
 * - Initialize the underlying database schema using the provided configuration.
 * - Provide factory methods for creating specific DAO implementations such as
 *   {@code BatchDao}, {@code DigitalObjectDao}, and {@code UserDao}.
 * - Manage the lifecycle of SQL transactions.
 */
public final class EmpireDaoFactory implements DaoFactory {

    private final MetacheckDatabase database;
    private final EmpireConfiguration configuration;

    public EmpireDaoFactory(EmpireConfiguration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.database = Objects.requireNonNull(configuration.getSchema(), "configuration.getSchema()");
    }

    public MetacheckDatabase getDb() {
        return database;
    }

    @Override
    public void init() {
        try {
            database.init(configuration);
        } catch (SQLException ex) {
            throw wrap(ex);
        }
    }

    @Override
    public SqlTransaction createTransaction() {
        try {
            Connection connection = configuration.getConnection();
            connection.setAutoCommit(false);
            return new SqlTransaction(connection);
        } catch (SQLException ex) {
            throw wrap(ex);
        }
    }

    @Override
    public BatchDao createBatchDao() {
        return new EmpireBatchDao(database);
    }

    @Override
    public VersionDao createVersionDao() {
        return new EmpireVersionDao(database);
    }

    private static IllegalStateException wrap(SQLException ex) {
        return new IllegalStateException(ex);
    }
}
