# GreenMarine session handoff

## Latest: imported packs against real Iris, 2026-12-22

Goal set by the owner: the converted test pack at full Iris parity, faster than
Iris, with optional GreenMarine RT. The converter stays generic; nothing
pack-specific, and no converted pack is committed.

Harness: `tools/ab-convert.sh`, then `tools/ab-scene.sh <iris|gm> <script.json> <out>`
renders the same scenes in both and writes images, `scenes.json` and uniform
dumps. `HITCH` log lines give a slow frame's CPU time and collections;
`-PsceneGpu=1` and `-PsceneJfr=1` add GPU timings and a recording.

Result over 11 scenes at 1898x1026 (Vulkan GreenMarine / OpenGL Iris 1.11.7 +
Sodium): average fps is 1-9% higher in every scene. 1% lows in the last run
are ahead in six scenes and up to 5% behind in the other five. The 0.1% low is decided by whether a collection lands in
the five-second window: in both renderers every traced frame over 6 ms coincided
with one. GreenMarine still allocates more (about 90 against 54 MB/s on the
render thread while turning).

Images differ by RMSE .006-.019, against .005-.013 between two Iris runs.
`river`, `underwater` and `water_top` are the furthest above that noise.
Iris advances shader time in whole milliseconds per frame and so do we, so
animation phase and wetness depend on the frame rate; compare scenes with that
in mind.

Since then: pack options, presets and screens work in game (`IrisOptions`,
`IrisPackSettings`, `IrisOptionsScreen`); an option change takes about 8 s without
a restart. The root dev client loads the development mod when its jar has been
built. Switching packs in game used to leave most terrain unbuilt, because only
the renderer's meshes were dropped; `TerrainPack` now goes through
`LevelExtractor.allChanged()`. Scene scripts accept `packs` (switch by id) and
`click` (press menu buttons by text) to test both the way a player does.

With the shader-grass preset the images match, but we are slower than Iris:
203/237, 207/227 and 286/319 fps in three scenes (`grasscmp.json`). It hits
scenes without grass too, so look at the tessellated solid-terrain pipeline first.

Open: entities, block entities and their voxel writes in the shadow pass;
entity/blockEntity/item ids and entityColor; centerDepthSmooth (a constant .5);
midTexCoord/tangent outside terrain; hand programs; dimensions other than the
overworld; RT as real light instead of a final multiply.

## Solstice repairs, 2026-11-09

Owner paused Iris work and authorized Solstice repairs after planning. Read
`2026-11-09-solstice-repair-plan.md` and `2026-11-09-solstice-repair-evidence.md`.
Default resources, no external resourcepack, forced Hardware at every quality,
RX9070XT, Gigabyte1440p180Hz, viewport2560x1370, no Sodium. Preserve all Iris WIP.

Confirmed native local-light endpoint occluder defect fixed (actual GPU red/green),
event/availability-aware bounded static-light caching added with stable-frame
memoization, and ordinary entities now receive held/drop/fire light through host
lightmap coordinates also with rays Off. Actual Vulkan entity probe passes
near/empty/re-equipped/far/rays-Off/pack-none checks with unchanged world light.
Java498 tests13 skipped, Python88, Rust17 default and15 explicit Vulkan tests pass;
release native built. Independent scoped review clean. No installed JAR, commit,
push or Android export.

FIRST TEXTURE REPORT REMAINS OPEN: definite final-color history borrowing is
now repaired (old albedo tolerance0.035 mixed distinct texels; new per-channel
RGBA16F matching,8 behavioral regressions and actual moving Vulkan before/after).
Owner still sees affected blocks looking alike, closer to vanilla/less smoothed,
possibly lighting-related. Coverage diagnostic is uniformly full on the captured
sand plane; no material/relief default was disabled. Do not call the whole issue
solved. See `motion`, `motion-after`, `coverage` probe directories. Remaining
shadow screenshots, actual delayed lava appearance, DH shadows, presets/manual
controls, raster quality, water/clouds/footprints and Ultra FPS remain open.

After the owner tested and said history alone only reduced the artifact, two
additional shader defects were reproduced and repaired: forward-only procedural
relief could be bumped at0degrees but flat at180degrees for the same jointly
rotated heightfield; symmetric differences fix it. Geometric-backside faces could
receive direct diffuse/specular through a tilted shading normal in raster/fading
RT; separate geometric Sun/Moon gates fix that.8 relief and7 horizon regressions
pass, old GLSL overloads preserved, PBR paths/parameters remain enabled. Actual
`relief-after` Vulkan run completes; root final horizon/runtime/artifact checks
are recorded in evidence. The owner explicitly rejected disabling PBR and
requested continued work after testing; do not wait idle for permission.

## Latest: bounded image frame-clear translation, 2026-11-05

Owner clarified source/API translation and requested a small task to conserve
budget. Completed only Iris image clear-flag translation to native GreenMarine
`resources.images.<name>.clearEachFrame`, default false for existing native packs.
Requested owned images clear once before SETUP/BEGIN; persistent images retain
contents, allocation clears are reused, and same-frame reentry preserves writes.
Actual multiframe Vulkan proof changed from 94 wrong values to zero mismatches
across 109 values: 1D/2D/3D, persistent storage and BEGIN/COMPOSITE preservation.
See `2026-11-05-image-frame-clear.md` and
`build/verification/image-clear-2026-11-05/runtime-green/image-clear-result.json`.
Root/converter test/build and Rust portable tests pass. The expensive optional
whole-ZIP compilation was intentionally not repeated for this bounded change.
Existing Eclipse reports remain historical; no full Eclipse readiness claim.
Preserve earlier uncommitted work. No installed JAR/commit/publish/Android export.

## Latest: sampled world depth, 2026-11-05

