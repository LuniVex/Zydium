package dev.asterhelion.zydium.fabric.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.asterhelion.zydium.performance.TerrainUploadBudget;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Locale;

/**
 * Only the per-frame vanilla compileSections upload call is intercepted.
 * Dispatcher disposal and all other callers retain the original full drain.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererUploadMixin {
    @Unique private static final Logger ZYDIUM_LOG = LoggerFactory.getLogger("Zydium/TerrainUploads");
    @Unique private static final TerrainUploadBudget ZYDIUM_BUDGET = new TerrainUploadBudget(2_000_000L, 32);
    @Unique private final TerrainUploadBudget.BacklogGuard zydium$backlog =
            new TerrainUploadBudget.BacklogGuard(250_000_000L);
    @Unique private long zydium$recoveries;
    @Unique private long zydium$reportStart;
    @Unique private long zydium$completed;
    @Unique private long zydium$passes;
    @Unique private long zydium$deferred;
    @Unique private long zydium$maxNanos;
    @Unique private boolean zydium$started;

    @Redirect(method = "compileSections",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadAllPendingUploads()V"),
            require = 1)
    private void zydium$paceTerrainUploads(SectionRenderDispatcher dispatcher) {
        if (!RenderSystem.isOnRenderThread() || !((Object) dispatcher instanceof UploadQueueAccess access)) {
            dispatcher.uploadAllPendingUploads();
            return;
        }
        long now = System.nanoTime();
        if (!zydium$started) {
            zydium$started = true;
            zydium$reportStart = now;
            ZYDIUM_LOG.info("Vanilla terrain upload budget active: 2 ms or 32 jobs per pass, at least one pending job admitted.");
        }
        zydium$passes++;
        if (zydium$backlog.shouldRecover(now)) {
            // Let vanilla catch up if sustained deferral could retain too much
            // queued GPU-upload data or leave terrain visibly stale.
            dispatcher.uploadAllPendingUploads();
            zydium$backlog.observe(false, System.nanoTime());
            zydium$recoveries++;
            zydium$maxNanos = Math.max(zydium$maxNanos, System.nanoTime() - now);
        } else {
            var result = ZYDIUM_BUDGET.drain(access.zydium$getUploadQueue(), System::nanoTime);
            zydium$completed += result.completed();
            if (result.hasPending()) zydium$deferred++;
            zydium$backlog.observe(result.hasPending(), System.nanoTime());
            zydium$maxNanos = Math.max(zydium$maxNanos, result.elapsedNanos());
        }

        if (now - zydium$reportStart >= 10_000_000_000L) {
            ZYDIUM_LOG.info(String.format(Locale.ROOT,
                    "terrain upload passes=%d budgeted-jobs=%d pending-after-pass=%d recovery-drains=%d max-pass=%.2fms",
                    zydium$passes, zydium$completed, zydium$deferred, zydium$recoveries, zydium$maxNanos / 1_000_000.0));
            zydium$reportStart = now;
            zydium$passes = zydium$completed = zydium$deferred = zydium$recoveries = zydium$maxNanos = 0;
        }
    }
}
