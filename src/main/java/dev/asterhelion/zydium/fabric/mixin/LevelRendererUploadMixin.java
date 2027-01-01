package dev.asterhelion.zydium.fabric.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.asterhelion.zydium.performance.TerrainUploadBudget;
import dev.asterhelion.zydium.performance.TerrainPhaseStats;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;

/**
 * Only the per-frame vanilla compileSections upload call is intercepted.
 * Dispatcher disposal and all other callers retain the original full drain.
 */
@Mixin(LevelRenderer.class)
abstract class LevelRendererUploadMixin {
    @Unique private static final Logger ZYDIUM_LOG = LoggerFactory.getLogger("Zydium/TerrainUploads");
    @Unique private final TerrainUploadBudget.BacklogGuard zydium$backlog =
            new TerrainUploadBudget.BacklogGuard();
    @Unique private static final boolean ZYDIUM_PACE_UPLOADS = Boolean.getBoolean("zydium.terrainUploadBudget");
    @Unique private static final boolean ZYDIUM_PHASES = Boolean.getBoolean("zydium.terrainPhases");
    @Unique private static final Logger ZYDIUM_PHASE_LOG = LoggerFactory.getLogger("Zydium/TerrainPhases");
    @Unique private final TerrainPhaseStats zydium$phaseStats = new TerrainPhaseStats();
    @Unique private boolean zydium$phaseStarted;
    @Unique private long zydium$phaseReportStart;
    @Unique private static final boolean ZYDIUM_PREDICT = Boolean.getBoolean("zydium.terrainUpload.predictive");
    @Unique private final TerrainUploadBudget.CostPrediction zydium$costPrediction =
            new TerrainUploadBudget.CostPrediction();
    @Unique private long zydium$lastUploadPass;
    @Unique private long zydium$maxIterationNanos;
    @Unique private long zydium$overBudgetPasses;
    @Unique private long zydium$predictionYields;
    @Unique private long zydium$recoveries;
    @Unique private long zydium$raisedPasses;
    @Unique private long zydium$tierChanges;
    @Unique private TerrainUploadBudget.Tier zydium$previousTier = TerrainUploadBudget.Tier.NORMAL;
    @Unique private long zydium$reportStart;
    @Unique private long zydium$completed;
    @Unique private long zydium$passes;
    @Unique private long zydium$deferred;
    @Unique private long zydium$maxBudgetedNanos;
    @Unique private long zydium$maxRecoveryNanos;
    @Unique private boolean zydium$started;

    @Inject(method = "compileSections", at = @At("HEAD"), require = 1)
    private void zydium$beginTerrainPhases(CallbackInfo ci) {
        if (!ZYDIUM_PHASES || !RenderSystem.isOnRenderThread()) return;
        if (!zydium$phaseStarted) {
            zydium$phaseStarted = true;
            ZYDIUM_PHASE_LOG.info("Opt-in vanilla terrain phase timing active; upload pacing={}.", ZYDIUM_PACE_UPLOADS);
            zydium$phaseReportStart = System.nanoTime();
        }
        zydium$phaseStats.begin(System.nanoTime());
    }

    @Inject(method = "compileSections", at = @At("RETURN"), require = 1)
    private void zydium$endTerrainPhases(CallbackInfo ci) {
        if (!ZYDIUM_PHASES || !RenderSystem.isOnRenderThread()) return;
        long now = System.nanoTime();
        zydium$phaseStats.end(now);
        if (now - zydium$phaseReportStart >= 10_000_000_000L) {
            var s = zydium$phaseStats.snapshotAndReset();
            ZYDIUM_PHASE_LOG.info(String.format(Locale.ROOT,
                    "terrain phase passes=%d with-upload=%d >=16ms=%d >=50ms=%d total-wall=%.2fms upload-wall=%.2fms non-upload-wall=%.2fms max-total=%.2fms max-upload=%.2fms max-non-upload=%.2fms worst-pass-upload=%.2fms worst-pass-non-upload=%.2fms",
                    s.passes(), s.passesWithUpload(), s.slow16(), s.slow50(),
                    s.totalNanos() / 1_000_000.0, s.uploadNanos() / 1_000_000.0, s.nonUploadNanos() / 1_000_000.0,
                    s.maxTotalNanos() / 1_000_000.0, s.maxUploadNanos() / 1_000_000.0, s.maxNonUploadNanos() / 1_000_000.0,
                    s.worstPassUploadNanos() / 1_000_000.0, s.worstPassNonUploadNanos() / 1_000_000.0));
            zydium$phaseReportStart = now;
        }
    }

