# `xr/compose` Integration Testing Guide

Read this guide before creating, updating, or reviewing tests in
`xr/compose/integration-tests/xr-integration-tests`.
`:xr:compose:compose-testing` provides 3D Subspace matchers and assertions and
is allowed in `build.gradle` (never import `SubspaceTestingActivity` from
unit-test sources).

## 1. Rule Setup, Chaining `XrSessionRule` & Full Space Entry

*   **Single Compose XR rule via `createXrComposeRule(...)` or
    `createAndroidXrComposeRule<T>(...)` (`XrComposeTestRuleExtensions.kt`)**:
    use one `@get:Rule` backed directly by `XrSessionRule` (aosp/4510482) so
    `screenshotRule`, `fakeHeadTrackingRule`, `permissionRule`, `activityRule` /
    `Session`, and `timeoutRule` (default 60 s, innermost) nest in order behind
    the XR device `Assume` guard without manual `@get:Rule(order = ...)`
    annotations. Pass a custom `ComponentActivity` subclass with
    `createAndroidXrComposeRule<MyActivity>(...)`, and override `timeoutRule`
    (for example `Timeout.seconds(90)` or `null`) directly on the factory call
    rather than declaring a second `Timeout` rule. Reach wrapped rules through
    the non-null extension properties `composeTestRule.sessionRule` (`.session`,
    `.onMainThread { }`, `.captureToBitmap()`, optionally chained with
    `.trimUniformBackground()`), `composeTestRule.fakeHeadTrackingRule`, and
    `composeTestRule.screenshotRule` (the latter two throw
    `IllegalStateException` if omitted). Never declare separate `@get:Rule`
    fields for those rules alongside `composeTestRule`. Existing single-rule
    `createAndroidComposeRule<ComponentActivity>()` suites in
    `xr-integration-tests` migrate to `createXrComposeRule()` under b/596093714
    (parent b/586642859); new Compose XR tests should use
    `createXrComposeRule(...)` or `createAndroidXrComposeRule<T>(...)`:

    ```kotlin
    @get:Rule
    val composeTestRule =
        createXrComposeRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            permissionRule =
                GrantPermissionRule.grant(
                    *filterSupportedPermissions("android.permission.HEAD_TRACKING")
                ),
            screenshotRule = XrScreenshotTestRule(GOLDEN_PATH),
        )
    ```

*   **Configure `DeviceTrackingMode.SPATIAL` BEFORE `setContent`**:
    `SubspaceModifier.rotateToLookAtUser()` and
    `Subspace(follow = FollowTarget.view(...))` check
    `session.config.deviceTracking` inside `onAttach()` and silently return
    without starting tracking if it is `DISABLED`. Call
    `session.configure(Config.Builder(session.config).setDeviceTracking(DeviceTrackingMode.SPATIAL).build())`
    and enter Full Space Mode in `@Before` before calling
    `composeTestRule.setContent`.

*   **Entering Full Space Mode**:

    *   Pure Subspace layout math runs in Home Space Mode, but
        `LocalSpatialCapabilities.current.isSpatialUiEnabled` (`Orbiter`,
        `SpatialElevation`, `SpatialPopup`, `SpatialDialog`), screenshots, 3D
        input, SplitEngine rendering, and `ArDevice` require Full Space Mode.
    *   When not using `setXrScreenshotContent`, call
        `composeTestRule.requestFullSpace()` (or `requestHomeSpace()`) on the
        instrumentation thread: it bounds the request with a 5 s timeout,
        **fails** on any non-`Success` `SpaceRequestResult` (never `Assume`
        skips — `@XrDeviceTest` already filters unsupported devices), and calls
        `waitForIdle()`. Never inline
        `runBlocking { activity.requestFullSpace() }` with a hand-picked
        dispatcher. Hoist into `@Before` when every `@Test` in the class
        requires FSM.

*   **Mutate Compose state on the UI thread**: always wrap writes to
    `mutableStateOf` variables read by composition in
    `composeTestRule.runOnUiThread { ... }` (writing directly from the
    instrumentation thread races Snapshot recomposition).

## 2. `TestSubspaceUtils.kt`, `XrComposeTestRuleExtensions.kt` & Capture Boundaries

