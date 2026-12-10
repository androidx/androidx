---
name: xr-integration-test
description: >-
  Design, generate, and review on-device E2E Android instrumentation tests
  (xr-integration-tests) for Jetpack XR (scenecore, compose, arcore).
  Use when the user asks to write, update, port, or code-review XR integration
  tests / CLs, automate CUJ testapp scenarios or Issue Tracker / Buganizer tickets ("b/" links),
  verify XR APIs, Subspace composables, perception tracking, injected spatial
  interactions (SpatialInteractionHelper), or visual rendering via golden
  screenshots. Don't use for Jetpack XR Projected (xr/projected phone-to-glasses)
  tests, pure host-side JVM/Robolectric unit tests, Python Mobly host tests, or general XR bugreport log triage.
---

# Jetpack XR On-Device Integration Test (`xr-integration-tests`) Skill

## Overview

This skill defines the workflow and guardrails for **creating, updating, and
reviewing** reliable, flake-free on-device E2E Android instrumentation tests
(`xr-integration-tests`) across Jetpack XR modules (`xr/scenecore`,
`xr/compose`, `xr/arcore`). `xr/projected` is out of scope.

*   **Generate / Update Mode**: Follow **Steps 1–6** to resolve context, select
    verification layers, and write or refactor tests.
*   **Code Review Mode**: When asked to **review** an existing test file, diff,
    or CL (e.g., *"review this test"*, *"review `<TestFile>.kt`"*), **skip
    `ask_question` intake in Step 1**, **read the [code review
    rubric](references/code_review_rubric.md)** (plus any touched guide below),
    and audit against **Steps 2–5** and **Step 7**.
*   **On-Demand Tool & Policy Guides**: Load before writing or reviewing that
    part of a test:
    *   [XrSessionRule guide](references/xr_session_rule.md) — lifecycle, rule
        `order` & `Timeout`, 3-bucket threading, and 5 manual cleanups.
    *   [XR ARCore guide](references/xr_arcore_testing.md) — 4-layer perception
        matrix, `PerceptionTestUtils`, `StateFlow` conflation, & PC-5 rule.
    *   [XR Compose guide](references/xr_compose_testing.md) —
        `createXrComposeRule()`, `TestSubspaceUtils`, dual semantics trees, &
        `Dp` math.
    *   [Device filter guide](references/device_filter_annotations.md) —
        `@XrDeviceTest`, Option 2A `@RequiresSpatialApi`, & narrow `Assume`
        rules.
    *   [SpatialSceneHelper.kt guide](references/spatial_scene_helper.md) —
        `SnapshotXrScene`/`SnapshotXrSpace` readiness gates & last-resort CPM.
    *   [Spatial interaction guide](references/spatial_interaction_helper.md) —
        3D raycast input (`SpatialInteractionHelper`) & `ScenePose.hitTest`.
    *   [Screenshot guide](references/screenshot_sampling.md) — dedicated
        `<Feature>ScreenshotTest.kt`, `XrSsimMatcher` goldens, & sampling.
    *   [Head movement guide](references/head_movement_helper.md) — simulated
        6DoF head poses via `FakeHeadTrackingRule`.
    *   [Test dependency policy guide](references/test_dependency_policy.md) —
        banning unit-test fake modules in `xr-integration-tests`.
    *   [Code review rubric](references/code_review_rubric.md) — 7-point review
        checklist, CL scope vs. tech debt etiquette, and output format.

-----

## Step 1: Input Resolution, Auto-Discovery & Interactive Intake

| Input | Requirement | Description / Default |
| :--- | :--- | :--- |
| **Target API** | **Required** *(or from `b/<id>` / CUJ)* | Class, component, modifier, or methods under test (e.g., `Entity.setEnabled`, `SubspaceModifier.rotateToLookAtUser`, `Plane.subscribe`). |
| **Reference CUJ / Bug (`b/<id>`) / Doc** | Optional | `testapp` Activity, unit test to port, Issue Tracker / Buganizer issue (`b/<id>`), or design doc URL. |
| **Verification Scope (Layers)** | Optional | **Default: Full Applicable Coverage** (all applicable layers; can scope down to keep a CL small). |
| **Target Scenarios** | Optional | Specific journeys, edge cases, bug repros, or mode transitions (FSM/HSM). |

