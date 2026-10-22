package io.github.endx.performanceprofiler;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Deterministic frame/menu boundaries and blocked-writer regression coverage. */
public final class ProfilerTimingVerification {
    public static void main(String[] args) throws Exception {
        verifyMenuWithoutWorld();
        verifyNestedGameLoopDoesNotResetRender();
        verifyUiCorrelation();
        verifyAsynchronousReports();
        ProfilerKeyboardVerification.verify();
        System.out.println("Profiler menu/frame timing and asynchronous reporting verified");
    }

    private static void verifyMenuWithoutWorld() {
        FrameStatistics stats = new FrameStatistics();
        stats.updateStarted(ms(1));
        stats.updateFinished(ms(3));
        stats.renderStarted(ms(4));
        stats.renderFinished(ms(14));
        stats.renderStarted(ms(24));
        stats.renderFinished(ms(28));
        FrameStatistics.Snapshot snapshot = stats.snapshot();
        require(snapshot.gameLoop.samples == 0, "Menu must not manufacture world-loop samples");
        equal(snapshot.renderFrames.average, 20, "Full Slick frame interval");
        equal(snapshot.update.average, 2, "Update duration");
        equal(snapshot.render.average, 7, "Render duration");
        stats.reset();
        require(stats.snapshot().render.samples == 0, "Reset clears new metrics");
        require(snapshot.render.samples == 2, "Report snapshots are immutable");
        stats.renderFinished(ms(100));
        require(stats.snapshot().render.samples == 0, "Unpaired end ignored");
    }

    private static void verifyNestedGameLoopDoesNotResetRender() {
        FrameStatistics stats = new FrameStatistics();
        stats.renderStarted(ms(1));
        stats.frameStarted(ms(2));
        stats.frameFinished(ms(5));
        stats.renderFinished(ms(11));
        FrameStatistics.Snapshot snapshot = stats.snapshot();
        equal(snapshot.gameLoop.average, 3, "Legacy loop duration retained");
        equal(snapshot.render.average, 10, "Render includes world plus UI work");
    }

    private static void verifyUiCorrelation() {
        FrameStatistics stats = new FrameStatistics();
        stats.uiEventStarted(ms(1));
        stats.renderStarted(ms(2));
        stats.uiEventStarted(ms(3));
        stats.pageShown("C:\\private\\settings.rml?password=secret#fragment", ms(6));
        stats.renderFinished(ms(11));
        MenuTimingStatistics.Snapshot menu = stats.snapshot().menu;
        equal(menu.eventToShown.average, 5, "Nested dispatch must retain original start");
        equal(menu.eventToRenderEnd.average, 10, "UI dispatch to CPU render end");
        equal(menu.shownToRenderEnd.average, 5, "Shown to CPU render end");
        require("settings.rml".equals(menu.lastPage), "Do not retain paths/query arguments");
        require(menu.events == 2 && menu.pages == 1, "Separate observation counts");
        stats.renderStarted(ms(20));
        stats.pageShown("async.rml", ms(22));
        stats.renderFinished(ms(25));
        menu = stats.snapshot().menu;
        require(menu.eventToShown.samples == 1, "Do not attribute later async pages to old events");
        require(menu.shownToRenderEnd.samples == 2, "Unattributed page timing remains available");
        stats.uiEventStarted(ms(30));
        stats.reset();
        stats.renderStarted(ms(31));
        stats.renderFinished(ms(32));
        require(stats.snapshot().menu.eventToRenderEnd.samples == 0, "Reset cancels pending correlation");
    }

    private static void verifyAsynchronousReports() throws Exception {
        Path directory = Files.createTempDirectory("rfl-profiler-verification-");
        AsyncReportWriter writer = new AsyncReportWriter();
        CountDownLatch writerBlocked = new CountDownLatch(1);
        CountDownLatch releaseWriter = new CountDownLatch(1);
        CountDownLatch submitted = new CountDownLatch(1);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicReference<Path> report = new AtomicReference<>();
        SamplingSession session = new SamplingSession(Thread.currentThread());
        FrameStatistics stats = new FrameStatistics();
        stats.renderStarted(ms(1));
        stats.renderFinished(ms(4));
        FrameStatistics.Snapshot snapshot = stats.snapshot();
        try {
            writer.submit(() -> {
                require(Thread.currentThread().isDaemon(), "Report writer must be daemon");
                writerBlocked.countDown();
                await(releaseWriter);
            });
            require(writerBlocked.await(2, TimeUnit.SECONDS), "Writer entered blocking operation");
            Thread caller = new Thread(() -> {
                session.requestStop();
                writer.submit(() -> {
                    try {
                        report.set(session.stopAndWrite(directory, snapshot));
                    } catch (Throwable thrown) {
                        failure.set(thrown);
                    } finally {
                        completed.countDown();
                    }
                });
                submitted.countDown();
            }, "simulated game thread");
            caller.start();
            require(submitted.await(2, TimeUnit.SECONDS), "Submitting stop/save must not wait for blocked disk worker");
            require(completed.getCount() == 1, "Queued report must not run on caller thread");
            stats.reset();
            releaseWriter.countDown();
            require(completed.await(5, TimeUnit.SECONDS), "Report completed");
            if (failure.get() != null) throw new AssertionError(failure.get());
            String content = Files.readString(report.get(), StandardCharsets.UTF_8);
            require(content.contains("slickRenderSamples=1"), "Writer uses captured snapshot");
            require(content.contains("slickRenderAverageMs=3.00"), "Menu render metric exported");
            require(content.contains("not GPU present or input-to-photon"), "Report states timing limits");
            Path second = session.stopAndWrite(directory, snapshot);
            require(!second.equals(report.get()), "Reports saved in same second must not overwrite");
            caller.join();
        } finally {
            session.requestStop();
            releaseWriter.countDown();
            writer.close();
            try (java.util.stream.Stream<Path> files = Files.list(directory)) {
                for (Path file : (Iterable<Path>) files::iterator) Files.delete(file);
            }
            Files.delete(directory);
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("Latch timeout");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static long ms(long value) { return value * 1_000_000L; }
    private static void equal(double actual, double expected, String message) {
        require(Math.abs(actual - expected) < 0.00001, message + ": " + actual);
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
