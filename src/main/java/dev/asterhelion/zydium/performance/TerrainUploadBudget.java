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
     * The workload can exceed a small fixed budget during exploration. Increase
     * admission gradually before resorting to the original unbounded drain.
     * Each tier still checks the clock between jobs; none is a GPU deadline.
     */
    public enum Tier {
        NORMAL(2, 32),
        ELEVATED(4, 64),
        HIGH(6, 96),
        MAXIMUM(8, 128),
        RECOVERY(0, 0);

        private final TerrainUploadBudget budget;

        Tier(int milliseconds, int jobs) {
            budget = milliseconds == 0 ? null : new TerrainUploadBudget(milliseconds * 1_000_000L, jobs);
        }

        public boolean requiresRecovery() { return this == RECOVERY; }

        public Result drain(Queue<? extends Runnable> queue, LongSupplier clock) {
            if (budget == null) throw new IllegalStateException("Recovery requires the original renderer drain");
            return budget.drain(queue, clock);
        }
    }

    /**
     * Pressure is the duration for which successive upload passes leave work
     * queued, not the age of any particular job. Clearing the queue resets
     * pressure. A long pause or world change may conservatively trigger one
     * extra original drain on the next pass.
     */
    public static final class BacklogGuard {
        private static final long MS = 1_000_000L;
        private boolean pending;
        private long pendingSince;

        public Tier tier(long now) {
            if (!pending) return Tier.NORMAL;
            long age = now - pendingSince;
            if (age >= 1_500 * MS) return Tier.RECOVERY;
            if (age >= 500 * MS) return Tier.MAXIMUM;
            if (age >= 250 * MS) return Tier.HIGH;
            if (age >= 125 * MS) return Tier.ELEVATED;
            return Tier.NORMAL;
        }

        public void observe(boolean hasPending, long now) {
            if (hasPending && !pending) pendingSince = now;
            pending = hasPending;
        }
    }
}