### Auto-Discovery & Interactive Prompting Rules

1.  **Resolve External Context (`b/<id>` Bugs & Docs) & Check Applicability**:

    *   **Issue Tracker (`b/<id>`) & Docs**: Fetch via configured issue/doc
        tools if available; otherwise ask the user to paste the requirements.

    *   **Out-of-Scope Gate**: **Stop and inform the user without generating
        test code** only if the request is:
        *   **Outside Jetpack XR AOSP Scope**: platform/native C++ services,
            apps outside `frameworks/support/xr/`, deprecated `xr/material`, or
            `xr/projected` (phone-to-glasses).
        *   **Better Suited for Another Harness**: pure host-side JVM /
            Robolectric logic (`src/test/`) or multi-device host workflows.
        *   **Layer D Blocked Capabilities**: relies exclusively on
            `revokeRuntimePermission` under `useOrchestrator = false`
            (`b/578158568`), hardware audio loopback, or multi-device pairing.
            *(For `xr/arcore` perception Layers A–C, follow the [XR ARCore
            guide](references/xr_arcore_testing.md) §1 instead of rejecting.)*

2.  **Auto-Deduce Module, Helpers & Dedicated Output Files**:

    *   Inspect local files in `frameworks/support` (`xr/`, `test/`) directly
        for `androidx.xr` symbols and shared test utilities.

    *   Derive **Module Path**
        `xr/<module>/integration-tests/xr-integration-tests` (`scenecore`,
        `compose`, or `arcore`) and **Package**
        `androidx.xr.<module>.integration.tests`.
    *   **Separate `<TargetName>Test.kt` from `<TargetName>ScreenshotTest.kt`**:
        behavioral tests (`API & State`, `Spatial Interaction`, `Perception`,
        non-golden `Head Movement`, fallback sampling) go in
        `src/androidTest/kotlin/androidx/xr/<module>/integration/tests/<TargetName>Test.kt`;
        golden screenshot tests (`XrScreenshotTestRule` / `ScreenshotTestRule`,
        `androidx.xr.testutils.assertAgainstGolden`, `XrSsimMatcher`) **must**
        live in `<TargetName>ScreenshotTest.kt` (e.g., `RotateToLookAtUserTest`
        vs. `RotateToLookAtUserScreenshotTest`) to isolate visual setup.
        Generate both when Full Applicable Coverage includes behavioral + golden
        checks.
    *   Inspect
        `xr/<module>/integration-tests/xr-integration-tests/src/androidTest/`
        for shared utilities (`*Utils.kt`, `*Extensions.kt`), plus `testapp/` or
        `src/test/` if no CUJ was given.

3.  **Scope Filtering Against `Target API`**: `testapp` CUJs often mix
    independent APIs on one screen. Generate tests **only** for scenarios
    exercising the Target API (and direct component interactions on the same
    entity); skip unrelated APIs, leave no unrelated `TODO`, and report what was
    excluded.

4.  **Interactive Clarification via `ask_question`**: If **Target API** is
    missing and ambiguous, ask first. If scenarios and scope are already
    specified, proceed directly. Otherwise, read the Target API and CUJ/bug
    first, then call `ask_question` to confirm **(1) Verification Scope**
    (`(Recommended) Full Applicable Coverage` first) and **(2) Test Scenarios**
    (filtered per Rule 3).

-----

## Step 2: Verification Capability Matrix

