# Development

Zydium currently has two independent experiments. Neither replaces Minecraft's renderer.

## Fabric foundation

The current development target is Minecraft 1.21.1 with Fabric Loader, Java 21, and the versions pinned in `gradle.properties`.

On Windows, run `Build-Zydium-Windows.cmd` (the original `Build-Asterdium-Windows.cmd` still works). The build uses a pinned Gradle 8.10.2 distribution, verifies its archive checksum, and runs the CPU mesher checks. The output is a development JAR under `build/libs/`, not a Minecraft launcher or a production mod.

On a system with Gradle 8.10.2 and Java 21 installed:

```sh
gradle build
```

The optional JVM property `-Dasterdium.probe=true` enumerates Vulkan-capable GPUs and supported graphics queues. Use a separate test instance. The probe creates and releases an instance and leaves Minecraft's OpenGL path untouched; it does not take ownership of LWJGL's shared Vulkan loader. A failed probe is logged without preventing the game from loading.

The mesher covers indexed geometry, face winding, hidden faces and section boundaries. Its Java-only self-test can run separately from Minecraft. The Fabric mod does not upload those meshes to Vulkan yet.

## Standalone Vulkan experiment

`Run-Vulkan-Smoke-Windows.cmd` launches a separate GLFW window with no OpenGL context. It shares no Minecraft worlds or client settings. See [the original 0.0.2 investigation](../VulkanSmoke/README.md) for historical debugging notes and test commands.

The current main branch contains the single-frame experiment. The 0.0.3–0.0.5 draft branches retain the triangle, frame-loop and textured-quad work. Do not treat unmerged experiments as a released feature.

## Layout

- `src/main/java/dev/lunivex/asterdium/mesh/`: CPU-side chunk geometry.
- `src/main/java/dev/lunivex/asterdium/vulkan/`: Vulkan hardware probe.
- `src/test/java/`: deterministic mesher checks.
- `VulkanSmoke/`: standalone Vulkan experiments.
- `brand/`: Zydium's Segment / Ember identity.

The historical Java namespace, Fabric mod ID, probe flag and tooling cache are deliberately preserved during the public name transition. Moving them before reconciling the existing stacked branches would introduce avoidable conflicts.
