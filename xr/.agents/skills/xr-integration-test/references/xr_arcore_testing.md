# `xr/arcore` Integration Testing Guide

Read this guide before creating, updating, or reviewing tests in
`xr/arcore/integration-tests/xr-integration-tests`. `xr/arcore` runs directly on
OpenXR (`PerceptionRuntime`) and has no dependency on `:xr:scenecore` or
`:xr:compose`.

## 1. 4-Layer Perception Testability Matrix (PC-1)

Do not blanket-reject `xr/arcore` requests as unsupported. Partition every
perception feature into deterministic API contracts and stimulus-dependent
tracking checks:

| Layer | Stimulus Required | Representative APIs & Checks | Skill Policy |
| :--- | :--- | :--- | :--- |
| **A: Deterministic Contracts** | **None** (OpenXR runtime only; deterministic on emulators & headsets) | `DISABLED` mode `IllegalStateException` guards, parameter validation, `XrDevice.is*Supported` bidirectional match with `Session.configure` / `UnsupportedOperationException`, dynamic mode toggle & `recreate()`, `Hand.left != right`, `RenderViewpoint` stereo invariants | **Always generate & assert unconditionally** with `assertThat` / `assertFailsWith`; never skip. |
| **B: Ambient / Recorded Playback** | **Room geometry, depth, 6DoF** (CI runs recorded perception playback) | `ArDevice` / `RenderViewpoint` entering `TrackingState.TRACKING`, `Plane.subscribe` & `hitTest`, `Anchor.create` / `persist`, `Depth` valid depth pixels | Assert `ArDevice` `TRACKING` and `Anchor.create` unconditionally. Only ambient live `Plane` / `AugmentedObject` discovery may use bounded `waitUntilFoundOrNull` -> narrow `assumeTrue` + `TODO(b/<id>)`, then assert all properties via `assertThat`. |
| **C: Wearer / Prop / VPS** | **Absent from recorded playback** (hands, eyes, face, physical QR/images, outdoor VPS) | `Hand` 26 joints, `Eye` gaze, `Face` 68 blendshapes, `QrCode` payload decode, `AugmentedImage`, `Geospatial` VPS localization | Write Layer A contract tests first. Isolate active tracking in separate `@Test` methods: use bounded `waitUntilFoundOrNull` -> narrow `assumeTrue` + `TODO(b/<id>)` if no stimulus appears, but **fail via `assertThat`** on `ERROR_*` states or detected-but-undecodable QR codes. |
| **D: Process-Killing / Paired** | `revokeRuntimePermission` under `useOrchestrator = false` (b/578158568) or multi-device pairing | Runtime permission revocation tests, phone-to-glasses workflows | **Out of Scope**: stop and redirect to an isolated orchestrated APK or a host-driven multi-device test. |

## 2. Session Lifecycle, Rules & Legacy Trap (`ArCoreTestUtils`)

*   **Never call `requestFullSpace()` or access `session.scene`**: `xr/arcore`
    has no SceneCore scene or Full Space Mode.
*   **Default single rule (aosp/4510482)**: declare one `@get:Rule` via
    `createXrSessionRule(permissionRule =
    GrantPermissionRule.grant(*filterSupportedPermissions(...)))` (omit
    `permissionRule` when no runtime permission is needed). `XrSessionRule`
    grants permissions before launch and applies a default 60 s innermost
    `timeoutRule`; override it with `timeoutRule = Timeout.seconds(...)` (or
    `null`) instead of stacking a second `Timeout` rule, which leaves the 60 s
    default active. Use manual `ActivityScenario.launch(...).use { ... }` only
    when testing multi-stage `ON_PAUSE`/`ON_STOP` occlusion (e.g.,
    `EmptyFloatingActivity` → `STARTED` vs. `EmptyActivity` → `CREATED`),
    repeated `recreate()` stress cycles, or pre-`Session.create` `XrDevice`
    behavior. When pairing `GrantPermissionRule` with a standalone `Timeout`
    (such as `Timeout.seconds(XrSessionRule.DEFAULT_TIMEOUT_SECONDS)`) in those
    tests, wrap them in a single `RuleChain` or set explicit `order` on every
    `@get:Rule` with `Timeout` innermost (omitting `order` defaults to
    `Rule.DEFAULT_ORDER = -1`, placing `Timeout` *outside* `order = 0`).
