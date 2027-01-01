# Roadmap

The long-term goal is an independent Vulkan renderer for Minecraft Java Edition. The public development history is a record of experiments, not a promise of performance.

## Performance direction

Mojang has introduced a native Vulkan backend in recent versions. Zydium should investigate frame pacing and modpack compatibility as its own measurable value, not assume a Vulkan replacement is inherently faster. Start with a low-overhead, opt-in measurement core; test safely alongside existing mods; only then prototype improvements based on the observed bottleneck. Standalone Vulkan experiments remain a separate research track.

See [performance baseline](performance-baseline.md) and [experimental vanilla terrain upload pacing](terrain-upload-pacing.md). Sodium coexistence is confirmed for the opt-in profiler only; its own scheduler is left untouched. [Chunk workload management](chunk-workload.md) investigates producer-side admission before GPU upload jobs are created.

## 1. Make the renderer work

- Finish the standalone textured geometry experiment and confirm output on physical GPUs.
- Add buffer, texture, depth and resource lifecycles; validate resize and error handling.
- Bring CPU chunk meshes into the standalone renderer.
- Build an opt-in Minecraft integration with a reliable way back to unmodified rendering.

## 2. Make it compatible

Keep Vulkan resources, render scheduling and mesh algorithms independent of Minecraft internals. Version-specific adapters should handle the game-facing renderer, block and texture data, and loader entry points. Build separate artifacts where the APIs differ.

| Minecraft Java Edition | Target | Status |
| --- | --- | --- |
| 1.21.1 | Fabric foundation | Configured; experimental, no renderer |
| 1.20.1 | Additional modern adapter | Planned |
| 26.x, including 26.3 | Modern adapter family | Planned |
| Older releases | Legacy adapters | Feasibility research |
| Other mod loaders | Loader adapters | Evaluate after Fabric integration |

The exact support list will be driven by game API compatibility, automated builds and real rendering validation. No promise of every version or loader before that work is done.

## 3. Test before releasing

For each advertised build, check compilation, startup, world rendering, resource reloads, window resize, clean shutdown and driver errors. Use a fixed test scene to compare frame times with the normal renderer, rather than relying on a standalone triangle FPS counter. Test representative GPU and driver combinations.

## 4. Distribute

Publish only verified builds to Modrinth and CurseForge, with accurate version/loader requirements and release notes. Choose an explicit project license and check third-party notices before distributing the first release.
