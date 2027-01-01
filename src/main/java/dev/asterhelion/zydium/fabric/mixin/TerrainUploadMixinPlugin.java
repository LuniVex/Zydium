package dev.asterhelion.zydium.fabric.mixin;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Never install the experimental hooks unless explicitly opted in. */
public final class TerrainUploadMixinPlugin implements IMixinConfigPlugin {
    private static final List<String> OTHER_RENDERERS = List.of(
            "sodium", "iris", "vulkanmod", "polydium", "nvidium", "embeddium",
            "canvas", "optifabric", "indium");
    private boolean uploadEnabled;
    private boolean admissionEnabled;
    private boolean phaseEnabled;

    @Override public void onLoad(String mixinPackage) {
        boolean upload = Boolean.getBoolean("zydium.terrainUploadBudget");
        boolean admission = Boolean.getBoolean("zydium.chunkAdmission")
                || Boolean.getBoolean("zydium.chunkAdmission.observe");
        boolean phases = Boolean.getBoolean("zydium.terrainPhases");
        if (!upload && !admission && !phases) return;
        for (String id : OTHER_RENDERERS) {
            if (FabricLoader.getInstance().isModLoaded(id)) {
                LoggerFactory.getLogger("Zydium/TerrainUploads").info(
                        "Vanilla terrain workload experiments disabled: renderer mod {} is present.", id);
                return;
            }
        }
        uploadEnabled = upload;
        admissionEnabled = admission;
        phaseEnabled = phases;
    }

    @Override public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.endsWith(".UploadQueueAccess")) return uploadEnabled || admissionEnabled;
        if (mixinClassName.endsWith(".LevelRendererUploadMixin")) return uploadEnabled || phaseEnabled;
        if (mixinClassName.endsWith(".ChunkAdmissionMixin")) return admissionEnabled;
        return false;
    }

    @Override public String getRefMapperConfig() { return null; }
    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) { }
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
    @Override public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) { }
}
