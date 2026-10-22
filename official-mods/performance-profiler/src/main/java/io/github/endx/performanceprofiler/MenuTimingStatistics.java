package io.github.endx.performanceprofiler;

/** Best-effort UI dispatch correlation, bounded by the next completed Slick render. */
final class MenuTimingStatistics {
    private final FrameStatistics.Window eventToShown = new FrameStatistics.Window();
    private final FrameStatistics.Window eventToRenderEnd = new FrameStatistics.Window();
    private final FrameStatistics.Window shownToRenderEnd = new FrameStatistics.Window();
    private long pendingEvent = -1L;
    private long pendingShown = -1L;
    private boolean eventHasShown;
    private long events;
    private long pages;
    private String lastPage = "";

    void eventStarted(long now) {
        events++;
        // Nested onload scripts must not replace the dispatch that initiated this frame.
        if (pendingEvent < 0L) pendingEvent = now;
    }

    void pageShown(String path, long now) {
        pages++;
        lastPage = safePageName(path);
        if (pendingShown < 0L) pendingShown = now;
        if (pendingEvent >= 0L && !eventHasShown) {
            eventToShown.add(millis(now - pendingEvent));
            eventHasShown = true;
        }
    }

    void renderFinished(long now) {
        if (pendingEvent >= 0L) eventToRenderEnd.add(millis(now - pendingEvent));
        if (pendingShown >= 0L) shownToRenderEnd.add(millis(now - pendingShown));
        pendingEvent = -1L;
        pendingShown = -1L;
        eventHasShown = false;
    }

    void reset() {
        eventToShown.reset();
        eventToRenderEnd.reset();
        shownToRenderEnd.reset();
        pendingEvent = -1L;
        pendingShown = -1L;
        eventHasShown = false;
        events = 0L;
        pages = 0L;
        lastPage = "";
    }

    Snapshot snapshot() {
        return new Snapshot(eventToShown.snapshot(), eventToRenderEnd.snapshot(),
                shownToRenderEnd.snapshot(), events, pages, lastPage);
    }

    private static double millis(long nanos) { return nanos / 1_000_000.0; }

    private static String safePageName(String path) {
        if (path == null) return "";
        String clean = path.replace('\\', '/');
        int suffix = clean.indexOf('?');
        if (suffix >= 0) clean = clean.substring(0, suffix);
        suffix = clean.indexOf('#');
        if (suffix >= 0) clean = clean.substring(0, suffix);
        clean = clean.substring(clean.lastIndexOf('/') + 1).replaceAll("[\\r\\n\\t]", "_");
        return clean.length() > 120 ? clean.substring(0, 120) : clean;
    }

    static final class Snapshot {
        final FrameStatistics.Distribution eventToShown;
        final FrameStatistics.Distribution eventToRenderEnd;
        final FrameStatistics.Distribution shownToRenderEnd;
        final long events;
        final long pages;
        final String lastPage;

        Snapshot(FrameStatistics.Distribution eventToShown,
                 FrameStatistics.Distribution eventToRenderEnd,
                 FrameStatistics.Distribution shownToRenderEnd,
                 long events, long pages, String lastPage) {
            this.eventToShown = eventToShown;
            this.eventToRenderEnd = eventToRenderEnd;
            this.shownToRenderEnd = shownToRenderEnd;
            this.events = events;
            this.pages = pages;
            this.lastPage = lastPage;
        }
    }
}