Read `2026-11-05-sampled-depth.md`. The owner's task remains full Eclipse on
GreenMarine; it is NOT achieved. Preserve all earlier uncommitted work.
The converter now maps `depthtex0/gdepthtex`, `depthtex1`, and `depthtex2` to
owned forward-depth R32F snapshots. Raster/world/compute share these inputs,
cleared every frame and captured after opaque/world drawing. Native producer
validation, selected scheduling, nearest sampling and lifetime cleanup are wired.
Resource-free compute dispatches now follow current/resized viewport dimensions.

Actual RX 9070 XT Vulkan readback passes all 810000 pixels: initialized early
depth, independent terrain opaque reference, real host D32 depth, deferred,
composite, water and compute sampling. It observes 166015 water witnesses and
166001 world/opaque differences, with zero mismatches/invalid values/cutout leaks.
Public depth producers become unavailable on pack switch and failed initialization.
The controlled terrain fixture clears particles, removes other entities and hides
the HUD/hand; this is separate from complete original hand/entity execution.
Evidence: `build/verification/sampled-depth-2026-11-05/runtime-cleanup/`.

Root 477 tests/build and converter 192 tests/build (with actual owner-ZIP tests)
pass, with 13 and one explicit skips respectively. Rust remains 17 passing and
14 ignored. Independent review identified draw argument order and missing compute
viewport state; both reproduced failures and now pass. A headless optional-feature
test also ensures packs without depth inputs do not require extra GPU support.

Latest regenerated original ZIP workspace:
`build/verification/sampled-depth-2026-11-05/eclipse`.
`eclipse-verification.json` verifies all 757 preserved original files byte-for-byte,
434 core compiled stages, no preprocessing/link failures, and no native stage
compile failures. All five candidates now have real depth bindings and no old
depth sampler blocker. All five remain non-executable. The world0 candidate still
has 386 requirements: host uniforms, other samplers/resources, render state,
entity/hand/shadow adapters and dimension dispatch. The 42 optional integration
stage failures remain. No selectable Eclipse manifest was generated.

Next: original nonterrain/entity/hand inputs and dispatch, original shadow passes,
remaining texture/format/mip/clear/state and dimension/option execution; full
Eclipse fixed-scene/movement acceptance is still outstanding. The current host
draws hand after world postprocessing, so both opaque snapshots share its world
boundary; do not claim original Iris hand-depth parity yet. RT stays deferred.
Use a stable copy of the renderer JAR for a long converter suite, or finish root
JAR builds first: rewriting a dependency JAR during a converter test run caused
a transient missing GraphicsSpirv class; the isolated full rerun passed in 9m39s.
No commit, publish, installed game JAR replacement or Android release export.

## Latest: forward fragment depth, 2026-11-05

Read `2026-11-05-fragment-depth.md` before resuming. The generic converter now
adapts source forward gl_FragCoord/gl_FragDepth to actual host reversed Vulkan
depth in terrain and fullscreen programs. Source returns, helpers, conservative
depth qualifiers, invariant metadata and comments are preserved. Static compiler
write detection avoids adding depth writes to coordinate-only/read-only shaders.
Named world outputs distinguish built-in depth from color attachments.

Actual regenerated-fixture acceptance passes 345835 independent terrain-depth
checks, 189299 actual D32_FLOAT host-depth checks and 810000 exact fullscreen
proof pixels, with zero mismatches/nonfinite values/cutout leaks and both cleanup
checks passing. Independent review has no remaining Important/Critical findings.
The final whole-owner-ZIP regeneration preserves 757 original files and all
434 core stages compile. All five candidates now emit three terrain programs;
none is executable. Root 471 tests/build and converter 191 tests/build (including
the actual owner-ZIP optional tests) pass; Rust 17 portable tests pass. The latest
workspace is `build/verification/fragment-depth-2026-11-05/eclipse-final`.
Full evidence and remaining requirements are in the continuation ledger.
Preserve all earlier uncommitted work.

Next: real phase-correct forward sampled depthtex0/1/2 snapshots, then original
entity/hand/shadow and remaining resource/dimension/option execution. RT remains
deferred; no installed game JAR, commit, publish or Android export was changed.

## Latest: native intermediate world stages, 2026-11-05

Read `2026-11-05-world-stages.md` before resuming. Manifest-owned ordinary world
programs and the generic converter now support geometry/tessellation through the
existing actual host Vulkan stage path. Intermediate sources/includes snapshot
transactionally, stage-only uniforms receive exact ABI validation and unsupported
input primitives remain blocked. The editor/project/reload validators recognize
and validate gsh/tcs/tes. Three real-world regenerated fixture probes pass 797767
exact stage-proof pixels, including TCS output 4 with host input 3. Root 470 and
converter 179 tests/build pass; Rust 17 pass. Independent reviews have no outstanding
Important/Critical findings. Preserve all earlier uncommitted work.

Latest full owner-ZIP workspace:
`build/verification/world-stages-2026-11-05/eclipse-converted`. All 434 core stages
compile and 757 preserved files match the original archive. The old intermediate
world-stage blocker is absent. All five candidates remain non-executable: forward
fragment-depth requirements now also show on `gbuffers_terrain`; original entity/
hand/shadow, resource/state and dimension/option requirements remain. Do not claim
full Eclipse readiness from these fixtures. Next: generic forward fragment-depth
adaptation and actual depth aliases. RT stays deferred; no installed game JAR,
commit, publish or Android export was changed/performed.

## Latest: native raster terrain conversion, 2026-11-05

