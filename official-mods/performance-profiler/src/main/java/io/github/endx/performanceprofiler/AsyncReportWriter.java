package io.github.endx.performanceprofiler;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** One daemon owns report joins/writes; callers only enqueue immutable snapshots. */
final class AsyncReportWriter implements AutoCloseable {
    private final ExecutorService executor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "RFL performance report writer");
        thread.setDaemon(true);
        return thread;
    });

    void submit(Runnable write) { executor.execute(write); }

    /** Shutdown-hook only: ordinary F9 handling never waits for I/O. */
    @Override public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(3L, TimeUnit.SECONDS)) {
                System.err.println("[Performance Profiler] Report still pending during shutdown");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