| Verification Layer | Status | Tools & Implementation Rules |
| :--- | :--- | :--- |
| **API & State** | ✅ **Supported** | Assert returns, property transitions (`isEnabled`, `getPose`, `sizeInPixels`), `SpatialCapability` flags, `ArDevice` / `XrDevice.is*Supported`, listeners (`waitUntil` polling first; fresh `CountDownLatch(1)` only when testing callbacks), or `xr/compose` `onSubspaceNodeWithTag` / `semanticsEntity` / `MovePolicy` / `ResizePolicy`. |
| **CPM Scene Graph (`SpatialSceneHelper.kt`)** | ⚠️ **Last Resort** | Prefer `API & State`, Compose semantics, or `Visual`. Assert via top-level `waitForSpatialScene` / `captureSpatialScene` (`SnapshotXrScene` / `SnapshotXrSpace`, or `SpatialScene` / `SpatialNode` pre-`aosp/4438422`; never `SpatialSceneHelper.*` or `dumpsys spf_cpm`) only when no public API suffices (e.g., `isMovable` on attachment; never `Entity.setEnabled`, poses, or hierarchy). Keep tolerances > 1 mm (b/578692523) and comment why. Also gates interactions & captures (Step 4.5). |
| **Spatial Interaction** | ✅ **Supported** | Inject 3D clicks, hovers, or drags (`moveNodeBy`, `resizeNodeBy`) on ready `SnapshotXrSpace` targets via `performSpatialInteraction` on the instrumentation thread (`performSpatialInteraction` auto-resets on close; call `resetSpatialInteraction()` in `@After` only for raw `performRayAction`); assert via `API & State` or `Visual` ([spatial interaction guide](references/spatial_interaction_helper.md)). |
| **Visual — Golden Image Diff** | ✅ **Supported** *(prepared devices)* | Default visual check in dedicated `<Feature>ScreenshotTest.kt`: `XrScreenshotTestRule(GOLDEN_PATH)` + `sessionRule.captureToBitmap()` / `captureSceneToBitmap()` composed with `.trimUniformBackground(padding = ...)` on uniform black-void backgrounds or `.crop(bounds)` (or `composeTestRule.captureToBitmap` — check [screenshot guide](references/screenshot_sampling.md) §2.2) + `androidx.xr.testutils.assertAgainstGolden(screenshotRule, ...)` (`XrSsimMatcher` default) in `xr-device-tests.gradle` modules. |
| **Visual — Color / Pixel Sampling** | ⚠️ **Fallback** | Only when a golden cannot apply: solid-color prebuilts (`BlueSkybox.zip`) + `uiAutomation.takeScreenshot()` pixel stats ([screenshot guide](references/screenshot_sampling.md) §3). |
| **Head Movement (6DoF simulation)** | ✅ **Supported** *(`scenecore` / `compose`)* | Drive head pose via `FakeHeadTrackingRule.performHeadMovement { ... }` on the instrumentation thread; assert via `ArDevice`, Compose follow semantics, or `Visual`. **PC-5 exception**: never apply `xr-device-tests.gradle` or default to `FakeHeadTrackingRule` in `xr/arcore` (`b/575892124`; [head movement guide](references/head_movement_helper.md)). |
| **Perception (`xr/arcore` 4-Layer Matrix)** | ⚠️ **4-Layer Matrix** | **Layer A** (zero-stimulus contracts): always assert unconditionally. **Layer B** (ambient/recorded perception playback): assert `ArDevice` `TRACKING` & `Anchor.create` unconditionally; ambient `Plane`/`AugmentedObject` discovery may use `waitUntilFoundOrNull` -> narrow `assumeTrue` + `TODO(b/<id>)`. **Layer C** (`Hand`/`Eye`/`Face`/`QrCode`/`AugmentedImage`/`Geospatial`): isolate active stimulus in separate `@Test`, use `waitUntilFoundOrNull` + `assumeTrue` + `TODO(b/<id>)`, and **fail via `assertThat`** on `ERROR_*` or undecodable detected QR codes. **Layer D**: Out of Scope ([XR ARCore guide](references/xr_arcore_testing.md) §1). |

### Visual & TODO Guardrails

*   **Isolate non-participating visual layers**: disable `mainPanelEntity` and
    set `preferredPassthroughOpacity = 0.0f` before skybox/model captures; hide
    only non-participating layers and rely on Activity destruction to reset.
*   **Golden first in `<Feature>ScreenshotTest.kt`**: validate per-eye /
    SplitEngine internals via `API & State` + `TODO(b/<id>)`.
*   **TODO & Contract-Mismatch Policy**: link a bug in every TODO
    (`// TODO(b/<id>): ...`, never `TODO(Future-*)`). If runtime contradicts
    KDoc, assert KDoc, add `@Ignore("b/<id>: ...")`, and link a TODO to remove
    `@Ignore`.