Read `2026-11-05-native-terrain-converter.md` before resuming. Automatic conversion
now emits actual vanilla solid/cutout/water programs, material capture activation
and source-correct AO/alpha variants. Real Vulkan world readback and 5040 generated
adapter vertex checks pass. Full Eclipse remains non-runnable: implicit unsupported
host fallbacks, depth, entity/shadow, intermediate world stages and dimension/
resource requirements stay explicit. Root465/converter175 tests pass. RT additions
remain deferred until the original raster effects execute. Preserve the existing
uncommitted work and installed game instances.
The latest full owner-ZIP workspace is
`build/verification/raster-continuation-2026-11-05/eclipse-converted`: 434 core
stages compile, 42 optional integration stages fail, and all five native world
candidates remain non-executable. Source preservation passed 757 byte comparisons.

## Latest: automatic converter continuation, 2026-11-05

Read `2026-11-05-automatic-converter.md` before resuming. The owner explicitly
requires an automatic converter reusable for other packs, full Eclipse effects,
then separately controlled GreenMarine RT. Do not hand-patch generated Eclipse.
An automatically generated unrelated multipass pack now passes real Vulkan
readback (810000 pixels, three passes, preserved source vertex logic). This is
not full Eclipse acceptance. Root461/converter168 tests pass; generated terrain
adapter runtime rerun and automatic world-program integration are next.

## Current continuation: 2026-11-04 (PC linked worktree)

The live interrupted-work checkout is `/home/koper/Projekty/greenmarine-dev`,
branch `main-development`. Continue the existing Eclipse conversion, not the
older release work below. Read `2026-11-04-continuation.md` for the recovered
session, reproduced failures, fixes, test results and remaining scope.

Current changes enable vanilla terrain sidecar capture and fix its worker GPU
retirement, compiler/model/pack generation and exceptional compilation cleanup.
Fresh RX 9070 XT Vulkan readback verifies four signed sections, 1408 vertices,
water/slopes, material IDs, tint/AO and byte-identical GPU upload. Current Vulkan
world MRT passes two and eight named attachments; graphics stages pass geometry
and tessellation with intermediate-only uniforms and depth/no-depth variants.
Root and converter Java tests/build and portable Rust tests passed. The legacy
Fullpack dependency JARs are unavailable; no Android artifact was exported.

Next: bind sidecars to actual converted terrain draws by semantic input name,
then continue entity inputs/shadow passes. Full Eclipse remains runtimeReady=false.
Preserve the large pre-existing uncommitted diff and installed game instances.
Do not commit, export or replace installed game JARs without applicable scope.

Updated 2026-10-15 for 0.7.0-prototype. This file preserves the
owner's next direction across sessions. Read the current source before treating
any historical report as a new bug.

## Current 0.9.8 LabPBR repair (2026-10-24, Android workspace)

The current local checkout for this work is `/root/Downloads/project-greenmarine`.
LabPBR zero reads were reproduced with an isolated Minecraft Vulkan fixture.
The upload was correct: `TextureAtlasSprite.getX/getY` point at the gutter origin,
while visible UVs include padding. Copying at rounded `getU0/getV0` times atlas size
fixes specular and normal positioning. The same fixture changed from absent/zero
samples to raw `(192,231,0,255)`, material present, metal, roughness 0.061.

An R8 per-texel presence mask separates valid black maps from absent maps and
keeps procedural relief on blocks without normal maps. Solstice uses the decoded
dielectric F0, and CPU atlas images close after staging. See `docs/LABPBR.md` for
support limits and `development/2026-10-24-labpbr-plan.md` for session evidence.
Verification and exported artifact hashes: `development/2026-10-24-labpbr-evidence.md`.
Kender texture PBR and per-part robot maps remain separate work.

## Current state 2026-10-23 evening (0.9.7, merged WIP)

The live clone is ~/Projekty/project-greenmarine (the mods-src clone is stale). It now holds the
22.10 WIP (SurfaceLights, armour/mob reflections, DistantTerrain, GI fixes) plus 23.10 work:
physical atmosphere + weather moods, puddles/drying, indoor volumetric beams, RT AO, sun specular,
relief, height-field shadows beyond the RT scene, RT scene re-centred vertically, DH LOD fixes
(host depth, bob-proof rays), near-camera capture normal fix, metal shading without diffuse.
Look probe modes (-PlookProbe + lookNear/lookRoom/lookTimes/lookDh/lookTorch/lookMountain/
lookMetals) drive a dev client and save screenshots; run them in a scratch copy, they edit the world.
Open: LabPBR maps load correctly on the CPU but the terrain shader reads zeros from the uploaded
atlas (writeToTexture of a fresh RGBA8 2048^2 texture); not yet found. DH LOD darkening while
walking was fixed by reasoning (bob in projection), not reproduced; owner to confirm.

## Current 0.9.7 "make it look like RT" delivery (2026-10-23)

Owner: RT is Loaded but does not look like RT (no shafts, no PBR) and FPS must stay
near 200. Added a third native surface output (`greenmarine_surface_rt_record_extra`,
`RaySurfaceExtra`): AO from the existing GI rays and a volumetric sun march
(Viewport.w steps, 4/6/8/12 by quality). Solstice uses it for sun shafts in the
scene pass and AO on ambient; plus GGX sun highlight on all surfaces and procedural
texture relief. Params volumetric/occlusion/specular/relief fill the 32-slot budget.
Look probe (`-PruntimeProbe -PlookProbe`, demo world, 2560x1370, Medium, no Sodium):
all on ~149 FPS vs all off ~155; surface RT GPU ~0.45 ms vs 0.40 ms. Screenshots in
run/probe-output/look. Pre-existing on RADV: 4 ignored GPU tests fail identically
before and after this change (external tint albedo 0.266 vs 0.435 + cascades).
Installed in niebo-i-haos-dev (0.9.6 backed up); not committed, awaiting owner in game.
Testbench still runs the fullpack 0.8.2 variant and was not touched.

## Current 0.9.6 external renderer API (2026-10-22)

