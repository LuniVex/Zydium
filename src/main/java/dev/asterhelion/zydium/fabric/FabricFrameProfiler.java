package dev.asterhelion.zydium.fabric;

import dev.asterhelion.zydium.performance.FrameIntervals;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Locale;

/**
 * Fabric 1.21.1 adapter. Observes the supported world-render event rather than
 * injecting into a third-party renderer or changing any graphics settings.
 */
public final class FabricFrameProfiler {
    private static final Logger LOG = LoggerFactory.getLogger("Zydium/FrameIntervals");
    private static final long REPORT_NS = 10_000_000_000L;
    private final FrameIntervals intervals = new FrameIntervals(8192);
    private Object world;
    private long windowStart;

    private FabricFrameProfiler() { }

    public static void register() {
        FabricFrameProfiler profiler = new FabricFrameProfiler();
        WorldRenderEvents.START.register(context -> {
            if (Minecraft.getInstance().isPaused()) {
                profiler.reset();
                return;
            }
            profiler.observe(context.world(), System.nanoTime());
        });
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null || client.isPaused()) profiler.reset();
        });
        LOG.info("Enabled opt-in world-render interval logging; renderer is unchanged.");
    }

    private void observe(Object currentWorld, long now) {
        if (currentWorld == null) {
            reset();
            return;
        }
        if (world != currentWorld) {
            intervals.reset();
            world = currentWorld;
            windowStart = now;
        }
        intervals.record(now);
        if (now - windowStart >= REPORT_NS) {
            FrameIntervals.Summary s = intervals.summarize();
            if (s.retained() > 0) {
                LOG.info(String.format(Locale.ROOT,
                        "world-render intervals: retained=%d observed=%d omitted=%d cadence=%.2f/s mean=%.2fms p50=%.2fms p95=%.2fms p99=%.2fms max=%.2fms >=50ms=%d",
                        s.retained(), s.observed(), s.omitted(), s.callbacksPerSecond(),
                        s.meanMs(), s.p50Ms(), s.p95Ms(), s.p99Ms(), s.maxMs(), s.intervalsAtLeast50Ms()));
            }
            intervals.clearWindow();
            windowStart = now;
        }
    }

    private void reset() {
        if (world != null) {
            world = null;
            intervals.reset();
        }
    }
}
