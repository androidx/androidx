# `XrSessionRule` Guide (Lifecycle, Threading & Teardown)

Read this guide before writing or reviewing a test that uses `XrSessionRule`
(every new `xr/scenecore` test, `xr/arcore` tests needing a `Session`, and
`xr/compose` tests using `createXrComposeRule()`).

## 1. What the Rule Does

*   **Declaration**: `@get:Rule val sessionRule = createXrSessionRule(...)`
    (`androidx.xr.testutils`). For a custom activity or launch intent, use
    `createAndroidXrSessionRule<A>(...)`,
    `createAndroidXrSessionRule(A::class.java, ...)`, or
    `createAndroidXrSessionRule(ActivityScenarioRule(intent), ...)`. Every
    factory (and the public `XrSessionRule` constructor, where optional rule
    parameters precede the trailing `activityProvider` lambda without
    `@JvmOverloads`) accepts optional `fakeHeadTrackingRule`, `permissionRule`,
    `screenshotRule`, and `timeoutRule` (default
    `Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS)`, 60 s).
    `XrTestRuleSet` was folded into `XrSessionRule` and removed in aosp/4510482;
    do not reference it.
*   **Accessing wrapped rules**: `XrSessionRule` exposes nullable
    `fakeHeadTrackingRule`, `permissionRule`, `screenshotRule`, and
    `timeoutRule` properties. Register only `sessionRule` with `@get:Rule`
    (annotating a wrapped rule runs it twice), and read wrapped rules through a
    private `checkNotNull(...)` getter when calling them in tests:

    ```kotlin
    @get:Rule
    val sessionRule = createXrSessionRule(screenshotRule = XrScreenshotTestRule(GOLDEN_PATH))

    private val screenshotRule: XrScreenshotTestRule
        get() = checkNotNull(sessionRule.screenshotRule)
    ```

    In `xr/compose`, use a single
    `@get:Rule val composeTestRule = createXrComposeRule(...)` (or
    `createAndroidXrComposeRule<T>(...)`), backed directly by `XrSessionRule` so
    only one Activity launches. Read wrapped rules via the non-null extension
    properties `composeTestRule.sessionRule`, `.fakeHeadTrackingRule`, and
    `.screenshotRule`.
*   **Per test**: verifies evaluation runs off the main thread, skips non-XR
    devices via `Assume.assumeTrue` before running any wrapped rule (even
    without `screenshotRule`), rejects concurrent or nested evaluation, and runs
    the bundled `RuleChain` (§2). It launches the activity (Home Space Mode by
    default), creates the `Session` on `Dispatchers.Main.immediate`
    (`Scene.initialize()` already sets `keyEntity = mainPanelEntity`), runs the
    test body on the **instrumentation thread**, and lets `ActivityScenarioRule`
    finish the `Activity` after each test (`ON_DESTROY` tears down `Session`,
    SceneCore entities, Impress assets, passthrough, and environment state).
    Note: `manage(...)`, `onCleanup(...)`, `CleanupException`, `cleanupTimeout`,
    and `tearDown()` were removed from `XrSessionRule` / `XrSessionScope`
    (`aosp/4433874`).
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

## 2. Bundled Rule Ordering & Class-Wide `Timeout`

Across `xr/scenecore`, `xr/arcore`, and `xr/compose`, `XrSessionRule`
(aosp/4510482) nests non-null rules in one `RuleChain` behind its XR device
`Assume` guard, outermost to innermost (setup runs top-down and teardown unwinds
bottom-up):

| Nesting | Rule / Parameter | Why |
| :--- | :--- | :--- |
| 1 *(outermost)* | `screenshotRule` (`XrScreenshotTestRule? = null`) | Suppresses SystemUI `TOAST_WINDOW` overlays across the full activity lifecycle |
| 2 | `fakeHeadTrackingRule` (`FakeHeadTrackingRule? = null`) | Fails fast before launch with `IllegalStateException` if disabled; resets head pose to `Pose.Identity` before launch and after teardown |
| 3 | `permissionRule` (`GrantPermissionRule? = null`) | Grants runtime permissions before activity launch and `Session` creation |
| 4 | `activityRule` + XR `Session` lifecycle | Launches the activity and creates `Session`; clears session state and destroys the activity before outer rules restore device state |
| 5 *(innermost)* | `timeoutRule` (`Timeout? = Timeout.seconds(60)`) | Wraps `@Before`, `@Test`, and `@After` (`DEFAULT_TIMEOUT_SECONDS = 60L`) so outer rules finish teardown cleanly on timeout |

