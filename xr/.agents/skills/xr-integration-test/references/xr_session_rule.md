# `XrSessionRule` Guide (Lifecycle, Threading & Teardown)

Read this guide before writing or reviewing a test that uses `XrSessionRule`
(every new `xr/scenecore` test, `xr/arcore` tests needing a `Session`, and
`xr/compose` tests using `createXrComposeRule()`).

## 1. What the Rule Does

*   **Declaration**:
    `@get:Rule(order = ...) val sessionRule = createXrSessionRule()`
    (`androidx.xr.testutils`); use `createAndroidXrSessionRule<A>()` or
    `createAndroidXrSessionRule(ActivityScenarioRule(intent))` for a custom
    activity or launch intent. (In `xr/compose`, use
    `@get:Rule val composeTestRule = createXrComposeRule()` and
    `composeTestRule.sessionRule` instead of a separate `XrSessionRule` field,
    so only one Activity launches.)
*   **Per test**: skips non-XR devices (`Assume`), launches the activity (Home
    Space Mode by default), creates the `Session` on
    `Dispatchers.Main.immediate` (`Scene.initialize()` already sets
    `keyEntity = mainPanelEntity`), runs the test body on the **instrumentation
    thread**, and lets `ActivityScenarioRule` finish the `Activity` after each
    test (`ON_DESTROY` tears down `Session`, SceneCore entities, Impress assets,
    passthrough, and environment state). Note: `manage(...)`, `onCleanup(...)`,
    `CleanupException`, `cleanupTimeout`, and `tearDown()` were removed from
    `XrSessionRule` / `XrSessionScope` (`aosp/4433874`).
*   **`:xr:testutils` portability boundary**: `:xr:testutils` depends **only**
    on `:xr:runtime:runtime` (`xr/testutils/build.gradle`, `XrSessionRule.kt`).
    Never reference SceneCore, Compose, or ARCore APIs inside `XrSessionRule` or
    `:xr:testutils`; keep feature helpers as extensions inside each feature test
    module.
*   **Module boundary (`xr/arcore` vs. `xr/scenecore`)**: pure `xr/arcore` tests
    run on OpenXR `PerceptionRuntime` — **never** call `requestFullSpace()` or
    access `session.scene`, and **never** use legacy
    `ArCoreTestUtils.runWithActivity` / `initSessionAndRunTest` /
    `initPlaneTrackingSessionAndRunTest` (`b/584835486`).
*   **SceneCore extensions** (`XrSceneSessionExtensions.kt`):

