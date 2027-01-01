package dev.asterhelion.zydium.performance;

import java.util.Objects;
import java.util.Queue;
import java.util.function.LongSupplier;

/**
 * Limits the admission of queued render-thread jobs, not their execution time.
 * Jobs remain in the original FIFO queue until admitted; exceptions propagate
 * exactly as they would in an unbounded drain.
 */
public final class TerrainUploadBudget {
    private final long budgetNanos;
    private final int maxJobs;

    public TerrainUploadBudget(long budgetNanos, int maxJobs) {
        if (budgetNanos <= 0 || maxJobs <= 0) {
            throw new IllegalArgumentException("Positive budget and job count required");
        }
        this.budgetNanos = budgetNanos;
        this.maxJobs = maxJobs;
    }

    public Result drain(Queue<? extends Runnable> queue, LongSupplier clock) {
        Objects.requireNonNull(queue);
        Objects.requireNonNull(clock);
        long start = clock.getAsLong();
        int completed = 0;
        long elapsed = 0;
        while (completed < maxJobs) {
            // Always permit the first pending job, including an expensive one.
            if (completed > 0 && elapsed >= budgetNanos) break;
            Runnable job = queue.poll();
            if (job == null) break;
            job.run();
            completed++;
            elapsed = clock.getAsLong() - start;
        }
        return new Result(completed, Math.max(0, elapsed), queue.peek() != null);
    }

    public record Result(int completed, long elapsedNanos, boolean hasPending) { }

    /**
     * Restore the original drain after sustained backlog. This is a conservative
     * recovery path, not a latency guarantee: a full drain can stall a frame.
     */
    public static final class BacklogGuard {
        private final long maximumDeferralNanos;
        private boolean pending;
        private long pendingSince;

        public BacklogGuard(long maximumDeferralNanos) {
            if (maximumDeferralNanos <= 0) throw new IllegalArgumentException("Positive deferral required");
            this.maximumDeferralNanos = maximumDeferralNanos;
        }

        public boolean shouldRecover(long now) {
            return pending && now - pendingSince >= maximumDeferralNanos;
        }

        public void observe(boolean hasPending, long now) {
            if (hasPending && !pending) pendingSince = now;
            pending = hasPending;
        }
    }
}