-----

## Step 3: Session Lifecycle & Threading Rules (`XrSessionRule`)

Read the [XrSessionRule guide](references/xr_session_rule.md) first:

1.  **Fresh `Session` per test**: never cache `Session`, entities, or assets.
2.  **Helper priority & `:xr:testutils` portability**:
    *   **SceneCore**: use `createXrSessionRule()`,
        `XrSceneSessionExtensions.kt` (`sessionRule.requestFullSpace()`,
        `requestHomeSpace()`, `waitForSpatialEnvironmentSettled()`,
        `loadNodesBeforeTeardown()`, `renderSolidColorFrame()`,
        `MAIN_PANEL_NODE_NAME`), and `session.scene`. Ban `runTestWithSession`,
        `requestFullSpaceAndAwait()`, `manage()`, `onCleanup()`, and
        `XrSessionScope.scene`.
    *   **ARCore**: read [XR ARCore guide](references/xr_arcore_testing.md); use
        `PerceptionTestUtils.kt` (`configureSessionAndWaitForPerception`,
        `waitUntilFoundOrNull`, `assertFinitePose`) and top-level
        `withAnchorsDetached` (in `ArCoreTestUtils.kt`, moving to
        `PerceptionTestUtils.kt` in `aosp/4452032`). **Never** call
        `requestFullSpace()`, `session.scene`, or legacy
        `ArCoreTestUtils.runWithActivity` / `initSessionAndRunTest` (freezes
        Main Looper, b/584835486).
    *   **Compose**: use `XrComposeTestRuleExtensions.kt`
        (`createXrComposeRule()`, `composeTestRule.requestFullSpace()`,
        `performSpatialClickOn2dNode`), `TestSubspaceUtils.kt` &
        `SubspaceAssertions.kt` (allow `:xr:compose:compose-testing`; never
        `SubspaceTestingActivity`).
    *   **`:xr:testutils` portability**: keep `:xr:testutils` strictly
        `:xr:runtime:runtime`-only (zero SceneCore/Compose/ARCore references).
3.  **Explicit rule `order` & class-wide `Timeout` (`Rule.DEFAULT_ORDER = -1`
    trap)**: in `xr/compose`, prefer a single `createXrComposeRule(...)` /
    `createAndroidXrComposeRule<T>(...)` backed by `XrTestRuleSet` (see Step
    3.5; no manual `order` values or duplicate `Timeout`). In `xr/scenecore` and
    `xr/arcore` (until migrated to `XrTestRuleSet` under b/586642859), whenever
    a class has `> 1` `@get:Rule`, **every** lifecycle rule must declare
    explicit `order = ...` (omitting defaults to `-1`, wrapping outside `0`),
    with `@get:Rule(order = ...) val timeout: Timeout = Timeout.seconds(30)`
    **largest / innermost** (`XrScreenshotTestRule` / `FakeHeadTrackingRule` `0`
    → `GrantPermissionRule` `1` → `XrSessionRule` `2` → `XrResourceLeakRule`
    (dedicated leak tests only, aosp/4439501) `3` → `Timeout` `4`; increase to
    `60`–`120` s for heavy sweeps/assets).
