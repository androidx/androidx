# Code Review Workflow & 7-Point Rubric (`xr-integration-tests`)

Read this guide whenever the user asks to **review** an existing test file,
uncommitted diff, or commit/CL in `xr-integration-tests` (or `:xr:testutils`).
Also load any tool guide from `SKILL.md` whose layer or module is touched by the
diff (`xr_session_rule.md`, `xr_arcore_testing.md`, `xr_compose_testing.md`,
`spatial_scene_helper.md`, `spatial_interaction_helper.md`,
`screenshot_sampling.md`, `head_movement_helper.md`,
`device_filter_annotations.md`, `test_dependency_policy.md`).

## 1. Inspect Context Without Prompting

*   Read the target test file(s), inspect `git log -n 3 -p -- <file>` or
    `git diff` when helpful to understand author intent, and read shared module
    utilities (`XrSceneSessionExtensions.kt`, `TestSessionUtils.kt`,
    `PerceptionTestUtils.kt`, `ArCoreTestUtils.kt`, `TestSubspaceUtils.kt`) to
    spot duplicated or legacy helpers.
*   Do **not** call `ask_question` for test scenario intake during a review.

## 2. Audit Against the 7-Point `xr-integration-tests` Review Rubric

1.  **Annotations, Spatial API Version Filtering & No Manual `Assume` Rules
    (`SKILL.md` Step 4.1; `device_filter_annotations.md`,
    `xr_arcore_testing.md`)**:
    *   Verify `@XrDeviceTest` is on the class or every `@Test` method;
        `PHYSICAL_DEVICE` only when hardware sensors or emulator-blocked checks
        (e.g., HSM `PerceivedResolution`, b/434252357) require it.
    *   Because `@XrDeviceTest` defaults to `SPATIAL_API_V2` (`aosp/4439920`)
        and `findAnnotation` resolves method then class independently
        (`aosp/4435915`), flag redundant `@RequiresSpatialApi(SPATIAL_API_V2)`
        (valid only when overriding a class-level `V4`), flag
        `@RequiresSpatialApi(SPATIAL_API_V4)` on V2/V1 tests (`PanelEntity`,
        interaction, `GltfModel`/IBL, static `CustomMesh`, CPM), and flag
        class-level `V4` on classes mixing V2/V4 tests.
    *   **Flag manual `Assume` calls** for XR device presence
        (`FEATURE_XR_API_SPATIAL`, `hasXrSpatialFeature`), API versions,
        emulator vs. physical checks, Full Space `SpatialCapability` flags
        (`SPATIAL_UI`, `EMBED_ACTIVITY`, `APP_ENVIRONMENT`,
        `PASSTHROUGH_CONTROL`), `Session` create/configure results, CPM
        availability, `xr/arcore` Layer A contracts, or core tracking startup
        (`ArDevice` `TRACKING`, `Anchor.create`, `PlaneTrackingMode`,
        `assumeTrue("Spatial device tracking unsupported...", false)`). Allow
        only the 3 narrow `xr/arcore` exceptions: `XrDevice.is*Supported`
        queries, single-feature `UnsupportedOperationException` conversion on
        the 3 unqueried features (`FaceTrackingMode`, `AugmentedObjectCategory`,
        `QrCodeTrackingMode`), and bounded `waitUntilFoundOrNull` stimulus
        timeouts with `TODO(b/<id>)` (still fail on `ERROR_*` or undecodable
        detected QR codes).
