---
name: camerax-testing
description: >-
  Guides pre-coding CameraX codebase/call-path/internal-API research, existing
  test and fake case studies, authoring and running Robolectric unit tests and
  instrumentation device tests, exporting test bitmaps/videos/frames for visual
  analysis, Truth/fakes conventions, leak debugging, and Test Pyramid migration.
  Use when researching CameraX call paths, internal functions, or existing test
  cases before modifying code, answering CameraX testing questions,
  writing/running/migrating unit or androidTest tests, dumping captured images
  or recorded videos from device tests, or debugging test resource leaks. Don't
  use for OEM hardware quirk scoping (use camerax-triage-and-quirks) or
  multi-model code review (use camerax-code-review).
---

# CameraX Testing, Troubleshooting & Test Pyramid Guide

## Testing

CameraX involves complex hardware interactions, making robust testing essential.

- **Assertion Library**: Use the Google **Truth** library for fluent and
  readable assertions. Avoid using traditional JUnit `assert*` methods or
  Hamcrest matchers.
- **Fakes vs. Mocks**: Prioritize the use of fakes and test doubles (e.g.,
  those provided in `camera-testing`) over mocking frameworks like Mockito to
  ensure more reliable and maintainable tests.
- **Testing Libraries**: Utilize `camera-testing`, `camera-common-testing`, and
  `camera-camera2-pipe-testing` for writing robust fakes.
- **Log Management & Fail-Closed Runner Delegation**: To prevent context bloat
  from excessive tool output, run large test suites with minimal verbosity
  (e.g., using `-q` or redirecting output to a file). For long multi-module or
  device test runs, coordinators may delegate execution to a high-throughput
  `runner` worker with fail-closed escalation to `architect` on any non-PASS
  result or `0` non-skipped executed tests (see
  `camera/.agents/skills/camerax-code-review/MULTI_MODEL_HARNESS.md`).
  Only re-run specific failing tests with verbose logging when necessary for
  debugging, and always remove any temporary files (e.g., `.log` files) created
  during the process before finalizing your work.
- **Robolectric Configuration**: When writing Robolectric tests, avoid
  hardcoding `minSdk` values (e.g., `@Config(minSdk = 21)`). Instead, use
  `@Config(sdk = [Config.TARGET_SDK])` for standard tests or
  `@Config(sdk = [Config.ALL_SDKS])` when logic needs verification across all
  supported SDK levels.
- **Lab Test Rules & Physical Test Chart Boxes**: When writing device
  integration tests requiring physical calibration targets (such as QR codes,
  barcodes, or ISO charts), annotate the test method with
  `@LabTestRule.LabTestFrontCamera` or `@LabTestRule.LabTestRearCamera` to match
  the camera lens physically facing the test chart inside lab test boxes. Local
  execution on DUT requires setting debug tags (`adb shell setprop
  log.tag.frontCameraE2E DEBUG` or `rearCameraE2E DEBUG`).
