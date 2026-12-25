<img src="src/main/resources/icon.png" width="128">

# Embeddium for Minecraft 1.19.2

**English** | [Polski](README.pl.md)

> [!NOTE]
> **This is a fork of Embeddium for Minecraft 1.19.2 and the Valhelsia 5 (5.3.0) modpack.**
> It is not supported by the Embeddium author (embeddedt) or by CaffeineMC. Report problems with this version in [this repository's Issues](https://github.com/Retried/embeddium/issues).

## Contents

- [At a glance](#at-a-glance)
- [Installing in Valhelsia 5](#installing-in-valhelsia-5)
- [Known limitations](#known-limitations)
- [Companion mods](#companion-mods)
- [What's changed](#whats-changed)
  - [Performance and rendering](#performance-and-rendering)
  - [Bug fixes and mod compatibility](#bug-fixes-and-mod-compatibility)
  - [Options and interface](#options-and-interface)
  - [Build, tests and releases](#build-tests-and-releases)
- [Proposals](#proposals)
- [Deferred and deliberately skipped](#deferred-and-deliberately-skipped)
- [Building and testing](#building-and-testing)
- [Original Embeddium description](#original-embeddium-description)

## At a glance

| | |
|---|---|
| Minecraft | 1.19.2 |
| Forge | 43.3.8 or newer (the version Valhelsia 5.3.0 uses) |
| Mod version | 0.3.44 |
| Branch | `19.2/modernized` (based on Embeddium 0.3.31 for 1.19.2) |
| License | LGPL-3.0, same as upstream |

The goal is to bring the latest fixes from the Embeddium 1.21 branches and safe fixes from Sodium to 1.19.2 without breaking compatibility with the mods in Valhelsia.

## Installing in Valhelsia 5

1. Download the jar from [Releases](https://github.com/Retried/embeddium/releases), or from the artifacts of the latest green run under [Actions](https://github.com/Retried/embeddium/actions) (artifact `Embeddium` or `Embeddium-PR`). Use the file without `-slim` and `-sources`.
2. Put it in the `mods` folder and remove **Rubidium**, which Embeddium replaces.
3. Remove **Oculus** and **Rubidium Extra** as well (see [Known limitations](#known-limitations)).
4. Add [SodiumExtras](https://github.com/Retried/SodiumExtras) and [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights) (`1.19.2-forge` builds) in place of Rubidium Extra.
5. Keep **EntityCulling** as a separate mod (the 1.19.2 Forge build is in the [Retried/EntityCulling](https://github.com/Retried/EntityCulling) fork).

## Known limitations

Valhelsia 5 ships Rubidium, Rubidium Extra and Oculus (with shader packs). Embeddium 0.3 is based on Sodium 0.5, while Rubidium 0.6 is based on Sodium 0.4, so mods written against Rubidium's internals don't work with Embeddium:

- **No shaders.** Oculus for 1.19.2 ends at 1.6.9a and uses Rubidium classes that Embeddium doesn't have (e.g. `gl.compile.ChunkBuildContext`). Embeddium deliberately blocks Oculus older than 1.6.15, which only exists for 1.20.1. Shader work is deferred (see [Deferred and deliberately skipped](#deferred-and-deliberately-skipped)).
- **Rubidium Extra** (last 1.19.2 version 0.4.19) is also written against Rubidium and most likely won't work. SodiumExtras and SodiumDynamicLights replace it, and chunk fade-in is built into Embeddium (the "Chunk Fade-In" option).

## Companion mods

### Rubidium Extra replacement

Rubidium Extra's features live in two separate mods (MIT), so Embeddium stays a pure performance mod. Both have a `1.19.2-forge` target (Forge 43.3.8) and add their pages to Video Settings through Embeddium's built-in API (`OptionGUIConstructionEvent`), without Sodium Options API.

- [SodiumExtras](https://github.com/Retried/SodiumExtras): FPS counter, borderless fullscreen, toggles for fog and text shadow, cloud height, distance culling for entities and block entities, True Darkness, and zoom (key C: hold, toggle or persistent; mouse wheel changes zoom, smooth transition, lower mouse sensitivity, optional cinematic camera).
  - Since 2.1.0 also a "Details" page with Sodium Extra-style toggles: texture animations (all, water, lava, fire, portal, other blocks), particles (all, rain splashes, block breaking and digging), sky, stars, sun, moon, falling rain and snow, beacon beams.
  - "Hide JEI and EMI Until Searching": JEI and EMI item lists stay empty until you type in their search box (a space shows everything). The setting is taken over from "Hide JEI Until Searching" in `rubidium_extras.toml`.
  - On first start, when `sodiumextras-client.toml` doesn't exist yet, it imports settings from `config/rubidium_extras.toml`, so Valhelsia looks the same as with Rubidium Extra.
  - No fast chests or beds: Enhanced Block Entities in the pack already does that (see [Deliberately skipped](#deferred-and-deliberately-skipped)). Chunk fade-in is in Embeddium itself, because it needs a terrain shader change.
- [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights): dynamic light from held items, burning entities, TNT and more.

Building them: run `.github/scripts/build-extra-mod.sh <mod directory> <name>` from this repository (this is what CI does). The script builds this Embeddium jar and puts it in `../sodium-options-api/dist` next to the mod, because the public Embeddium 0.3.18.1 for 1.19.2 lacks the options API. It then keeps only the 1.19.2 target in the mod's copy (other targets need a locally built Sodium Options API) and copies the finished jar to `extra-mods-1.19.2/`. The script edits `settings.gradle.kts` in that copy, so use a separate clone.

### Nvidium (NVIDIA cards only)

[Retried/nvidium](https://github.com/Retried/nvidium/tree/19.2/forge), branch `19.2/forge`, is a port of Nvidium (LGPL-3.0) from its `sodium_0.5` branch to Forge 1.19.2 as an add-on for this Embeddium.

- On NVIDIA GTX 16xx / RTX cards (Turing and newer) it draws terrain with mesh shaders, with GPU culling and a long render distance.
- On other cards and with a shader pack it turns itself off and Embeddium's normal renderer draws terrain.
- Nvidium's own async BFS was left out, because Embeddium's "Async Occlusion Culling" option does the same.
- Embeddium doesn't warn about a "tainted" instance because of Nvidium's mixins: `nvidium` is on the allowed list in `MixinTaintDetector`, since its hooks (`ShaderModBridge.isNvidiumEnabled`) exist for exactly this mod.

### EntityCulling

Kept as a separate mod ([Retried/EntityCulling](https://github.com/Retried/EntityCulling) has a 1.19.2 Forge build). Its code is under the "tr7zw Protective License", which forbids commercial use and can't be combined with LGPL-3.0, so it isn't built into Embeddium. When it is installed, Embeddium's own entity culling is turned off.

## What's changed

Compared with the original Embeddium 0.3.31 for 1.19.2. Versions in brackets, e.g. (0.3.40), say which release added a change.

The **Source** column says where a change comes from:

- **Embeddium 1.21 / 1.0 / 1.16.5**: ported from another Embeddium branch.
- **Sodium (LGPL)**: Sodium code from before its license change, ported as is.
- **clean-room**: written from scratch based only on the description of a change. Since 0.6, Sodium is under PolyForm Shield 1.0.0, which can't be combined with LGPL-3.0 (on the `1.20.1/stable-0.5` branch this covers everything from 2025-02-21), so its code from that period was never read or copied.
- **own**: written for this fork.

### Performance and rendering

| Change | What it does | Source |
|---|---|---|
| Adaptive CPU-GPU waiting | Render-ahead fencing replaces the old early check for Intel Gen7 drivers, which was removed. | Embeddium 1.21 |
| Smaller chunk mesh buffers | Buffers grow only as much as needed, which uses less memory. | Embeddium 1.21 |
| Line-of-sight occlusion culling | "Use Line-of-Sight Culling" (Performance, on by default). Skips sections that no straight line of sight from the camera can reach, e.g. far down a tunnel and then up a shaft. About 15% fewer sections visited in caves. | Sodium 0.6 `fd6bfc67`, clean-room |
| Hardware blit to screen | Copies the final image with `glBlitFramebuffer` instead of a shader draw. | Sodium 0.6 `27d96446`, clean-room |
| More precise compact vertex format | Same 20 bytes per vertex, but more precise positions and texture coordinates. Removes gaps and flickering in small model parts and texture bleeding on the very large block atlases of big packs. | Sodium 0.6 `efb11d8e`, clean-room |
| Topological translucency sorting (0.3.40) | Water, glass, ice and slime with faces in different directions are drawn in the right order, and sections that have one correct order from every angle no longer re-sort when the camera moves. | Sodium 0.6, clean-room |
| Splitting intersecting translucent faces (0.3.40) | Translucent faces that cut through each other are split so they can be sorted correctly. Looks the same. | Sodium 0.6, clean-room |
| Async occlusion culling (0.3.36) | "Async Occlusion Culling" (Performance, off by default). Section visibility search runs on its own thread, saving a few milliseconds per frame at long render distances. | idea from Nvidium `AsyncOcclusionTracker` (LGPL-3.0), own implementation |
| Sparse terrain buffers (0.3.37) | "Use Sparse Buffers" (Advanced, off by default). Terrain buffers grow without copying and give unused memory back to the driver. Greyed out when the driver lacks `GL_ARB_sparse_buffer`. | idea from Nvidium `PersistentSparseAddressableBuffer` (LGPL-3.0), own implementation |
| GPU occlusion culling (0.3.38) | "GPU Occlusion Culling" (Performance, off by default, needs OpenGL 4.3). The graphics card checks which sections are hidden behind walls, hills and buildings, and those are skipped. | idea from Nvidium `TemporalTerrainRasterizer`, `SectionRasterizer` (LGPL-3.0), own implementation (CPU readback instead of mesh shaders) |
| GPU-driven occlusion culling (0.3.41) | "GPU Occlusion Culling" now runs entirely on the graphics card when it has compute shaders and multi-draw-indirect, with results one frame old instead of 1-2. | idea from Nvidium (LGPL-3.0), own implementation (compute shader and MDI instead of mesh shaders) |
| Faster loading of nearby chunks (0.3.44) | Chunk builder threads get enough work to stay busy for the whole frame, so visible chunks no longer wait in the queue while the threads are idle. | own |
| Simpler Forge light pipeline | Faster vertex lighting with `experimentalForgeLightPipelineEnabled` in `forge-client.toml`. | Embeddium 1.0 `c5535166` |
| Skipping transparent clouds | Clouds aren't rendered when the resource pack's cloud texture is fully transparent. | Sodium `414849bf` (LGPL) |
| Fast particles stay compatible | The particle optimization turns itself off when another mod changes `SingleQuadParticle` with a mixin. | Sodium `0373cc60`, clean-room |

<details>
<summary>Technical details</summary>

- **Line-of-sight culling.** For each section visited by the visibility search, Embeddium computes the area that a straight ray from the camera can reach along the same path. When the path turns so that no ray can follow it, the section isn't visited through it. The method is conservative: sections are widened by one block for models that stick out, and areas from several paths are merged, so nothing visible disappears. A test with 8 million random rays found no wrongly rejected one. Sodium reports 8-13% fewer rendered sections. Code: `RayWindow`.
- **Hardware blit.** Used when the game copies a render target without blending (e.g. the main image at the end of a frame). Turn off with `mixin.features.render.compositing=false` in `config/embeddium-mixins.properties`, e.g. when a resource pack replaces the `blit_screen` shader.
- **Compact vertex format.** Positions have 20 bits per axis instead of 16 (1/32768 of a block instead of 1/2048), texture coordinates 17 bits instead of 15. The bits come from the light map coordinates, which only need 8. Positions are rounded instead of truncated and clamped instead of wrapping.
- **Topological translucency sorting.** When a section is built, a "draw A before B" graph is made for every pair of faces where one can hide the other (with back-face culling: part of A is in front of B's plane and part of B is behind A's plane). If the graph has no cycles, one order works from everywhere. Otherwise each sort only looks at faces visible from the camera and pairs that can overlap on screen, and remaining cycles are broken from the farthest face. Sections with over 1024 translucent faces are sorted as before. In random water scenes 0 of 84,000 overlapping pairs had the wrong order (18-19 before), and random sloped faces had half as many as before. Code: `QuadOrderGraph`.
- **Splitting intersecting faces.** At section build time (up to 512 faces), each such face is cut by the other's plane, with positions, textures, color and light interpolated. At most 256 extra faces per section. Code: `QuadSplitter`.
- **Async occlusion culling.** Applies without a renderer reload since 0.3.38. The thread only writes the list of visited sections; render lists and rebuild queues are assembled from it on the render thread. The result is drawn one frame later, so the search uses a widened frustum (tangent of half the field of view ×1.3) and every section is checked again against the current frustum. A very fast camera turn can show a gap at the screen edge for one frame. With "flawless frames" (e.g. Replay Mod recording) the render thread waits for the result. F3 shows the search time marked "async" and the assembly time. Code: `AsyncOcclusionCuller`.
- **Sparse buffers.** Changing the option reloads the renderer. Each region reserves a `GL_ARB_sparse_buffer` of 16× its initial capacity, and the driver only backs pages (usually 64 KiB) that hold chunk data. The buffer object never changes (no VAO rebuild), and pages freed by unloading or rebuilding chunks go back to the driver once per frame, which limits fragmentation. Only when the reserve is full is the buffer moved to one twice as large. Typically missing on older Intel and some AMD drivers on Windows. With the option on, F3 ("Geometry Pool", "Index Pool") shows memory actually used, not reserved. On Mesa (zink) with 122 MiB of data the arena moved the buffer 2 times instead of 9, and after freeing chunks took 0.13 MiB instead of 142 MiB. Code: `SparseBufferPages`, `GlBufferArena`.
- **GPU occlusion culling (readback).** Applies without a renderer reload. Right after the frame's opaque terrain (solid and cutout) is drawn, the GPU rasterizes the boxes of all sections in the render list against the depth buffer, with no color or depth writes. A fragment shader with `early_fragment_tests` marks in an SSBO the sections whose box has at least one visible pixel. The result is read with a fence, usually 1-2 frames later (no GPU stall), and sections with no visible pixel are skipped. It catches what the graph search can't see. Safety rules: only a section checked in the latest test can be hidden (a camera turn never shows holes), boxes are widened by a block and by the camera's path over 3 frames, sections around the camera aren't tested, and the result is dropped when the camera moved farther than the widening. Something coming around a corner can appear a frame or two late. Paused with "flawless frames" (e.g. Replay Mod), a shader pack, or Nvidium. F3 shows "GPU Occlusion: hidden/tested". On Mesa, behind a wall with a hole 144 of 206 sections were hidden and the image was identical to the one without the option. Code: `GpuOcclusionCuller`.
- **GPU-driven occlusion culling.** Needs OpenGL 4.3, or the `ARB_compute_shader` and `ARB_multi_draw_indirect` extensions, also in the 3.2 context the game gets. Each section has a fixed slot in the visibility buffer (region number from `GpuSlotAllocator` × 256 + section index), where the box test writes the frame number in which the section was seen. Terrain is drawn with `glMultiDrawElementsIndirect`: before each pass the renderer builds the commands for all regions at once, and a compute shader sets `instanceCount` to zero for sections that weren't visible. The CPU never waits for the GPU, and the cutout and translucent passes of the same frame already use that frame's test. The same safety rules apply. Older cards without compute shaders keep using the fence readback. F3 shows "GPU Occlusion: GPU-driven, N sections tested, M draws checked". On Mesa (llvmpipe, also with `MESA_GL_VERSION_OVERRIDE=3.3`), behind a wall with a hole the GPU hid 131 of 201 draw commands and the screenshot was pixel-identical to the one without the option. Code: `GpuCulledDrawCommands`, `GpuOcclusionCuller`.
- **Chunk builder queue.** Build tasks are handed out once per frame, and the limit used to be 2 per thread, which left the threads idle for most of the frame. The limit now follows the measured build time of a section and the length of the last frame (2 to 16 tasks per thread).
- **Forge light pipeline.** Embeddium computes vertex light directly on its own quad by calling Forge's code, instead of building a `BakedQuad` for every quad and capturing the result with a fake vertex consumer. Forge 43 has no API for this, so the methods are called through a mixin invoker (`QuadLighterAccessor`).
- **Fast particles.** Force them on with `-Dembeddium.forceFastParticles=true`.

</details>

### Bug fixes and mod compatibility

| Change | What it does | Source |
|---|---|---|
| Render pass of layered models | Blocks with overlaid textures no longer render the wrong layer on top. | Embeddium 1.21 |
| Fewer mixin conflicts | Higher priority for the `ShaderInstance` mixin. | Embeddium 1.21 |
| Robust graphics card detection | A failure to detect the graphics card no longer crashes the game at startup. | Sodium `7c53462d` (LGPL) |
| Card detection on Windows via D3DKMT | Faster startup and exact detection of each card's OpenGL driver, instead of OSHI/WMI. | Sodium `87f165a5`, `7d14b23b` (LGPL) |
| Chunk build crash (0.3.33) | Fixed a crash with Fabric Rendering API models when Indigo classes are in the pack (in Valhelsia e.g. with glass panes). | own |
| "Video Settings..." button (0.3.33) | The vanilla screen no longer opens right after Embeddium's settings screen. | own |
| Joining servers without Embeddium (0.3.34) | Servers without Embeddium no longer reject the connection with "mismatched mod list". | own |
| Video settings crash from a mod logo (0.3.35) | Mods with `logoFile` in a subfolder (e.g. SodiumExtras, SodiumDynamicLights) no longer crash the settings tabs; they get a placeholder logo. | own |
| Entity culling with EntityCulling (0.3.35) | With the EntityCulling mod installed, Embeddium's own entity culling is always off (option greyed out), so both mods don't hide the same things. | own |
| Create blocks with Flywheel (0.3.35) | Instanced blocks (e.g. Create track curves, shafts, cogwheels) are visible again. | own |
| Snowy blocks from Snow! Real Magic (0.3.35) | Snow-covered slabs, stairs and fences render again and no longer cause x-ray into caves. | own |
| Connected textures from Connectedness (0.3.35) | Connected textures (e.g. glass) work again. | own |
| Biomes for Connectedness (0.3.35) | Biome-restricted connected textures (`biomes=` in resource packs) work again. | own |
| Emissive textures and overlays from Connectedness (0.3.43) | Emissive textures (`_e`) in resource packs glow again instead of being dark with an opaque background, and tinted overlays have the right color. | own |
| Colors at the edges of cutout textures (0.3.43) | With mipmaps on, transparent pixels were filled with the average color with red and blue swapped, which could tint edges at a distance. | own |
| Fusion 1.3.18 (0.3.42) | The game starts with Fusion again, and its connected textures, texture tinting and block model modifiers work in the world and on items. | own |
| Falling blocks with Reforgium (0.3.43) | Falling gravel and sand no longer crash the game (`NoSuchMethodError: LightDataAccess.get`) when Reforgium is installed. | own |
| Water around big dripleaf (0.3.39) | Fixes holes in water around flooded big dripleaf (workaround for MC-227038). | idea from Sodium `5088562` (PolyForm), own code |
| Clear error on a wrong version | `mods.toml` requires `minecraft [1.19.2]` and `forge [43.3.8,)`, so a wrong version gives a message instead of a crash. | own |

<details>
<summary>Technical details</summary>

- **D3DKMT.** The NVIDIA driver version is read from `nvoglv64.dll`, not only from the OpenGL version string. Adapted to LWJGL 3.3.1 from 1.19.2. When D3DKMT fails or finds nothing, Embeddium falls back to OSHI, and an unknown driver is recognized by the card name. Linux works as before (PCI in `/sys`).
- **Chunk build crash.** 1.19.2 has no Fabric Rendering API support, yet Embeddium tried to render FRAPI models when Indigo classes were present. Those models now go through the normal path.
- **Joining servers.** The in-game test network channel (`embeddium:gametests`) was also registered in normal play. It is no longer loaded outside tests, and a missing channel on the other side is accepted.
- **Create / Flywheel.** Flywheel 0.6 learns about instanced blocks only from chunk rebuilds, through a mixin into a Rubidium class that Embeddium no longer has. Embeddium now passes them to Flywheel itself (API 0.6.9+ and 0.6.8).
- **Snow! Real Magic.** It draws snowy blocks through a mixin into a Rubidium class that Embeddium no longer has. The blocks didn't render at all but still hid neighbouring faces, which caused the x-ray. Embeddium now calls Snow! Real Magic's rendering itself.
- **Connectedness.** Connectedness (a Continuity port) draws connected textures through the Fabric Rendering API from Reforgium, which hooks into Rubidium classes that Embeddium no longer has. Embeddium now runs such models itself through the public FRAPI API and draws their quads through the normal path.
- **Connectedness biomes.** Connectedness reads the block's biome during chunk building through `WorldSlice.getBiomeAccess()` from Rubidium, looked up by reflection. Embeddium now has this method and returns the biome from the chunk data copy.
- **Connectedness materials.** Quads built through the Fabric Rendering API carry a material (render layer, emissive, no shading, no ambient occlusion). The renderer in Reforgium drops the material when a quad is copied and ignores most of it when a quad is converted to a vanilla one, so Embeddium now carries it over itself and converts vertex colors from ARGB to ABGR.
- **Fusion.** Fusion is built against the official Embeddium 0.3.18.1. Embeddium again has what its mixins need: the class `me.jellysquid.mods.sodium.client.util.color.ColorARGB`, the field `WorldSlice.world` of type `Level`, and the `ModelQuadView.getColor` call in `ItemRenderer.renderQuadList`. Fusion's terrain mixin targets a class that no longer exists, so Embeddium does its job itself (random offsets of added models, tinting by texture). The log line `@Mixin target ...pipeline.BlockRenderer was not found` from Fusion is harmless.
- **Reforgium.** Reforgium draws falling blocks and blocks moved by pistons itself and asks Embeddium for light through methods that return `long`, as in Rubidium and the official Embeddium 0.3.18.1. Embeddium 0.3.31 and newer return `int`. With Reforgium installed, Embeddium now has both versions, so `ambient-occlusion-mode=vanilla` in `config/reforgium-renderer.properties` is not needed.
- **Big dripleaf.** It was registered as an occluding block although the leaf covers only part of it, so neighbouring faces were skipped. It no longer hides neighbouring faces (light is unchanged). Turn off with `mixin.workarounds.big_dripleaf_occlusion=false` in `config/embeddium-mixins.properties`.

</details>

### Options and interface

| Change | What it does | Source |
|---|---|---|
| "Use Smooth Entity Lighting" | New option (Quality, off by default). Lighting on entities and paintings changes smoothly when moving between blocks. | Embeddium 1.16.5 |
| "Chunk Fade-In" | New option (Quality, off by default), the equivalent of Rubidium Extra's "Chunk Fade In Quality" (Valhelsia had it on FANCY). Newly loaded chunks fade in from the fog color: Fast is a short linear fade (0.3 s), Fancy a longer smooth one (0.75 s). Only on a section's first build, so placing blocks doesn't flash. When off, the terrain shader is unchanged. | own, modeled on Rubidium Extra |
| "Use Spherical Fog" (0.3.39) | New option (Quality, off by default). Fog at the edge of the render distance uses the real distance from the camera, so looking up or down (e.g. from high up or in a ravine) shows no flat wall of fog. Terrain far above and below fades a bit earlier. Underwater and lava fog are unchanged. | idea from Sodium `84488d8` (PolyForm), own code (`u_FogShape` uniform in `ChunkShaderFogComponent`) |
| "Chunk Updates" (0.3.40) | Three modes (Performance) replace "Always Defer Chunk Updates": **Always Defer** (default, like the old toggle on), **Defer One Frame** (block changes and sorting near the player show up at most one frame later, without stalling the frame that requested them) and **Never Defer** (like the old toggle off). The old setting is carried over and still saved, so older Embeddium versions read the same thing. | Sodium 0.6 "Chunk Updates", clean-room |
| Slider edit mode | Enter on a focused slider enters edit mode (outlined), where the up/down arrows also change the value. Shift + mouse wheel over a slider changes it by one step; the wheel alone still scrolls the page. Left/right arrows work as before. | TexTrue's Embeddium Options (MIT, `licenses/rso.txt`) |
| More F3 statistics | Visible sections (also those with geometry) and regions, and visibility BFS time (last and average), next to the existing GPU terrain memory line. Helps find FPS drops in large packs. | idea from Nvidium |
| Hidden "Shader Packs..." tab | The shader pack tab (Oculus/Iris) no longer appears in Video Settings (`ENABLE_SHADER_PACK_BUTTON` in `EmbeddiumVideoOptionsScreen`). | own |

### Build, tests and releases

| Change | What it does | Source |
|---|---|---|
| Forge 43.3.8 | Builds against the Forge version Valhelsia 5.3.0 uses. | own |
| Build without BrandonsCore | The BrandonsCore compat mixin names its target class as a string (`@Pseudo`), so the build no longer needs the 1.20.1 BrandonsCore jar or the covers1624 maven. | own |
| CI for pull requests | In-game tests and the jar as an artifact for pull requests too. | own |
| `compat-test` | In-game tests with Valhelsia 5 mods (Create 0.5.1.a + Flywheel 0.6.8.a, Immersive Engineering, Supplementaries + Moonlight, Quark + AutoRegLib), 1.19.2 Forge builds from Modrinth pinned by version ID. Newer Create needs Flywheel 0.6.9+, which only ships inside the Create jar and doesn't work in a dev environment. Only Embeddium's own tests run, and a loading error stops the test at once with the cause in an annotation. Locally: `./gradlew runGameTestCiClient -Pembeddium.compat_test`. | own |
| `compat-test` with add-ons | Also builds SodiumExtras and SodiumDynamicLights (branch `main`, others can be given on a manual run) for 1.19.2 on this Embeddium jar (`.github/scripts/build-extra-mod.sh`) and runs the in-game tests with them and the Valhelsia mods. | own |
| Stable in-game tests (0.3.39) | Tests now start only once the client has every chunk under the test areas (at most 60 s), and waiting inside a test through `managedBlock` lets the server keep handling packets. Before, the last test randomly failed with "not built". On timeout the log shows the state of every unbuilt section and its neighbours. | own |
| Automatic releases | When a new `mod_version` lands on `19.2/modernized`, CI builds a release jar, runs the in-game tests and creates the `<version>-mc1.19.2` tag and GitHub Release by itself. Merges that don't change the version release nothing. SodiumExtras, SodiumDynamicLights (`main`) and Nvidium (`19.2/forge`) have the same (`auto-release.yml`). | own |
| Releases from tags | Pushing a tag (e.g. `0.3.33-mc1.19.2`) builds a release jar without the beta suffix, runs the in-game tests and creates a GitHub Release with the jar. Can also be run manually for an existing tag. The old `publishMods` step (upstream's CurseForge/Modrinth publishing) was removed. | own |

## Proposals

Review from 2026-12-20 of this project's repositories (Embeddium 1.21/1.0, Sodium, Nvidium, SodiumExtras, SodiumDynamicLights, EntityCulling) and similar mods. Every fix from the Embeddium `20.1/forge` and `21.1/neoforge` branches that applies to 1.19.2 is already here. Code from mods under licenses compatible with LGPL-3.0 (LGPL, MIT, ISC) can be ported with its license; from others only the idea is taken.

**There are no open proposals.** Everything was either done (see [What's changed](#whats-changed)) or deferred or skipped on purpose (see below).

- **Embeddium**: all done or skipped.
- **SodiumExtras**: hiding JEI (and EMI) and the Sodium Extra toggles are in SodiumExtras 2.1.0 ([PR #5](https://github.com/Retried/SodiumExtras/pull/5)); fast chests and beds are skipped.
- **SodiumDynamicLights, EntityCulling, Nvidium**: nothing new. SodiumDynamicLights already has JSON light sources in the LambDynamicLights format, EntityCulling for 1.19.2 has tick culling, and the only thing left from Nvidium was drawing through `glMultiDrawElementsIndirect` (now done).

## Deferred and deliberately skipped

Checked and not added, because on 1.19.2 they are unneeded, impossible or harmful. Shader items are **deferred**: nothing shader-related is being worked on for now, and they will be picked up later.

| Item | Source | Why |
|---|---|---|
| **Deferred (shaders, hard):** port Oculus 1.19.2 to Embeddium's internal API (Sodium 0.5), modeled on the Embeddium support in Oculus 1.6.15+ for 1.20.1 | Oculus (LGPL-3.0) | Without it Valhelsia has no shaders with Embeddium. |
| **Deferred (shaders, easy):** bring back the "Shader Packs..." tab (`ENABLE_SHADER_PACK_BUTTON = true`) | own | Depends on the Oculus port. |
| **Deferred (shaders, medium):** match the Oculus version range in `mods.toml` (today `(1.6.15,)`) to the ported Oculus | own | Depends on the Oculus port. |
| **Deferred (shaders, medium):** add Oculus and Valhelsia's shader pack (Complementary) to `compat-test` | own | Depends on the Oculus port. |
| **Deferred (shaders, easy):** check the render pass optimization with shaders active (today it is turned off then by `ShaderModBridge`) | own | Depends on the Oculus port. |
| "Block Transparency Limits" option | Sodium 0.6 (per an earlier proposal) | No description of such an option was found in Sodium 0.6, and Sodium's code isn't read. The sorting and splitting limits (1024 faces per graph, 512 for splitting, 256 new faces) are constants in the code, with no separate option. Sorting is still turned off with "Use Translucent Face Sorting". |
| Checking entities against the frustum before visible sections | Sodium `aa9d23a` (PolyForm) | Already the case on 1.19.2: `EntityRendererMixin` checks sections only after vanilla's frustum test, so entities behind the camera (also very large ones) are rejected by the cheap test. Only an outdated `TODO` comment in `SodiumWorldRenderer.isEntityVisible` was changed. |
| New options API from Embeddium 1.0 | Embeddium 1.0 | Mostly moves the same option classes from `me.jellysquid.mods.sodium.client.gui.options` to `org.embeddedt.embeddium.api.options`. On 1.19.2 that would break every add-on built for the current API (including SodiumExtras and SodiumDynamicLights) without adding anything: `OptionGUIConstructionEvent`, `OptionPageConstructionEvent` and `OptionGroupConstructionEvent` are already here. |
| Positions in the vertex buffer writer | Embeddium 1.21 | The fixed code (the 1.21 `BufferBuilder` API) doesn't exist in 1.19.2. |
| Flushing chunk vertex consumers | Embeddium 1.21 | The fixed code doesn't exist in 1.19.2. |
| Culling leashed entities | Embeddium 1.21 | The fixed code doesn't exist in 1.19.2. |
| Building EntityCulling in | [Retried/EntityCulling](https://github.com/Retried/EntityCulling) | The "tr7zw Protective License" with its non-commercial clause can't be combined with LGPL-3.0. Stays a separate mod. |
| Not caching ambient light in the face light cache | Sodium `e23db9e2` (PolyForm) | The Sodium bug ("bushy leaves" without directional shading, issue #2806) most likely came from caching face data that depends on a specific quad (the fix's code wasn't read). In Embeddium 1.19.2 the cache (`AoFaceData`) holds only AO and the light map, and side shading is applied per quad (`applySidedBrightness`), so the bug doesn't exist here. |
| Cloud textures of any size | Sodium `05010af9` | Embeddium's cloud renderer already wraps coordinates with `floorMod` for any width and height. |
| Unloading chunks without delay | Sodium `496b3c85` | Embeddium 1.19.2 removes a chunk from the renderer right after the "forget chunk" packet and `ClientLevel.unload`, so there is no delay. |
| Order of the entity culling bitmask | Sodium `8cd9dc9e` | Embeddium 1.19.2's entity model renderer has no bitmask face culling. |
| Detecting Prism Launcher | Sodium `704c31e8` | Fixes an LWJGL version check message that Embeddium 1.19.2 doesn't have. |
| Detecting Intel Xe | Sodium `4390faed` | About recognizing cards by driver name (`ig12icd` etc.). Embeddium recognizes the vendor by name and PCI ID (`0x8086`), so Intel Xe cards are already detected. |
| Other LGPL fixes from Sodium 0.5.x | Sodium 0.5.x (LGPL) | Embeddium 1.19.2 has its own versions: reordering water quads, biome color array bounds, hidden face elimination, frustum culling outside world height, dimension effects for clouds. |
| Clouds in Fabulous mode | Sodium (LGPL) | Only affects 1.20.5+. |
| Streaming uploads through a persistently mapped buffer | Nvidium `UploadingBufferStream` | Embeddium already has it (`MappedStagingBuffer`). |
| Compact vertex format | Nvidium `NvidiumCompactChunkVertex` | Embeddium has its own, more precise one (see changes above). |
| HUD and GUI batching, map atlas in item frames | ImmediatelyFast (LGPL-3.0) | Covered by ImmediatelyFast (1.19.2 backport) installed in the pack. |
| Skipping light map recalculation | BadOptimizations (ISC) | Covered by BadOptimizations for 1.19.2 installed in the pack. |
| Culling faces between leaf blocks | Cull Leaves, MoreCulling | Covered by Cull Leaves for 1.19.2 installed in the pack. |
| Lower FPS limit in the background (in SodiumExtras) | Dynamic FPS (MIT) | Covered by Dynamic FPS for 1.19.2 installed in the pack. |
| Fast chests and beds (in SodiumExtras) | Rubidium Extra, FastChest (MIT) | Covered by Enhanced Block Entities 0.13.3 installed in the pack (it draws chests, beds, signs, bells and shulkers as block models). Two mods replacing the same blocks would conflict. |

## Building and testing

- `./gradlew build` builds the jar (needs JDK 17).
- `./gradlew runGameTestCiClient` runs the automated in-game tests (on a headless server through `xvfb-run`).
- GitHub Actions build the mod, run the in-game tests and publish the jar as an artifact on every push and pull request. The workflow can also be run manually.

---

## Original Embeddium description

[![Modrinth Downloads](https://img.shields.io/modrinth/dt/sk9rgfiA?label=Modrinth&labelColor=%232D2D2D)](https://modrinth.com/mod/embeddium)
[![Modrinth Version](https://img.shields.io/modrinth/v/sk9rgfiA?label=Latest%20version&labelColor=%232D2D2D)](https://modrinth.com/mod/embeddium/versions)
[![](http://cf.way2muchnoise.eu/short_embeddium_downloads.svg)](https://www.curseforge.com/minecraft/mc-mods/embeddium)
[![](http://cf.way2muchnoise.eu/versions/Available%20for_embeddium_full.svg)](https://www.curseforge.com/minecraft/mc-mods/embeddium/files)

Embeddium is a free and open-source performance mod for Minecraft clients. It is based on the last FOSS-licensed version of the Sodium codebase, and includes additional bugfixes & features for better mod compatibility.

Despite being forked from Sodium, Embeddium is **not supported by CaffeineMC**. Do not report issues encountered with it to their bug tracker or in their Discord. I have my own [Discord server](https://discord.gg/rN9Y7caguP) for my mods.

### Highlights

* All performance improvements from Sodium 0.5.8 and earlier, i.e. a rewritten terrain renderer, various optimizations to the immediate-mode rendering pipeline (used by entities, GUIs, block entities, etc.), and other miscellaneous improvements
* Available for Minecraft Forge on 1.20.1 and older, and Fabric/NeoForge on 1.20.1 and newer
* Integrated Fabric Rendering API support (Indium is no longer required, and will not work with Embeddium)
* Frequent patch updates to fix mod compatibility issues soon after being reported & reproduced
* Additional APIs for mod integration
* Optional support for translucency sorting (can be enabled in Video Settings)

### For developers

If you're looking to add Embeddium to your development environment, please take a look at the [dedicated wiki page](https://github.com/embeddedt/embeddium/wiki/For-Developers) for instructions & recommended guidelines for integration.

### Credits

* JellySquid & the CaffeineMC team, for making Sodium in the first place, without which this project would not be possible
* Asek3, for the initial port to Forge
* XFactHD, for providing a list of gamebreaking Rubidium issues to start this work off, and for testing early builds
* Pepper, for their invaluable assistance with getting Forge lighting to work on Sodium 0.5
* @CelestialAbyss and @input-Here for making the new logo design

### License

Embeddium is licensed under the Lesser GNU General Public License version 3.

Portions of the option screen code are based on Reese's Sodium Options by FlashyReese, and are used under the terms of
the [MIT license](https://opensource.org/license/mit), located in `src/main/resources/licenses/rso.txt`.
