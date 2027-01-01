<picture>
  <source media="(prefers-color-scheme: dark)" srcset="brand/wordmark-dark.svg">
  <img alt="Zydium" src="brand/wordmark-light.svg" width="300">
</picture>

We're developing Zydium to make Minecraft's rendering smoother, while continuing our Vulkan renderer experiments. Zydium started as Asterdium, a small rendering experiment within LuniVex, and is now a project of [Asterhelion](https://asterhelion.com/).

We want to support more than one version of Minecraft, and we want people to be able to use Zydium without installing the LuniVex client. That means getting the renderer right first, then building the bridges to the game.

## Where we are

Zydium is still in development. There is **no downloadable release or working Minecraft renderer yet**.

- The Fabric 1.21.1 development mod can build chunk geometry on the CPU and optionally enumerate Vulkan-capable GPUs. Minecraft itself continues using OpenGL.
- The standalone Vulkan experiment on `main` opens a window and presents a frame.
- Our newer development branches have progressed to drawing and animating a triangle. The animated loop was tested on Windows with an RTX 3060. A textured quad is the next experiment and still needs GPU validation.

- The frame-cadence profiler has been tested on Fabric 1.21.1, both with and without Sodium.
- We are experimenting with [vanilla terrain upload pacing](docs/terrain-upload-pacing.md), disabled by default. The initial, adaptive and cooldown hooks have run in-game.
- We are also experimenting with [producer-side chunk admission](docs/chunk-workload.md), disabled by default. An exploratory Windows run verified the hook executed without crashes or emergency drains. Visual correctness and comparative performance still need testing.

Individual upload-iteration timing and opt-in predictive yielding ran in-game. We are adding [terrain phase timing](docs/terrain-phases.md) to investigate remaining stalls. None of these tests demonstrate a Zydium FPS improvement yet.

## Trying the development build

You'll need a Java 21 JDK. On Windows, run `Build-Zydium-Windows.cmd` from the repository folder to build the Fabric development JAR and run the chunk mesher checks. Run `Run-Vulkan-Smoke-Windows.cmd` separately to try the standalone Vulkan window.

[Build and testing notes](docs/development.md) · [Development roadmap](docs/roadmap.md)

## Compatibility and releases

Our goal is broad Minecraft Java Edition support, not a mod locked to one game version. We'll start with version-specific adapters around a shared renderer and add versions as we can build and test them. Releases are planned for Modrinth and CurseForge once the software is ready.

For now, the only configured Minecraft development target is Fabric 1.21.1. No other version or loader is advertised as supported.

## A note on the rename

The original development branches and technical history are still here. Some internal identifiers and older test instructions use the Asterdium name while we reconcile those branches. They'll be migrated separately from the branding update.

## License
Zydium's original software is licensed under the GNU Lesser General Public License, version 3 only (LGPL-3.0-only). See [LICENSE](LICENSE) and [COPYING](COPYING) for the complete terms. This applies to our original code, build scripts and tests; separate third-party components keep their own licenses.

The project logos and wordmarks remain separate identity assets. See [branding](brand/README.md) and [third-party notices](THIRD_PARTY_NOTICES.md). Open-source licensing does not imply affiliation or endorsement.

The source for development builds is available in this repository. For future public distributions, we will provide the corresponding source for the exact build, together with the license texts and dependency notices.