*   **Ban `ArCoreTestUtils.runWithActivity`
    (`scenario.onActivity { runBlocking { ... } }`, b/584835486)**: legacy
    helpers `runWithActivity`, `initSessionAndRunTest`, and
    `initPlaneTrackingSessionAndRunTest` run the entire test and 5–10 s plane
    polling on the Android Main Looper, freezing `Choreographer` and lifecycle
    callbacks (Code Review: **Blocker**). Also never copy manual
    `SessionCreateApkRequired` / `UnsupportedDevice` `Assume` checks —
    `XrSessionRule` already handles them. Prefer `PerceptionTestUtils.kt`
    helpers (`configureSessionAndWaitForPerception` for Arrange,
    `waitForPerceptionStateUpdate`, `waitUntilFoundOrNull`, `assertFinitePose`)
    plus top-level `withAnchorsDetached` (in `ArCoreTestUtils.kt` until
    `aosp/4452032` consolidates it into `PerceptionTestUtils.kt`).
*   **PC-5 (`b/575892124`) — Never apply `xr-device-tests.gradle` to
    `xr/arcore`**: do **not** add
    `apply from: "$rootDir/xr/testutils/xr-device-tests.gradle"` to
    `xr/arcore/integration-tests/xr-integration-tests/build.gradle`, and do not
    default to `FakeHeadTrackingRule` in this module. `xr-device-tests.gradle`
    sets `cpm.fake_headtracking true` (freezing live IMU motion needed by
    `DeviceTrackingTest`), while CI forces `persist.cpm.fake_headtracking false`
    for recorded perception playback (causing `FakeHeadTrackingRule.apply()` to
    fail fast with `IllegalStateException` via `check(status.isEnabled)` in CI
    rather than skip). If explicitly asked for a `FakeHeadTrackingRule` test in
    `xr/arcore`, keep `build.gradle` untouched and warn the developer about
    b/575892124 (manual local
    `setprop cpm.fake_headtracking true && stop && start` or a dedicated CI
    target).

## 3. Minimal Permissions, Capability Queries & Config Errors

| Feature | Exact Minimal Permission(s) via `filterSupportedPermissions(...)` |
| :--- | :--- |
| `DeviceTrackingMode.SPATIAL` (`ArDevice`) | `"android.permission.HEAD_TRACKING"` |
| `Plane`, `AugmentedObject`, `AugmentedImage`, `QrCode` | `"android.permission.SCENE_UNDERSTANDING_COARSE"` *(do not over-grant `FINE`)* |
| `DepthEstimationMode` (`Depth`) | `"android.permission.SCENE_UNDERSTANDING_FINE"` |
| `HandTrackingMode` (`Hand`) | `"android.permission.HAND_TRACKING"` |
| `EyeTrackingMode` (`Eye`) | `"android.permission.EYE_TRACKING_COARSE"` / `"android.permission.EYE_TRACKING_FINE"` |
| `FaceTrackingMode` (`Face`) | `"android.permission.FACE_TRACKING"` |
| `GeospatialMode` (`Geospatial`) | `"android.permission.ACCESS_FINE_LOCATION"`, `"android.permission.ACCESS_COARSE_LOCATION"`, `"android.permission.INTERNET"` |
| `XrDevice.is*Supported` / `AnchorPersistenceMode` | *(none required for capability queries alone)* |

*   **Missing permissions throw `SecurityException`**: `Session.configure` does
    not return a result subtype — `SessionConfigurePermissionsNotGranted` does
    not exist. And because `xr-integration-tests` runs with
    `useOrchestrator = false`, calling `uiAutomation.revokeRuntimePermission`
    kills the instrumented process (b/578158568).