| Helper / API | Behavior & Constraints |
| :--- | :--- |
| `createXrComposeRule(...)`, `createAndroidXrComposeRule<T>(...)`, `composeTestRule.sessionRule` / `.fakeHeadTrackingRule` / `.screenshotRule` | Single `@get:Rule` backed directly by `XrSessionRule` (aosp/4510482, default 60 s innermost timeout); launches the activity and creates the `Session` through `XrSessionRule`, exposing wrapped rules via non-null extension properties. Use `sessionRule` for `session`, `onMainThread`, and uncropped `captureToBitmap()` (chain `.crop(...)` or `.trimUniformBackground(...)` when needed). |
| `composeTestRule.requestFullSpace()` / `requestHomeSpace()` | Instrumentation-thread space-mode request with a 5 s timeout; fails on non-`Success` results and calls `waitForIdle()`. |
| `composeTestRule.performSpatialClickOn2dNode(node, panelNode)` | Must run on the instrumentation thread (`aosp/4447937`): aims a 3D pointer at a 2D node's `boundsInWindow` inside `panelNode` and calls `select()` via `performSpatialInteraction` (auto-resets on close) to transfer panel focus. |
| `composeTestRule.setXrScreenshotContent(passthroughOpacity = 0f, preferredEnvironment = null, defaultIblAssetPath = STUDIO_LIGHTING_IBL_ASSET_PATH) { ... }` | Transitions to FSM, sets passthrough opacity, loads `skyboxes/studio_lighting_ibl.zip` with `geometry = null` (even 360° PBR lighting on a black void; pass `defaultIblAssetPath = null` when IBL is unwanted), hides `mainPanelEntity` via top-level `Subspace`, and restores/closes in `DisposableEffect`. |
| `composeTestRule.waitForGltfModelToLoad(modelState)` | Polls until loaded, **fails fast with the underlying exception** on `SpatialGltfModelStatus.Failed`, and awaits **18 `Choreographer` VSync frames** so SplitEngine skinning/materials flush. Never hand-write `waitUntil { !state.isLoading }`. |
| `composeTestRule.captureToBitmap(padding = 0)` / `onSubspaceNodeWithTag(tag).captureToBitmap(padding = 0)` | Projects 3D `SubspaceSemanticsInfo` bounds from the default origin head pose. **Cannot capture non-Subspace popups (`SpatialDialog`, `SpatialPopup`, outer `Orbiter`) and mis-crops after `FakeHeadTrackingRule` moves the head** — use `captureSceneToBitmap().trimUniformBackground(padding = 16)` or `sessionRule.captureToBitmap().trimUniformBackground(padding = 16)` on black-void backgrounds (or uncropped `captureSceneToBitmap()` / `sessionRule.captureToBitmap()` for full frames) instead, and assert goldens via `androidx.xr.testutils.assertAgainstGolden(composeTestRule.screenshotRule, "snake_case_id")` (default `XrSsimMatcher`). |

## 3. Dual Semantics Trees (2D vs. 3D), `semanticsEntity` & Subspace APIs

*   **Two separate semantics trees**:
    *   **3D Subspace tree**: tag composables with
        `androidx.xr.compose.subspace.semantics.testTag` and query via
        `onSubspaceNodeWithTag` / `onAllSubspaceNodesWithTag`. Note: if no
        `Subspace` root is currently composed, `assertExists()` throws
        `IllegalStateException` (only `assertDoesNotExist()` is safe without a
        root).
    *   **2D UI & spatial popups**: content inside `SpatialPanel`, plus
        **`Orbiter`, `SpatialElevation`, `SpatialPopup`, and `SpatialDialog`**
        (which live outside the 3D Subspace semantics tree), must be tagged with
        `androidx.compose.ui.platform.testTag` and queried via `onNodeWithTag`.
*   **`semanticsEntity` escape hatch**: inspect underlying SceneCore `Entity` /
    `Component` state via
    `onSubspaceNodeWithTag("tag").fetchSemanticsNode().semanticsEntity` instead
    of polling `dumpsys spf_cpm` (`captureSpatialScene()`).
*   **Outer `Orbiter` click trap (`aosp/4243402`)**: `Orbiter`s anchored outside
    panel bounds can resolve to negative X/Y window coordinates where 2D
    `performClick()` `MotionEvent` injection is dropped. Trigger clicks via
    `.performSemanticsAction(SemanticsActions.OnClick)` or 3D
    `performSpatialInteraction`.