Owner will integrate KoperLib Kender on their PC with the newest local koperlib
(not on GitHub); GreenMarine must not edit koperlib and must not hand Kender back
to the MC render path (that disables Kender). Added `api.external.ExternalRenderers`:
native external meshes (per-mesh BLAS, per-flight instance TLAS rebuilt per
recording, buffer_reference triangle table at surface binding 9, tint-only uv2.z=2),
a raw VkCommandBuffer hook at the end of the material capture pass, and RT output
views. Contract: `docs/EXTERNAL-RENDERERS.md`. Rust contract tests pass; the GPU
acceptance test `surface_gpu_external_meshes_reflect_shadow_move_and_survive_flights`
must run on the owner's RX 9070 XT (lavapipe here crashes in AS builds even on
the pre-change baseline). Docs were rewritten to current state; history moved to
CHANGELOG.md. Java255/Python59/Rust16.

## Previous 0.9.5 release-prep delivery (2026-10-22)

Owner log (mclo.gs/gT3fQ6M, Sodium 0.9.3 + KoperLib + KAvatar) showed 0.9.4 lost
the whole player reflection: ActorAtlas used `withLocation(String)`, which adds
the `minecraft:` namespace, and its vertex shader used `gl_VertexID` (invalid on
Vulkan). Both fixed and tested. Sodium + hardware surface RT confirmed working
by the owner (screenshot, 46 FPS). Surface RT now casts the local player's sun
shadow from the actor boxes (first-person included). Release jar ships only
Raster/Seabreeze/Solstice; demo packs moved to `src/samples/resources`, saved
selections migrate to Raster. Java250/Python59/Rust14; Android JAR exported.
Next release work: player shadow outside hardware RT, other entities in actor
payload, owner acceptance.

## Previous 0.9.4 camera-lighting/accessory delivery (2026-10-22)

Native GI no longer rotates its four diffuse rays by a quarter-block positional
hash (fixed cosine quadrature, `engine/shaders/diffuse_samples.glsl`); this was a
verified source of lighting jumps while moving the camera. KAvatar accessories
with different textures use the optional 64-box actor ABI and an owned combined
atlas. See `2026-10-22-camera-lighting-accessories-plan.md`. Java248/Python59/
Rust14 passed; Android JAR exported. No device acceptance yet.

## Previous 0.9.3 RT movement/KAvatar delivery (2026-10-22)

Owner confirmed RT-only movement glitches on oxidized copper and also iron, and
missing KAvatar custom body. Fixed a verified common reconstruction contributor:
accepted taps were normalized to full validity regardless of missing footprint.
Support is now accepted/intended weight and scales native coverage once; legacy
6-arg GLSL stays available. Actual GL fixture changed edge blue255 to64..255 and
passed five subpixel phases. Do not call the full gameplay symptom resolved.

Copper exposed/weathered/oxidized full-cube profiles use coated dielectric class9,
neutral F0.04, with actual waxed aliases. No uniform/ABI growth. KAvatar optional
bridge captures actual posed custom cube body/texture from its shared frame cache,
with no mandatory dependency or host model mutation. Tests use real Hyper Chibi,
Baby, walking/UV/deformation/placement fixtures. 16-box/one-texture limits and
unsupported bodies/accessories are diagnosed; mobs remain outside native targets.

Read `2026-10-22-rt-motion-kavatar-plan.md`, its evidence and updated
`docs/ACTOR-REFLECTIONS.md`. Java243/Python57/Rust12 plus explicit actor GPU compute
passed; Bionic actor29 FFM and packaged ABI1 smoke passed. Both natives and JAR
export checked in owner Android Documents. No fresh device FPS/gameplay acceptance.

## Previous 0.9.2 reflection pipeline delivery (2026-10-22)

The owner said 0.9.1 still looked like an overlay and requested player reflections.
Do not treat the older scalar fixture as proof that their exact gameplay bug was
fixed. 0.9.2 moves captured terrain/native dispatch before opaque color rendering
and composes native light/reflection on the material once, removing post-scene
native overlay/irradiance ratios. `surfaceBeforeTerrain` is an optional program
flag; the shipped Solstice program pair defaults early even in renamed packs.
Legacy program constructors and native ABI1 calls remain available.

The optional actor extension reflects the local animated vanilla body/skin,
including first-person, slim models and enabled outer skin layers. It uses actual
polygons/UVs, a separate native payload/borrowed skin view, flight-local GPU data
and nearer-block rejection. PlayerReflection.detail() reports actual capture
availability. Armor, cape, held items, other entities, player sun shadows/GI and
raster-only full-body mirrors remain absent.

Read `2026-10-21-reflection-pipeline-design.md`, its plan, the
`2026-10-22-reflection-pipeline-evidence.md` report and `docs/ACTOR-REFLECTIONS.md`.
234 Java tests, 56 Python tests, 12 Rust tests plus separately executed actual
Vulkan actor-math compute passed; Bionic actor FFM29 checks and packaged native
smoke passed. Android JAR and report delivered to the owner's Documents folder,
export bytes checked. Exact gameplay symptom, pose appearance and FPS remain
unverified; do not promise that all near-block holes/flicker are solved.

## Previous 0.9.1 reflection delivery (2026-10-21)

The owner's latest report concerns near-block reflection holes/flicker, mostly
tested on metals, diamond and netherite. Glass is untested; water is good. Keep
water reflection energy and the 0.9.0 ray/tap budgets. Corrected snapped producer
interpolation and grazing footprint rejection, removed duplicate metal/gem
roughness energy attenuation, and added actual atlas profiles for diamond and
netherite in a separate compatible material extension. See
`2026-10-21-reflection-stability-plan.md`, its evidence, and
`docs/MATERIAL-EXTENSION.md`.