4.  **Unified 3-Bucket Threading (`xr/scenecore`, `xr/arcore`)**: block-bodied
    `@Test` methods run on the instrumentation thread:
    *   **Bucket 1 (Main-Thread-Only → `onMainThread { ... }`, `Major` if
        missing)**: all `@MainThread` Impress/media/UI APIs (`GltfModel*`,
        `Texture`, `CubeMapTexture`, `ImageBasedLightingAsset`,
        `Khronos*`/`WaterMaterial`, `CustomMesh`/`MeshBuffer`/`MeshEntity`,
        `SurfaceEntity`, UI Views) **plus 6 unannotated `androidx.xr.scenecore`
        paths (`b/586576069`, repro `aosp/4447926`)**: (1) `PanelEntity.create`
        & `size`/`sizeInPixels` relayout, (2) `preferredSpatialEnvironment`
        setter, (3) `Entity.contentDescription` setter, (4)
        `addComponent(MovableComponent.createAnchorable(...))`, (5)
        `addComponent`/`removeComponent`/`removeAllComponents` on
        `GltfModelEntity`/`MeshEntity`/`SurfaceEntity` (throws
        `Node is not valid.`), (6) `BoundsComponent.addBoundsUpdateListener` on
        `GltfModelEntity`. Also `composeTestRule.runOnUiThread` for
        `mutableStateOf`.
    *   **Bucket 2 (Thread-Agnostic Sync → instrumentation thread or coalesced
        in existing `onMainThread` UI/Impress setup)**: pure CPM `Entity.create`
        / pose / enabled / `ActivitySpace`, `Session.configure`, `ArDevice` /
        `Trackable` `.state.value` reads (poll `.value` instead of collecting
        `StateFlow`!), sync `androidx.xr.arcore.hitTest`. Coalescing adjacent
        CPM setup into an existing UI/Impress `onMainThread` block is valid (not
        a Nit); wrapping pure assertions in `onMainThread` is a `Nit`.
    *   **Bucket 3A (Instrumentation-Thread-Only -\> NEVER on main,
        `Blocker`)**: `requestFullSpace()`, `waitUntil` (returns `Boolean` only;
        never `assertThat` inside, `aosp/4424579`), `waitUntilFoundOrNull`,
        `SpatialSceneHelper.kt` (`waitForSpatialScene`, `captureSpatialScene`,
        `waitForSettledSpatialTask`, `captureSceneToBitmap`),
        `performSpatialInteraction`, `performSpatialClickOn2dNode`,
        `resetSpatialInteraction()`, `performHeadMovement`, `captureToBitmap()`,
        `takeScreenshot()`, `waitForIdleSync()`, `CountDownLatch.await()`,
        bitmap pixel work (`Bitmap.crop`, `Bitmap.trimUniformBackground`), and
        `scenario.onActivity { runBlocking }`
        (`ArCoreTestUtils.runWithActivity`).
    *   **Bucket 3B (Non-`@MainThread` `suspend` IPC/network)**:
        `ScenePose.hitTest`, `Anchor.persist()`, `Geospatial.*` → call in
        `@Test` body via `runBlocking { withTimeout(...) }`.
5.  **`xr/compose`** ([XR Compose guide](references/xr_compose_testing.md)):
    *   Declare a single `@get:Rule val composeTestRule =
        createXrComposeRule(...)` (or `createAndroidXrComposeRule<T>(...)` for a
        custom `ComponentActivity` subclass), passing optional
        `fakeHeadTrackingRule`, `permissionRule`, `screenshotRule`, and
        `timeoutRule` (defaults to 60 s innermost) instead of stacking separate
        `@get:Rule(order = ...)` fields or a second `Timeout`. Reach wrapped
        rules via `composeTestRule.sessionRule` (`.session`, `.onMainThread`,
        `.captureToBitmap()`, optionally chained with
        `.trimUniformBackground(padding = ...)`), `.fakeHeadTrackingRule`, and
        `.screenshotRule`.
    *   Configure `DeviceTrackingMode.SPATIAL` in `@Before` **before**
        `setContent` for `rotateToLookAtUser` / `FollowTarget`. Enter FSM via
        `setXrScreenshotContent` (`*ScreenshotTest.kt`) or
        `composeTestRule.requestFullSpace()` (fails on non-`Success`; never
        inline `runBlocking { activity.requestFullSpace() }`).
    *   Use `onSubspaceNodeWithTag` (`subspace.semantics.testTag`) for Subspaces
        and `onNodeWithTag` (`ui.platform.testTag`) for 2D content, outer
        `Orbiter`, `SpatialDialog`, `SpatialPopup`, and `SpatialElevation`.
6.  **Runtime permissions**:
    `GrantPermissionRule.grant(*filterSupportedPermissions(...))` before the
    activity rule, using exact minimal permissions (`xr_arcore_testing.md` §3:
    e.g., `SCENE_UNDERSTANDING_COARSE` for Planes, `FINE` only for Depth); never
    `revokeRuntimePermission` (`b/578158568`).