| Extension / Constant | Behavior |
| :--- | :--- |
| `sessionRule.requestFullSpace()` | Blocks until `SPATIAL_UI` is present (fails after 5 s), then waits up to 2 s for the `activitySpace` origin update without failing; returns at once if already in FSM |
| `sessionRule.requestHomeSpace()` | Blocks until `SPATIAL_UI` is removed |
| `sessionRule.waitForSpatialEnvironmentSettled()` | Blocks until `isPreferredSpatialEnvironmentActive` and `currentPassthroughOpacity` match the preferences |
| `sessionRule.finishActivitiesOtherThan(host, timeout)` | Blocks the instrumentation thread (`Looper.myLooper() != Looper.getMainLooper()`) until other same-process activities reach `Stage.DESTROYED` (internal to SceneCore's `XrSceneSessionExtensions.kt`, aosp/4449747) |
| `GltfModelEntity.loadNodesBeforeTeardown()` | `@MainThread` helper eagerly accessing `nodes` and asserting non-empty (`b/584771482`, aosp/4449747) |
| `SurfaceEntity.renderSolidColorFrame(color, dimensions)` | Thread-safe helper drawing a solid-color frame onto the entity surface (primes colliders and visuals) |
| `MAIN_PANEL_NODE_NAME` | `"MainPanelAndTaskWindowLeashNode"` constant in `androidx.xr.scenecore.integration.tests` (`XrSceneSessionExtensions.kt`) |

(`XrSessionScope.scene`, `manage(entity)`, `runTestWithSession`, and
`requestFullSpaceAndAwait()` were removed in aosp/4398406 and aosp/4449747:
access `session.scene` directly.)

*   **`TestSessionUtils.kt` (`xr/scenecore`)**: `assertPose`,
    `assertQuaternion`, `assertVector3`, `GOLDEN_PATH`, `DEFAULT_EPSILON`
    (`1e-5f`), and `COMPOSED_TRANSFORM_EPSILON` (`1e-4f`) live in
    `TestSessionUtils.kt` (note `assertPose` and `assertQuaternion` normalize
    antipodal quaternions where $q \equiv -q$ when `dot < 0f`, aosp/4440340 /
    b/585230543; never compare quaternion components or call
    `Quaternion.equals`).
*   **Hoist `requestFullSpace()` into `@Before` for pure Full-Space suites**:
    when *all* `@Test` methods in a `xr/scenecore` class run in Full Space Mode
    (none test Home Space Mode or the HSM→FSM transition itself), call
    `sessionRule.requestFullSpace()` once in `@Before fun setUp()` (`@Rule`
    wraps `@Before`, so `session` is initialized and `@Before` runs on the
    instrumentation thread) instead of repeating it at the top of every `@Test`.

## 2. Explicit Rule `order` & Class-Wide `Timeout`

*   **`Rule.DEFAULT_ORDER = -1` trap**: JUnit 4 defaults any `@get:Rule` without
    `order = ...` to `-1`, which wraps **outside** `order = 0`! Whenever a class
    declares more than one `@get:Rule` (especially `Timeout`), **every
    lifecycle-sensitive `@get:Rule` MUST declare an explicit integer `order`**,
    with `Timeout` assigned the **largest `order`** (innermost).

| `order` | Rule | Why |
| :--- | :--- | :--- |
| 0 *(outermost)* | `XrScreenshotTestRule` / `FakeHeadTrackingRule` *(when both are present, `0` and `1` both precede `XrSessionRule`)* | `XrScreenshotTestRule` skips non-XR devices via `Assume` and suppresses SystemUI `TOAST_WINDOW` overlays before any activity launches; `FakeHeadTrackingRule` resets fake head pose around everything else |
| 1 | `GrantPermissionRule` (runtime permissions only) | Grants permissions before the activity launches |
| 2 | `XrSessionRule` (or `createXrComposeRule()` in `xr/compose`) | Launches the activity and creates the `Session` |
| 3 *(dedicated leak tests only)* | `XrResourceLeakRule` (`androidx.xr.testutils`, aosp/4439501) | Asserts attached CPM nodes and buffer pixels settle within budget after test teardown; MUST wrap inside `XrSessionRule` (or use `assertWithinBudget`) because `ActivityScenario.close()` leaves hidden `space-root-task-<id>` Recents entries. Never blanket-add to ordinary functional tests |
| 4 *(innermost)* | `Timeout` (`org.junit.rules.Timeout`) | Enforces a class-wide timeout around `@Before` / `@Test` / `@After` while letting outer `XrSessionRule` and `FakeHeadTrackingRule` `finally` blocks finish Activity teardown and head-pose reset cleanly on timeout |

*   **Standardize class-wide timeouts with `Timeout`**
    (`@get:Rule(order = ...) val timeout: Timeout = Timeout.seconds(30)`)
    instead of repeating `@Test(timeout = 30_000L)` across `@Test` methods
    (increase to `60`–`120` s only for multi-step head sweeps or heavy asset
    suites).

## 3. Threading (Unified 3-Bucket Model)

Block-bodied `@Test` methods run on the instrumentation thread; this table is
the single authority for where every XR test operation runs:

| Bucket | Scope & APIs | Where It Runs & Review Severity |
| :--- | :--- | :--- |
| **1. Main-Thread-Only** | • **All `@MainThread` APIs** (including `@MainThread suspend` Impress factories: `GltfModel.create`, `GltfModelEntity`, `GltfModelNode`, `GltfAnimation`, `KhronosPbrMaterial` / `KhronosUnlitMaterial` / `WaterMaterial`, `Texture`, `CubeMapTexture`, `ImageBasedLightingAsset`, `CustomMesh` / `MeshBuffer` / `MeshEntity`, `SurfaceEntity`) and Android / Compose UI (`PanelEntity` views, `setContent`, `composeTestRule.runOnUiThread` for `mutableStateOf`).<br>• **6 unannotated `androidx.xr.scenecore` paths (`TODO(b/586576069)`, repro `aosp/4447926`)**: (1) `PanelEntity.create(...)` & `size`/`sizeInPixels` relayout, (2) `SpatialEnvironment.preferredSpatialEnvironment` setter, (3) `Entity.contentDescription` setter, (4) `Entity.addComponent(MovableComponent.createAnchorable(...))`, (5) `Entity.addComponent` / `removeComponent` / `removeAllComponents` on `GltfModelEntity` / `MeshEntity` / `SurfaceEntity` *(throws misleading `IllegalArgumentException: Node is not valid.` from `thread_local` Impress `NodeAttachmentManager`)*, (6) `BoundsComponent.addBoundsUpdateListener` on `GltfModelEntity` *(same `Node is not valid.`)*. | Inside `sessionRule.onMainThread { ... }` (`composeTestRule.runOnUiThread` for `mutableStateOf`). Missing it off main thread → **🔴 Major**. |
| **2. Thread-Agnostic Synchronous** | • Pure CPM `Node` / `NodeTransaction` calls (`Entity.create`, `parent`, `setPose`, `setScale`, `setAlpha`, `setEnabled`, `ActivitySpace`, `PerceptionSpace`, `AnchorSpace.create`, `ActivityPanelEntity.create`, `preferredPassthroughOpacity`, capability getters).<br>• ARCore synchronous calls: `Session.configure`, `ArDevice` / `Trackable` `.state.value` reads, and synchronous `androidx.xr.arcore.hitTest(session, ray)`. | Default in `@Test` body (instrumentation thread). Coalescing adjacent CPM setup calls inside an `onMainThread` block that already sets up Views/Impress is valid (do **not** flag as Nit). Wrapping pure `assertThat` assertions in `onMainThread` → **🟡 Nit**. |
| **3. Instrumentation-Thread-Only *(NEVER on Main)*** | • **3A. Synchronous blocking / polling helpers**: `requestFullSpace()`, `requestHomeSpace()`, `waitForSpatialEnvironmentSettled()`, `sessionRule.finishActivitiesOtherThan(...)` (aosp/4449747; pre-aosp/4449747 `TestSessionUtils.finishActivitiesOtherThan` ran on main), `waitUntil` / `waitUntilFoundOrNull`, `SpatialSceneHelper.kt` (`waitForSpatialScene`, `captureSpatialScene`, `waitForSettledSpatialTask`, `captureSceneToBitmap`), `performSpatialInteraction`, `performSpatialClickOn2dNode` (`aosp/4447937`), `resetSpatialInteraction()`, `performHeadMovement`, `captureToBitmap()`, `takeScreenshot()`, `waitForIdleSync()`, `CountDownLatch.await()`, asset byte reads, bitmap pixel work (`Bitmap.crop`, `Bitmap.trimUniformBackground`), and **`scenario.onActivity { runBlocking { ... } }` (`ArCoreTestUtils.runWithActivity`)**.<br>• **3B. Non-`@MainThread` `suspend` IPC / perception / network APIs**: `ScenePose.hitTest`, `Anchor.persist()`, `Geospatial.checkVpsAvailability()`, `Geospatial.createAnchorOnSurface()`. | Directly in `@Test` body (instrumentation thread), `@Before`, or `@After`. Never inside `onMainThread`, never in `withContext`. Putting **3A** or `onActivity { runBlocking }` on main thread → **🔴 Blocker**. Run **3B** in `@Test` body via `runBlocking { withTimeout(TIMEOUT) { ... } }` (inside `waitUntil` when retrying). |

*   Keep `onMainThread` blocks to one block per setup step, return values out
    (`val model = sessionRule.onMainThread { GltfModel.create(session, ...) }`),
    never nest `onMainThread`, and write block-bodied `@Test` methods (never
    `= sessionRule.onMainThread { ... }`).
*   **Never put `assertThat` inside `waitUntil`**: `WaitUtils.kt` does not catch
    `AssertionError` (`aosp/4424579`), so an assertion inside the lambda aborts
    the test on the first poll instead of retrying. Return a pure `Boolean`, and
    wrap only `@MainThread` getters in `onMainThread` when needed.
*   **Awaiting a listener callback** (only when the callback itself is under
    test): register the listener, count down a fresh `CountDownLatch(1)` per
    event, record events in `CopyOnWriteArrayList`, and call `latch.await(...)`
    in the test body.

## 4. Activity-Scoped Teardown, 5 Manual Cleanups & SceneCore Pitfalls

*   **Default**: `ActivityScenarioRule` finishes the host `Activity` after each
    test, tearing down `Session`, SceneCore entities, Impress assets,
    passthrough, environment, and main-panel state. Do **not** call removed
    `manage` / `onCleanup` (`aosp/4433874`), deprecated `entity.dispose()`, or
    boilerplate end-of-test entity/asset cleanup.
*   **Five required manual cleanups**:
    1.  **Raw `performRayAction` (`SpatialInteractionHelper`)**: call
        `resetSpatialInteraction()` in `@After` on the instrumentation thread
        when calling low-level `performRayAction` directly
        (`performSpatialInteraction { ... }` already calls
        `resetSpatialInteraction()` in `SpatialInteractionScopeImpl.close()`).
    2.  **`ActivityPanelEntity` / `SpatialActivityPanel` child `Activity`**:
        wrap in `try/finally` and finish same-process child activities before
        host teardown (`b/584286729`, `b/584288042`; in SceneCore,
        `XrSceneSessionExtensions.kt` provides internal
        `sessionRule.finishActivitiesOtherThan()` on the instrumentation thread
        per aosp/4449747; in Compose `SpatialActivityPanel`, await
        `onActivityDestroyed` before panel removal).
    3.  **Polling / intermediate / asset bitmaps & external OS resources**:
        `recycle()` every polling-loop screenshot (`pollScreenshot`),
        intermediate `BitmapUtils` copy (`!== source`; or pass
        `recycleSource = true` on `Bitmap.crop` /
        `Bitmap.trimUniformBackground`), and asset-decoded
        `AugmentedImageDatabase` bitmap (`aosp/4381191`) in `finally` /
        `@After`; close `Surface`, `SurfaceTexture`, `MediaPlayer`, and
        `ExoPlayer` (no boilerplate `recycle()` needed on a single end-of-test
        golden `captureToBitmap()` or chained `.trimUniformBackground()` /
        `.crop()`).
    4.  **Persisted ARCore anchors (`Anchor.persist`)**: call
        `Anchor.unpersist(session, uuid)` in `finally` and await removal from
        `Anchor.getPersistedAnchorUuids(session)` (persisted anchors outlive
        Session destruction; after `recreate()`, ensure a live `Session` runs
        cleanup).
    5.  **Multiple or retried active ARCore anchors**: wrap in
        `try/finally { anchor.detach() }` (`withAnchorsDetached`) so OpenXR
        simultaneous-anchor slots are freed cleanly.
*   **Additional SceneCore pitfalls**:
    *   Call `gltfEntity.loadNodesBeforeTeardown()` on the main thread after
        creation (aosp/4449747, b/584771482; pre-aosp/4449747: pre-read
        `gltfEntity.nodes`) to avoid
        `IllegalArgumentException: Illegal Capacity: -1` during teardown.
    *   `SpatialVisibility` needs no `HEAD_TRACKING` permission (edge-triggered,
        works in HSM & FSM); `PerceivedResolution` requires `HEAD_TRACKING` (in
        FSM, set `DeviceTrackingMode.SPATIAL` and poll `RenderViewpoint` until
        all 4 FOV angles are non-zero and `ArDevice` is `TRACKING`; HSM
        main-panel listener fails on emulators per b/434252357 so needs
        `PHYSICAL_DEVICE`).
    *   `PanelEntity.transformPixelCoordinatesToLocalPosition` uses top-left
        `+Y` down vs. `transformNormalizedCoordinatesToLocalPosition` center
        `+Y` up; never hardcode DPI constants (convert via `panel.size` or
        `session.scene.virtualPixelDensity`), and avoid putting unattached
        `ComposeView`s inside secondary `PanelEntity`s (lacks
        `ViewTreeLifecycleOwner` / `SavedStateRegistryOwner`).
    *   **Never delete `src/main/.../e2e/*ScenarioActivity.kt`** in
        `xr/scenecore` (b/578615105 — used by cross-process `:release-tests` for
        R8/JNI checks).

## 5. Space Mode Transition Checkpoints

After `requestFullSpace()`, updates arrive asynchronously: (1) `SPATIAL_UI`
capability fires on UI thread; (2) `ActivitySpace` origin updates after
SpaceFlinger commits the unscaled transform (`1.0 = 1m` — `requestFullSpace()`
waits up to 2 s best-effort; never hand-write an origin listener wait in HSM or
when already in FSM); (3) bounds change to `POSITIVE_INFINITY`; (4) layouts,
colliders, and visuals settle afterward.

## 6. Review Checklist

1.  `createXrSessionRule()` in new tests; no `requestFullSpace()` /
    `session.scene` or `ArCoreTestUtils.runWithActivity` in `xr/arcore`; no
    `manage`, `onCleanup`, `XrSessionScope.scene`, `runTestWithSession`,
    `entity.dispose()`, or redundant `keyEntity = mainPanelEntity`;
    `:xr:testutils` deps limited to `:xr:runtime:runtime`.
2.  Explicit `order` on all `@get:Rule`s when > 1 rule is present (`Timeout`
    innermost, largest `order`); `requestFullSpace()` hoisted into `@Before`
    when all tests in a pure-FSM SceneCore suite require it.
3.  Bucket 1 (`@MainThread` + 6 b/586576069 paths + UI) inside `onMainThread`
    (Major if missing); Bucket 3A blocking helpers &
    `onActivity { runBlocking }` off main thread (Blocker if on main); Bucket 3B
    `suspend` IPC/perception calls in `runBlocking { withTimeout(...) }` on
    instrumentation thread; no `assertThat` inside `waitUntil`.
4.  All 5 required manual cleanups present when applicable,
    `gltfEntity.loadNodesBeforeTeardown()` called on main thread (b/584771482),
    and `src/main/.../e2e/*ScenarioActivity.kt` preserved.