Actual GLSL planar fixture: 0.9.0 rejected 1458/2340 reflective pixels; 0.9.1
rejected zero. Eighteen distance/slope/divisor cases passed without holes, plus
a nearer parallel same-normal metal surface with different reflected color had
no cross-surface color leakage. This is controlled desktop GL reconstruction,
not gameplay/Vulkan acceptance. Player meshes are still absent from native RT;
do not claim this patch implements player reflections or fixes every flicker.
The owner reported 28 to 36 FPS before this patch; no new FPS measurement exists.

## Previous 0.9.0 delivery (2026-10-21)

Continue from 0.9.0-prototype, not the historical 0.7 baseline above. The owner
prioritizes renderer/mod performance and public API breadth, plus better UI.
Added indexed/instanced meshes, opt-in graph transient storage reuse, per-pass
world binding cache, profiling without renderer reset and paginated touch settings
with cached CPU/GPU timing and explicit fallback/readiness details.

Read `2026-10-21-renderer-platform-design.md`, plan/evidence, and docs
`INDEXED-MESHES.md`, `GRAPH-ALLOCATION.md`, `SETTINGS-UI.md`. `.texture` graph
storage remains persistent; `.transientTexture` explicitly allows reuse. Native
compute remains internal to RT; general public compute, full scene/material
capture, world shadow maps/PBR texture loading and volume clouds are backlog.
Do not imply FPS parity from Vulkan, unit tests or fake-backend command counts.
Android delivery still requires dual native build + guarded exporter + checksum.

## Owner direction and authorization

Continue toward a substantial public rendering and shader API for mods and
shaderpacks, inspired by Veil's rendering capabilities and Iris's shaderpack
pipeline. The owner wants more than additional full-screen effects: reusable
access to renderer capabilities and a deeper material/geometry pipeline.
These references express a design direction, not implemented compatibility
with either project's API, pack formats or mod ecosystem.

Vulkan is the primary backend; OpenGL uses shared Minecraft Renderpearl paths
and honest fallbacks. Keep the base mod standalone: Fabric Loader is required,
Fabric API and KoperLib are optional. Preserve optional Fullpack integration,
public pack contracts, Lua extensions and GLSL fallbacks for SPIR-V. Optimize
with separate CPU/GPU measurements. FSR4 is explicitly deferred. Hardware RT
must remain unavailable until an actual pipeline and enabled host features exist.

The owner has authorized autonomous implementation and testing. Do not stop at
a plan or repeat approval questions for routine reversible work. Preserve user
changes, sibling projects and installed jars. Do not infer authorization to
commit, publish, change branches or replace installed artifacts.

## 0.7 Solstice surface rendering and dynamic scene updates

Continue this source, not the older 0.3 or 0.6 checkpoint. Read
`docs/SOLSTICE-RT.md`, `docs/SURFACE-RENDERING.md`, `docs/DYNAMIC-RAY-SCENES.md`,
`development/evidence/solstice/README.md` and
`development/evidence/dynamic-rays/README.md` for current implementation and proof.

Solstice RT is a new original builtin and editable resource pack inspired by the
owner's local Eclipse Unstable visual direction, without copying its code/assets.
It changes actual water vertices, refraction/absorption/Fresnel, terrain lighting,
sky, moon/stars, procedural cloud layers, fog, wetness/puddles, weather accents,
bloom and tone mapping. Full-resolution raster normal/depth and albedo/material
capture shares displacement/alpha with visible terrain. Native Vulkan Ray Query
uses these origins for sun shadows, diffuse GI and offscreen model reflections.
Water reflects model geometry but is not secondary native fluid geometry.
Surface-only packs avoid the old primary-camera trace. OpenGL retains raster
water/atmosphere and reports Fallback for unavailable hardware RT.

Public additions are opt-in surface/surfaceOnly programs, environment128,
history160 with bounded reprojection, per-pass history declarations and surface
frame imports/readiness. Old constructors, schema1, MarineFrame288, native core
ABI1, existing pack IDs and optional standalone/Fullpack boundaries remain.
No jittered TAA, PBR texture maps or automatic exposure is implemented.

The owner's walking-shadow delay was reproduced: the full scanner/tick scheduler
took 4.96–5.24 seconds from edits to GPU sunlight. Render-frame section caching,
real block/chunk/tint invalidation, worker scene preparation and fence-retained
native generations reduce this to 9.88–14.18 ms in the controlled fixture.
2509 walking GPU samples preserve shadow/control; coverage catches up in 8.69 ms.
Steady callback p99 is 7.97 ms, maximum 17.93 ms, with zero additional native
device-idle calls. These local instrumented results are not whole-game guarantees;
all-frame maximum includes startup and an intentional submission-failure reset.

Cache retention is bounded to 216 sections / 192 MB raw mesh data, with transient
snapshot/staging allocations additional. Native async ABI1 has four flight slots,
four retired scenes, two preparation tokens and a 512 MiB logical scene budget.
Host fences protect owned and borrowed resources; resize/reset drains before
replacement. A real post-submit exception fixture verifies Fallback and recovery.
Older native libraries retain synchronous ABI behavior. See evidence for scopes.

RT remains a finite 96x64x96 loaded baked-model scene, not the entire render
distance. Entities/fluids are not secondary ray targets; dense scenes retain the
million-triangle cap. This is not full Iris/Veil compatibility or a verified
Eclipse image match. FSR4 stays deferred. Continue material/scene coverage and
real-world visual testing rather than describing the entire renderer as finished.

