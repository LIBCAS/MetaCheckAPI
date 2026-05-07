package cz.cas.lib.metacheck.db;

import cz.cas.lib.metacheck.db.dao.Transaction;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import javax.naming.InitialContext;
import javax.naming.NamingException;
import javax.sql.DataSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class DbUtils {

    private static final Logger LOG = LogManager.getLogger(DbUtils.class);

    public static DataSource getMetacheckSource() throws NamingException {
        DataSource source = InitialContext.doLookup("java:/comp/env/jdbc/metacheck");
        if (source == null) {
            throw new IllegalStateException("Cannot find 'jdbc/metacheck' resource!");
        }
        return source;
    }

    public static void close(Connection c) {
        close(c, false);
    }
    
    public static void close(Connection c, boolean rollback) {
        close(c, rollback, null);
    }
    
    public static void close(Connection c, String msg) {
        close(c, false, msg);
    }

    public static void close(Connection c, boolean rollback, String msg) {
        if (rollback) {
            rollback(c, msg);
        }
        try {
            c.close();
        } catch (SQLException ex) {
            LOG.error(msg, ex);
        }
    }

    public static void close(ResultSet rs) {
        try {
            rs.close();
        } catch (SQLException ex) {
            LOG.error("Failed to close result set.", ex);
        }
    }

    public static void close(Statement s) {
        try {
            s.close();
        } catch (SQLException ex) {
            LOG.error("Failed to close statement.", ex);
        }
    }

    public static void rollback(Connection c) {
        rollback(c, null);
    }
    
    public static void rollback(Connection c, String msg) {
        try {
            c.rollback();
        } catch (SQLException ex) {
            LOG.error(msg, ex);
        }
    }

    public static void close(Transaction transaction) {
        if (transaction != null) {
            transaction.close();
        }
    }

    public static void rollback(Transaction transaction) {
        if (transaction != null) {
            transaction.rollback();
        }
    }

    public static void commit(Transaction transaction) {
        if (transaction != null) {
            transaction.commit();
        }
    }
}
