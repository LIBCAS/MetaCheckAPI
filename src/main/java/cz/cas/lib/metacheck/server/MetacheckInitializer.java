package cz.cas.lib.metacheck.server;

import cz.cas.lib.metacheck.config.MetacheckConfiguration;
import cz.cas.lib.metacheck.config.MetacheckConfigurationException;
import cz.cas.lib.metacheck.config.MetacheckConfigurationFactory;
import cz.cas.lib.metacheck.db.DbUtils;
import cz.cas.lib.metacheck.db.dao.DaoFactory;
import cz.cas.lib.metacheck.db.empireDb.EmpireConfiguration;
import cz.cas.lib.metacheck.db.empireDb.EmpireDaoFactory;
import cz.cas.lib.metacheck.db.manager.BatchManager;
import cz.cas.lib.metacheck.db.manager.VersionManager;
import cz.cas.lib.metacheck.process.Process;
import cz.cas.lib.metacheck.process.ProcessDispatcher;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.naming.NamingException;
import javax.sql.DataSource;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public final class MetacheckInitializer {

    private static final Logger LOG = LogManager.getLogger(MetacheckInitializer.class);
    private static final MetacheckInitializer INSTANCE = new MetacheckInitializer();

    private final ExecutorService executor;
    private Future<Void> asyncTask;
    private DaoFactory daoFactory;
    private ProcessDispatcher processDispatcher;

    public static MetacheckInitializer getInstance() {
        return INSTANCE;
    }

    private MetacheckInitializer() {
        executor = Executors.newSingleThreadExecutor();
    }

    public synchronized void start(Map<String, String> env) {
        MetacheckConfiguration config = initConfig(env);
        initMetacheckDb();
        LOG.info("Starting Metacheck with configuration home: {}", config.getConfigHome());
        initProcessDispatcher();
        asyncTask = executor.submit(() -> {
            LOG.debug("Metacheck environment: {}", env);
            return null;
        });
        executor.shutdown();
    }

    public void isReady() throws Exception {
        Future<Void> task = asyncTask;
        if (task != null) {
            task.get(2, TimeUnit.MINUTES);
        }
    }

    public void destroy() {
        LOG.info("Stopping Metacheck");
        if (processDispatcher != null) {
            processDispatcher.stop();
            processDispatcher = null;
        }
        daoFactory = null;
    }

    private MetacheckConfiguration initConfig(Map<String, String> env) {
        try {
            MetacheckConfigurationFactory configFactory = MetacheckConfigurationFactory.getInstance();
            MetacheckConfiguration config = configFactory.create(env);
            configFactory.setDefaultInstance(config);
            config.copyConfigTemplate();
            return configFactory.defaultInstance();
        } catch (MetacheckConfigurationException ex) {
            throw new IllegalStateException("Metacheck configuration initialization failed.", ex);
        }
    }

    private DataSource initMetacheckDb() {
        try {
            DataSource dataSource = DbUtils.getMetacheckSource();
            daoFactory = new EmpireDaoFactory(EmpireConfiguration.postgres(dataSource));
            daoFactory.init();
            BatchManager.setInstance(daoFactory);
            VersionManager.setInstance(daoFactory);
            return dataSource;
        } catch (NamingException ex) {
            throw new IllegalStateException("Nebylo vytvoreno spojeni na databazi.");
        }
    }

    private void initProcessDispatcher() {
        BatchManager batchManager = BatchManager.getInstance();
        processDispatcher = ProcessDispatcher.getDefault();
        processDispatcher.init();
        Process.resumeAll(batchManager, processDispatcher);
    }
}
