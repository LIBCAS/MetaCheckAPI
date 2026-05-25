package cz.cas.lib.metacheck.process;

import java.lang.Thread.UncaughtExceptionHandler;
import java.sql.Timestamp;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.RunnableFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * Dispatcher controlling scheduling of {@link Process} instances.
 *
 * <p>It follows the same shape as ProArc's import dispatcher: a singleton
 * facade over a single-thread executor, with restart and graceful stop
 * support.</p>
 */
public final class ProcessDispatcher {

    private static final Logger LOG = LogManager.getLogger(ProcessDispatcher.class);
    private static ProcessDispatcher INSTANCE = new ProcessDispatcher();

    private final int threadCount;
    private final Map<Integer, Future<Process>> scheduledProcesses = new ConcurrentHashMap<>();
    private ExecutorService pool;

    public ProcessDispatcher() {
        this(1);
    }

    ProcessDispatcher(int threadCount) {
        if (threadCount < 1) {
            throw new IllegalArgumentException("threadCount: " + threadCount);
        }
        this.threadCount = threadCount;
    }

    public static ProcessDispatcher getDefault() {
        return INSTANCE;
    }

    public static void setDefault(ProcessDispatcher dispatcher) {
        INSTANCE = dispatcher;
    }

    public synchronized void init() {
        if (pool == null || pool.isShutdown()) {
            pool = newThreadPool();
        }
    }

    public void stop() {
        stop(60, TimeUnit.SECONDS);
    }

    public void stopNow() {
        stop(5, TimeUnit.SECONDS);
    }

    public synchronized void stop(long timeout, TimeUnit unit) {
        if (pool == null) {
            return;
        }
        pool.shutdown();
        try {
            if (!pool.awaitTermination(timeout, unit)) {
                pool.shutdownNow();
                if (!pool.awaitTermination(timeout, unit)) {
                    LOG.error("ProcessDispatcher thread pool did not terminate");
                }
            }
        } catch (InterruptedException ex) {
            pool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    public Future<Process> addProcess(Process process) {
        Future<Process> future = addTask(process);
        scheduledProcesses.put(process.getBatch().getId(), future);
        return future;
    }

    public boolean cancelProcess(Integer batchId) {
        Future<Process> future = scheduledProcesses.remove(batchId);
        return future != null && future.cancel(true);
    }

    <T extends Runnable> Future<T> addTask(T task) {
        checkRunning();
        return pool.submit(new ExceptionHandlingTask(task), task);
    }

    private synchronized void checkRunning() {
        if (pool == null) {
            throw new IllegalStateException("needs init");
        }
        if (pool.isShutdown()) {
            pool = newThreadPool();
        }
    }

    private ExecutorService newThreadPool() {
        return new ThreadPoolExecutor(
                threadCount,
                threadCount,
                0L,
                TimeUnit.MILLISECONDS,
                new PriorityBlockingQueue<>(11, new ProcessFutureComparator()),
                new ProcessDispatcherThreadFactory()
        ) {
            @Override
            protected <T> RunnableFuture<T> newTaskFor(Runnable runnable, T value) {
                RunnableFuture<T> task = super.newTaskFor(runnable, value);
                return new ProcessFuture<>(task, (Process) value);
            }
        };
    }

    private static final class ExceptionHandlingTask implements Runnable {

        private final Runnable delegate;

        private ExceptionHandlingTask(Runnable delegate) {
            this.delegate = delegate;
        }

        @Override
        public void run() {
            try {
                delegate.run();
            } catch (Throwable t) {
                Thread thread = Thread.currentThread();
                thread.getUncaughtExceptionHandler().uncaughtException(thread, t);
            }
        }
    }

    private static final class ProcessDispatcherThreadFactory implements ThreadFactory {

        private final ThreadFactory factory = Executors.defaultThreadFactory();

        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = factory.newThread(runnable);
            thread.setName(ProcessDispatcher.class.getSimpleName() + '-' + thread.getName());
            thread.setUncaughtExceptionHandler(new ProcessDispatcherExceptionHandler(thread.getUncaughtExceptionHandler()));
            return thread;
        }
    }

    private static final class ProcessDispatcherExceptionHandler implements UncaughtExceptionHandler {

        private final UncaughtExceptionHandler delegate;

        private ProcessDispatcherExceptionHandler(UncaughtExceptionHandler delegate) {
            this.delegate = delegate;
        }

        @Override
        public void uncaughtException(Thread thread, Throwable throwable) {
            LOG.error(thread.getName(), throwable);
            if (delegate != null) {
                delegate.uncaughtException(thread, throwable);
            }
        }
    }

    private static final class ProcessFutureComparator implements Comparator<Runnable> {

        @Override
        public int compare(Runnable first, Runnable second) {
            if (first == second) {
                return 0;
            }
            if (first == null) {
                return -1;
            }
            if (second == null) {
                return 1;
            }
            Timestamp firstCreated = ((ProcessFuture<?>) first).getCreatedDate();
            Timestamp secondCreated = ((ProcessFuture<?>) second).getCreatedDate();
            if (firstCreated == null && secondCreated == null) {
                return 0;
            }
            if (firstCreated == null) {
                return -1;
            }
            if (secondCreated == null) {
                return 1;
            }
            return firstCreated.compareTo(secondCreated);
        }
    }

    private static final class ProcessFuture<T> implements RunnableFuture<T> {

        private final RunnableFuture<T> delegate;
        private final Process process;

        private ProcessFuture(RunnableFuture<T> delegate, Process process) {
            this.delegate = delegate;
            this.process = process;
        }

        private Timestamp getCreatedDate() {
            return process.getBatch().getCreateDate();
        }

        @Override
        public void run() {
            delegate.run();
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return delegate.cancel(mayInterruptIfRunning);
        }

        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }

        @Override
        public boolean isDone() {
            return delegate.isDone();
        }

        @Override
        public T get() throws InterruptedException, ExecutionException {
            return delegate.get();
        }

        @Override
        public T get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
            return delegate.get(timeout, unit);
        }
    }
}