7.  **Module `build.gradle` setup (edit even when told not to run Gradle)**:
    golden or `FakeHeadTrackingRule` modules in `xr/scenecore` and `xr/compose`
    must `apply from: "$rootDir/xr/testutils/xr-device-tests.gradle"` (plus
    `addGoldenImageAssets()` and
    `androidTestImplementation(project(":test:screenshot:screenshot"))` for
    goldens). **PC-5**: **never** apply `xr-device-tests.gradle` to
    `xr/arcore/integration-tests/xr-integration-tests/build.gradle`
    (`b/575892124`).

-----

## Step 4: Mandatory Guardrails & Anti-Flake Rules

1.  **`@XrDeviceTest`, Option 2A `@RequiresSpatialApi` & No Manual `Assume`**
    ([device filter guide](references/device_filter_annotations.md)):
    *   Default `@XrDeviceTest` on the test class (or override per `@Test`;
        method replaces class completely via `findAnnotation`, `aosp/4435915`);
        keep `@RunWith(AndroidJUnit4::class)` and `@LargeTest` on the class. Use
        `PHYSICAL_DEVICE` only for real hardware sensors or HSM
        `PerceivedResolution` (`b/434252357`).
    *   **Option 2A (`aosp/4439920`)**: `@XrDeviceTest` defaults to
        `SPATIAL_API_V2` when `@RequiresSpatialApi` is omitted.
        *   **Omit** redundant `@RequiresSpatialApi(SPATIAL_API_V2)` on V2 tests
            (including `PanelEntity`, `performSpatialInteraction`,
            `waitForSpatialScene`, glTF/IBL, static `CustomMesh`, legacy CPM)
            unless overriding a class-level V4 annotation on one method.
        *   Put `@RequiresSpatialApi(SPATIAL_API_V4)` **only on `@Test`
            methods** calling V4 APIs (`MeshBuffer.createDynamic`,
            `PointSourceParams`, `SurfaceEntity.blendingMode`) or asserting V4
            behavior (`OPAQUE` blending, `Shape.Quad` `cornerRadius`).
        *   Put `SPATIAL_API_V1` only when explicitly testing `spatial=1`
            early-build baseline compatibility.
    *   **No Manual `Assume`**: never write `assumeTrue`/`assume()` for XR
        device support, Spatial API level, FSM capabilities, `Session`
        create/configure, Layer A contracts, or core `ArDevice` `TRACKING` /
        `Anchor.create`. *(Narrow exception: `xr/arcore` hardware support / 3
        single-feature configs lacking `is*Supported` / bounded
        `waitUntilFoundOrNull` stimulus in Layers B–C —
        `device_filter_annotations.md` §1.)*
2.  **Full Space Mode (FSM) & `@Before` Hoisting**: enter FSM before spatial
    assertions, 3D input, or spatial screenshots; hoist `requestFullSpace()`
    into `@Before` when all `@Test`s run in FSM (`xr/scenecore` or behavioral
    `xr/compose`; skip in `setXrScreenshotContent` tests and never in
    `xr/arcore`).
3.  **Prebuilt Assets Only**: verify paths under
    `../../prebuilts/androidx/xr/assets/` (`:xr:assets`); **never** `/sdcard/`.
4.  **Activity-Scoped Teardown & 5 Manual Cleanups** (`xr_session_rule.md` §4):
    Activity destruction tears down `Session`, entities, assets, environment,
    and main panel—ban `manage`, `onCleanup`, `entity.dispose()`, and
    single-golden `recycle()`. Required manual cleanups: (1)
    `@After { resetSpatialInteraction() }` for raw `performRayAction`
    (`performSpatialInteraction` auto-resets on close); (2)
    `ActivityPanelEntity` / `SpatialActivityPanel` same-process child `Activity`
    finish + destroy wait in `finally` (`b/584286729`, `b/584288042`;
    `onActivityDestroyed` in Compose); (3) `recycle()` `pollScreenshot`,
    intermediate `BitmapUtils`, and `AugmentedImageDatabase` bitmaps
    (`aosp/4381191`) & close `Surface`/`SurfaceTexture`/`MediaPlayer`/
    `ExoPlayer`; (4) `Anchor.unpersist` + UUID removal wait in `finally`; (5)
    `anchor.detach()` (`withAnchorsDetached`) in `try/finally`. Call
    `gltfEntity.loadNodesBeforeTeardown()` on main thread (`b/584771482`), and
    preserve `src/main/.../e2e/*ScenarioActivity.kt` (`b/578615105`).
