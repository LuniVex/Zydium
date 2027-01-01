package dev.asterhelion.zydium.fabric.mixin;

import dev.asterhelion.zydium.performance.ChunkAdmissionPolicy;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Vanilla 1.21.1's compileSections builds an async candidate list, drains
 * uploads, and then iterates the list. Only sections actually iterated are
 * submitted and marked not dirty. A prefix therefore leaves deferred
 * sections eligible for vanilla's later visibility/dirty checks. The near
 * synchronous branch, worker priorities, upload FIFO and disposal are untouched.
 */
@Mixin(LevelRenderer.class)
abstract class ChunkAdmissionMixin {
    @Shadow private SectionRenderDispatcher sectionRenderDispatcher;

    @Unique private static final Logger ZYDIUM_ADMISSION_LOG = LoggerFactory.getLogger("Zydium/ChunkAdmission");
    @Unique private static final boolean ZYDIUM_ADMISSION_APPLY = Boolean.getBoolean("zydium.chunkAdmission");
    @Unique private static final long ZYDIUM_SAMPLE_NS = 250_000_000L;
    @Unique private static final long ZYDIUM_REPORT_NS = 10_000_000_000L;
    @Unique private boolean zydium$admissionStarted;
    @Unique private long zydium$lastUploadSample;
    @Unique private long zydium$admissionReportStart;
    @Unique private int zydium$sampledUploads;
    @Unique private int zydium$peakQueuedCompiles;
    @Unique private int zydium$peakSampledUploads;
    @Unique private int zydium$minimumFreeBuffers = Integer.MAX_VALUE;
    @Unique private long zydium$admissionPasses;
    @Unique private long zydium$offered;
    @Unique private long zydium$admitted;
    @Unique private long zydium$limitedPasses;

    @Redirect(method = "compileSections",
            at = @At(value = "INVOKE", target = "Ljava/util/List;iterator()Ljava/util/Iterator;"),
            require = 1)
    private Iterator<SectionRenderDispatcher.RenderSection> zydium$admitAsyncCandidates(
            List<SectionRenderDispatcher.RenderSection> candidates) {
        if (!((Object) sectionRenderDispatcher instanceof UploadQueueAccess access)) {
            return candidates.iterator();
        }

        long now = System.nanoTime();
        if (!zydium$admissionStarted) {
            zydium$admissionStarted = true;
            zydium$lastUploadSample = now - ZYDIUM_SAMPLE_NS;
            zydium$admissionReportStart = now;
            ZYDIUM_ADMISSION_LOG.info("Vanilla async chunk admission active: mode={}; upload samples capped at {}.",
                    ZYDIUM_ADMISSION_APPLY ? "limit" : "observe", ChunkAdmissionPolicy.UPLOAD_SAMPLE_CAP);
        }

        if (now - zydium$lastUploadSample >= ZYDIUM_SAMPLE_NS) {
            zydium$sampledUploads = ChunkAdmissionPolicy.countUpTo(access.zydium$getUploadQueue(),
                    ChunkAdmissionPolicy.UPLOAD_SAMPLE_CAP);
            zydium$lastUploadSample = now;
        }
        int queuedCompiles = sectionRenderDispatcher.getToBatchCount();
        int freeBuffers = sectionRenderDispatcher.getFreeBufferCount();
        int count = candidates.size();
        int admitted = ZYDIUM_ADMISSION_APPLY
                ? ChunkAdmissionPolicy.admitted(count, queuedCompiles, freeBuffers, zydium$sampledUploads)
                : count;

        zydium$admissionPasses++;
        zydium$offered += count;
        zydium$admitted += admitted;
        if (admitted < count) zydium$limitedPasses++;
        zydium$peakQueuedCompiles = Math.max(zydium$peakQueuedCompiles, queuedCompiles);
        zydium$minimumFreeBuffers = Math.min(zydium$minimumFreeBuffers, freeBuffers);
        zydium$peakSampledUploads = Math.max(zydium$peakSampledUploads, zydium$sampledUploads);

        if (now - zydium$admissionReportStart >= ZYDIUM_REPORT_NS) {
            ZYDIUM_ADMISSION_LOG.info(String.format(Locale.ROOT,
                    "chunk admission passes=%d offered=%d admitted=%d deferred-opportunities=%d limited-passes=%d peak-queued-compiles=%d min-free-buffers=%d peak-sampled-uploads(capped64)=%d",
                    zydium$admissionPasses, zydium$offered, zydium$admitted, zydium$offered - zydium$admitted,
                    zydium$limitedPasses, zydium$peakQueuedCompiles, zydium$minimumFreeBuffers,
                    zydium$peakSampledUploads));
            zydium$admissionReportStart = now;
            zydium$admissionPasses = zydium$offered = zydium$admitted = zydium$limitedPasses = 0;
            zydium$peakQueuedCompiles = zydium$peakSampledUploads = 0;
            zydium$minimumFreeBuffers = Integer.MAX_VALUE;
        }
        return ChunkAdmissionPolicy.prefix(candidates, admitted);
    }
}
