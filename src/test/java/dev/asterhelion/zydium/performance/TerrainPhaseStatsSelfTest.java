package dev.asterhelion.zydium.performance;

public final class TerrainPhaseStatsSelfTest {
    private static final long MS = 1_000_000L;
    private static int passed;

    public static void main(String[] args) {
        empty();
        simpleSplit();
        severalCalls();
        noUpload();
        worstPassCorrelation();
        exactThresholds();
        wraparound();
        missingAndAbandonedCall();
        outOfBoundsUploadClamped();
        reset();
        System.out.println("TerrainPhaseStats: " + passed + " checks passed");
    }

    private static void empty() {
        var result = new TerrainPhaseStats().snapshotAndReset();
        check(result.passes() == 0 && result.maxTotalNanos() == 0, "empty");
    }

    private static void simpleSplit() {
        var stats = new TerrainPhaseStats();
        stats.begin(0);
        stats.recordUpload(3 * MS, 7 * MS);
        stats.end(10 * MS);
        var r = stats.snapshotAndReset();
        check(r.passes() == 1 && r.passesWithUpload() == 1 && r.totalNanos() == 10 * MS
                && r.uploadNanos() == 4 * MS && r.nonUploadNanos() == 6 * MS, "split");
    }

    private static void severalCalls() {
        var stats = new TerrainPhaseStats();
        stats.begin(0);
        stats.recordUpload(MS, 3 * MS);
        stats.recordUpload(4 * MS, 7 * MS);
        stats.end(10 * MS);
        var r = stats.snapshotAndReset();
        check(r.uploadNanos() == 5 * MS && r.nonUploadNanos() == 5 * MS
                && r.passesWithUpload() == 1, "sum nested calls");
    }

    private static void noUpload() {
        var stats = new TerrainPhaseStats();
        stats.begin(0); stats.end(4 * MS);
        var r = stats.snapshotAndReset();
        check(r.passes() == 1 && r.passesWithUpload() == 0 && r.nonUploadNanos() == 4 * MS, "no upload");
    }

    private static void worstPassCorrelation() {
        var stats = new TerrainPhaseStats();
        stats.begin(0); stats.recordUpload(0, 30 * MS); stats.end(35 * MS);
        stats.begin(40 * MS); stats.recordUpload(50 * MS, 55 * MS); stats.end(100 * MS);
        var r = stats.snapshotAndReset();
        check(r.maxTotalNanos() == 60 * MS && r.maxUploadNanos() == 30 * MS
                && r.worstPassUploadNanos() == 5 * MS && r.worstPassNonUploadNanos() == 55 * MS,
                "same-pass correlation, not unrelated maxima");
    }

    private static void exactThresholds() {
        var stats = new TerrainPhaseStats();
        stats.begin(0); stats.end(16 * MS);
        stats.begin(20 * MS); stats.end(70 * MS);
        var r = stats.snapshotAndReset();
        check(r.slow16() == 2 && r.slow50() == 1, "inclusive thresholds");
    }

    private static void wraparound() {
        var stats = new TerrainPhaseStats();
        long start = Long.MAX_VALUE - 3 * MS;
        stats.begin(start); stats.recordUpload(start + MS, start + 5 * MS); stats.end(start + 8 * MS);
        var r = stats.snapshotAndReset();
        check(r.totalNanos() == 8 * MS && r.uploadNanos() == 4 * MS, "nanoTime wraparound");
    }

    private static void missingAndAbandonedCall() {
        var stats = new TerrainPhaseStats();
        stats.recordUpload(0, MS); stats.end(2 * MS);
        stats.begin(3 * MS); stats.recordUpload(4 * MS, 5 * MS);
        stats.begin(10 * MS); stats.end(11 * MS);
        var r = stats.snapshotAndReset();
        check(r.passes() == 1 && r.uploadNanos() == 0 && r.totalNanos() == MS, "abandoned call ignored");
    }

    private static void outOfBoundsUploadClamped() {
        var stats = new TerrainPhaseStats();
        stats.begin(0); stats.recordUpload(0, 4 * MS); stats.end(2 * MS);
        var r = stats.snapshotAndReset();
        check(r.uploadNanos() == 2 * MS && r.nonUploadNanos() == 0, "bounded subtraction");
    }

    private static void reset() {
        var stats = new TerrainPhaseStats();
        stats.begin(0); stats.end(50 * MS);
        stats.snapshotAndReset();
        stats.begin(100 * MS); stats.end(101 * MS);
        var r = stats.snapshotAndReset();
        check(r.passes() == 1 && r.slow50() == 0 && r.maxTotalNanos() == MS, "reset window");
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        passed++;
    }
}