*   **Subspace structure**: never reference non-existent `ApplicationSubspace`
    or `@Deprecated` `FollowingSubspace`; use
    `Subspace(follow = FollowTarget.view(FollowMode.soft()))` (`SoftFollowMode`
    defaults require `> 0.2` m translation or `> 24°` yaw and `200` ms start
    delay before moving; `FollowMode.tight()` is unsupported with
    `FollowTarget.view`). Top-level `Subspace` hides `mainPanelEntity` unless
    `SpatialMainPanel` is composed inside it.

## 4. Coordinate, Pixel & Density Traps

1.  **`getPositionInRoot()` / `getPosition()` return raw Compose pixels (`px`),
    not `Dp` or meters**:
    `assertPositionInRootIsEqualTo(expectedX, expectedY, expectedZ, tolerance)`
    converts to `Dp` internally, whereas `getPositionInRoot(): Vector3`
    (`SubspaceAssertions.kt`) returns raw pixels (so `100.dp` returns `150.0f`
    at `240 dpi`). Prefer `assert*IsEqualTo`, convert via
    `with(node.density) { px.toDp() }`, or read world meters via
    `semanticsEntity?.getPose(Space.ACTIVITY)`.
2.  **`MovePolicy.custom` / `ResizePolicy.custom` events are in virtual
    pixels**: `SpatialMoveEvent.pose.translation` and `SpatialResizeEvent.size`
    use `meters * virtualPixelDensity`; convert using `density` inside
    composition, and synchronize drag completion on
    `event.type == SpatialMoveEventType.End` (checking `events.isNotEmpty()`
    passes prematurely on `Start`).
3.  **Fractional density (`240 dpi` = `1.5x`) `roundToPx()` rounding &
    `SpatialGltfModel` child scaling (`aosp/4439860`)**: at `1.5x`, layout
    `roundToPx()` adds up to `0.67.dp` positional offset and `~0.29°` curved row
    tangent variance (exceeding the default `0.5.dp` / `0.01°` tolerances). Pass
    `tolerance = 1.dp` (or `0.5f` degrees) on density-rounded layouts.
    `SpatialGltfModel` scale tracks `LocalDensity`, compounding with any child
    `SpatialPanel`'s `Dp` dimensions.

## 5. Video Goldens & Multi-Panel Back Routing

*   **Deterministic video golden recipe (`aosp/4433191`)**: render video into
    `AndroidExternalSurface` with `ExoPlayer`, wait for `onRenderedFirstFrame`,
    call `pause()` and **`seekTo(0L)` on the UI thread**, and await
    `Player.STATE_READY` before `captureToBitmap()` (calling `pause()` without
    seeking stops at arbitrary frames on slow devices). Release `ExoPlayer` when
    the surface is destroyed / disposed. (`animate*AsState` uses `mainClock`,
    which auto-advances by default; `SubspaceModifier.alpha(0f)` remains in the
    semantics tree.)
*   **Multi-panel focus & system Back (`aosp/4434253`)**: never test cross-panel
    Back routing with `activity.onBackPressedDispatcher.onBackPressed()` (it
    bypasses multi-window focus). Transfer focus with
    `composeTestRule.performSpatialClickOn2dNode(node, panelNode)` (3D
    `pointAt(boundsInWindow)` + `select()`), confirm the target received focus,
    and dispatch
    `uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)`.
    Before tearing down a `SpatialActivityPanel`, await the embedded Activity's
    `onActivityDestroyed` callback rather than checking `isFinishing`.

## 6. Canonical Template (`LookAtHeadTest` with a Single Compose XR Rule)

