# Performance foundation

The first step is understanding the stutters people actually experience. Zydium's opt-in Fabric adapter observes the supported world-render start event and records the interval between consecutive callbacks. It does not replace the game renderer, install a mixin, change graphics settings, or initialise Vulkan.

## Try it

1. Build the feature branch with Java 21 and Gradle 8.10.2. The Windows build helper runs the mesher and sampler self-tests.
2. Use a disposable Minecraft 1.21.1 Fabric test instance with matching Fabric API, not your personal saves. Install the resulting development JAR.
3. Add `-Dzydium.profile=true` to the instance's JVM arguments. The profiler is disabled otherwise. Do not enable the separate Vulkan GPU probe for this comparison.
4. Enter a world and play normally. Every approximately ten seconds, `latest.log` records a `Zydium/FrameIntervals` summary. Remove the flag to turn logging off.

Metrics: number of observed and retained intervals, approximate callback cadence, mean, median, 95th and 99th percentiles, maximum, and count of intervals at least 50 ms. Percentiles use nearest-rank selection. A bounded ring holds the latest 8,192 intervals; omitted samples are disclosed. Samples are reset on pause, world changes and empty-world client ticks.

These are CPU-clock intervals between world-render callbacks, not display-present timings, pure GPU duration, or proof of the cause of a stall. Reporting itself has some overhead. A renderer or mod that invokes the callback differently may change the meaning of the sample. Initial Windows runtime checks passed with Fabric 1.21.1 alone and with Sodium 0.8.15. Other loaders and versions remain unvalidated.

## First benchmark

Compare the same world, route, render distance, resolution, VSync/FPS cap and resource packs in two clean profiles: Fabric plus Zydium sampler, then the same profile plus a compatible Sodium build. Use a repeatable camera route, warm up, record several runs, and inspect p95/p99 and visible stutter rather than just mean FPS. Use an external present-time capture tool for performance claims.

No world or graphics changes are made by this diagnostic. There is no network reporting. The only output is the local Minecraft log.

## Future adapters

The ring and statistics are plain Java, so future game-version and loader adapters can use the same measurement core with their appropriate supported hooks. Modern native Vulkan and older renderers can be investigated independently from this initial measurement adapter.
