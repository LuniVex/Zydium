package dev.asterhelion.zydium.fabric.mixin;

import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Queue;

@Mixin(SectionRenderDispatcher.class)
public interface UploadQueueAccess {
    @Accessor("toUpload")
    Queue<Runnable> zydium$getUploadQueue();
}
