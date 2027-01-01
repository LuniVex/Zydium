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
        return drain(queue, clock, null);
    }

    /** Optional cost prediction only affects the decision to start another job. */
    public Result drain(Queue<? extends Runnable> queue, LongSupplier clock, CostPrediction prediction) {
        Objects.requireNonNull(queue);
        Objects.requireNonNull(clock);
        long start = clock.getAsLong();
        int completed = 0;
        long elapsed = 0;
        long maxIterationNanos = 0;
        boolean predictedYield = false;
        while (completed < maxJobs) {
            // Always permit the first pending job, including an expensive one.
            if (completed > 0 && elapsed >= budgetNanos) break;
            if (completed > 0 && prediction != null
                    && prediction.estimatedNanos() > budgetNanos - elapsed
                    && queue.peek() != null) {
                predictedYield = true;
                break;
            }
            Runnable job = queue.poll();
            if (job == null) break;
            job.run();
            completed++;
            long nextElapsed = Math.max(elapsed, clock.getAsLong() - start);
            long iterationNanos = nextElapsed - elapsed;
            maxIterationNanos = Math.max(maxIterationNanos, iterationNanos);
            if (prediction != null) prediction.observe(iterationNanos);
            elapsed = nextElapsed;
        }
        return new Result(completed, elapsed, queue.peek() != null, maxIterationNanos,
                elapsed > budgetNanos, predictedYield);
    }

    public record Result(int completed, long elapsedNanos, boolean hasPending,
                         long maxIterationNanos, boolean overBudget, boolean predictedYield) { }

    /**
     * Per-renderer estimate of CPU wall-clock work between job completions.
     * Bounded, fast-rising and gradually decaying. It is not a GPU-time estimate
     * or a guarantee about the next job, and never prevents the first job.
     */
    public static final class CostPrediction {
        private static final long MAX_ESTIMATE = 2_000_000L;
        private long estimate;

        public void observe(long iterationNanos) {
            long cost = Math.max(0L, Math.min(MAX_ESTIMATE, iterationNanos));
            if (cost >= estimate) estimate = cost;
            else estimate -= (estimate - cost + 3L) / 4L;
        }

        public long estimatedNanos() { return estimate; }

        public void reset() { estimate = 0; }
    }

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
            return drain(queue, clock, null);
        }

        public Result drain(Queue<? extends Runnable> queue, LongSupplier clock, CostPrediction prediction) {
            if (budget == null) throw new IllegalStateException("Recovery requires the original renderer drain");
            return budget.drain(queue, clock, prediction);
        }
    }

    /**
     * Pressure is the duration for which successive upload passes leave work
     * queued, not the age of any particular job. Clearing the queue resets
     * the pressure timer but not the current admission tier: retain the tier
     * through brief gaps, then lower one step per 150 ms of healthy time.
     * A long pause or world change may conservatively trigger one extra
     * original drain if pending work was observed before the gap.
     */
    public static final class BacklogGuard {
        private static final long MS = 1_000_000L;
        private static final long COOLDOWN_STEP = 150 * MS;
        private static final Tier[] PACED_TIERS = {
                Tier.NORMAL, Tier.ELEVATED, Tier.HIGH, Tier.MAXIMUM
        };
        private boolean pending;
        private boolean cooling;
        private long pendingSince;
        private long healthySince;
        private int currentTier;

        public Tier tier(long now) {
            if (!pending) {
                if (cooling) {
                    long elapsed = now - healthySince;
                    if (elapsed >= COOLDOWN_STEP) {
                        int steps = (int) Math.min(currentTier, elapsed / COOLDOWN_STEP);
                        currentTier -= steps;
                        healthySince += steps * COOLDOWN_STEP;
                        if (currentTier == 0) cooling = false;
                    }
                }
                return PACED_TIERS[currentTier];
            }
            long age = now - pendingSince;
            int pressureTier = age >= 500 * MS ? 3 : age >= 250 * MS ? 2 : age >= 125 * MS ? 1 : 0;
            currentTier = Math.max(currentTier, pressureTier);
            if (age >= 1_500 * MS) return Tier.RECOVERY;
            return PACED_TIERS[currentTier];
        }

        public void observe(boolean hasPending, long now) {
            if (hasPending == pending) return; // Do not restart either clock on repeated observations.
            if (hasPending) {
                pendingSince = now;
                cooling = false;
            } else {
                healthySince = now;
                cooling = currentTier > 0;
            }
            pending = hasPending;
        }
    }
}