*   **Capability gating & error types**:
    *   `PlaneTrackingMode`, `DeviceTrackingMode.SPATIAL`, and
        `AnchorPersistenceMode.LOCAL` are supported on every XR target — never
        catch `UnsupportedOperationException` or `Assume`-skip their startup.
    *   Query `XrDevice.getCurrentDevice(context)` **before** `configure` for
        `isHandTrackingModeSupported`, `isEyeTrackingModeSupported`,
        `isDepthEstimationModeSupported`, `isGeospatialModeSupported`, and
        `isRenderingModeSupported`. Unsupported modes throw
        `UnsupportedOperationException` and preserve prior `session.config`;
        uncalibrated hardware returns `SessionConfigureCalibrationRequired`
        (e.g., `FaceTrackingMode.BLEND_SHAPES`).
    *   **3-feature `XrDevice` gap**: only `FaceTrackingMode`,
        `AugmentedObjectCategory`, and `QrCodeTrackingMode` currently lack
        `XrDevice.is*Supported` queries. Only for those 3 may a test wrap a
        **single-feature** `Config` (avoiding composite rollback bug
        b/581124636) to turn `UnsupportedOperationException` into
        `AssumptionViolatedException`.

## 4. `StateFlow` Conflation, Threading, Coordinates & Teardown

*   **`*.subscribe(session)` identity-equality `StateFlow` deadlock**:
    `Plane.subscribe`, `QrCode.subscribe`, `AugmentedImage.subscribe`, and
    `AugmentedObject.subscribe` emit `Collection<Trackable>`, and all
    `Trackable` wrappers inherit `Any.equals` (object identity). When an item
    transitions in-place from `PAUSED` to `TRACKING` (or populates `QrCode`
    `data`), `[t] == [t]` conflates the outer `StateFlow` so
    `.first { list -> list.any { ... } }` **hangs until timeout**. Always poll
    `flow.value` via `waitUntil` or `waitUntilFoundOrNull` on the
    instrumentation thread. Because `Anchor.State` uses value equality,
    `anchor.state.drop(1).first()` also hangs when stationary — advance frames
    with `waitForPerceptionStateUpdate(session)`.
*   **Threading**: `session.configure(config)` and synchronous
    `androidx.xr.arcore.hitTest(session, ray)` are thread-agnostic — call
    directly in `@Test` bodies (do not confuse with SceneCore's
    `suspend fun ScenePose.hitTest`). Non-`@MainThread` `suspend` calls —
    `Anchor.persist()`, `Geospatial.checkVpsAvailability()`, and
    `Geospatial.createAnchorOnSurface()` (retries infinitely without network) —
    run on the instrumentation thread inside
    `runBlocking { withTimeout(5.seconds) { ... } }`, **never** in
    `sessionRule.onMainThread` or `scenario.onActivity`.
*   **`plane.createAnchor(localPose)` vs. `Anchor.create(session, worldPose)`**:
    `hitResult.hitPose` is in world/perception space, whereas
    `plane.createAnchor` takes coordinates **relative to
    `plane.state.value.centerPose`**. Convert first:
    `val localPose = plane.state.value.centerPose.inverse.compose(hit.hitPose)`.
*   **Math, Depth & Stereo invariants**: never assert `Quaternion` norm
    `sqrt(x²+y²+z²+w²) ≈ 1f` (`Quaternion` normalizes in `init`; assert norms
    only on raw `FloatBuffer`s like `Hand.State.handJointsBuffer` 26×7 floats)
    and handle antipodal $q \equiv -q$ (`dot < 0f` sign flip). Mask `Depth`
    confidence bytes with `buf.get(i).toInt() and 0xFF` and poll valid pixel
    count `> 0` (`OpenXrDepth` sets `width`/`height` before frames arrive). On
    immersive stereo runtimes, `RenderViewpoint.left`/`right` are non-null and
    `RenderViewpoint.mono(session)` throws `IllegalStateException`
    (b/469451362).
*   **Manual cleanup**:
    1.  `Anchor.unpersist(session, uuid)` in `finally` + await removal from
        `Anchor.getPersistedAnchorUuids(session)` (survives Session/Activity
        destruction; ensure an active `Session` runs cleanup after
        `recreate()`).
    2.  `anchor.detach()` in `try/finally` (`withAnchorsDetached`) when creating
        multiple or retried anchors within a session.
    3.  `bitmap.recycle()` in `@After` for bitmaps decoded for
        `AugmentedImageDatabase`.

## 5. Canonical Template (`PlaneHitTestAndAnchorTest`)

