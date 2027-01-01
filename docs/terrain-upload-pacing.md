# Terrain upload pacing (experimental)

In vanilla Minecraft 1.21.1, the renderer queues GPU terrain uploads from section compilation. During `LevelRenderer.compileSections`, it drains pending uploads without a per-pass time or count limit. Large bursts may contribute to stutters, although they are not the only possible cause.

The first prototype used a fixed 2 ms / 32-job budget and a full drain after 250 ms of sustained backlog. It ran successfully in-game on Windows, but repeated recovery drains and long upload passes showed why we need a less abrupt recovery policy.

The second prototype increases admission gradually when successive passes leave jobs queued. An initial Windows trial completed 35,748 budget-admitted jobs without an emergency drain. This confirms the hook executed, not a controlled performance gain. The third prototype keeps the same pressure thresholds with a cooldown:

| Persistent pending work | Time budget | Job limit |
| --- | ---: | ---: |
| <125 ms | 2 ms | 32 |
| 125–249 ms | 4 ms | 64 |
| 250–499 ms | 6 ms | 96 |
| 500–1499 ms | 8 ms | 128 |
| ≥1500 ms | Original full drain | Safety fallback |

When no jobs remain, pressure resets but the raised tier persists. Each 150 ms of continuously healthy time reduces it one step; renewed pressure cancels the cooldown. The queue stays FIFO. The higher tier is an admission ceiling, not a requirement to use its full budget. At least one pending job runs; an individual upload may take longer than the budget. The original FIFO queue is retained. The final fallback limits intentional sustained deferral but can still cause a stall. This is not a GPU execution deadline and does not guarantee queue size, latency, or FPS.

Only the frame's vanilla upload call is intercepted. Dispatcher shutdown and other full-drain callers are unchanged. Threaded compilation and game tick logic are unchanged. The hooks are **not installed by default** and are skipped with known renderer mods, including Sodium and Iris. This does not optimize their schedulers.

## Test build

Use the Fabric 1.21.1 development JAR from this branch in a disposable test instance, with Fabric API and Java 21. Disable Sodium and other renderer mods for the vanilla comparison. Set:

```
-Dzydium.profile=true -Dzydium.terrainUploadBudget=true
```

Look for the adaptive budget active (hysteresis) message and summaries in latest.log. A known conflicting renderer produces a disabled message instead. An active summary gives upload passes, budget-admitted jobs, passes retaining pending work, raised-budget passes, tier changes, recovery drains, longest budgeted pass and longest recovery pass separately. Job totals exclude recovery drains. These are CPU-side scheduling observations, not GPU timings.

To compare, keep the same world and route, FPS limit, graphics options and warm-up. Remove only `-Dzydium.terrainUploadBudget=true` for the control. Compare p95/p99 and visible stutters; also check how quickly terrain appears while flying, block edits, teleporting, changing dimensions, reloading resources and quitting a world. If stale terrain, excessive recovery drains, slower loading or a crash occurs, remove the opt-in flag and report it.

## Evidence and limits

The initial profiler has run successfully on Windows in vanilla Fabric and with Sodium on Fabric 1.21.1. That verifies coexistence of the **measurement hook**, not universal Sodium support.

The pure Java tests include FIFO preservation, bounded admission, forward progress, exception propagation, synthetic upload bursts, gradual backlog recovery, and hysteresis through intermittent bursts, including safety recovery and clock wraparound. A synthetic workload of forty 0.4 ms jobs is spread over eight 2 ms passes (16 ms total work); a second synthetic test demonstrates 840 arriving jobs can complete with pressure-dependent budgets and no forced full drain. These demonstrate scheduling behavior only, not a measured improvement in Minecraft. Runtime validation of the cooldown build succeeded in an exploratory Windows run: 29,376 admitted upload jobs, 62 tier changes, zero emergency drains and a 23.39 ms longest budgeted upload pass. This was a functional test, not a clean hardware benchmark.

Changing upload timing can delay visible terrain and retain compiled buffers longer. This trade-off is why the experiment is disabled by default. No change to world data, network protocol or graphics settings is intended.

## Producer-side scheduling

The vanilla 1.21.1 renderer already selects work for visible dirty sections and, depending on the chunk-update policy, compiles some nearby or player-edited work synchronously. Its dispatcher also distinguishes high- and low-priority compilation. The upload queue stores runnable GPU work, not enough metadata to safely reprioritize individual chunks. Future priority experiments should operate at a producer-side scheduling boundary, with cancellation and buffer lifetimes preserved. No upload reordering is introduced here.