```kotlin
@OptIn(ExperimentalRotateToLookAtUserApi::class)
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest // Defaults to SPATIAL_API_V2+.
class LookAtHeadTest {

    // Single rule backed directly by XrSessionRule (includes default 60 s innermost Timeout).
    @get:Rule
    val composeTestRule =
        createXrComposeRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            permissionRule =
                GrantPermissionRule.grant(
                    *filterSupportedPermissions("android.permission.HEAD_TRACKING")
                ),
        )

    @Before
    fun setUp() {
        // Configure SPATIAL device tracking BEFORE setContent so rotateToLookAtUser() attaches active tracking.
        val session = composeTestRule.sessionRule.session
        val configResult =
            session.configure(
                Config.Builder(session.config)
                    .setDeviceTracking(DeviceTrackingMode.SPATIAL)
                    .build()
            )
        check(configResult is SessionConfigureSuccess)
        composeTestRule.requestFullSpace() // Fails on non-Success; waits for idle.
    }

    @Test
    fun spatialPanel_withOffset_positionsNodeInDp() {
        composeTestRule.setContent { LookAtPanelContent() }

        composeTestRule
            .onSubspaceNodeWithTag(TAG_PANEL)
            .assertExists()
            .assertPositionInRootIsEqualTo(OFFSET_X, OFFSET_Y, OFFSET_Z, tolerance = 1.dp)
    }

    @Test
    // Drive head pose on instrumentation thread (never inside onMainThread / runOnUiThread).
    fun rotateToLookAtUser_whenHeadMoves_rotatesPanelTowardUser() {
        composeTestRule.setContent { LookAtPanelContent() }

        composeTestRule.fakeHeadTrackingRule.performHeadMovement {
            moveHeadTo(HEAD_TARGET_POSITION)
        }

        composeTestRule.waitUntil(
            conditionDescription = "panel faces updated head pose",
            timeoutMillis = 5_000L,
        ) {
            val entity =
                composeTestRule.onSubspaceNodeWithTag(TAG_PANEL).fetchSemanticsNode().semanticsEntity
            entity != null && entity.getPose(Space.ACTIVITY).rotation != Quaternion.Identity
        }
    }

    @Composable
    private fun LookAtPanelContent() {
        Subspace {
            SpatialPanel(
                modifier =
                    SubspaceModifier.width(200.dp)
                        .height(150.dp)
                        .offset(x = OFFSET_X, y = OFFSET_Y, z = OFFSET_Z)
                        .rotateToLookAtUser()
                        .testTag(TAG_PANEL)
            ) {}
        }
    }

    private companion object {
        const val TAG_PANEL = "look_at_panel"
        val OFFSET_X = 100.dp
        val OFFSET_Y = 0.dp
        val OFFSET_Z = (-200).dp
        val HEAD_TARGET_POSITION = Vector3(0.5f, 0f, 0f)
    }
}
```

## 7. Review Checklist

1.  Single `@get:Rule` via `createXrComposeRule(...)` or
    `createAndroidXrComposeRule<T>(...)` (backed directly by `XrSessionRule`, no
    separate `@get:Rule` fields, manual `order` values, or duplicate `Timeout`
    rule); `DeviceTrackingMode.SPATIAL` and FSM enabled in `@Before` before
    `setContent` for head-following tests.
2.  FSM entered via `composeTestRule.requestFullSpace()` (flag inline
    `runBlocking { activity.requestFullSpace() }`, ignored `SpaceRequestResult`,
    or `Assume` on `Unsupported`); 2D focus clicks via
    `performSpatialClickOn2dNode`; `mutableStateOf` writes run in
    `composeTestRule.runOnUiThread`.
3.  `setXrScreenshotContent`, `waitForGltfModelToLoad`, and dedicated
    `*ScreenshotTest.kt` files used appropriately; popups/head-moved captures
    use `captureSceneToBitmap().trimUniformBackground(padding = 16)` /
    `sessionRule.captureToBitmap().trimUniformBackground(padding = 16)` (or
    uncropped `captureSceneToBitmap()` / `sessionRule.captureToBitmap()`) with
    `androidx.xr.testutils.assertAgainstGolden`; video captures seek to `0L` and
    await `Player.STATE_READY`.
4.  3D nodes use `subspace.semantics.testTag` + `onSubspaceNodeWithTag`; 2D UI,
    `Orbiter`, `SpatialDialog`, `SpatialPopup`, and `SpatialElevation` use
    `ui.platform.testTag` + `onNodeWithTag` (outer `Orbiter` clicks via
    `SemanticsActions.OnClick` or 3D raycast); no `ApplicationSubspace` or
    `FollowingSubspace`.
5.  No raw-pixel comparisons (`getPositionInRoot()` vs `Dp`), `Start`-triggered
    `events.isNotEmpty()`, missing `tolerance = 1.dp` on density-rounded layout
    assertions, or `onBackPressedDispatcher` shortcuts on multi-panel focus.