```kotlin
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest // Defaults to SPATIAL_API_V2+ (omit redundant SPATIAL_API_V2).
class PlaneHitTestAndAnchorTest {

    @get:Rule
    val sessionRule =
        createXrSessionRule(
            permissionRule =
                GrantPermissionRule.grant(
                    *filterSupportedPermissions("android.permission.SCENE_UNDERSTANDING_COARSE")
                )
        )

    @Test // Layer A: zero-stimulus deterministic contract (never skipped).
    fun hitTest_whenPlaneTrackingDisabled_throwsIllegalStateException() {
        val result =
            sessionRule.session.configure(
                Config.Builder().setPlaneTracking(PlaneTrackingMode.DISABLED).build()
            )
        check(result is SessionConfigureSuccess)

        assertFailsWith<IllegalStateException> {
            hitTest(sessionRule.session, Ray(Vector3.Zero, Vector3.Forward))
        }
    }

    @Test // Layer B: poll StateFlow.value, convert local pose, detach via top-level withAnchorsDetached (in ArCoreTestUtils.kt until aosp/4452032 lands).
    fun createAnchorOnHitPlane_tracksHitPose() {
        val session = sessionRule.session
        configureSessionAndWaitForPerception(
            session,
            Config.Builder().setPlaneTracking(PlaneTrackingMode.HORIZONTAL_AND_VERTICAL).build(),
        )
        val planesFlow = Plane.subscribe(session)
        // TODO(b/575892628): Replace ambient plane discovery skip with deterministic synthetic planes.
        val match =
            waitUntilFoundOrNull {
                planesFlow.value
                    .firstOrNull { it.state.value.trackingState == TrackingState.TRACKING }
                    ?.let { plane ->
                        val center = plane.state.value.centerPose
                        val rayOrigin = center.translation + center.up * 0.5f + center.right * 0.25f
                        val ray = Ray(rayOrigin, (center.translation - rayOrigin).toNormalized())
                        val hit = hitTest(session, ray).firstOrNull { it.trackable == plane }
                        hit?.let { plane to it }
                    }
            }
        assumeTrue("No tracked plane hit discovered within timeout", match != null)
        val (plane, hitResult) = checkNotNull(match)
        val localPose = plane.state.value.centerPose.inverse.compose(hitResult.hitPose)

        val anchorResult = plane.createAnchor(localPose)

        assertThat(anchorResult).isInstanceOf(AnchorCreateSuccess::class.java)
        val anchor = (anchorResult as AnchorCreateSuccess).anchor
        withAnchorsDetached(anchor) {
            waitUntil("anchor to track", SESSION_STATE_TIMEOUT) {
                anchor.state.value.trackingState == TrackingState.TRACKING
            }
            assertThat(Vector3.distance(anchor.state.value.pose.translation, hitResult.hitPose.translation))
                .isLessThan(POSE_TOLERANCE_METERS)
        }
    }

    private companion object {
        val SESSION_STATE_TIMEOUT = 5.seconds
        const val POSE_TOLERANCE_METERS = 0.02f
    }
}
```

## 6. Review Checklist

1.  No `requestFullSpace()`, `session.scene`, or
    `ArCoreTestUtils.runWithActivity` (`onActivity { runBlocking }`).
2.  Single `createXrSessionRule(permissionRule = ...)` with no stacked
    `GrantPermissionRule` or duplicate `Timeout` `@get:Rule` (use `RuleChain` or
    explicit `order` with `Timeout` innermost only on multi-rule
    manual-`ActivityScenario` tests or pre-aosp/4510482 checkouts); no
    `xr-device-tests.gradle` or default `FakeHeadTrackingRule` added to
    `xr/arcore/.../build.gradle` (b/575892124).
3.  Minimal permissions only; no `SessionConfigurePermissionsNotGranted`,
    `revokeRuntimePermission`, or `Assume` on Layer A contracts / `ArDevice`
    `TRACKING` / `ERROR_*` states.
4.  `*.subscribe(session)` polled via `flow.value` (`waitUntil` /
    `waitUntilFoundOrNull`), never conflated `.first { ... }`; `Anchor.persist`
    / `Geospatial.*` run in `runBlocking { withTimeout(...) }` on
    instrumentation thread.
5.  `plane.createAnchor` receives plane-local pose; `Quaternion` norm assertions
    target raw `FloatBuffer`s only; `Depth` confidence uses `and 0xFF` and
    pixel-count readiness.
6.  `Anchor.unpersist` + UUID disappearance wait and `anchor.detach()` in
    `finally`; `AugmentedImageDatabase` bitmaps recycled.