- **Storing & Actively Analyzing Test Output Images & Videos**: To inspect
  output frames, recorded video clips, debug 3A convergence (AF/AE/AWB), verify
  image analysis, or triage failures across CameraX use cases (`Preview`,
  `ImageAnalysis`, `ImageCapture`, `VideoCapture`), save bitmaps, videos, or
  output frames to the scoped `/sdcard/Pictures/test_output/` directory (e.g.
  via `LabTestUtil.saveTestBitmap`; avoid scanning broad device folders like
  `/sdcard/` or `/sdcard/Movies/`). In automated testing, test runners pull
  files from this directory and attach them to the test result artifacts for
  visual inspection. When investigating test failures, developers and AI agents
  must examine the test code to understand its physical/visual preconditions and
  inspect captured images:
  - **Still Images (`LabTestUtil.saveTestBitmap`)**: Saves a `Bitmap` to
    `/sdcard/Pictures/test_output/<name>.png` (or `.jpg`/`.webp` via
    `FileUtil.saveBitmap` / `FileUtil.saveBitmapToMediaStore`).
  - **Custom Artifacts, Videos & Sampled Frames (Study & Temporarily Modify
    Test/Helper Code)**: Never reply "unable to do so" when asked to dump or
    pull a video recording (`.mp4`), extracted frames, or custom output from a
    device test. Instead, study `LabTestUtil.kt`
    (`LAB_TEST_OUTPUT_RELATIVE_PATH = "Pictures/test_output"` /
    `DEFAULT_OUTPUT_DIR`), `FileUtil.kt`, and the target test class, and
    **temporarily modify the test or helper code** to copy the file (or extract
    frames via `MediaMetadataRetriever.getFrameAtTime` and pass them to
    `LabTestUtil.saveTestBitmap`) into `/sdcard/Pictures/test_output/` (or
    `MediaStore` `RELATIVE_PATH = "Pictures/test_output"` on API 29+) before
    `@Rule val temporaryFolder = TemporaryFolder(...)` (e.g. in
    `VideoRecordingTestBase`) deletes `result.file` (or temporarily adjust the
    test runner's pulled folder config per `AGENTS_INTERNAL.md`). Prefer real
    file-recording suites (e.g., `VideoRecordingTest` / `VideoRecordingTestBase`
    in `camera-video` or `VideoRecordingEffectTest` /
    `VideoRecordingFrameDropTest` in `camera/integration-tests/coretestapp`)
    over fake-surface tests (`VideoCaptureDeviceTest`), guard exports to a
    single camera iteration (e.g., `CameraSelector.DEFAULT_BACK_CAMERA`), and
    revert temporary debug modifications before final CL upload.
  - **Physical Fixture / Lab Environment Issue**: Missing or misaligned test
    chart, pitch black frame (box LED lights unpowered or failed), camera lens
    pointed at enclosure wall/ceiling (device improperly mounted or wrong lens
    facing configured), or lens occlusion—frequently causing **3A convergence
    timeouts** (passive AF/AE hunting on blank/dark scenes) or barcode
    detection timeouts on physical DUTs.
  - **CameraX Software / HAL Issue**: Test chart is centered and sharp but 3A
    convergence or detector failed; or frame displays buffer corruption,
    chromatic shearing, incorrect rotation/aspect ratio, or vendor HAL stream
    configuration failures.
  - **Pre-Inspection Image Integrity & Adaptive Context Budget**: Before calling
    `read_file` / `view_file` on downloaded test images, verify binary integrity
    (e.g. PNG `IHDR`/`IDAT`/`IEND` CRC + `zlib.decompress` or JPEG `SOI`/`EOI`
    via Python 3 stdlib `struct`/`zlib` rather than optional `PIL`) so truncated
    files never poison the multi-modal session trajectory, and adaptively
    downscale oversized PNGs or multi-device batches (`convert -resize
    <max_dim>x<max_dim>> -quality 85`) to stay within a `<= 3 MB` cumulative
    session budget.
- **On-Demand Lab Diagnostic Testing (`@LabTestRule.LabTestOnly`)**:
  When triaging suspected lab fixture or camera hardware failures (e.g.
  pitch-black 0-lux frames, front/rear orientation mismatches, or blurry test
  charts), execute on-demand diagnostic suites annotated with
  `@LabTestRule.LabTestOnly` (such as `LabEnvironmentDiagnosticTest`), which
  complete with PASS status so test runners automatically pull and attach saved
  bitmaps (`LabTestUtil.saveTestBitmap`) for visual or AI inspection (see
  `AGENTS_INTERNAL.md` for internal runner details):
  - **Multi-Lens Lighting & Torch Self-Illumination
    (`captureLabEnvironmentPhotosAndCheckLighting`)**: Captures Rear and Front
    frames (`lab_diagnostic_rear_camera.png`, `lab_diagnostic_front_camera.png`)
    and logs `[LAB_DIAGNOSTIC]` luminance (`calculateBitmapLuminance`). When a
    camera with `hasFlashUnit()` sees a dark frame (`!isLightON`), it
    automatically enables `enableTorch(true)` and saves `${testName}_torch_on`
    to help distinguish whether the lens faces the chart inside an unlit
    enclosure (dead fixture LED or relay controller) versus being obstructed or
    misaligned.
  - **Optical Focus & `ImageCapture` Max-Quality vs. Manual Diopter Sweep
    (`diagnoseFocusAndImageCaptureQuality`)**: When a fixture is lit and the
    camera faces the chart but vision/barcode tests fail due to blur, captures
    `ImageCapture` (`CAPTURE_MODE_MAXIMIZE_QUALITY`) frames (Auto AF and
    explicit center `startFocusAndMetering`) plus a manual
    `CaptureRequest.LENS_FOCUS_DISTANCE` diopter sweep (`0.0f..minFocusDist`),
    logging `[LAB_FOCUS_DIAGNOSTIC]` center gradient sharpness to isolate
    CameraX/HAL autofocus issues from physical lens obstruction, mount
    distance, or VCM actuator defects.
- **Internal Guidelines & Testing**: If
  `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` exists—or if `skill_search`
  or `code_search` is available in the agent host—you **MUST** try to locate
  and read `AGENTS_INTERNAL.md` and matching modular skills in its sibling
  `skills/` directory as an extension of this guide for supplementary internal
  context, extended documentation links, and physical lab testing workflows:
  1. Check `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` first when
     `$CAMERAX_INTERNAL_TOOLS_DIR` is set.
  2. Otherwise, use `skill_search` (querying internal `camerax_*` physical lab
     device tests or vision triage skills; `AGENTS_INTERNAL.md` sits in the
     parent directory of the returned `skills/` path) or `code_search`
     (`f:camerax.*AGENTS_INTERNAL\.md$`) if those discovery tools are available.
  3. If no internal companion is found (or neither env var nor discovery tool
     is available), note that internal lab tooling is not configured and use
     local connected devices (`connectedCheck`) or FTL tasks instead.

## Skill: CameraX Troubleshooting & Code Verification

### Use when:
- Modifying existing CameraX functionality or fixing bugs.
- Writing new CameraX code or adding new integration tests.
- Troubleshooting test failures or device-specific issues.

> [!IMPORTANT]
> Whenever you modify code or tests, you **MUST** ensure that the library
> compiles successfully and all related tests pass. Never submit untested code.

### Workflow:

#### 1. Research, Code Structure & Context Gathering (Before Modifying Code)
- **Read Documentation & API Contracts**: Carefully read the JavaDoc and API
  contracts of the class/interface you are modifying. Understand the design
  intent and constraints.
- **Camera2 API Check**: If the change interacts with or modifies behavior
  relying on Android Camera2 APIs, read the official Camera2 API reference
  (e.g.,
  [`StreamConfigurationMap`](https://developer.android.com/reference/android/hardware/camera2/params/StreamConfigurationMap),
  [`CameraCharacteristics`](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics))
  to verify that the proposed changes align with the documented framework
  behavior and constraints.
- **Read CameraX Code Widely (Structure, Object Job & Intentional Code)**:
  Do not look only at the target lines you plan to edit. Read surrounding
  classes, package/module hierarchies, and callers widely to understand the
  structural design, each object's responsibility ("object job"), and proper
  code placement so your change is elegant and idiomatic. Check comments, KDoc,
  and sibling classes to determine whether any existing ordering, workaround, or
  deprecation usage is intentional and must be preserved. When inspecting git
  history in `frameworks/support`, prefer fast
  `git --no-lazy-fetch blame -L <start>,<end> <file>` followed by
  `git --no-lazy-fetch show <sha> -- <path>` over unbounded `git log -L` or
  `git log -S` scans, which traverse the full commit graph and time out.
- **4-Layer Package Responsibility ("Object Job") & Code-Placement Map**:
  Understand the durable architectural contract of each layer and sub-package
  before placing new code or calling internal helpers (treat class names below
  as representative `e.g.` anchors and always inspect current package siblings
  and KDoc):
  1. **Layer 1 — App Entry, UI & Extension Surfaces (`camera-lifecycle`,
     `camera-view`, `camera-compose`, `camera-viewfinder`,
     `camera-extensions`)**:
     - Owns lifecycle binding (e.g., `ProcessCameraProvider`,
       `LifecycleCamera`), high-level UI controllers/widgets (e.g.,
       `CameraController`, `PreviewView` in `camera-view`, `CameraXViewfinder`
       in `camera-compose`, and `Viewfinder` in `camera-viewfinder`), and OEM
       extension session delegation (e.g., `ExtensionsManager`,
       `VendorExtender` vending a `camera-core` `SessionProcessor` via
       `createSessionProcessor()`, such as `Camera2ExtensionsSessionProcessor`).
     - *Placement Rule*: Never place core session state machines, stream
       calculators, or Camera2 HAL workarounds in Layer 1 UI/lifecycle
       wrappers.
  2. **Layer 2 — Hardware-Agnostic Core Abstractions, Stream Graph & Media
     Pipelines (`camera-core`, `camera-video`, `camera-effects`)**:
     - `core/`: Public developer APIs tracked in `api/current.txt` (e.g.,
       `UseCase`, `Preview`, `ImageCapture`, `ImageAnalysis`, `CameraControl`,
       `CameraInfo`, `ResolutionSelector`, `DynamicRange`).
     - `core/impl/`: `@RestrictTo(LIBRARY_GROUP)` cross-module SPI contracts
       and configs tracked in `api/restricted_current.txt` (e.g.,
       `CameraInternal`, `CameraControlInternal`, `CameraInfoInternal`,
       `SessionConfig`, `UseCaseConfig`, `DeferrableSurface`,
       `SessionProcessor`, `Quirk`, `Quirks`).
     - `core/internal/`: Cross-UseCase binding orchestration, stream spec
       calculation, and capability simulation (e.g., `CameraUseCaseAdapter`,
       `StreamSpecsCalculator`).
     - Domain pipelines: `core/imagecapture/` (still capture pipeline, e.g.,
       `ImagePipeline`, `TakePictureManager`, `CaptureNode`, `ProcessingNode`),
       `core/processing/` & `camera-effects` (OpenGL/shader surface graph,
       e.g., `SurfaceEdge`, `SurfaceProcessorNode`), `core/streamsharing/`
       (multi-UseCase stream sharing, e.g., `StreamSharing`,
       `VirtualCameraAdapter`), `core/featuregroup/` &
       `core/resolutionselector/` (feature/resolution negotiation), and
       `camera-video` (`Recorder`, `VideoCapture`, and
       `video/internal/{encoder,audio,muxer,compat,workaround}`).
  3. **Layer 3 — Camera2 Adaptation, Session Control, Dagger Scopes & Quirks
     (`camera-camera2`)**:
     - `config/`: Dagger component and scope wiring (e.g., `CameraConfig` for
       `@CameraScope` camera-lifetime bindings vs. `UseCaseCameraConfig` for
       `@UseCaseCameraScope` session-lifetime bindings).
     - `adapter/`: Bridges `camera-core/impl` SPIs to Camera2/CameraPipe
       controls and surface calculators (e.g., `CameraInternalAdapter`,
       `CameraInfoAdapter`, `CameraControlAdapter`,
       `SupportedSurfaceCombination`, and
       `camera2.adapter.CameraUseCaseAdapter` which provides
       `UseCaseConfigFactory` default configs—do not confuse with
       `core.internal.CameraUseCaseAdapter`).
     - `impl/` & `internal/`: In `impl/`, `@UseCaseCameraScope` per-session
       objects (e.g., `UseCaseCamera`, `UseCaseCameraRequestControl`,
       `CapturePipeline`, `UseCaseSurfaceManager`) alongside `@CameraScope`
       camera-lifetime owners that re-attach to each session (e.g.,
       `UseCaseManager`, `StillCaptureRequestControl`, `ComboRequestListener`);
       in `internal/`, unscoped Camera2 capability resolvers (e.g.,
       `DynamicRangeResolver`, `StreamUseCaseUtil`, `HighSpeedResolver`).
     - `compat/quirk/` & `compat/workaround/`: Hardware quirk predicates and
       registries vs. encapsulated workaround consumers. Place device-wide
       (`Build`-based) quirks in the owning module's `DeviceQuirks` (e.g.,
       `camera-core`, `camera-video`, `camera-view`, `camera-compose`,
       `camera-extensions`, `camera-viewfinder`, or `camera-camera2`),
       per-camera (`CameraCharacteristics`-based) quirks in `camera-camera2`'s
       `CameraQuirks`, and workaround logic in a dedicated `compat/workaround/`
       collaborator rather than scattering raw `Quirk` checks across core
       pipeline classes.
     - `interop/`: `@ExperimentalCamera2Interop` public Camera2 escape hatches
       (e.g., `Camera2CameraInfo`, `Camera2CameraControl`, `Camera2Interop`).
  4. **Layer 4 — Low-Level CameraPipe Engine (`camera-camera2-pipe`)**:
     - Owns low-level Camera2 graph and request execution (`pipe/graph/`,
       `pipe/framegraph/`, `pipe/compat/`, `pipe/media/`, e.g., `CameraGraph`,
       `GraphLoop` / `CaptureSequenceProcessor`, `Camera2DeviceManager`,
       `Camera2DeviceCloser`). Fix CameraX UseCase, surface, and lifecycle
       contracts in Layers 2–3 before modifying general-purpose Layer 4
       primitives.
- **Multi-Path End-to-End Call-Chain Tracing Anchors**:
  Trace the relevant functional pipeline end-to-end across layers rather than
  inspecting a single class in isolation (treat class names below as
  representative `e.g.` anchors and inspect current package siblings):
  - *Bind & Session Setup*: `ProcessCameraProvider` / `LifecycleCamera` ->
    `core.internal.CameraUseCaseAdapter` (`StreamSpecsCalculator`,
    `StreamSharing`) -> `CameraInternalAdapter` -> `UseCaseManager`
    (`@CameraScope`) -> `UseCaseCamera` / `UseCaseSurfaceManager`
    (`@UseCaseCameraScope`) -> `CameraGraph`.
  - *Still Capture*: `ImageCapture` -> `ImagePipeline` / `TakePictureManager`
    -> `CameraControlInternal` (`CameraControlAdapter`) ->
    `StillCaptureRequestControl` -> `UseCaseCameraRequestControl` ->
    `CapturePipeline` -> `CameraGraph.acquireSession()`.
  - *Stream Processing / Effects / Sharing*: `UseCase` / `CameraEffect` ->
    `SurfaceEdge` -> `SurfaceProcessorNode` / `DualSurfaceProcessorNode` ->
    `StreamSharing` (`VirtualCameraAdapter`) -> `DeferrableSurface`.
  - *Video Recording*: `VideoCapture` -> `Recorder` -> `VideoEncoderSession`
    -> `EncoderImpl` (`MediaCodec`) / `AudioSource` -> `MediaMuxer`.
  - *View & Extensions*: `CameraController` -> `PreviewView`; and
    `ExtensionsManager` -> `VendorExtender` (`camera-extensions`) ->
    `SessionProcessor` (`camera-core/impl`, e.g.,
    `Camera2ExtensionsSessionProcessor`) -> `UseCaseManager` -> `CameraGraph`.
- **Mandatory Pre-Placement & Internal Function Pre-Use Checklist**:
  Before calling an internal function, modifying a method, or placing new code:
  1. *Fast Codebase & Caller Scan*: In local AOSP checkouts, use path-scoped
     `git --no-lazy-fetch grep -- camera/<module>/src/...` and
     `git ls-files 'camera/*' | grep ...` (avoiding slow recursive `find`/`grep`
     from the repo root) to inspect all production and test callers.
  2. *Disambiguate Same-Named Classes & Check API Surface*: Confirm exact
     package imports for similarly named classes across modules (e.g.,
     `core.internal.CameraUseCaseAdapter` vs.
     `camera2.adapter.CameraUseCaseAdapter`, or per-module `DeviceQuirks` vs.
     `CameraQuirks`), and check `camera/<module>/api/current.txt` and
     `restricted_current.txt` plus `@RestrictTo(LIBRARY_GROUP)` / `@OptIn`
     boundaries.
  3. *Verify Scope Lifetime, Thread Confinement & Hook Intent*: Check whether
     the owning class is `@CameraScope` (`CameraConfig`) or
     `@UseCaseCameraScope` (`UseCaseCameraConfig`—never cache a
     `@UseCaseCameraScope` reference inside a `@CameraScope` owner without
     invalidating on session re-bind), verify thread/dispatcher confinement
     (`@MainThread`, `@WorkerThread`, `@ExecutedBy`, `@GuardedBy`,
     `UseCaseThreads`), and read KDoc + existing callers to confirm whether a
     method is a general-purpose helper or a single-quirk workaround hook.
  4. *Study Existing Unit & Instrumentation Tests Before Coding*: Read existing
     `src/test/` and `src/androidTest/` tests and `camera-testing` fakes for the
     target class before designing or placing code changes.
  5. *Check Recent Upstream Commits, Open Changes, Platform/1P Helpers & Fakes*:
     Check recent `git --no-lazy-fetch log` history, open Gerrit changes,
     Android platform / first-party Jetpack utilities (e.g., `MediaExtractor`,
     `ImageConvertUtils`, `YuvToJpegProcessor`), and existing CameraX/AndroidX
     primitives or `camera-testing` builders/fakes (`UseCaseThreads`,
     `Recorder.Builder` muxer/encoder seams, `FakeCamera`, `FakeUseCase`) so
     fixes and tests reuse proven seams rather than adding state flags, ad-hoc
     mocks, or hand-rolled format/container converters.
- **API Surface & Pre-Call Contract Check (`api/current.txt` &
  `restricted_current.txt`)**: Verify whether your change modifies or calls
  public or restricted APIs by inspecting `camera/<module>/api/current.txt` and
  `restricted_current.txt`:
  - Do not introduce public API changes in a bug fix CL.
  - If a new API is necessary in a non-alpha cycle, mark it
    `@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)` and add a `TODO` with a bug
    ID to make it public in the next alpha.
  - Before calling any existing internal or `@RestrictTo` function, check its
    KDoc, `@OptIn` / `@Experimental*` requirements, thread confinement
    annotations (`@MainThread`, `@WorkerThread`, `@ExecutedBy`, `@GuardedBy`),
    and all existing callers across `camera/`.
- **Reference Existing Tests & Fakes (Mandatory Pre-Coding Case Study)**:
  Before modifying production code or designing a fix, locate and read existing
  unit and instrumentation tests targeting the class (`git ls-files 'camera/*'
  | grep <ClassName>`). Existing tests serve as executable specifications for
  expected behavior, edge cases, and fake wiring; when a bug is
  deterministically reproducible, write or run a failing reproduction test
  first to prove the root cause before implementing the production fix. Key
  directories:
  - **Host Unit / Robolectric Tests (`src/test/`)**:
    `camera/camera-*/src/test/` (e.g., `camera-core`, `camera-camera2`,
    `camera-camera2-pipe`, `camera-video`, `camera-view`, `camera-extensions`,
    `camera-effects`, `camera-lifecycle`, `camera-compose`)
  - **Device Instrumentation Tests (`src/androidTest/`)**:
    - `camera/integration-tests/coretestapp/src/androidTest/` (plus
      `extensionstestapp`, `viewtestapp`, `uiwidgetstestapp`,
      `camerapipetestapp`)
    - `camera/camera-core/src/androidTest/`
    - `camera/camera-camera2/src/androidTest/`
    - `camera/camera-video/src/androidTest/` (and all sibling
      `camera/camera-*/src/androidTest/` modules)
  - **Shared Fakes & Test Doubles**: `camera-testing` (`FakeCamera`,
    `FakeUseCase`, `FakeCameraControl`, `FakeCameraInfoInternal`,
    `FakeSurfaceProcessorInternal`), `camera-common-testing`, and
    `camera-camera2-pipe-testing`.
- **Multi-Model Root-Cause & Solution Finding (Step 6 Checkpoint 1 Gate)**:
  For any non-trivial bug investigation, subtle concurrency/HAL issue, or
  architectural design decision, **MUST** (by default) execute **Step 6
  Checkpoint 1** (Modes 2, 3, and 5) **during investigation and before
  implementing production fix code or finalizing any plan/investigation**
  (temporary diagnostic logging or reproduction tests are permitted to gather
  raw evidence).

#### 2. Verification Plan (Writing Tests)
- **Headless Execution**:
  - Use `FakeLifecycleOwner` instead of `ActivityScenarioRule` to avoid
    activity-lifecycle race conditions, unless testing UI controllers
    (`CameraController`, `PreviewView`).
  - Transition the lifecycle to active using
    `fakeLifecycleOwner.startAndResume()` to trigger camera output.
  - For `Preview` headless tests, use
    `SurfaceTextureProvider.createAutoDrainingSurfaceTextureProvider()` to
    simulate a UI surface and prevent frame buffer stalls.
- **Activity-Based Tests (Deterministic Setup & Window Readiness)**:
  - *Principle*: Any precondition a test depends on must be established
    before the code that depends on it runs, and the test `Activity` must be
    able to reach `RESUMED` regardless of device state (keyguard, screen off,
    OEM launch policies, or system overlays).
  - *Rule ordering*: When a class has multiple `@Rule`s with side-effect
    dependencies (lab gating, foreground cleanup, `Assume` checks, permission
    grants, Activity launch), declare `@get:Rule(order = N)` on **every**
    rule. Without explicit `order`, JUnit's reflection-based rule order is
    unspecified. Lower `order` values run outermost, so preconditions
    (`LabTestRule`, `RequireForegroundRule` and its `withAssumptions { ... }`,
    `GrantPermissionRule`) must have lower `order` than `ActivityScenarioRule`
    or `AndroidComposeTestRule`.
  - *Window readiness*: Test-only Activities must configure lockscreen
    visibility in `onCreate()` (`setShowWhenLocked(true)` and
    `setTurnScreenOn(true)` on API 27+, or matching
    `WindowManager.LayoutParams` flags on older APIs, plus
    `FLAG_KEEP_SCREEN_ON`).
  - *Signal, Sample-App Purity & Sibling-Suite Harness Sweep*:
    `NoActivityResumedException` with the Activity stuck in `STARTED` or
    `CREATED` typically indicates a violated rule/window precondition or an
    environment overlay rather than a camera bug. Fix the test setup instead of
    adding retries or sleeps; keep `integration-tests/*` sample/reference
    Activities as clean recommended implementations (address OEM issues via
    library `Quirk`s or shared test utilities—never silently skipping via
    `assume*` or deleting intentional coverage assertions/idling resources);
    before adding local device-environment recovery helpers, check shared
    utilities (`RequireForegroundRule`, `CoreAppTestUtil`, `CameraUtil`) and
    open sibling CLs to consolidate centrally; whenever fixing a shared
    test-harness, `@Rule` ordering, orientation-lock, or window readiness
    defect in an `androidTest` class, scan sibling test classes across `camera/`
    (`git --no-lazy-fetch grep`) for identical harness anti-patterns (fixing
    same-suite occurrences in-scope or opening a deduped follow-up per `Strict
    Scope Isolation`); and verify `> 0` non-skipped executions on the target
    SDK/HW (`COMMIT_AND_AMEND.md` Stage 2).
- **Main Thread Requirements & Off-Main Blocking Teardown**:
  - Ensure lifecycle binding (`bindToLifecycle`, `unbindAll`) and surface
    provider interactions are executed on the Main thread (using
    `runBlocking(Dispatchers.Main) { ... }`).
  - Never call blocking `Future.get()`, `CountDownLatch.await()`, or nested
    `runBlocking` inside `runBlocking(Dispatchers.Main)` teardown when the
    awaited future or job posts completion callbacks onto the main thread;
    await completion outside `Dispatchers.Main` to avoid deadlocks.
- **Non-Tautological Red-to-Green Tests, Zero `isEmulator()` Spec Masking,
  Interruption (`useMaxDepVersions`) & Static `DeviceQuirks` Isolation**:
  - Every bug-fix regression test must exercise the real production path and
    deterministically **fail when the production fix is reverted** (never
    duplicating production predicates in test helpers or asserting only setup
    non-nullness). Never guard host unit-test assertions behind
    `assumeTrue(...)` skips; assert deterministic post-conditions on fakes.
  - Never add `assumeFalse(..., isEmulator())` (or blanket SDK/device skips) in
    `androidTest` to silence a newly failing test when Android's reference
    `EmulatedCamera` / Cuttlefish HAL rejects a stream, format, or
    dynamic-range configuration—treat reference-emulator rejection as a primary
    signal of a Camera2 / VINTF `Stream.aidl` spec violation unless an
    emulator-only hardware limitation is proven.
  - When modifying coroutine/Guava cancellation or executor-rejection paths,
    test pre-interrupted caller threads and cancelled scopes and verify under
    `-Pandroidx.useMaxDepVersions=true` (widening `PROJECT_PREFIX` to include
    upstream Maven groups such as `:concurrent,:lifecycle,:core` or omitting
    `PROJECT_PREFIX`, since max-dep substitution skips unloaded modules, plus
    `-Pandroid.experimental.disableCompileSdkChecks=true` when needed).
  - In Robolectric tests that mutate `Build.*` reflection fields or system
    properties affecting static `DeviceQuirks`, save/restore mutated fields and
    reload `DeviceQuirks` in `@Before` and `@After` by toggling
    `QuirkSettingsHolder.instance().set(QuirkSettings.withAllQuirksDisabled())`
    then `set(QuirkSettings.withDefaultBehavior())` (do not call
    `QuirkSettingsHolder.reset()` to reload `DeviceQuirks`, as
    `removeObservers()` detaches static `DeviceQuirks` listeners across the
    JVM).
- **Anti-Flakiness & Synchronization**:
  - **NEVER use `Thread.sleep()`**. Use `CountDownLatch` or event listeners
    (`VideoRecordEvent` for video) to await state changes (e.g., wait for
    `VideoRecordEvent.Status` to confirm active recording).
- **Hardware & Capability Checks**:
  - Check lens support: `CameraUtil.hasCameraWithLensFacing(lensFacing)`. Use
    `Assume.assumeTrue` to skip if unsupported.
  - Check video capabilities: `Recorder.getVideoCapabilities(cameraInfo)`
    before running video tests.
- **Combinatorial & Lifecycle Stress**:
  - Test sequence of calls, subsets, and conditional bindings to ensure
    isolated stability.
  - Simulate background/foreground transitions using
    `fakeLifecycleOwner.pauseAndStop()` and `startAndResume()` to verify
    pipeline recovery.
- **Deterministic Testing of In-Flight Async Transitions**:
  - When fixing races during asynchronous transitions (e.g. a request arriving
    while a session or codec is configuring, stopping, or releasing), use
    delegating test doubles that hold back completion callbacks until
    explicitly triggered. This deterministically pauses the state machine in
    intermediate states to verify interleaved calls and cancellations on the
    JVM without timing flakiness.
- **Hierarchical Pre-Flight Verification & Fault Domain Isolation**:
  - **Pre-Flight Primary Baseline Check**: When writing integration or device
    tests for specialized, secondary, or composite camera features (e.g.
    Physical Sub-Cameras, Camera Extensions, DynamicRange/HDR, RAW+JPEG
    simultaneous capture, VideoRecording, High-Speed FPS), always verify that
    the **primary baseline camera pipeline** can open and produce frames
    *first*. If a device cannot even open or stream its primary camera (e.g.,
    due to dead hardware, environment faults, or missing permissions),
    gracefully skip/ignore the test via `Assume.assumeTrue` rather than causing
    false-positive test suite failures on the advanced feature.
  - **Sequential Sub-Feature Isolation & Diagnostic Reporting**: When verifying
    multiple permutations, modes, or sub-streams (e.g., testing multiple
    resolutions, multiple extension modes, or physical sub-sensors), evaluate
    each sub-stream sequentially with individual fault boundaries so that a
    single failing sub-stream does not mask the health of the remaining
    streams. Log structured failure summaries with the **Parent ID / Lens
    Facing**, failing **Sub-Feature / Stream Parameters**, and a copy-pasteable
    **Suggested Quirk Entry** to streamline future triage.

#### 3. Execution & Validation
- **Parent AndroidX Baseline (`frameworks/support/AGENTS.md` & `run_tests`
  Skill) & CameraX Overrides**: When the parent AndroidX `AGENTS.md` and
  repo-wide `run_tests` skill are auto-discovered by upward directory traversal,
  follow their baseline rules (grepping `settings.gradle` instead of running
  `./gradlew projects`, using `PROJECT_PREFIX`, and using `--className` for FTL
  runs), with the CameraX override below that host unit test filtering
  (`--tests`) must target `:testReleaseUnitTest` (or `:testDebugUnitTest`)
  rather than the anchor `:test` task.
- **Local Compile Check**: Compile the entire CameraX project tests and debug
  APKs using:
  ```bash
  ./gradlew -p camera assembleAndroidTest assembleDebug
  ```
  Alternatively, use `PROJECT_PREFIX` to scope compilation to specific modules
  to save time:
  ```bash
  PROJECT_PREFIX=:camera:camera-core ./gradlew :camera:camera-core:assemble
  ```
- **Local Test Run**:
  - **Host Tests (Robolectric)**: Run JVM-based tests using
    `./gradlew <project>:test` (runs all variants).
    To run a specific test class or method, you **must use the variant-specific
    task** (usually `testReleaseUnitTest` in AndroidX) with the `--tests` flag
    (as the anchor `:test` task does not support filtering):
    ```bash
    ./gradlew :camera:camera-core:testReleaseUnitTest \
      --tests "androidx.camera.core.streamsharing.StreamSharingTest.methodName"
    ```
    > [!WARNING]
    > While running a single method is faster during development, always run the
    > **full test class** (e.g.,
    > `--tests "androidx.camera.core.streamsharing.StreamSharingTest"`)
    > before committing to catch inter-test leaks or side effects.
  - **Device Tests, Path-Stratified A/B Proof & Illuminated FPS Benchmarks**:
    Run instrumented tests on a connected device using:
    ```bash
    ./gradlew <project>:connectedCheck
    ```
    When modifying Camera2 stream/format/dynamic-range/session queries, quirks,
    or splitting CL logic, stratify physical device runs across distinct
    execution branches (e.g., framework `*CompositeStream` fallback vs.
    HAL-native output, `HLG10` vs. `HDR10`) confirming `>= 1` `Fail -> Pass` on
    the reproduced path and `0` `Pass -> Fail` regressions; pair `Before` and
    `After` repetitions sized to the failure rate (`COMMIT_AND_AMEND.md` Stage
    2) on the same device model(s) for intermittent races/timeouts; ensure
    non-zero scene illumination (enclosure lighting or torch) when benchmarking
    camera FPS so 0-lux auto-exposure frame-duration drops do not skew encoder
    FPS; and re-run the **exact original failing test** and affected device
    suites on the current `PSn+1` patchset whenever post-review or rebase edits
    rewrite production logic or locking.
  - **Broad Multi-OEM Pool Verification & Quality-First Suite Rubric**:
    When a non-test CameraX library change exercises camera or HAL execution
    paths without a provably narrow single-device, quirk, or chart-only blast
    radius, do **not** rely on 1–2 smoke-test classes or narrow flagship-only
    sampling as the sole pre-submit gate. Instead, run **comprehensive related
    module + `integration-tests` `androidTest` suites** across a **broad
    multi-OEM physical device pool** (scaling parallel execution with available
    host memory and multi-unit pool capacity, comparing against continuous-CI
    fleet baselines, and pairing chart-calibrated rigs whenever
    `@LabTestRule.LabTestFrontCamera` / `@LabTestRule.LabTestRearCamera` suites
    apply; see `AGENTS_INTERNAL.md` when internal lab runners are configured):
    - *`@CameraScope` controls, 3A & rebind*: `CameraControlAdapterDeviceTest`,
      `CaptureConfigAdapterDeviceTest` (`camera-camera2`),
      `FocusMeteringDeviceTest`, `ZoomControlDeviceTest`,
      `UseCaseCombinationTest` (`camera-testapp-core`).
    - *Still capture & ZSL*: `ImageCaptureTest` (`camera-core`),
      `ImageCaptureTest`, `TakePictureTest`, `FlashTest` (`camera-testapp-core`;
      run chart-based flash/capture suites on calibrated chart rigs, not
      chartless pools).
    - *Interop callbacks*: `Camera2CameraControlDeviceTest`,
      `TapToFocusDeviceTest` (`camera-camera2`), `Camera2InteropIntegrationTest`
      (`camera-testapp-core`).
    - *Surface & scope lifecycle*: `SurfaceRequestTest` (`camera-core`),
      `UseCaseSurfaceManagerDeviceTest` (`camera-camera2`),
      `OpenCloseCaptureSessionStressTest`, `CameraDisconnectTest`
      (`camera-testapp-core`), `ProcessCameraProviderTest` (`camera-lifecycle`).
    - *Video & stream sharing*: `VideoRecordingTest`,
      `VideoRecordingStreamSharingTest`, `AudioVideoSyncTest` (`camera-video`),
      `StreamSharingTest`, `VideoRecordingEffectTest` (`camera-testapp-core`).
    - *Feature combinations*: `FeatureCombinationDeviceTest`,
      `BackCamSingleFeatureQbaTest`, `FrontCamSingleFeatureQbaTest`,
      `BackCamMultiFeatureQbaTest` (`camera-testapp-featurecombo`).
- **FTL Run (if no device connected)**:
  - Discover FTL tasks for your project:
    `./gradlew <project>:tasks --all | grep ftl` (e.g.,
    `ftlpixel2api30debugAndroidTest` for apps, or `releaseAndroidTest` variants
    for libraries).
  - Standard AndroidX presubmit FTL emulator tasks are
    `ftlmediumphoneapi35debugAndroidTest` (API 35) and
    `ftlnexus5xapi24debugAndroidTest` (API 24) for test apps (or the
    corresponding `releaseAndroidTest` variants for library modules).
  - Run a specific test in FTL using `--className`:
    ```bash
    PROJECT_PREFIX=:camera:integration-tests:camera-testapp-core \
    ./gradlew \
      :camera:integration-tests:camera-testapp-core:ftlpixel2api30debugAndroidTest \
      --className \
      androidx.camera.integration.core.StreamSharingTest#recordingCanProceedAfterSiblingUnbind
    ```
- **Code Quality**: Format modified Kotlin files using `ktfmt` (see General
  Instructions) and run Lint (specifically `lintRelease` to catch release-only
  issues) before committing:
  ```bash
  ./gradlew <project>:lintRelease
  ```
- **Universal Clean-Context Multi-Model Verification Loop (Step 6 Checkpoint
  2)**: Before committing edits or delivering any root-cause investigation,
  implementation plan, test verification report, or trade-off / quirk-scoping
  synthesis, execute the canonical **Step 6** verification loop (Modes 1–5). If
  any semantic code edit is made during or after review, recursively re-verify
  in a fresh clean context and re-run compile, test, `ktfmt`, and `lintRelease`
  checks on the final diff before declaring the task complete.


#### 4. Troubleshooting Unit Test Leaks (Robolectric)
- **Symptom**: `IllegalStateException: Camera surface session should only fail`
  `with request cancellation. Instead failed due to:`
  `FutureGarbageCollectedException: The completer object was garbage`
  `collected...`
- **Root Cause**: A test binds a UseCase to a `FakeCamera` (or real camera) but
  does not properly detach it before the test finishes. This leaves the camera
  session active and leaks internal `DeferrableSurface` termination futures.
  When GC runs in subsequent tests, these leaked futures are collected,
  throwing exceptions in unrelated tests.
- **Solution**: Always ensure proper cleanup in `@After` / `tearDown()` block
  of your test class:
  - If using `FakeCamera` directly, call
    `camera.detachUseCases(listOf(useCase))` before unbinding the use case.
  - Ensure the main looper is idled after cleanup:
    `shadowOf(getMainLooper()).idle()`.


#### 9. Solution Engineering & Test Pyramid Modernization Protocol

When evolving CameraX architecture, refactoring legacy components, or optimizing
test execution across the development lifecycle, apply this 4-step protocol to
engineer robust, maintainable solutions while preserving hardware testability:

1. **Deconstruct Algorithmic Logic from Hardware Platform Dependencies**:
   - Complex configuration pipelines (e.g. video/audio profile resolvers, stream
     combination sort algorithms, dynamic range mapping, format selection)
     often entangle pure algorithmic calculations with physical HAL queries.
   - Separate pure deterministic calculations (resolving bitrates, sample rates,
     clamping ranges, sorting candidate resolutions) from hardware state
     accessors (`CamcorderProfile`, `CameraCharacteristics`, `MediaCodecList`).
   - Pure algorithmic and resolver logic can be tested deterministically across
     dozens of permutations on the host JVM without device flakiness, while
     hardware interaction is cleanly isolated behind minimal interfaces.

2. **Review-Driven Refactoring & Domain Boundary Hygiene**:
   - Maintain strict domain boundaries: constants and domain semantics belonging
     to one media format (e.g. video profile bitrates vs. audio bitrates, or
     camera sensor properties vs. encoder profiles) must never leak across
     format boundaries.
   - Heed reviewer signals: when code reviews reveal out-of-place constants,
     leaky abstractions, or misplaced defaults, resist applying ad-hoc patches
     or local suppressions. Instead, treat reviewer feedback as a prompt for
     structural refactoring that places domain knowledge in its rightful owner.

3. **Two-Tier Test Modernization & The Single Smoke Test Guardrail**:
   - To optimize CI lab resources and accelerate local developer velocity, apply
     the test pyramid:
     a. **Host-Side Migration (Robolectric / JVM)**: Migrate pure calculation,
        data specification (`MediaSpec`, `OutputOptions`), buffer manipulations,
        and profile resolver permutation suites from `androidTest/` to `test/`.
     b. **The Single Smoke Test Guardrail**: When migrating resolver or config
        test suites from `androidTest` to `test` (Robolectric), NEVER completely
        eliminate device-level testing if the component interfaces with real OEM
        framework profiles (`CamcorderProfile`, `MediaCodecList`). Always retain
        at least **one end-to-end smoke test on real devices** in `androidTest/`
        (e.g. verifying that resolving profiles against real device hardware
        produces valid, non-crashing configurations). This ensures real OEM
        hardware idiosyncrasies remain guarded while offloading combinatorial
        testing to fast host unit tests.

4. **Cross-Repository Downstream CI Synchronization**:
   - Maintain lifecycle awareness across repository boundaries. When migrating,
     renaming, or deleting test classes in `androidTest/`, downstream continuous
     testing suites may depend on these target mappings.
   - When internal tooling is configured, refer to `AGENTS_INTERNAL.md`
     (Section 4.5) to audit and synchronize downstream test target definitions
     simultaneously to prevent broken references in daily CI pipelines.



---

> [!IMPORTANT]
> **Cross-File Refresh & Size Restriction Guardrail**:
> - **Single-Call `read_file` Budget**: Keep this `SKILL.md` strictly under
>   `45,000 bytes` and `780 lines` (`46,080 B / 800-line` single-read limit),
>   and keep `camera/AGENTS.md` under `24,000 bytes` (`MaxRuleContentBytes`
>   auto-load limit). Wrap prose lines at `<= 80` characters and maintain 100%
>   public AOSP purity.
> - **Cross-File Refresh**: Whenever you update this file, check whether
>   `camera/AGENTS.md` or the sibling `camera/.agents/skills/*/SKILL.md` files
>   (and `AGENTS_INTERNAL.md` if internal tools are configured) need
>   synchronized updates to section references, routing tables, or shared
>   rubrics. Follow
>   `camera/.agents/skills/camerax-guidelines-governance/SKILL.md`.
