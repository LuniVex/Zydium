package dev.asterhelion.zydium.performance;

import java.util.Iterator;
import java.util.List;

/**
 * Soft admission limits for new asynchronous compilation candidates.
 * Inputs are approximate producer/consumer snapshots, not a byte budget.
 * This never cancels an already submitted task or reorders the upload queue.
 */
public final class ChunkAdmissionPolicy {
    public static final int MAX_PER_PASS = 32;
    public static final int UPLOAD_SAMPLE_CAP = 64;
    private static final int LOW_UPLOAD_PRESSURE = 32;

    private ChunkAdmissionPolicy() { }

    public static int admitted(int candidates, int queuedCompiles, int freeBuffers, int sampledUploads) {
        if (candidates < 0) throw new IllegalArgumentException("Negative candidate count");
        if (candidates == 0) return 0;
        // If a future adapter cannot provide a reliable snapshot, retain vanilla.
        if (queuedCompiles < 0 || freeBuffers < 0 || sampledUploads < 0) return candidates;

        // A pool with more free packs can accept more work. The snapshot can
        // lag actual submissions, so this is deliberately not a hard queue cap.
        int target = freeBuffers == 0 ? 12 : (int) Math.min(64, Math.max(16, 4L * freeBuffers));
        if (sampledUploads >= UPLOAD_SAMPLE_CAP) target = Math.min(target, 8);
        else if (sampledUploads >= LOW_UPLOAD_PRESSURE) target = Math.min(target, 16);

        int headroom = Math.max(0, target - queuedCompiles);
        return Math.min(candidates, Math.min(MAX_PER_PASS, headroom));
    }

    /** At most cap iterator entries; never traverse an arbitrarily large queue. */
    public static int countUpTo(Iterable<?> values, int cap) {
        if (cap < 0) throw new IllegalArgumentException("Negative sample cap");
        int count = 0;
        Iterator<?> it = values.iterator();
        while (count < cap && it.hasNext()) {
            it.next();
            count++;
        }
        return count;
    }

    /**
     * Return an iterator over a prefix without mutating the source.
     * The caller must only clear dirty state for actually consumed candidates.
     */
    public static <T> Iterator<T> prefix(List<T> candidates, int admitted) {
        if (admitted < 0 || admitted > candidates.size()) {
            throw new IllegalArgumentException("Admission must fit the candidate list");
        }
        return admitted == candidates.size() ? candidates.iterator() : candidates.subList(0, admitted).iterator();
    }
}