Local artifacts are the base/alternative Fullpack 0.7 jars and four example ZIPs
in `build/`; Solstice is also builtin in F6. Artifact hashes and final checks live
with the Solstice evidence. Final base/Fullpack builds, 141 Java tests, 36 Python
tests, 10 portable Rust tests plus two explicitly executed GPU tests, 22 real FFM
checks, clippy/fmt, release native and both SPIR-V validations pass. Final Vulkan
Solstice/OIT, OpenGL/classic and legacy Aurora probes pass independently. All
probe clients exited. The final read-only process audit observed an independent
owner GreenMarine Vulkan client starting at 22:09 local time after the builds;
leave it and the owner's Mechanics Dream client untouched. Current captured owner settings are Solstice RT,
Ultra, Hardware, profiling Off, parameters empty; preserve the latest settings
rather than older Aurora/Seabreeze/Sunlite notes. Probes restore pose/survival and
their client-only edits. No installed jars, commits, branches or siblings changed.

## Historical 0.6 world programs and Prismarine owner report

Read `docs/WORLD-PROGRAMS.md`, `development/evidence/world-programs/README.md`
and `development/2026-10-14-world-programs-{design,plan}.md`. Continue this source;
do not restart 0.3. Schema1 now optionally declares `PackProgram` targets with
explicit vertex/fragment snapshots; old ShaderPack constructor remains. Public
WorldPipeline preserves host state and flattened uniform slots; ShaderProgram
supports same-id stage sources. Base/Fullpack, MarineFrame288 and native ABI1 remain.

Actual world pipeline replacements provide terrain/block/entity/sky/cloud/weather/
particle routing, initialized frame/surface128/ray/voxel bindings and independently
copied opaque color/depth. Classic transparency is deferred to a new pass after
opaque copy; OIT copies outside its opaque pass. World scope ends before HUD/hand.
Native RT now dispatches before world rasterization from the submitted projection.
Failed compilation restores host shaders and defers chat notifications safely.

Builtin Seabreeze changes terrain, actual water vertices/materials, refraction,
absorption, Fresnel sky/sun reflections, sky and clouds. Its atlas-corner recognition
and interpolated vertex displacement were verified on GPU, not inferred from a
fragment effect. It has no traced water reflections/caustics; other target interfaces
are routing support, not independently accepted examples for every variant. Native
RT remains finite loaded baked block-model geometry, no fluids/entities/PBR/biome
RT tint/history. Night/weather ambient and non-emitter sky GI are no longer fixed
at day brightness. Full Iris/Veil compatibility/parity is not claimed; FSR4 deferred.

Original Prismarine 0.4 adds irradiance as white radiance/divides by albedo and
creates camera-orbiting Lua lights. Same-pose Vulkan captures reproduce white trees
and correct them in an independent `prismarine:showcase_fixed` example using
`prismarine_fixed` resources. Owner ZIP unchanged. Hardware intermediates carry
lighting, preserving full-resolution scene detail; portable voxel GI/bloom retained.

Artifacts: base/alternative Fullpack 0.6 jars and Seabreeze/Prismarine Corrected/
Aurora example ZIPs in build. 102 Java, 17 Python, 4 Rust tests, base/Fullpack,
release native and SPIR-V checks pass. Accepted GPU evidence: `vulkan-stable`,
`opengl-stable-accepted`, `aurora-regression`; see evidence README for scopes, timings,
rejected first smoke/crash cleanup and independent review fixes. Latest actual
config is Aurora/Ultra/Hardware, profiling Off, parameters empty; earlier 0.5
Prismarine config text is historical. Survival/position restored; no clients remain.
No installed jars, commits, sibling changes or owner archive modifications.

## 0.5 hardware rays and owner movement bug follow-up delivered

Read `docs/HARDWARE-RT.md`, `development/evidence/hardware-rt/README.md` and
`development/2026-10-13-hardware-rt-{design,plan}.md`. Source continues 0.4,
not 0.3. Actual Vulkan enabled features/native BLAS/TLAS compute Ray Query now
trace loaded baked model triangles, atlas UV/alpha/emission, sun visibility and
four secondary diffuse rays. GPU support alone is insufficient. Ready world
irradiance/normal-depth/albedo are scene pack bindings and additive public graph
imports; MarineFrame288, schema1, core native ABI1 and old constructors remain.

Owner reported white lighting, camera bob/hurt mismatch and a moving chunk-local
patch. Confirmed/fixed: effective perspective eye from translated projection,
independent irradiance filtering instead of radiance/albedo ratios, world-anchored
sampling, vanilla sun/weather direction, 96x64x96 stable grid coverage and 8-block
fade into a shared global baseline. Sky derivatives are evaluated before divergent
returns. Alpha foliage edges still mismatch/shimmer; finite sun 32 / GI 12 ray reach,
biome tint/PBR, entities/fluids/special rendering and full Iris parity remain limits.

F6/chat report actual Loading/Loaded/Fallback/Failed with failure causes. Empty
scans clear old scene/native ownership and readiness; status updates immediately
on scene/path changes and on renders even while paused. Script-only packs retain
healthy Loaded with an explicit no-render-passes detail. Pack-aware selection
preserves voxel/portable packs when hardware capability becomes available.

Builtin Aurora Hardware RT and independent `aurora:rt_example` resource pack:
`build/shaderpacks/aurora-rt-example-0.5.0-prototype.zip`. Build via
`./gradlew exampleShaderpack`; editable source in `examples/aurora-rt`.
Jars: `build/libs/greenmarine-0.5.0-prototype.jar` and alternative Fullpack variant.
Checksums/native bytes/source hashes are in hardware-rt evidence. No installed
jars, commits or sibling edits. Latest owner config is Prismarine/Ultra/Hardware,
profiling Off; older Radiance/Sunlite handoff selections are historical. Preserve
that current config. Probes restore mode/position and no clients remain running.