*   **Configure timeouts via `timeoutRule` (never stack a second `Timeout`)**:
    rely on the default 60 s `timeoutRule`, or pass
    `timeoutRule = Timeout.seconds(...)` (for example, `30` to keep a tighter 30
    s budget, `120` for multi-step head sweeps or heavy asset suites, or `null`
    to disable) instead of repeating `@Test(timeout = 30_000L)` or declaring a
    separate `@get:Rule val timeout: Timeout`. Stacking a separate
    `Timeout.seconds(120)` leaves the bundled 60 s `timeoutRule` active and
    still cuts the test off at 60 s. Stacking a separate `Timeout.seconds(30)`
    duplicates `Timeout`, and omitting `order` can wrap it *outside*
    `sessionRule` (always outside `order = 0`).
*   **Unbundled inner rules (`RuleChain` + `timeoutRule = null`)**: when a rule
    must run inside `XrSessionRule`'s activity and `Session` lifecycle and
    outside the timeout window, pass `timeoutRule = null` on a private
    `sessionRule` and expose one `@get:Rule val ruleChain: RuleChain`. Use this
    for dedicated `XrResourceLeakRule` tests (`androidx.xr.testutils`,
    aosp/4439501; never blanket-add to ordinary functional tests, and keep it
    inside `XrSessionRule` or use `assertWithinBudget` because
    `ActivityScenario.close()` leaves hidden `space-root-task-<id>` Recents
    entries) or custom teardown such as
    `sessionRule.finishActivitiesOtherThan()` (b/584286729):

    ```kotlin
    private val sessionRule = createXrSessionRule(timeoutRule = null)

    @get:Rule
    val ruleChain: RuleChain =
        RuleChain.outerRule(sessionRule)
            .around(innerRule)
            .around(Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS))
    ```

*   **`Rule.DEFAULT_ORDER = -1` trap (remaining multi-rule classes)**: JUnit 4
    defaults any `@get:Rule` without `order = ...` to `-1`, which wraps
    **outside** `order = 0`. On manual `ActivityScenario` tests or
    pre-aosp/4510482 checkouts where more than one `@get:Rule` remains, prefer a
    single `RuleChain` or set an explicit integer `order` on **every**
    `@get:Rule` with `Timeout` assigned the largest `order` (innermost). Legacy
    multi-rule suites migrate under b/586642859 (SceneCore b/596056073, Compose
    b/596093714, ARCore b/596094488).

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

1.  Single `createXrSessionRule(...)` / `createAndroidXrSessionRule<T>(...)` (or
    `createXrComposeRule(...)` in `xr/compose`) in new tests; no removed
    `XrTestRuleSet` (aosp/4510482), `manage`, `onCleanup`,
    `XrSessionScope.scene`, `runTestWithSession`, `entity.dispose()`, or
    redundant `keyEntity = mainPanelEntity`; no `requestFullSpace()` /
    `session.scene` or `ArCoreTestUtils.runWithActivity` in `xr/arcore`;
    `:xr:testutils` deps limited to `:xr:runtime:runtime`.
2.  Optional rules and custom timeouts passed into `createXrSessionRule(...)` /
    `createXrComposeRule(...)` (no separate `@get:Rule` for wrapped rules, no
    duplicate `Timeout`, and no repeated `@Test(timeout = ...)`); unbundled
    inner rules wrapped via `RuleChain` with `timeoutRule = null` (or explicit
    `order` on every `@get:Rule` with `Timeout` innermost when `> 1` rule
    remains); `requestFullSpace()` hoisted into `@Before` when all tests in a
    pure-FSM SceneCore suite require it.
3.  Bucket 1 (`@MainThread` + 6 b/586576069 paths + UI) inside `onMainThread`
    (Major if missing); Bucket 3A blocking helpers &
    `onActivity { runBlocking }` off main thread (Blocker if on main); Bucket 3B
    `suspend` IPC/perception calls in `runBlocking { withTimeout(...) }` on
    instrumentation thread; no `assertThat` inside `waitUntil`.
4.  All 5 required manual cleanups present when applicable,
    `gltfEntity.loadNodesBeforeTeardown()` called on main thread (b/584771482),
    and `src/main/.../e2e/*ScenarioActivity.kt` preserved.

