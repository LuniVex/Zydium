package dev.asterhelion.zydium.performance;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class TerrainUploadBudgetSelfTest {
    private static final long MS = 1_000_000L;
    private static int passed;

    public static void main(String[] args) {
        empty();
        timeBudgetAndFifo();
        countBudget();
        oversizedJob();
        exactBoundary();
        newWorkDuringDrain();
        wraparound();
        exceptionPropagation();
        invalidLimits();
        simulatedBurst();
        backlogRecovery();
        tierJobBudgets();
        gradualRecoverySimulation();
        backlogClockWrap();
        cooldownSteps();
        briefHealthyGap();
        recoveryDoesNotRepeat();
        cooldownClockWrap();
        oscillatingBurstSimulation();
        measureIndividualJobIterations();
        predictiveYieldsBeforeLikelyOverrun();
        unexpectedOversizedJobStillRuns();
        predictionRecoversAfterSpike();
        predictionOffPreservesBehavior();
        System.out.println("TerrainUploadBudget: " + passed + " checks passed");
    }

    private static void empty() {
        var clock = new Clock();
        var result = new TerrainUploadBudget(2 * MS, 32).drain(new ArrayDeque<>(), clock::now);
        require(result.completed() == 0 && !result.hasPending() && result.elapsedNanos() == 0, "empty");
        passed++;
    }

    private static void timeBudgetAndFifo() {
        var clock = new Clock();
        Queue<Runnable> queue = new ConcurrentLinkedQueue<>();
        var completed = new ArrayList<Integer>();
        for (int i = 0; i < 7; i++) {
            int id = i; queue.add(() -> { completed.add(id); clock.advance(MS); });
        }
        var pacer = new TerrainUploadBudget(2 * MS, 32);
        var first = pacer.drain(queue, clock::now);
        require(first.completed() == 2 && first.hasPending() && first.elapsedNanos() == 2 * MS, "time limit");
        while (!queue.isEmpty()) pacer.drain(queue, clock::now);
        require(completed.equals(List.of(0, 1, 2, 3, 4, 5, 6)), "all jobs run in FIFO order");
        passed++;
    }

    private static void countBudget() {
        var clock = new Clock();
        Queue<Runnable> queue = new ArrayDeque<>();
        for (int i = 0; i < 40; i++) queue.add(() -> {});
        var result = new TerrainUploadBudget(2 * MS, 32).drain(queue, clock::now);
        require(result.completed() == 32 && queue.size() == 8 && result.hasPending(), "job count limit");
        passed++;
    }

    private static void oversizedJob() {
        var clock = new Clock(); Queue<Runnable> queue = new ArrayDeque<>();
        queue.add(() -> clock.advance(10 * MS)); queue.add(() -> clock.advance(MS));
        var pacer = new TerrainUploadBudget(2 * MS, 32);
        var result = pacer.drain(queue, clock::now);
        require(result.completed() == 1 && result.elapsedNanos() == 10 * MS && result.hasPending(), "one job can overrun");
        require(pacer.drain(queue, clock::now).completed() == 1 && queue.isEmpty(), "forward progress");
        passed++;
    }

    private static void exactBoundary() {
        var clock = new Clock(); Queue<Runnable> queue = new ArrayDeque<>();
        queue.add(() -> clock.advance(2 * MS)); queue.add(() -> {});
        require(new TerrainUploadBudget(2 * MS, 32).drain(queue, clock::now).completed() == 1, "inclusive stop");
        passed++;
    }

    private static void newWorkDuringDrain() {
        var clock = new Clock(); Queue<Runnable> queue = new ConcurrentLinkedQueue<>();
        queue.add(() -> { clock.advance(2 * MS); queue.add(() -> clock.advance(MS)); });
        var pacer = new TerrainUploadBudget(2 * MS, 32);
        require(pacer.drain(queue, clock::now).hasPending(), "producer work remains queued");
        require(pacer.drain(queue, clock::now).completed() == 1 && queue.isEmpty(), "new work completed");
        passed++;
    }

    private static void wraparound() {
        var clock = new Clock(); clock.value = Long.MAX_VALUE - MS;
        Queue<Runnable> queue = new ArrayDeque<>();
        queue.add(() -> clock.advance(2 * MS)); queue.add(() -> {});
        var result = new TerrainUploadBudget(2 * MS, 32).drain(queue, clock::now);
        require(result.completed() == 1 && result.elapsedNanos() == 2 * MS && result.hasPending(), "nanoTime wrap");
        passed++;
    }

    private static void exceptionPropagation() {
        Queue<Runnable> queue = new ArrayDeque<>();
        queue.add(() -> { throw new IllegalStateException("upload failed"); });
        queue.add(() -> {});
        try {
            new TerrainUploadBudget(2 * MS, 32).drain(queue, new Clock()::now);
            throw new AssertionError("upload exception swallowed");
        } catch (IllegalStateException expected) {
            require(queue.size() == 1, "remaining work retained");
        }
        passed++;
    }

    private static void invalidLimits() {
        try {
            new TerrainUploadBudget(0, 1); throw new AssertionError("zero budget accepted");
        } catch (IllegalArgumentException expected) { }
        try {
            new TerrainUploadBudget(MS, 0); throw new AssertionError("zero job count accepted");
        } catch (IllegalArgumentException expected) { }
        passed++;
    }

    private static void simulatedBurst() {
        var clock = new Clock(); Queue<Runnable> queue = new ArrayDeque<>();
        for (int i = 0; i < 40; i++) queue.add(() -> clock.advance(400_000));
        var pacer = new TerrainUploadBudget(2 * MS, 32);
        long max = 0; int total = 0; int passes = 0;
        while (!queue.isEmpty()) {
            var result = pacer.drain(queue, clock::now);
            max = Math.max(max, result.elapsedNanos()); total += result.completed(); passes++;
        }
        require(total == 40 && passes == 8 && max == 2 * MS && clock.now() == 16 * MS, "synthetic 16 ms burst spread over eight passes");
        passed++;
    }

    private static void backlogRecovery() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        var normal = TerrainUploadBudget.Tier.NORMAL;
        require(guard.tier(1000 * MS) == normal, "no backlog");
        guard.observe(true, 1000 * MS);
        require(guard.tier(1124 * MS) == normal, "initial budget");
        require(guard.tier(1125 * MS) == TerrainUploadBudget.Tier.ELEVATED, "125 ms tier");
        guard.observe(true, 1200 * MS);
        require(guard.tier(1250 * MS) == TerrainUploadBudget.Tier.HIGH, "250 ms tier");
        require(guard.tier(1500 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "500 ms tier");
        require(guard.tier(2499 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "not yet recovered");
        require(guard.tier(2500 * MS).requiresRecovery(), "1500 ms safety recovery");
        guard.observe(false, 2501 * MS);
        require(guard.tier(2502 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "recovery clears pressure but retains tier");
        require(guard.tier(3000 * MS) == normal, "recovery cooldown returns to normal");
        guard.observe(true, 3000 * MS);
        require(guard.tier(3100 * MS) == normal, "new backlog starts fresh");
        passed++;
    }

    private static void tierJobBudgets() {
        int[] limits = {32, 64, 96, 128};
        var tiers = TerrainUploadBudget.Tier.values();
        for (int i = 0; i < limits.length; i++) {
            var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
            for (int j = 0; j < 200; j++) jobs.add(() -> {});
            require(tiers[i].drain(jobs, clock::now).completed() == limits[i], "tier count cap");
        }
        try {
            TerrainUploadBudget.Tier.RECOVERY.drain(new ArrayDeque<>(), new Clock()::now);
            throw new AssertionError("recovery attempted budgeted drain");
        } catch (IllegalStateException expected) { }
        passed++;
    }

    // Synthetic arrivals: 12 jobs at 0.4 ms each every 16 ms. A 2 ms cap
    // can't keep up; higher tiers can. No forced full drain is needed.
    private static void gradualRecoverySimulation() {
        var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
        var guard = new TerrainUploadBudget.BacklogGuard();
        int submitted = 0, completed = 0, raised = 0;
        long max = 0;
        for (int frame = 0; frame < 100; frame++) {
            clock.value = frame * 16 * MS;
            if (frame < 70) {
                for (int i = 0; i < 12; i++) jobs.add(() -> clock.advance(400_000));
                submitted += 12;
            }
            var tier = guard.tier(clock.now());
            require(!tier.requiresRecovery(), "gradual recovery should handle this workload");
            if (tier != TerrainUploadBudget.Tier.NORMAL) raised++;
            var result = tier.drain(jobs, clock::now);
            guard.observe(result.hasPending(), clock.now());
            max = Math.max(max, result.elapsedNanos());
            completed += result.completed();
        }
        require(submitted == 840 && completed == submitted && jobs.isEmpty(), "synthetic jobs all drained");
        require(raised > 0 && max <= 8 * MS + 400_000, "raised but bounded");
        require(guard.tier(clock.now() + 450 * MS) == TerrainUploadBudget.Tier.NORMAL, "returns to normal after cooldown");
        passed++;
    }

    private static void backlogClockWrap() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        long start = Long.MAX_VALUE - 100 * MS;
        guard.observe(true, start);
        require(guard.tier(start + 250 * MS) == TerrainUploadBudget.Tier.HIGH, "backlog wraparound");
        passed++;
    }

    private static void cooldownSteps() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        guard.observe(true, 0);
        require(guard.tier(500 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "raise to max");
        guard.observe(false, 510 * MS);
        guard.observe(false, 600 * MS);
        require(guard.tier(659 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "hold maximum");
        require(guard.tier(660 * MS) == TerrainUploadBudget.Tier.HIGH, "one step down");
        require(guard.tier(810 * MS) == TerrainUploadBudget.Tier.ELEVATED, "second step");
        require(guard.tier(960 * MS) == TerrainUploadBudget.Tier.NORMAL, "finally normal");
        require(guard.tier(20_000 * MS) == TerrainUploadBudget.Tier.NORMAL, "normal stable");
        passed++;
    }

    private static void briefHealthyGap() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        guard.observe(true, 0);
        require(guard.tier(125 * MS) == TerrainUploadBudget.Tier.ELEVATED, "raise to elevated");
        guard.observe(false, 130 * MS);
        require(guard.tier(160 * MS) == TerrainUploadBudget.Tier.ELEVATED, "retain during gap");
        guard.observe(true, 160 * MS);
        require(guard.tier(200 * MS) == TerrainUploadBudget.Tier.ELEVATED, "don't fall during renewed pressure");
        guard.observe(false, 205 * MS);
        require(guard.tier(354 * MS) == TerrainUploadBudget.Tier.ELEVATED, "new healthy period");
        require(guard.tier(355 * MS) == TerrainUploadBudget.Tier.NORMAL, "step down after full cooldown");
        passed++;
    }

    private static void recoveryDoesNotRepeat() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        guard.observe(true, 0);
        require(guard.tier(1500 * MS).requiresRecovery(), "first safety fallback");
        guard.observe(false, 1501 * MS);
        require(!guard.tier(1502 * MS).requiresRecovery(), "no repeated fallback when empty");
        guard.observe(true, 1503 * MS);
        require(!guard.tier(3002 * MS).requiresRecovery(), "new backlog gets full grace period");
        require(guard.tier(3003 * MS).requiresRecovery(), "safety remains available");
        passed++;
    }

    private static void cooldownClockWrap() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        long start = Long.MAX_VALUE - 550 * MS;
        guard.observe(true, start);
        require(guard.tier(start + 500 * MS) == TerrainUploadBudget.Tier.MAXIMUM, "max before wrap");
        guard.observe(false, start + 510 * MS);
        require(guard.tier(start + 660 * MS) == TerrainUploadBudget.Tier.HIGH, "cooldown across wrap");
        require(guard.tier(start + 960 * MS) == TerrainUploadBudget.Tier.NORMAL, "cooldown finishes");
        passed++;
    }

    // Repeated short gaps should not oscillate between 2 and 4 ms.
    private static void oscillatingBurstSimulation() {
        var guard = new TerrainUploadBudget.BacklogGuard();
        guard.observe(true, 0);
        require(guard.tier(125 * MS) == TerrainUploadBudget.Tier.ELEVATED, "initial burst");
        long now = 130 * MS;
        for (int i = 0; i < 10; i++) {
            guard.observe(false, now);
            now += 20 * MS;
            require(guard.tier(now) == TerrainUploadBudget.Tier.ELEVATED, "stable during gaps");
            guard.observe(true, now);
            now += 50 * MS;
            require(guard.tier(now) == TerrainUploadBudget.Tier.ELEVATED, "stable through burst");
        }
        guard.observe(false, now);
        require(guard.tier(now + 149 * MS) == TerrainUploadBudget.Tier.ELEVATED, "still holding");
        require(guard.tier(now + 150 * MS) == TerrainUploadBudget.Tier.NORMAL, "decay after sustained calm");
        passed++;
    }

    private static void measureIndividualJobIterations() {
        var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
        jobs.add(() -> clock.advance(400_000));
        jobs.add(() -> clock.advance(3 * MS));
        var result = new TerrainUploadBudget(2 * MS, 32).drain(jobs, clock::now);
        require(result.completed() == 2 && result.elapsedNanos() == 3_400_000
                && result.maxIterationNanos() == 3 * MS && result.overBudget()
                && !result.predictedYield(), "individual iteration and overrun metrics");
        passed++;
    }

    private static void predictiveYieldsBeforeLikelyOverrun() {
        var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
        var completed = new ArrayList<Integer>();
        for (int i = 0; i < 10; i++) {
            int id = i; jobs.add(() -> { completed.add(id); clock.advance(1_100_000); });
        }
        var budget = new TerrainUploadBudget(2 * MS, 32);
        var prediction = new TerrainUploadBudget.CostPrediction();
        var first = budget.drain(jobs, clock::now, prediction);
        require(first.completed() == 1 && first.predictedYield() && !first.overBudget()
                && first.hasPending(), "early yield on predictable repeated costs");
        while (!jobs.isEmpty()) {
            var next = budget.drain(jobs, clock::now, prediction);
            require(next.completed() >= 1 && !next.overBudget(), "progress within modeled budget");
        }
        require(completed.equals(List.of(0,1,2,3,4,5,6,7,8,9)), "FIFO; no jobs lost");
        passed++;
    }

    private static void unexpectedOversizedJobStillRuns() {
        var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
        jobs.add(() -> clock.advance(70 * MS)); jobs.add(() -> {});
        var prediction = new TerrainUploadBudget.CostPrediction();
        prediction.observe(10);
        var budget = new TerrainUploadBudget(2 * MS, 32);
        var first = budget.drain(jobs, clock::now, prediction);
        require(first.completed() == 1 && first.overBudget() && first.maxIterationNanos() == 70 * MS,
                "unexpected indivisible job remains a possible spike");
        require(prediction.estimatedNanos() == 2 * MS, "bounded estimate");
        require(budget.drain(jobs, clock::now, prediction).completed() == 1 && jobs.isEmpty(),
                "first job always admitted even after spike");
        passed++;
    }

    private static void predictionRecoversAfterSpike() {
        var prediction = new TerrainUploadBudget.CostPrediction();
        prediction.observe(2 * MS);
        for (int i = 0; i < 50; i++) prediction.observe(0);
        require(prediction.estimatedNanos() == 0, "prediction decays to zero for cheap jobs");
        prediction.observe(500_000);
        require(prediction.estimatedNanos() == 500_000, "fast attack");
        prediction.reset();
        require(prediction.estimatedNanos() == 0, "reset after long gap");
        passed++;
    }

    private static void predictionOffPreservesBehavior() {
        var clock = new Clock(); Queue<Runnable> jobs = new ArrayDeque<>();
        for (int i = 0; i < 10; i++) jobs.add(() -> clock.advance(1_100_000));
        var result = TerrainUploadBudget.Tier.NORMAL.drain(jobs, clock::now);
        require(result.completed() == 2 && result.overBudget() && !result.predictedYield(),
                "prediction remains opt-in");
        passed++;
    }

    private static final class Clock {
        private long value;
        long now() { return value; }
        void advance(long delta) { value += delta; }
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }
}