Fresh 95 Java / 15 Python / 4 Rust tests, base/Fullpack builds, clippy, release native
and SPIR-V validation pass. Final actual native acceptance: `vulkan-verified`,
including 20.4-block movement/bobbing masks, reload, 625x469 odd output, empty scene,
Off and failed-GPU-shader/recovery. Final sample 0.559ms GPU / 0.172ms CPU for the RT
stage only; CPU variance is high, no speedup/FPS claim. GL/native-disabled fallback
and new public unavailable graph imports also pass. Rejected runs are retained
and identified in README; never treat their filenames as acceptance.

One review found two applicable Important bugs now fixed and a script-only
contract interpretation addressed by explicit readiness text; biome tint remains
a documented Minor limit. No accepted controlled partial-shape or paired blocked
emitter fixture exists yet. Next work should address those material/alpha/native
scene integrations and temporal filtering, not claim the whole renderer finished.
FSR4 stays deferred.

## 0.4 continuation delivered

The additive public renderer layer is implemented in `api.render` and documented
in `docs/RENDERING-API.md`. Read `development/2026-10-13-render-api-design.md`,
the matching plan and `development/evidence/render-api/README.md` for scope,
review fixes, exact artifacts and separate CPU/GPU measurements.

`MarineRenderer` supplies BEFORE_LIGHTING/BEFORE_PACKS/AFTER_PACKS leases.
Factories receive owned `RenderSession`s; registrations survive world/resource
reset, sessions do not. GPU access/reset is render-thread-bound; lease closure
can be requested off-thread and cleanup is deferred. Program snapshots support
GLSL/includes and optional Vulkan fragment SPIR-V, including a `fromPack` bridge.
`RenderGraph` compiles single-writer dependencies, checks physical import aliases
and executes through Renderpearl. Graph textures are reused, fixed-size targets
survive resize, and failed replacement cleans partial allocations. Material
bindings, attachments and non-indexed triangle meshes are checked before draws.

An opt-in `GeometryExample` draws a mesh G-buffer (albedo, normals and depth)
and composes it against vanilla depth. It is a working public API consumer, not
a vanilla G-buffer or terrain replacement. Java graph contributions require
explicit bindings; schema-v1 pack manifests, MarineFrame and Lua are unchanged.
No history resources, automatic cross-contribution graph merging, indexed helper,
instanced helper, compute helper or PBR texture layer is claimed.

Fresh base/Fullpack builds and 83 Java / 13 Python / two Rust tests pass.
Final Vulkan/OpenGL probes pass mesh/depth captures, resize/reload, shader
failure isolation, registration cleanup and wrong-thread reset rejection.
Vulkan really loads Portable's fragment SPIR-V through the new API; OpenGL uses
GLSL. The existing Radiance pack continues during shader failure injection.
Artifacts: `build/libs/greenmarine-0.4.0-prototype.jar` and the alternative
`build/libs/greenmarine-fullpack-0.4.0-prototype.jar`; hashes in render-api evidence.

Three Important review findings and one smaller example leak are closed.
Rejected initial runtime runs are retained separately and are not acceptance
proof. No commits, installed jars, branches or siblings were changed. This run
observed and preserved Radiance/Ultra/Voxel with profiling Off; the earlier
Sunlite selection note below is historical and must not override newer settings.
No clients were left running. Next work should build on 0.4, not restart 0.3.

## Read first

1. `../AGENTS.md` and this project's `AGENTS.md`.
2. `development/PROGRESS.md` for implemented behavior and remaining limits.
3. `docs/SHADERPACKS.md` for current public authoring contracts, and
   `docs/README.md` for installation and controls.
4. `development/2026-10-13-world-lighting-platform-design.md` and the matching
   `-plan.md` for the completed 0.3 design, decisions and verification ledger.
5. `development/evidence/world-materials/README.md` and `artifacts.json` for
   accepted runtime evidence and exact artifact hashes.

## Historical implementation at 0.4 (superseded by 0.5 above)

Minecraft 26.3, Java 25, Fabric Loader 0.19.5, Gradle wrapper 9.7 and Loom
1.18.2. Check build declarations before changing these. The base has no Fabric
API or KoperLib dependency. Fullpack adapters live in `src/fullpack`, using
compile-only Core/Fullpack 0.1.1-alpha dependencies.

The preserved pack/effect surface consists of `GreenMarine.EFFECTS`, `LIGHTS` and
`PACKS`, light handles, pack definitions/parameters/passes, Java pack
registration leases, capability and quality selection, and trusted Lua
extension registration. Pack schema v1 supports ordered parameters, a lightmap
stage, ordered scene passes, scaled targets, optional RGBA16F intermediates,
includes and optional fragment SPIR-V. The MarineFrame std140 ABI is 288 bytes.
Keep existing constructors and parameter ordering compatible.

`PackCatalog` snapshots shader sources/includes/binaries transactionally and
keeps the last valid pack on failed reload. Java registration survives resource
reload. Asset-only third-party mods are not automatically mounted by Loader;
they need a resource loader or direct Java registration. Lua runs once per
unpaused tick with owned lights, constrained libraries and explicit execution,
call, string, table and retained-value budgets. Trusted Java extension work is
outside those budgets. Parameter previews/persistence preserve scripts and
pipelines, work without an active script, and prune retired names safely.

`PackRenderer` caches compiled pipelines and reuses targets. Final copies
require matching dimensions and actual formats; otherwise it draws a
conversion/upscale pass. All scene shaders receive initialized VoxelFrame and
material bindings, including ordinary and fallback shaders with rays Off.
Unavailable voxel data reports readiness false. Lightmap shaders have no world
bindings. First-use compilation can still hitch.

World lighting uses a loaded-chunk scanner, a 32-cubed voxel volume, full-block
occupancy, map-color albedo and vanilla emission. Scans are incremental and
publish complete snapshots; unchanged data is not uploaded. A reusable
256x128 RGBA8 atlas stores materials. `greenmarine:voxel.glsl` provides bounded
first-hit DDA tracing. The Radiance example uses 4 High/8 Ultra rays per surface,
12-block reach, half-resolution HDR lighting and depth-aware composition.
It receives offscreen emission and opaque blocks obstruct the light.