2.  **Session Lifecycle, Bundled Rules, `Timeout`, Module Boundaries & KDoc
    (`SKILL.md` Step 3, 4.2, 4.7; `xr_session_rule.md`, `xr_arcore_testing.md`,
    `xr_compose_testing.md`)**:
    *   Flag removed `manage` / `onCleanup` / `XrSessionScope.scene`, legacy
        `runTestWithSession` / `requestFullSpaceAndAwait()` (deleted in
        aosp/4449747), duplicate session or origin-wait wrappers,
        SceneCore/Compose/ARCore references in `:xr:testutils`, redundant
        `keyEntity = mainPanelEntity` in `@Before`, or class-level resource
        fields.
    *   Flag blanket use of `XrResourceLeakRule` (aosp/4439501) on ordinary
        functional tests (dedicated leak regression tests only) and flag
        `XrResourceLeakRule` wrapping outside `XrSessionRule` (nest inside
        `XrSessionRule` via `RuleChain` with `timeoutRule = null` and `Timeout`
        innermost, or use `assertWithinBudget`, due to hidden Recents entries
        after `ActivityScenario.close()`).
    *   In `xr/arcore`: flag `requestFullSpace()`, `session.scene`, legacy
        `ArCoreTestUtils.runWithActivity` / `initSessionAndRunTest`, and **flag
        applying `xr-device-tests.gradle` or defaulting to
        `FakeHeadTrackingRule`** in `xr/arcore/.../build.gradle` (b/575892124).
        Keep `src/main/.../e2e/*ScenarioActivity.kt` in `xr/scenecore` intact
        (`b/578615105`).
    *   **Single-rule bundling & class-wide `Timeout` (aosp/4510482)**: across
        `xr/scenecore`, `xr/arcore`, and `xr/compose`, expect a single
        `createXrSessionRule(...)` / `createAndroidXrSessionRule<T>(...)` or
        `createXrComposeRule(...)` / `createAndroidXrComposeRule<T>(...)`
        (backed directly by `XrSessionRule`, default 60 s innermost
        `timeoutRule`). Flag removed `XrTestRuleSet` (aosp/4510482) and separate
        `XrScreenshotTestRule`, `FakeHeadTrackingRule`, `GrantPermissionRule`,
        or duplicate `Timeout` `@get:Rule` fields (plus a separate
        `XrSessionRule` in `xr/compose`); note that a separate
        `Timeout.seconds(120)` is still cut off by the default 60 s
        `timeoutRule`. Flag repeated `@Test(timeout = ...)` methods and
        recommend relying on the default 60 s `timeoutRule` or passing
        `timeoutRule = Timeout.seconds(...)` (for example, `Timeout.seconds(30)`
        to preserve a 30 s budget) instead of adding a separate `Timeout`
        `@get:Rule`. When `> 1` `@get:Rule` exists (including
        `XrScreenshotTestRule` placed after `XrSessionRule` / `composeTestRule`,
        manual `ActivityScenario` tests, or pre-aosp/4510482 checkouts), flag
        misordered rules and, when `order` is omitted, the
        `Rule.DEFAULT_ORDER = -1` trap (wrapping an unordered `Timeout` outside
        `order = 0` `sessionRule`, risking incomplete teardown); recommend
        folding into `XrSessionRule` / `createXrComposeRule` (or `RuleChain`
        with `timeoutRule = null` for unbundled inner rules, or explicit `order`
        with `Timeout` innermost when `XrSessionRule` is not used). In
        `xr/compose`, also flag omitting `DeviceTrackingMode.SPATIAL` in
        `@Before` before `setContent` for head-following tests.
    *   **Hoist `requestFullSpace()` into `@Before`** for multi-test pure-FSM
        suites (except Compose `*ScreenshotTest.kt`, where
        `setXrScreenshotContent` enters FSM).
    *   🟡 Nit (new/modified helper KDoc only — never ask for KDoc on `@Test`
        methods or test classes): `@param` / `@return` must start **lowercase**
        as a **single sentence fragment** with no trailing period
        ([Android API guidelines](https://source.android.com/docs/setup/contribute/api-guidelines#docs-param-return));
        **always recommend moving multi-sentence / extra details from `@param` /
        `@return` tags into the KDoc body**.
3.  **Threading, `StateFlow` Conflation & Sleeps (`SKILL.md` Step 3.4, 4.5;
    `xr_session_rule.md`, `xr_arcore_testing.md`)**:
    *   **🔴 Blocker**: any Bucket 3A blocking/polling helper (`waitUntil`,
        `waitUntilFoundOrNull`, `requestFullSpace()`,
        `waitForSpatialEnvironmentSettled()`,
        `sessionRule.finishActivitiesOtherThan(...)` per aosp/4449747,
        `waitForSpatialScene`, `performSpatialInteraction`,
        `performSpatialClickOn2dNode`, `performHeadMovement`,
        `captureToBitmap()`, `captureSceneToBitmap()`, `takeScreenshot()`,
        `waitForIdleSync()`, `CountDownLatch.await()`), `Thread.sleep`, or
        `scenario.onActivity { runBlocking { ... } }`
        (`ArCoreTestUtils.runWithActivity`) on the main thread (only
        pre-aosp/4449747 `TestSessionUtils.finishActivitiesOtherThan` ran on
        main); `assertThat` inside `waitUntil`; `withContext` or bespoke
        `suspend` polling helpers in test bodies; expression-bodied `@Test`s; or
        `*.subscribe(session).first { list -> list.any { ... } }` (`Any.equals`
        conflation hang) and stationary `anchor.state.drop(1).first()`.
    *   **🔴 Major**: Bucket 1 `@MainThread` APIs, any of the **6 unannotated
        b/586576069 paths** (`PanelEntity.create`/relayout,
        `preferredSpatialEnvironment` setter, `Entity.contentDescription`,
        `addComponent(MovableComponent.createAnchorable(...))`, 3D-entity
        `addComponent`/`removeComponent`/`removeAllComponents`,
        `BoundsComponent.addBoundsUpdateListener`), or Compose `mutableStateOf`
        writes off the main thread. (Keep Bucket 3B `ScenePose.hitTest`,
        `Anchor.persist()`, `Geospatial.*` in `runBlocking { withTimeout(...) }`
        on the instrumentation thread.)
    *   **🟡 Nit**: `onMainThread` containing **only** pure assertions (such as
        `assertThat`) with no View/Impress/CPM setup. Coalescing adjacent Bucket
        2 CPM calls into an `onMainThread` block already needed for
        Views/Impress is valid and **not** a Nit.
    *   Flag `Thread.sleep` / `SystemClock.sleep` / `delay` as sync or in
        polling loops: **always explicitly recommend building any polling loop
        (such as `pollScreenshot`) on `waitUntil`** (even when also suggesting a
        golden screenshot check), and recommend
        `waitForSpatialEnvironmentSettled()` or listener latches for
        environment/event waits (only anchored No-op settle windows may
        fixed-wait).
4.  **Space Mode, CPM Assertions, Compose Units & Tool Pitfalls (`SKILL.md` Step
    4.2, 4.5; Tool Guides)**:
    *   FSM precedes spatial capability assertions, injected input, and spatial
        screenshots; Compose uses `composeTestRule.requestFullSpace()` (flag
        inline `runBlocking { activity.requestFullSpace() }`, ignored
        `SpaceRequestResult`, or `Assume` on `Unsupported`).
    *   Flag `SpatialSceneHelper.*` Java-facade calls / object imports and
        non-existent `import androidx.xr.testutils.MAIN_PANEL_NODE_NAME`; use
        `SnapshotXrScene` / `SnapshotXrSpace` (`SpatialScene` / `SpatialNode` on
        pre-`aosp/4438422` checkouts).
    *   Flag new/modified CPM assertions replaceable by SceneCore `API & State`,
        Compose `onSubspaceNodeWithTag` / `semanticsEntity` / `MovePolicy` /
        `ResizePolicy`, or `Visual` checks, and flag raw `dumpsys`, single
        snapshots, `~1 mm` tolerances (b/578692523), `SnapshotXrScene.headPose`,
        or copied environment-geometry CPM checks. Accept justified last-resort
        checks (`isMovable` with exact predicate, wait, justification comment).
    *   Check module pitfalls: Compose `getPositionInRoot()` raw-px vs `Dp`,
        `SpatialMoveEvent` virtual-px & `SpatialMoveEventType.End`,
        `tolerance = 1.dp` for fractional density, outer `Orbiter`
        `SemanticsActions.OnClick`, no `ApplicationSubspace` /
        `FollowingSubspace`, multi-panel `GLOBAL_ACTION_BACK` +
        `onActivityDestroyed`; `ScenePose.hitTest` colliders & quirks (open
        b/476249571, b/584956584; b/584953104 fixed in aosp/4449505; b/584958031
        client `SecurityException` and empty-filter miss mitigated in
        aosp/4449525); `PointerCaptureComponent` hover prerequisite & no
        `Source.CONTROLLER` assert; `SpatialVisibility` (no `HEAD_TRACKING`) vs.
        `PerceivedResolution` (`HEAD_TRACKING` + non-zero FOV poll). Flag
        `TODO(Future-*)` and asserting KDoc-contradicting bugs instead of
        `@Ignore("b/<id>: ...")`.
5.  **Teardown & the 5 Required Manual Cleanups (`SKILL.md` Step 4.4;
    `xr_session_rule.md`, `xr_arcore_testing.md`)**:
    *   Flag deprecated `entity.dispose()`, removed `manage` / `onCleanup`, and
        missing cleanups: (1) `@After { resetSpatialInteraction() }` when
        calling raw `performRayAction` directly (do not demand manual `@After`
        reset for `performSpatialInteraction { ... }` or
        `performSpatialClickOn2dNode`, which auto-reset on scope close), (2)
        `ActivityPanelEntity` / `SpatialActivityPanel` child `Activity` finish
        (`sessionRule.finishActivitiesOtherThan(activity)` on instrumentation
        thread per aosp/4449747) + `onActivityDestroyed`, (3) unrecycled loop /
        intermediate / `AugmentedImageDatabase` bitmaps and unclosed `Surface` /
        `SurfaceTexture` / `MediaPlayer` / `ExoPlayer`, (4) missing
        `Anchor.unpersist` + UUID removal wait, (5) missing `Anchor.detach()` in
        `try/finally`. Require calling `gltfEntity.loadNodesBeforeTeardown()` on
        main thread (`b/584771482`; pre-aosp/4449747: `.nodes`) and never demand
        boilerplate entity cleanup or `recycle()` on a single golden
        `captureToBitmap()` (or chained `.trimUniformBackground()` / `.crop()`).
6.  **Prebuilt Assets, Floating-Point Math, Permissions & No Fake Testing
    Modules (`SKILL.md` Step 4.3, 4.6; `test_dependency_policy.md`)**:
    *   No `/sdcard/` paths; assets exist in `prebuilts/androidx/xr/assets`.
    *   Reuse `assertPose` / `assertQuaternion` / `assertVector3`
        (`DEFAULT_EPSILON`, `COMPOSED_TRANSFORM_EPSILON`, antipodal $q \equiv
        -q$) or Compose semantic assertions (`tolerance = 1.dp` when
        density-rounded); no exact `==`, hardcoded DPI constants, or
        tautological `Quaternion` norm assertions (check norms only on raw
        `FloatBuffer`s); `Depth` confidence masked with `and 0xFF` &
        pixel-count > 0 readiness; minimal ARCore permissions & no
        `SessionConfigurePermissionsNotGranted` / `revokeRuntimePermission`.
    *   Flag deps on `:xr:runtime:runtime-testing`,
        `:xr:scenecore:scenecore-testing`, `:xr:arcore:arcore-testing`,
        `androidx.xr.runtime.testing.*`, or `SubspaceTestingActivity`
        (`:xr:compose:compose-testing` is allowed).
7.  **Verification Coverage, Dedicated `*ScreenshotTest.kt` & Capture Pitfalls
    (`SKILL.md` Step 1.2, Step 2, Step 6; `screenshot_sampling.md`,
    `xr_compose_testing.md`)**:
    *   Verify applicable layers or explicit scope; flag golden screenshot tests
        mixed into behavioral `<Feature>Test.kt` files.
    *   Verify `androidx.xr.testutils.assertAgainstGolden(screenshotRule, ...)`
        (`XrSsimMatcher` default), readiness gates,
        `Bitmap.trimUniformBackground` (or `cropForeground` / `autoCrop = true`
        pre-`aosp/4457808`) used only on uniform black-void backgrounds (never
        visible skyboxes), Compose popups & head-moved scenes using
        `captureSceneToBitmap().trimUniformBackground(...)` /
        `sessionRule.captureToBitmap().trimUniformBackground(...)` (or uncropped
        `captureSceneToBitmap()` / `sessionRule.captureToBitmap()`), no calls to
        removed `SnapshotXrScene.crop` / `SnapshotXrScene.captureToBitmap`, and
        video frame-0 `seekTo(0L)` + `Player.STATE_READY` before capture.

## 3. Apply Google Code Review Etiquette (CL Scope vs. Pre-Existing Debt)

*   **Separate Modified Code from Pre-Existing Untouched Code**: inspect whether
    each issue was **introduced/touched by the CL** or **pre-existed in
    untouched lines**:
    *   **In-Scope for This CL**: logic directly added or modified by the author
        (new CPM assertions replaceable by public APIs, duplicate helpers, bad
        annotations/assumes/timeouts, stacked `@get:Rule`s or missing `order`,
        removed `XrTestRuleSet`, off-main-thread `b/586576069` calls,
        `onActivity { runBlocking }`, mixed golden tests).
    *   **Pre-Existing Tech Debt (Suggest Follow-up Bug/CL, Do Not Block)**:
        violations in untouched legacy code (untouched CPM state assertions in
        the same file, legacy `runTestWithSession`, untouched
        `ArCoreTestUtils.runWithActivity`, untouched legacy stacked `@get:Rule`s
        or `createAndroidComposeRule` suites pending b/596056073, b/596093714,
        and b/596094488, untouched `@Test(timeout = ...)` / `Assume` calls).
        Classify under **Pre-Existing Tech Debt** rather than blocking small fix
        CLs.
    *   **Related Recent Context (`Nit / Question`)**: frame potentially
        superseded workarounds politely.

## 4. Present Structured Review Output

*   **Author Intent & Root Cause Summary**: summarize *why* the author made the
    change and whether the underlying fix is sound.
*   **Categorized Findings**:
    *   🔴 **In-Scope Actionable Comments (For This CL)**: issues directly in the
        diff (with ready-to-paste Gerrit review comments).
    *   🟡 **Optional Questions / Nits (For This CL)**: non-blocking questions or
        minor polish.
    *   🔵 **Pre-Existing Tech Debt (Recommend Separate Follow-up Bug/CL)**:
        untouched violations in the file.
    *   🟢 **What Looks Good**: valid fixes and sound test practices.

