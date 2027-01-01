package dev.asterhelion.zydium.performance;

public final class FrameIntervalsSelfTest {
    private static final long MS = 1_000_000L;
    private static int passed;

    public static void main(String[] args) {
        testEmptyAndFirstCallback();
        testConstantCadence();
        testPercentilesAndStutter();
        testBoundedRing();
        testClearWindowPreservesPrevious();
        testResetExcludesInactiveTime();
        testInvalidTimestamps();
        testNanoTimeWrap();
        testCapacityValidation();
        System.out.println("FrameIntervals: " + passed + " checks passed");
    }

    private static void testEmptyAndFirstCallback() {
        FrameIntervals f = new FrameIntervals(4);
        require(f.summarize().retained() == 0, "empty");
        f.record(0);
        require(f.summarize().retained() == 0, "first callback should not count");
        passed++;
    }

    private static void testConstantCadence() {
        FrameIntervals f = new FrameIntervals(100);
        for (long i = 0; i <= 100; i++) f.record(i * 10 * MS);
        var s = f.summarize();
        require(s.retained() == 100 && s.omitted() == 0, "constant count");
        close(s.meanMs(), 10); close(s.p99Ms(), 10); close(s.callbacksPerSecond(), 100);
        passed++;
    }

    private static void testPercentilesAndStutter() {
        FrameIntervals f = new FrameIntervals(100);
        long now = 0;
        f.record(now);
        for (int i = 1; i <= 100; i++) {
            now += i * MS;
            f.record(now);
        }
        var s = f.summarize();
        close(s.meanMs(), 50.5); close(s.p50Ms(), 50);
        close(s.p95Ms(), 95); close(s.p99Ms(), 99); close(s.maxMs(), 100);
        require(s.intervalsAtLeast50Ms() == 51, "50 ms inclusive threshold");
        passed++;
    }

    private static void testBoundedRing() {
        FrameIntervals f = new FrameIntervals(3);
        long now = 0; f.record(now);
        for (int i = 1; i <= 5; i++) {
            now += i * MS; f.record(now);
        }
        var s = f.summarize();
        require(s.retained() == 3 && s.observed() == 5 && s.omitted() == 2, "ring capacity");
        close(s.meanMs(), 4); close(s.p99Ms(), 5);
        passed++;
    }

    private static void testClearWindowPreservesPrevious() {
        FrameIntervals f = new FrameIntervals(4);
        f.record(0); f.record(10 * MS);
        f.clearWindow(); f.record(30 * MS);
        require(f.summarize().retained() == 1, "new window");
        close(f.summarize().meanMs(), 20);
        passed++;
    }

    private static void testResetExcludesInactiveTime() {
        FrameIntervals f = new FrameIntervals(4);
        f.record(0); f.record(10 * MS);
        f.reset(); f.record(10_000 * MS); f.record(10_020 * MS);
        require(f.summarize().observed() == 1, "reset excludes inactive time");
        close(f.summarize().meanMs(), 20);
        passed++;
    }

    private static void testInvalidTimestamps() {
        FrameIntervals f = new FrameIntervals(4);
        f.record(10 * MS); f.record(10 * MS); f.record(5 * MS); f.record(20 * MS);
        require(f.summarize().observed() == 1, "discard duplicate/backwards timestamps");
        close(f.summarize().meanMs(), 10);
        passed++;
    }

    private static void testNanoTimeWrap() {
        FrameIntervals f = new FrameIntervals(4);
        long initial = Long.MAX_VALUE - 5 * MS;
        f.record(initial); f.record(initial + 10 * MS);
        close(f.summarize().meanMs(), 10);
        passed++;
    }

    private static void testCapacityValidation() {
        expectBadCapacity(0); expectBadCapacity(16385);
        passed++;
    }

    private static void expectBadCapacity(int capacity) {
        try {
            new FrameIntervals(capacity);
            throw new AssertionError("invalid capacity accepted");
        } catch (IllegalArgumentException expected) { }
    }

    private static void close(double actual, double expected) {
        require(Math.abs(actual - expected) < 1e-8, "expected " + expected + ", got " + actual);
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
