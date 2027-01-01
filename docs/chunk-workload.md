# Chunk workload management — experimental admission control

The terrain upload work now has a functioning opt-in adaptive budget. The next step is to reduce excessive submissions before a render job reaches the upload queue.

## What changes

In the official Minecraft 1.21.1 client, `LevelRenderer.compileSections` collects dirty visible sections eligible for asynchronous rebuild, runs its upload pass, then iterates that candidate list. For each iterated section it schedules the rebuild and clears the dirty flag. A separate path handles synchronous near/player-driven rebuilds according to vanilla's own chunk update setting.

Zydium can limit that async iteration to a prefix. It preserves vanilla's candidate order, never clears a deferred section's dirty flag, and does not retain the candidate list between frames. The original loop continues handling submitted sections, cancellation, compilation priority, upload futures and disposal. New work not admitted remains eligible for vanilla to reconsider.

The initial soft policy allows up to 32 new candidates per pass, and considers the reported queued compilation count and free buffer packs:

* With free packs: a target of four queued tasks per available pack, with a floor of 16 and ceiling of 64.
* With no free packs: target 12 queued tasks.
* A sampled upload queue depth of at least 32 reduces the target to at most 16; depth at least 64 reduces it to at most 8.
* Admit only available headroom. Once pressure eases, work can resume without changing the existing queue order.

These are deliberately conservative **approximate admission limits**, not byte-based memory accounting or a strict bound on concurrent jobs. Vanilla updates the queue counters asynchronously. A new task may be deferred, and distant terrain may appear later. Existing in-flight or queued jobs are never dropped; a sustained blocked queue can still defer further work. We have not implemented new chunk priority lanes or cancellation. The upload queue stores anonymous GPU work, so it remains FIFO.

## Development test

Java 21, Fabric 1.21.1, Fabric API, a disposable test world, no alternate renderer. Start with one of:

```
-Dzydium.profile=true -Dzydium.terrainUploadBudget=true -Dzydium.chunkAdmission.observe=true
```

This logs the producer counters without limiting candidate admission. To activate new admission limits instead:

```
-Dzydium.profile=true -Dzydium.terrainUploadBudget=true -Dzydium.chunkAdmission=true
```

The two experiments can be independently enabled or disabled. Known renderer replacements, including Sodium and Iris, disable them; no third-party scheduler is modified. With flags absent, the hooks are not installed.

Every roughly ten seconds the log reports candidate offers, admitted candidates, deferred opportunities, limited passes, peak queued compilation tasks, minimum free buffer packs, and peak upload-depth samples. The upload queue is scanned no more than 64 entries per sample, at most once per 250 ms, so the depth is saturated at 64; it is not actual GPU memory use. Offered/deferred opportunities are counted per pass and may refer to the same section again. They are not unique chunks.

Play normally and inspect terrain appearance, block edits, teleporting, changing dimensions, F3+T resource reloads and quitting. If terrain stalls, fails to update or visual corruption occurs, remove the new flag. Do not claim a comparative FPS benefit from this functional test.

## Next steps

Validate the hook and investigate actual mesh buffer sizes/lifetimes before designing byte-based pressure control, priority lanes or alternate renderer adapters. Avoid reordering or discarding queued uploads. The deterministic unit tests establish policy limits, bounded sampling and the modeled preservation of deferred candidates; the first runtime log confirmed the hook ran for approximately six minutes and the game saved and exited normally. Visual correctness and comparative performance still require feedback.