    @Redirect(method = "compileSections",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher;uploadAllPendingUploads()V"),
            require = 1)
    private void zydium$paceTerrainUploads(SectionRenderDispatcher dispatcher) {
        if (ZYDIUM_PHASES && RenderSystem.isOnRenderThread()) {
            long start = System.nanoTime();
            try {
                zydium$runTerrainUploads(dispatcher);
            } finally {
                zydium$phaseStats.recordUpload(start, System.nanoTime());
            }
        } else {
            zydium$runTerrainUploads(dispatcher);
        }
    }

    @Unique
    private void zydium$runTerrainUploads(SectionRenderDispatcher dispatcher) {
        if (!ZYDIUM_PACE_UPLOADS || !RenderSystem.isOnRenderThread() || !((Object) dispatcher instanceof UploadQueueAccess access)) {
            dispatcher.uploadAllPendingUploads();
            return;
        }
        long now = System.nanoTime();
        if (!zydium$started) {
            zydium$started = true;
            zydium$reportStart = now;
            ZYDIUM_LOG.info("Adaptive vanilla terrain upload budget active (hysteresis): 2/4/6/8 ms tiers; 150 ms cooldown per tier; 1500 ms sustained-backlog safety drain. Predictive yielding={}.", ZYDIUM_PREDICT);
        } else if (now - zydium$lastUploadPass >= 1_000_000_000L) {
            zydium$costPrediction.reset();
        }
        zydium$lastUploadPass = now;
        zydium$passes++;
        var tier = zydium$backlog.tier(now);
        if (tier != zydium$previousTier) {
            zydium$tierChanges++;
            zydium$previousTier = tier;
        }
        if (tier.requiresRecovery()) {
            // Let vanilla catch up if sustained deferral could retain too much
            // queued GPU-upload data or leave terrain visibly stale.
            dispatcher.uploadAllPendingUploads();
            zydium$backlog.observe(false, System.nanoTime());
            zydium$recoveries++;
            zydium$maxRecoveryNanos = Math.max(zydium$maxRecoveryNanos, System.nanoTime() - now);
        } else {
            if (tier != TerrainUploadBudget.Tier.NORMAL) zydium$raisedPasses++;
            var result = tier.drain(access.zydium$getUploadQueue(), System::nanoTime,
                    ZYDIUM_PREDICT ? zydium$costPrediction : null);
            zydium$maxIterationNanos = Math.max(zydium$maxIterationNanos, result.maxIterationNanos());
            if (result.overBudget()) zydium$overBudgetPasses++;
            if (result.predictedYield()) zydium$predictionYields++;
            zydium$completed += result.completed();
            if (result.hasPending()) zydium$deferred++;
            zydium$backlog.observe(result.hasPending(), System.nanoTime());
            zydium$maxBudgetedNanos = Math.max(zydium$maxBudgetedNanos, result.elapsedNanos());
        }

        if (now - zydium$reportStart >= 10_000_000_000L) {
            ZYDIUM_LOG.info(String.format(Locale.ROOT,
                    "terrain upload passes=%d budgeted-jobs=%d pending-after-pass=%d raised-passes=%d tier-changes=%d recovery-drains=%d max-budgeted-pass=%.2fms max-recovery-pass=%.2fms max-job-iteration=%.2fms over-budget-passes=%d prediction-yields=%d",
                    zydium$passes, zydium$completed, zydium$deferred, zydium$raisedPasses,
                    zydium$tierChanges, zydium$recoveries, zydium$maxBudgetedNanos / 1_000_000.0, zydium$maxRecoveryNanos / 1_000_000.0,
                    zydium$maxIterationNanos / 1_000_000.0, zydium$overBudgetPasses, zydium$predictionYields));
            zydium$reportStart = now;
            zydium$passes = zydium$completed = zydium$deferred = zydium$raisedPasses = zydium$tierChanges = zydium$recoveries = 0;
            zydium$maxBudgetedNanos = zydium$maxRecoveryNanos = 0;
            zydium$maxIterationNanos = zydium$overBudgetPasses = zydium$predictionYields = 0;
        }
    }
}
