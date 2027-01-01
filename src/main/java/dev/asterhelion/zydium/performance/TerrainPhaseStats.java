package dev.asterhelion.zydium.performance;

/**
 * Render-thread wall-clock measurements for completed compileSections calls.
 * Upload call time is nested within the complete call; subtraction does not
 * measure GPU execution or isolate asynchronous worker activity.
 */
public final class TerrainPhaseStats {
    private static final long MS = 1_000_000L;
    private boolean active;
    private long start;
    private long upload;
    private int uploadCalls;
    private long passes, passesWithUpload, slow16, slow50;
    private long sumTotal, sumUpload, sumOther;
    private long maxTotal, maxUpload, maxOther, worstUpload, worstOther;

    public void begin(long now) {
        active = true;
        start = now;
        upload = 0;
        uploadCalls = 0;
    }

    /** Timing of one nested upload dispatch, including all work in its call. */
    public void recordUpload(long startNanos, long endNanos) {
        if (!active) return;
        long duration = endNanos - startNanos;
        if (duration < 0) return;
        upload += Math.min(duration, Long.MAX_VALUE - upload);
        uploadCalls++;
    }

    public void end(long now) {
        if (!active) return;
        active = false;
        long total = now - start;
        if (total < 0) return;
        long measuredUpload = Math.min(total, upload);
        long other = total - measuredUpload;
        passes++;
        if (uploadCalls > 0) passesWithUpload++;
        if (total >= 16 * MS) slow16++;
        if (total >= 50 * MS) slow50++;
        sumTotal += total;
        sumUpload += measuredUpload;
        sumOther += other;
        if (total >= maxTotal) {
            maxTotal = total;
            worstUpload = measuredUpload;
            worstOther = other;
        }
        maxUpload = Math.max(maxUpload, measuredUpload);
        maxOther = Math.max(maxOther, other);
    }

    public Snapshot snapshotAndReset() {
        var result = new Snapshot(passes, passesWithUpload, slow16, slow50,
                sumTotal, sumUpload, sumOther, maxTotal, maxUpload, maxOther, worstUpload, worstOther);
        passes = passesWithUpload = slow16 = slow50 = 0;
        sumTotal = sumUpload = sumOther = 0;
        maxTotal = maxUpload = maxOther = worstUpload = worstOther = 0;
        return result;
    }

    public record Snapshot(long passes, long passesWithUpload, long slow16, long slow50,
            long totalNanos, long uploadNanos, long nonUploadNanos,
            long maxTotalNanos, long maxUploadNanos, long maxNonUploadNanos,
            long worstPassUploadNanos, long worstPassNonUploadNanos) { }
}
