# Terrain upload pacing (experimental)

In vanilla Minecraft 1.21.1, the renderer queues GPU terrain uploads from section compilation. During `LevelRenderer.compileSections`, it drains pending uploads without a per-pass time or count limit. Large bursts may contribute to stutters, although they are not the only possible cause.

This experiment spreads admission of those jobs across rendering passes using a 2 ms budget or 32 jobs, whichever is reached first. At least one pending job runs; an individual upload may take longer than the budget. The original FIFO queue is retained. Sustained backlog (250 ms) falls back to one original full drain so upload data is not intentionally deferred indefinitely. That recovery can itself cause a stall.

Only the frame's vanilla upload call is intercepted. Dispatcher shutdown and other full-drain callers are unchanged. Threaded compilation and game tick logic are unchanged. The hooks are **not installed by default** and are skipped with known renderer mods, including Sodium and Iris. This does not optimize their schedulers.

## Test build

Use the Fabric 1.21.1 development JAR from this branch in a disposable test instance, with Fabric API and Java 21. Disable Sodium and other renderer mods for the vanilla comparison. Set:

```
-Dzydium.profile=true -Dzydium.terrainUploadBudget=true
```

Look for the active budget message and summaries in latest.log. A known conflicting renderer produces a disabled message instead. An active summary gives upload passes, budget-admitted jobs, passes retaining pending work, recovery drains and longest pass. Job totals exclude recovery drains. These are CPU-side scheduling observations, not GPU timings.

To compare, keep the same world and route, FPS limit, graphics options and warm-up. Remove only `-Dzydium.terrainUploadBudget=true` for the control. Compare p95/p99 and visible stutters; also check how quickly terrain appears while flying, block edits, teleporting, changing dimensions, reloading resources and quitting a world. If stale terrain, excessive recovery drains, slower loading or a crash occurs, remove the opt-in flag and report it.

## Evidence and limits

The initial profiler has run successfully on Windows in vanilla Fabric and with Sodium on Fabric 1.21.1. That verifies coexistence of the **measurement hook**, not universal Sodium support.

The pure Java tests include FIFO preservation, bounded admission, forward progress, exception propagation, synthetic upload bursts, and the backlog recovery decision. A synthetic workload of forty 0.4 ms jobs is spread over eight 2 ms passes (16 ms total work). This demonstrates scheduling behavior only; it is not a measured improvement in Minecraft. Runtime validation of the new hook is still required.

Changing upload timing can delay visible terrain and retain compiled buffers longer. This trade-off is why the experiment is disabled by default. No change to world data, network protocol or graphics settings is intended.
