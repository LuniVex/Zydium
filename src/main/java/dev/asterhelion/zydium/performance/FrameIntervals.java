package dev.asterhelion.zydium.performance;

import java.util.Arrays;

/**
 * Bounded, single-threaded sampler of intervals between consecutive callbacks.
 * No game or graphics API dependency. Each record costs one clock difference
 * and, for a valid interval, one write into a fixed-size ring.
 */
public final class FrameIntervals {
    private static final long LONG_FRAME_NS = 50_000_000L;
    private static final int MAX_CAPACITY = 16_384;
    private final long[] intervals;
    private int next;
    private int size;
    private long observed;
    private long previous;
    private boolean hasPrevious;

    public FrameIntervals(int capacity) {
        if (capacity < 1 || capacity > MAX_CAPACITY) {
            throw new IllegalArgumentException("capacity must be within 1.." + MAX_CAPACITY);
        }
        intervals = new long[capacity];
    }

    /** The first callback starts the clock but is not itself an interval. */
    public void record(long nowNanos) {
        if (!hasPrevious) {
            previous = nowNanos;
            hasPrevious = true;
            return;
        }
        long elapsed = nowNanos - previous; // Correct for nanoTime wraparound.
        if (elapsed <= 0) {
            return; // Ignore duplicate or invalid backwards timestamps.
        }
        previous = nowNanos;
        intervals[next] = elapsed;
        next = (next + 1) % intervals.length;
        if (size < intervals.length) size++;
        observed++;
    }

    /** Snapshot the retained interval data, sorted only when requested. */
    public Summary summarize() {
        if (size == 0) return new Summary(0, 0, 0, 0, 0, 0, 0, 0);
        long[] sorted = Arrays.copyOf(intervals, size);
        Arrays.sort(sorted);
        double sum = 0;
        int longFrames = 0;
        for (long interval : sorted) {
            sum += interval;
            if (interval >= LONG_FRAME_NS) longFrames++;
        }
        double mean = sum / size;
        return new Summary(observed, size, mean / 1_000_000.0,
                percentileMs(sorted, 0.50), percentileMs(sorted, 0.95),
                percentileMs(sorted, 0.99), sorted[size - 1] / 1_000_000.0, longFrames);
    }

    private static double percentileMs(long[] sorted, double fraction) {
        int position = Math.max(0, (int) Math.ceil(fraction * sorted.length) - 1);
        return sorted[position] / 1_000_000.0;
    }

    /** New reporting window; keep the preceding callback for an unbroken cadence. */
    public void clearWindow() {
        next = 0;
        size = 0;
        observed = 0;
    }

    /** Session boundary: don't count time away from the world as a frame. */
    public void reset() {
        clearWindow();
        hasPrevious = false;
    }

    public record Summary(long observed, int retained, double meanMs, double p50Ms,
                          double p95Ms, double p99Ms, double maxMs, int intervalsAtLeast50Ms) {
        public long omitted() { return observed - retained; }
        public double callbacksPerSecond() { return meanMs > 0 ? 1000.0 / meanMs : 0; }
    }
}
