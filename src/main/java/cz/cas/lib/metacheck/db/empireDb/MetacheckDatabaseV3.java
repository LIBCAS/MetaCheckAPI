package cz.cas.lib.metacheck.db.empireDb;

import java.sql.Connection;
import java.sql.SQLException;
import org.apache.empire.db.DBCmdType;
import org.apache.empire.db.DBSQLScript;

final class MetacheckDatabaseV3 {
    private MetacheckDatabaseV3() {
    }

    static int upgradeToVersion4(int version, MetacheckDatabase schema, Connection connection) throws SQLException {
        if (version != 3) {
            return version;
        }
        // JNDI/DataSource connections may default to auto-commit, unlike our DriverManager connections.
        connection.setAutoCommit(false);
        try {
            DBSQLScript script = new DBSQLScript();
            var driver = schema.getDriver();
            boolean changed = false;
            for (var column : java.util.List.of(schema.tableBatch.metakatJobId, schema.tableBatch.processingStep)) {
                // A previous attempt in auto-commit mode may already have created some columns.
                if (!columnExists(connection, schema.tableBatch.getName(), column.getName())) {
                    driver.getDDLScript(DBCmdType.CREATE, column, script);
                    changed = true;
                }
            }
            if (changed) {
                script.executeAll(driver, connection);
            }
            schema.initVersion(connection, 4);
            connection.commit();
            return 4;
        } catch (SQLException | RuntimeException ex) {
            try {
                connection.rollback();
            } catch (SQLException rollbackError) {
                ex.addSuppressed(rollbackError);
            }
            throw ex;
        }
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (var columns = connection.getMetaData().getColumns(connection.getCatalog(), connection.getSchema(), null, null)) {
            while (columns.next()) {
                if (table.equalsIgnoreCase(columns.getString("TABLE_NAME"))
                        && column.equalsIgnoreCase(columns.getString("COLUMN_NAME"))) {
                    return true;
                }
            }
            return false;
        }
    }
}