5.  **CPM Limits & Sync**: use top-level `waitForSpatialScene` /
    `captureSpatialScene` with `SnapshotXrScene` / `SnapshotXrSpace`
    (`aosp/4438422`); never call/import Kotlin Java facade
    `SpatialSceneHelper.*` (`@file:JvmName("SpatialSceneHelper")`,
    `aosp/4291851` / `aosp/4435811`), never import non-existent
    `androidx.xr.testutils.MAIN_PANEL_NODE_NAME`, never copy legacy
    environment-geometry CPM checks, and never read `SnapshotXrScene.headPose`.
    Replace fixed sleeps and manual polling loops (including fallback pixel
    sampling) with `waitUntil` or Compose auto-idling (`CountDownLatch(1)` when
    testing a callback); anchored `>= 300 ms` settle window only for
    No-op/Invariant checks.
6.  **Floating-Point Math, Density & No Fake Testing Modules** ([test dependency
    guide](references/test_dependency_policy.md)):
    *   Reuse `assertPose` / `assertQuaternion` / `assertVector3`
        (`COMPOSED_TRANSFORM_EPSILON`; handles antipodal `q ≡ -q`; never assert
        tautological `Quaternion` unit norm on `Pose`/`ArDevice` results) and
        Compose semantic assertions in **`Dp`** (`tolerance = 1.dp`, never
        `getPositionInRoot()` raw px, never hardcoded DPI/px-per-dp constants
        since `1 dp != 1 px`). Mask `Depth` confidence with `and 0xFF`.
    *   Ban `:xr:runtime:runtime-testing`, `:xr:scenecore:scenecore-testing`,
        and `:xr:arcore:arcore-testing` (`:xr:compose:compose-testing` is
        allowed).
