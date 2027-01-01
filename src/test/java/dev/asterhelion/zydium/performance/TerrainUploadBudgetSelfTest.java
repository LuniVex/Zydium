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
        var guard = new TerrainUploadBudget.BacklogGuard(250 * MS);
        require(!guard.shouldRecover(1000 * MS), "no backlog");
        guard.observe(true, 1000 * MS);
        guard.observe(true, 1200 * MS);
        require(!guard.shouldRecover(1249 * MS), "not yet recovered");
        require(guard.shouldRecover(1250 * MS), "sustained backlog triggers recovery");
        guard.observe(false, 1251 * MS);
        require(!guard.shouldRecover(2000 * MS), "recovery clears pending state");
        guard.observe(true, 2000 * MS);
        require(!guard.shouldRecover(2100 * MS), "new backlog starts fresh");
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
