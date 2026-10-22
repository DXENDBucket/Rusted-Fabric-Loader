package io.github.endx.performanceprofiler;

import io.github.endx.rustedfabricapi.api.client.input.ModKeyBinding;
import io.github.endx.rustedfabricapi.api.client.input.KeyboardInput;
import io.github.endx.rustedfabricapi.api.client.render.DrawStyle;
import io.github.endx.rustedfabricapi.api.client.render.HudDrawContext;

import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PerformanceProfilerRuntime {
    private static final DrawStyle TITLE = DrawStyle.text(0xff7ee787, 14.0f);
    private static final DrawStyle TEXT = DrawStyle.text(0xfff0f3f6, 13.0f);
    private static final DrawStyle WARN = DrawStyle.text(0xffffc857, 13.0f);
    private static final int BACKGROUND = 0xcc10151c;
    private static final int BORDER = 0xff44ff66;

    private static final float LEFT = 18.0f;
    private static final float TOP = 72.0f;
    private static final long PANEL_REFRESH_NANOS = 250_000_000L;

    private final FrameStatistics statistics = new FrameStatistics();
    private final AsyncReportWriter reportWriter = new AsyncReportWriter();
    private Path profileDirectory;
    private ModKeyBinding hudBinding;
    private ModKeyBinding samplingBinding;
    private boolean installed;
    private boolean hudVisible;
    private ProfilerKeyControls keyControls;
    private boolean slickUpdatesObserved;
    private boolean closed;
    private volatile boolean saving;
    private long panelRefreshedAt;
    private FrameStatistics.Snapshot panelSnapshot;
    private long panelHeapUsed;
    private long panelHeapCommitted;
    private long panelHeapMax;
    private long panelGcCount;
    private long panelGcTime;
    private Map<String, Long> panelVulkanStatistics = Collections.emptyMap();
    private Method vulkanStatisticsMethod;
    private boolean vulkanStatisticsResolved;
    private Thread gameThread;
    private SamplingSession sampling;
    private volatile String status = "F9 starts a sampling report";

    void install(Path gameDirectory, ModKeyBinding hud, ModKeyBinding samplingBinding) {
        if (installed) return;
        this.profileDirectory = gameDirectory.resolve(".rusted-fabric").resolve("profiles");
        this.hudBinding = hud;
        this.samplingBinding = samplingBinding;
        this.keyControls = new ProfilerKeyControls(
                () -> hud.nativeAction().orElse(null),
                () -> samplingBinding.nativeAction().orElse(null),
                () -> hudVisible = !hudVisible, this::toggleSampling);
        this.installed = true;
    }

    void frameStarted() {
        long now = System.nanoTime();
        gameThread = Thread.currentThread();
        // Preserve native-renderer support where the Slick update events are not emitted.
        if (!slickUpdatesObserved) pollBindings();
        statistics.frameStarted(now);
    }

    void frameFinished() {
        statistics.frameFinished(System.nanoTime());
    }

    void updateStarted() {
        slickUpdatesObserved = true;
        gameThread = Thread.currentThread();
        pollBindings();
        statistics.updateStarted(System.nanoTime());
    }

    void updateFinished() { statistics.updateFinished(System.nanoTime()); }
    void renderStarted() { statistics.renderStarted(System.nanoTime()); }
    void renderFinished() { statistics.renderFinished(System.nanoTime()); }
    void uiEventStarted() { statistics.uiEventStarted(System.nanoTime()); }
    void pageShown(String path) { statistics.pageShown(path, System.nanoTime()); }

    void keyboardInput(KeyboardInput input) {
        if (!installed || closed) return;
        gameThread = Thread.currentThread();
        keyControls.onInput(input);
    }

    void drawHud(HudDrawContext context) {
        // Passive overlay: consuming mouse releases here would also activate the game beneath.
        if (!installed || !hudVisible) return;

        refreshPanelSnapshot();
        FrameStatistics.Snapshot snapshot = panelSnapshot;
        String renderer = System.getProperty("rusted.fabric.renderer.resolved", "unknown");
        String samplingText = sampling == null ? "OFF"
                : "ON " + format(sampling.elapsedSeconds()) + "s / "
                        + sampling.sampleCount() + " samples";

        float x = LEFT;
        float y = TOP;
        float width = Math.min(610.0f, Math.max(340.0f, context.width() - LEFT * 2.0f));
        boolean vulkanStatistics = !panelVulkanStatistics.isEmpty();
        float height = vulkanStatistics ? 300.0f : 232.0f;
        context.fillRect(x, y, width, height, BACKGROUND);
        context.strokeRect(x, y, width, height, BORDER, 2.0f);
        float line = y + 18.0f;
        context.drawText("RFL Performance Profiler", x + 10, line, TITLE);
        line += 18.0f;
        context.drawText("Renderer " + renderer + " | sampler " + samplingText,
                x + 10, line, sampling == null ? TEXT : WARN);
        line += 17.0f;
        FrameStatistics.Distribution intervals = snapshot.renderFrames.samples > 0
                ? snapshot.renderFrames : snapshot.frames;
        context.drawText("FPS avg " + format(intervals.averageFps())
                + " | 1% low " + format(intervals.onePercentLowFps())
                + " | samples " + intervals.samples, x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("Frame interval ms avg " + format(intervals.average)
                + " | p95 " + format(intervals.p95)
                + " | p99 " + format(intervals.p99), x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("Game loop ms avg " + format(snapshot.gameLoop.average)
                + " | p95 " + format(snapshot.gameLoop.p95)
                + " | p99 " + format(snapshot.gameLoop.p99), x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("Slick update/render p95 ms " + format(snapshot.update.p95)
                + "/" + format(snapshot.render.p95) + " (CPU render end)", x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("UI event -> shown/render-end p95 ms "
                + format(snapshot.menu.eventToShown.p95) + "/"
                + format(snapshot.menu.eventToRenderEnd.p95), x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("Page " + snapshot.menu.lastPage + " | shown -> render-end p95 "
                + format(snapshot.menu.shownToRenderEnd.p95) + "ms", x + 10, line, TEXT);
        line += 17.0f;
        context.drawText("Heap " + mib(panelHeapUsed) + "/" + mib(panelHeapCommitted) + " MiB"
                + " (max " + mib(panelHeapMax) + ") | GC " + panelGcCount + " / " + panelGcTime + "ms",
                x + 10, line, TEXT);
        line += 17.0f;
        if (vulkanStatistics) {
            context.drawText("VK frame encode "
                            + nanosAverage(stat("frame.encodeNanos"),
                                    stat("frame.encodeCount")) + "ms avg | "
                            + mib(stat("frame.encodeBytes")) + " MiB | arena retries "
                            + stat("frame.capacityMisses") + " | workspace grows "
                            + stat("frame.workspaceGrowths"), x + 10, line, TEXT);
            line += 17.0f;
            context.drawText("VK decoded material cache hits/misses "
                            + stat("frame.materialCacheHits") + "/"
                            + stat("frame.materialCacheMisses"), x + 10, line, TEXT);
            line += 17.0f;
            long decoded = stat("resource.decoded");
            context.drawText("VK resources pending " + stat("resource.pending")
                            + " (peak " + stat("resource.pendingPeak") + ") | decode avg "
                            + nanosAverage(stat("resource.decodeNanos"), decoded) + "ms"
                            + " | frame waits " + stat("resource.frameDependencyWaits")
                            + "/" + nanosMillis(stat("resource.frameDependencyWaitNanos"))
                            + "ms", x + 10, line, TEXT);
            line += 17.0f;
            context.drawText("VK upload " + mib(stat("texture.uploadBytes")) + " MiB / "
                            + stat("texture.uploadBatches") + " batches | slots "
                            + stat("texture.uploadSlotGrowths") + " | mutation waits "
                            + stat("texture.mutationFenceWaits") + " | arena waits "
                            + stat("resource.arenaWaits"), x + 10, line, TEXT);
            line += 17.0f;
        }
        context.drawText(status, x + 10, line, WARN);
        context.drawText("F8 hide | F9 sample/save | passive HUD; no GPU-present timing",
                x + 10, y + height - 14.0f, TEXT);
    }

    private void refreshPanelSnapshot() {
        long now = System.nanoTime();
        if (panelSnapshot != null && now - panelRefreshedAt < PANEL_REFRESH_NANOS) return;
        panelSnapshot = statistics.snapshot();
        Runtime runtime = Runtime.getRuntime();
        panelHeapUsed = runtime.totalMemory() - runtime.freeMemory();
        panelHeapCommitted = runtime.totalMemory();
        panelHeapMax = runtime.maxMemory();
        long[] gc = gcTotals();
        panelGcCount = gc[0];
        panelGcTime = gc[1];
        panelVulkanStatistics = readVulkanStatistics();
        panelRefreshedAt = now;
    }

    private Map<String, Long> readVulkanStatistics() {
        try {
            if (!vulkanStatisticsResolved) {
                vulkanStatisticsResolved = true;
                Class<?> runtime = Class.forName("io.github.endx.vulkanmod.VulkanRuntime");
                vulkanStatisticsMethod = runtime.getMethod("performanceStatistics");
            }
            if (vulkanStatisticsMethod == null) return Collections.emptyMap();
            Object value = vulkanStatisticsMethod.invoke(null);
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Long> statistics = (Map<String, Long>) value;
                return statistics;
            }
        } catch (ClassNotFoundException absent) {
            // Vulkan Mod is optional.
        } catch (ReflectiveOperationException | LinkageError failure) {
            vulkanStatisticsMethod = null;
        }
        return Collections.emptyMap();
    }

    private long stat(String name) {
        Long value = panelVulkanStatistics.get(name);
        return value == null ? 0L : value.longValue();
    }

    private static String nanosAverage(long nanos, long count) {
        return count == 0L ? "0.00" : format((nanos / (double) count) / 1_000_000.0);
    }

    private static String nanosMillis(long nanos) {
        return format(nanos / 1_000_000.0);
    }

    void close() {
        synchronized (this) {
            closed = true;
            if (sampling != null) stopSampling();
        }
        reportWriter.close();
    }

    private void pollBindings() {
        if (!installed || closed || hudBinding == null || samplingBinding == null) return;
        keyControls.poll();
    }

    private void toggleSampling() {
        if (sampling == null) startSampling();
        else stopSampling();
    }

    private synchronized void startSampling() {
        if (closed || sampling != null || gameThread == null) return;
        if (saving) {
            System.out.println("[Performance Profiler] Previous report is still saving");
            return;
        }
        statistics.reset();
        panelSnapshot = null;
        sampling = new SamplingSession(gameThread);
        status = "Sampling active; press F9 to save the report";
        hudVisible = true;
        System.out.println("[Performance Profiler] Sampling started on " + gameThread.getName());
    }

    private synchronized void stopSampling() {
        SamplingSession finished = sampling;
        if (finished == null) return;
        sampling = null;
        finished.requestStop();
        FrameStatistics.Snapshot snapshot = statistics.snapshot();
        Path directory = profileDirectory;
        saving = true;
        status = "Saving report in background";
        reportWriter.submit(() -> {
            try {
                Path report = finished.stopAndWrite(directory, snapshot);
                status = "Saved " + report.getFileName();
                System.out.println("[Performance Profiler] Report saved: " + report.toAbsolutePath());
            } catch (IOException | RuntimeException failure) {
                status = "Could not save report: " + failure.getMessage();
                System.err.println("[Performance Profiler] Could not save report: " + failure);
            } finally {
                saving = false;
            }
        });
    }

    private static long[] gcTotals() {
        long count = 0L;
        long time = 0L;
        List<GarbageCollectorMXBean> collectors = ManagementFactory.getGarbageCollectorMXBeans();
        for (GarbageCollectorMXBean collector : collectors) {
            if (collector.getCollectionCount() > 0) count += collector.getCollectionCount();
            if (collector.getCollectionTime() > 0) time += collector.getCollectionTime();
        }
        return new long[] { count, time };
    }

    private static long mib(long bytes) { return bytes / (1024L * 1024L); }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