7.  **KDoc Formatting (`@param` & `@return`)**: test classes, `@Test` methods,
    and obvious local helpers do **not** require KDoc. Whenever `@param` or
    `@return` tags are written, start with a **lowercase** character as a
    **single sentence fragment** with no trailing period ([Android API
    guidelines](https://source.android.com/docs/setup/contribute/api-guidelines#docs-param-return));
    **move multi-sentence / extra details into the KDoc body**.

-----

## Step 5: Canonical Code Skeleton (`xr/scenecore` Behavioral `<Feature>Test.kt`)

Adapt per module ([ARCore template](references/xr_arcore_testing.md) §5,
[Compose template](references/xr_compose_testing.md) §6, [Golden
template](references/screenshot_sampling.md) §2.4):

```kotlin
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest // Default filter on class; @XrDeviceTest implies SPATIAL_API_V2 (Step 4.1).
class ExampleFeatureTest {
    @get:Rule(order = 0) val sessionRule = createXrSessionRule()
    @get:Rule(order = 1) val timeout: Timeout = Timeout.seconds(30)

    @Before
    fun setUp() {
        // Hoist into @Before when all @Test methods run in Full Space Mode (Step 4.2).
        sessionRule.requestFullSpace()
    }

    @Test
    // Omit @RequiresSpatialApi for V2 tests; annotate V4-only tests with @RequiresSpatialApi(SPATIAL_API_V4).
    fun setEnabled_whenParentDisabled_propagatesToChildWithIncludeParents() {
        val (parent, child) = createParentAndChildEntities()

        parent.setEnabled(false)

        assertThat(parent.isEnabled(includeParents = false)).isFalse()
        assertThat(child.isEnabled(includeParents = false)).isTrue()
        assertThat(child.isEnabled(includeParents = true)).isFalse()
    }

    @Test
    fun setPose_onParent_updatesChildActivitySpacePose() {
        val (parent, child) = createParentAndChildEntities()

        parent.setPose(PARENT_MOVED_POSE)

        assertPose(child.getPose(Space.PARENT), CHILD_RELATIVE_POSE)
        assertPose(child.getPose(Space.ACTIVITY), PARENT_MOVED_POSE.compose(CHILD_RELATIVE_POSE))
    }

    // Bucket 1: Impress-backed GltfModel / GltfModelEntity creation runs on @MainThread; Activity tears them down.
    private fun createParentAndChildEntities(): Pair<GltfModelEntity, GltfModelEntity> =
        sessionRule.onMainThread {
            val model = GltfModel.create(session, Paths.get("models", "BoundingBoxBlue.glb"))
            val parentEntity =
                GltfModelEntity.create(
                    session,
                    model,
                    pose = PARENT_INITIAL_POSE,
                    parent = session.scene.activitySpace,
                )
            parentEntity.loadNodesBeforeTeardown() // Pre-aosp/4449747: parentEntity.nodes (b/584771482).
            val childEntity =
                GltfModelEntity.create(
                    session,
                    model,
                    pose = CHILD_RELATIVE_POSE,
                    parent = parentEntity,
                )
            childEntity.loadNodesBeforeTeardown()
            parentEntity to childEntity
        }

    private companion object {
        val PARENT_INITIAL_POSE = Pose(Vector3(0f, 0f, -1.5f))
        val PARENT_MOVED_POSE = Pose(Vector3(0.3f, 0.1f, -1.5f))
        val CHILD_RELATIVE_POSE = Pose(Vector3(0.2f, 0f, 0f))
    }
}
```

-----

## Step 6: Build & On-Device Execution Verification

```bash
./gradlew :xr:<module>:integration-tests:xr-integration-tests:compileDebugAndroidTestSources

./gradlew :xr:<module>:integration-tests:xr-integration-tests:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=androidx.xr.<module>.integration.tests.<TestClassName>
```

**Golden tests (`<Feature>ScreenshotTest.kt`)**: use `XrScreenshotTestRule` +
`androidx.xr.testutils.assertAgainstGolden` (`XrSsimMatcher`), edit
`build.gradle` even when told not to run Gradle, and **always explain in your
final response** how to record with
`-Pandroid.testInstrumentationRunnerArguments.updateGoldens=true` and upload
staged PNGs to `platform/frameworks/support-golden` in the same topic
([screenshot guide](references/screenshot_sampling.md) §2).

-----

## Step 7: Code Review Mode (`references/code_review_rubric.md`)

When asked to **review** a test file, diff, or CL in `xr-integration-tests` or
`:xr:testutils`:

1.  **Mandatory Guide Load**: Read [code review
    rubric](references/code_review_rubric.md) first (plus any touched tool
    guide). Never call `ask_question` for intake.
2.  **Audit All 7 Rubric Areas**: (1) `@XrDeviceTest`, Option 2A
    `@RequiresSpatialApi`, & narrow `Assume` rules; (2) `XrSessionRule` /
    `createXrComposeRule()`, explicit `order` + innermost `Timeout`, `@Before`
    FSM, `:xr:testutils` portability, PC-5 (`b/575892124`), & KDoc; (3) 3-bucket
    threading (`b/586576069` = `Major`, Bucket 3A / `onActivity { runBlocking }`
    \= `Blocker`, pure-assert `onMainThread` = `Nit`), `waitUntil` polling, &
    sleep ban; (4) top-level `SnapshotXrScene`/`SnapshotXrSpace`, Compose
    `Dp`/dual-tree traps, last-resort CPM, & `ScenePose.hitTest`; (5) Activity
    teardown, 5 manual cleanups, `loadNodesBeforeTeardown()` (`b/584771482`), &
    `*ScenarioActivity.kt` (`b/578615105`); (6) prebuilts, `assertPose`,
    density-agnostic math, minimal permissions, & no fake modules; (7) layer
    coverage, `*ScreenshotTest.kt` split, `XrSsimMatcher`, & capture traps.
3.  **Separate CL Scope from Pre-Existing Debt**: Present **Author Intent & Root
    Cause Summary**, **🔴 In-Scope Actionable Comments**, **🟡 Optional Questions
    / Nits**, **🔵 Pre-Existing Tech Debt**, and **🟢 What Looks Good**.

## Contributions

Before modifying, upgrading, or customizing this skill or its references, read
and follow the [contribution guidelines](references/contributing.md).

