package cz.cas.lib.metacheck.db.manager;

import cz.cas.lib.metacheck.db.dao.DaoFactory;
import cz.cas.lib.metacheck.db.dao.Transaction;
import cz.cas.lib.metacheck.db.dao.VersionDao;
import cz.cas.lib.metacheck.db.filter.VersionFilter;
import cz.cas.lib.metacheck.db.model.Version;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class VersionManager {

    private static final Logger LOG = LogManager.getLogger(VersionManager.class.getName());
    private static VersionManager INSTANCE;

    private final DaoFactory daos;

    public static void setInstance(DaoFactory daos) {
        INSTANCE = new VersionManager(daos);
    }

    public static VersionManager getInstance() {
        if (INSTANCE == null) {
            throw new IllegalStateException("set instance first!");
        }
        return INSTANCE;
    }

    public VersionManager(DaoFactory daos) {
        if (daos == null) {
            throw new NullPointerException("daos");
        }
        this.daos = daos;
    }

    public List<Version> findVersion(VersionFilter filter) {
        Objects.requireNonNull(filter, "filter must not be null");

        VersionDao dao = daos.createVersionDao();
        Transaction tx = daos.createTransaction();

        dao.setTransaction(tx);

        try {
            return dao.findByFilter(filter);
        } finally {
            tx.close();
        }
    }

    public int getVersionCount(VersionFilter filter) {
        Objects.requireNonNull(filter, "filter must not be null");

        VersionDao dao = daos.createVersionDao();
        Transaction tx = daos.createTransaction();

        dao.setTransaction(tx);

        try {
            return dao.countByFilter(filter);
        } finally {
            tx.close();
        }
    }

    public List<Version> getAllVersions() {
        List<Version> versions = findVersion(VersionFilter.builder()
                .orderBy("version")
                .orderSort("asc")
                .build());
        return versions;
    }

    public Version getActualVersion() {
        List<Version> versions = findVersion(VersionFilter.builder()
                .orderBy("version")
                .orderSort("desc")
                .limit(1)
                .build());
        return versions.isEmpty() ? null : versions.get(0);
    }
}
