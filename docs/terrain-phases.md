# Terrain phase timing — experimental

The predictive upload trial processed 77,300 budgeted jobs and recorded 738 early yields without an emergency drain. Its longest upload pass was 38.53 ms; its largest individual job iteration was 37.37 ms, while a complete world-render callback interval reached 299.50 ms. The windows are not matching-frame measurements and the trial was not controlled.

This experiment adds timing at the entry and normal return of vanilla 1.21.1's `LevelRenderer.compileSections`, including a nested timer around its existing upload call. It does not instrument worker threads, GPU execution, the entire render loop, server ticks, or presentation. The non-upload duration is the difference between the whole call and its measured upload call(s), including section selection, compile submission and synchronous work as well as other overhead. Some wall-clock time may be caused by stalls outside the measured code.

In each ten-second reporting window, `Zydium/TerrainPhases` reports completed calls, calls with a measured upload invocation (even if the queue was empty), counts at or over 16ms and 50ms, cumulative wall-clock times, individual maxima and the upload/non-upload split **within the same longest compileSections call**. Separate maxima can occur in different calls. Counts and durations are not a benchmark on their own. A normal return without an upload call is accounted for; an abandoned call is not counted.

## Test setup

Use an isolated Fabric 1.21.1 instance with Java 21 and Fabric API. Start with a new/disposable test world and no alternate renderer; avoid testing personal worlds until stability has been verified. On an 8GB laptop, start with 2GB allocated to Minecraft if sufficient free memory is available; use a comfortable render distance (e.g. 8 chunks), and close unnecessary apps. Stop if the system struggles or the game becomes uncomfortable to play.

**Observe only (no pacing or admission):**

```
-Dzydium.profile=true -Dzydium.terrainPhases=true
```

This still invokes the original vanilla upload function. It does not impose scheduling limits.

**Test the previous experimental scheduling together with diagnostics:**

```
-Dzydium.profile=true -Dzydium.terrainPhases=true -Dzydium.terrainUploadBudget=true -Dzydium.chunkAdmission=true -Dzydium.terrainUpload.predictive=true
```

The phase flag only adds measurements. The original conflict checks remain: known alternate renderer mods disable the vanilla experiments, while the independent frame interval profiler remains available. Without the phase flag, no phase timing or reporting occurs. Without any opt-in flags, the experimental renderer hooks are not installed.

## Functional report

Play normally for a few minutes, place and break blocks, explore, then save and exit. Report any disappearing or delayed terrain, crashes, or severe stutter. Share the log only after checking it for private information. Include the build, selected mode, CPU/GPU/RAM, render distance, and whether terrain eventually loaded correctly. No official benchmark result is claimed by this procedure.

The aim is to determine if the long compileSections calls are dominated by upload work or by other render-thread work before changing scheduling again. If both are small while complete frame intervals remain long, further investigation must look outside the measured call.