The new 0.4 layer is an initial public renderer API; a complete low-level
renderer and Iris-style vanilla geometry pipeline remain unfinished. Rasterization remains vanilla. There is no G-buffer, texture/PBR
material representation, multi-bounce transport, temporal denoising, entity or
partial-shape occlusion, hardware RT or native drawing. Added emission can
double-count vanilla block light. Fullpack Lua/KFX forwarding and broader shader
mod coexistence remain unverified; preserve existing KFX providers and IDs.

Rust uses Panama FFM and a versioned C ABI, not JNI. Native processing currently
handles pulse/context inspection. Borrowed Minecraft Vulkan handles remain
Minecraft-owned. The bundled native library is Linux x86_64; other platforms
are unverified and use the Java fallback where applicable.

## Original suggested scope before 0.4 (historical)

Inspect the real Minecraft 26.3 Renderpearl interfaces and current public API,
then design a bounded first release of the deeper API. Suggested priorities:

- Typed GPU resource handles with explicit ownership and lifecycle.
- Shader/program compilation and binding contracts, including GLSL/SPIR-V.
- Named pass inputs/outputs, dependencies and reusable/history resources in a
  render graph rather than only an ordered full-screen pass list.
- Frame context and render-stage hooks usable by independent mods.
- An initial geometry/material or G-buffer integration with a working consumer.
- Capabilities and fallback selection tied to implemented backend behavior.

The 0.4 section above records the implemented subset of these original priorities.
History and vanilla geometry replacement remain future work. Preserve the existing API and packs
while adding the new layer. Deliver a useful end-to-end example with meaningful
verification. Do not restart 0.3 or repeat every accepted probe without a reason.

## Prior 0.3 verification and artifacts

The delivered stage passed 62 Java tests, 11 Python verifier tests, two Rust
tests, the Rust release build, base and optional Fullpack Gradle builds, and
SPIR-V validation. Accepted Vulkan and OpenGL runtime probes include resize,
resource reload, paired open/blocked emitter images, HDR values above 1,
readiness bindings with rays Off and live/persisted parameter editing.

Accepted captures are in `development/evidence/world-materials/` under
`world-materials-delivery-vulkan/` and `world-materials-delivery-opengl/`.
Rejected earlier runs are retained and are not acceptance evidence. Review
found three Important issues; all were fixed in one pass and verified. Details
and local CPU/GPU metrics are in the evidence README. Measurements are local
stage costs on RX 9070 XT/RADV, not whole-frame or universal performance claims.

Delivered jars:

- `build/libs/greenmarine-0.3.0-prototype.jar`
- `build/libs/greenmarine-fullpack-0.3.0-prototype.jar`

Both preserve mod ID `greenmarine`; they are alternative variants. Artifact
hashes and packaging checks are recorded in `artifacts.json`. Probe classes
are excluded from distributable jars. No installed game jars were replaced.

## Verification and runtime environment

Use `./gradlew test build`; also build with `-PfullpackIntegration=true` when
changing integration/public contracts. Use `cargo test` in `engine/` and finish
Rust changes with `cargo build --release`. Rendering acceptance is separate
from compilation. Test-only probes live in `src/probe` and are enabled with
`-PruntimeProbe`; the world fixture additionally uses `-PworldLightingProbe=true`.
Read the completed plan for exact probe commands and fixture behavior.

Locally, set `SDL_VIDEODRIVER=wayland`; an earlier XWayland launch stalled.
Loom asset downloads stalled on 141 optional language JSON files while needed
rendering assets were cached. Final probes used `runClient -x downloadAssets`.
Do not erase caches or misdiagnose this download stall as a renderer fault.
The missing host narrator/flite library is a known unrelated Minecraft error.

Runtime probes alter the owned dev world's state and configuration. Their
backup/abort cleanup was repaired after a failed run. The owner's current
Sunlite Full/Ultra/Voxel selection was restored; profiling is Off because the
failed early run had not backed up that flag. Survival was explicitly restored.
The original configuration backup used for final probes is
`/tmp/greenmarine-deep-original-config.json`. Do not blindly reset to Portable
or edit the owner's Sunlite pack. No clients were left running at handoff.

## Workspace preservation

GreenMarine is currently an untracked directory in the parent repository,
not a committed checkpoint or separate project repository. Parent status shows
`?? project-greenmarine/`. No staging, commits, branch/worktree changes or
submodule pointer changes were made. Other sibling edits belong to the owner;
the owner is working on KoperLib concurrently. Preserve `readme.txt` and source
assets. Public documentation belongs in `docs/`; designs, plans and evidence
belong in `development/`. New code, comments and documentation are English.

## Reported in game, 2026-12-23 (not investigated yet)

- **Light source darkens its surroundings.** At night a torch, or something else that gives light, darkens the surroundings and brightens only the area close to it. Seen with Eclipse, `ALTERNATE_HIGH` ("high alt style"). Cause unknown. Compare with Iris 1.12.3 on Vulkan at night, with a held and a placed torch and other emitters, before changing anything. The reporter expects more bugs of this kind.
- **Shader grass seems to shrink and grow when walking forwards and backwards.** Cause unknown. The A/B scenes so far use a still camera, so they cannot show it; add a moving-camera scene and check whether Iris does the same.
- Overall look was judged good; whether it matches Iris one to one is still open. Only the reporter's own option mix and `ULTRA` were compared, not `ALTERNATE_HIGH`.
- Later idea: Solstice could become the better shader with more work.

Comparison scripts, scenes and clean test worlds are kept in the ignored `run/ab-harness`; their paths still point to the old temporary folder.
