package dev.asterhelion.zydium.performance;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

public final class ChunkAdmissionPolicySelfTest {
    private static int passed;

    public static void main(String[] args) {
        check(ChunkAdmissionPolicy.admitted(0, 0, 0, 0) == 0, "empty list");
        check(ChunkAdmissionPolicy.admitted(3, 0, 8, 0) == 3, "small normal batch");
        check(ChunkAdmissionPolicy.admitted(100, 0, 100, 0) == 32, "per-pass cap");
        check(ChunkAdmissionPolicy.admitted(100, 10, 4, 0) == 6, "headroom when free buffers are low");
        check(ChunkAdmissionPolicy.admitted(100, 12, 0, 0) == 0, "busy buffer pool");
        check(ChunkAdmissionPolicy.admitted(100, 6, 32, 32) == 10, "moderate sampled upload pressure");
        check(ChunkAdmissionPolicy.admitted(100, 6, 32, 64) == 2, "high sampled upload pressure");
        check(ChunkAdmissionPolicy.admitted(100, 12, 32, 64) == 0, "already backed up");
        check(ChunkAdmissionPolicy.admitted(100, 0, 32, 0) == 32, "resume when pressure clears");
        check(ChunkAdmissionPolicy.admitted(100, -1, 0, 0) == 100, "invalid telemetry leaves vanilla");
        check(ChunkAdmissionPolicy.admitted(100, Integer.MAX_VALUE, Integer.MAX_VALUE, 0) == 0, "large values safe");
        check(ChunkAdmissionPolicy.countUpTo(List.of(1, 2, 3), 64) == 3, "small queue sample");
        boundedTraversal();
        prefixPreservesOrder();
        deferredDirtyCandidates();
        invalidInputs();
        System.out.println("ChunkAdmissionPolicy: " + passed + " checks passed");
    }

    private static void boundedTraversal() {
        int[] reads = {0};
        Iterable<Integer> many = () -> new Iterator<>() {
            public boolean hasNext() { return true; }
            public Integer next() { return ++reads[0]; }
        };
        check(ChunkAdmissionPolicy.countUpTo(many, 64) == 64 && reads[0] == 64, "traversal capped");
    }

    private static void prefixPreservesOrder() {
        List<Integer> source = new ArrayList<>(List.of(5, 2, 9, 1));
        List<Integer> selected = new ArrayList<>();
        ChunkAdmissionPolicy.prefix(source, 2).forEachRemaining(selected::add);
        check(selected.equals(List.of(5, 2)) && source.equals(List.of(5, 2, 9, 1)), "original order and data retained");
    }

    // Model the vanilla loop: only iterated candidates are no longer dirty.
    // Once pressure clears, all initially dirty work can be consumed.
    private static void deferredDirtyCandidates() {
        List<Integer> dirty = new ArrayList<>();
        for (int i = 0; i < 80; i++) dirty.add(i);
        List<Integer> submitted = new ArrayList<>();
        int count = ChunkAdmissionPolicy.admitted(dirty.size(), 8, 0, 64);
        ChunkAdmissionPolicy.prefix(dirty, count).forEachRemaining(submitted::add);
        if (!submitted.isEmpty()) throw new AssertionError("pressure did not defer candidates");
        while (!dirty.isEmpty()) {
            List<Integer> selected = new ArrayList<>();
            int next = ChunkAdmissionPolicy.admitted(dirty.size(), 0, 16, 0);
            ChunkAdmissionPolicy.prefix(dirty, next).forEachRemaining(selected::add);
            dirty.removeAll(selected);
            submitted.addAll(selected);
        }
        boolean ordered = submitted.size() == 80;
        for (int i = 0; i < submitted.size(); i++) ordered &= submitted.get(i) == i;
        check(ordered, "deferred candidates remain eligible and drain after recovery");
    }

    private static void invalidInputs() {
        try {
            ChunkAdmissionPolicy.prefix(List.of(1), 2);
            throw new AssertionError("invalid prefix accepted");
        } catch (IllegalArgumentException expected) { }
        try {
            ChunkAdmissionPolicy.admitted(-1, 0, 0, 0);
            throw new AssertionError("negative count accepted");
        } catch (IllegalArgumentException expected) { }
        passed++;
    }

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        passed++;
    }
}
