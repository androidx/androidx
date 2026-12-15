# Head Movement Guide (`FakeHeadTrackingRule` / `HeadMovementHelper`)

Read this guide before simulating head movement or reviewing a test that does.
(`FakeHeadTrackingRule` lives in
`xr/testutils/src/main/kotlin/androidx/xr/testutils/FakeHeadTrackingRule.kt`.)

## 1. Mechanics and Limits

*   **What it does**: each head move writes the CPM fake head-tracking system
    properties (`cpm.fake_het_position`, `cpm.fake_het_orientation`) through
    `UiAutomation`, so the real system pose pipeline (CPM, `ArDevice`, rendering
    viewpoint, follow behaviors) sees the new head pose. It is a system pose
    source on the real runtime, not a mock or fake testing module.
*   **Device preparation (`xr/scenecore` & `xr/compose` vs. `xr/arcore` PC-5
    exception)**: fake head tracking must be enabled when SpaceFlinger starts.
    `xr/testutils/xr-device-tests.gradle` does this around
    `connectedAndroidTest` (root, `cpm.fake_headtracking true`, restart, then
    restore).
    *   In `xr/scenecore` and `xr/compose` (`build.gradle` already applies
        `xr-device-tests.gradle`), verify the apply line is present
        (`FakeHeadTrackingRule.apply()` calls `check(status.isEnabled)` and
        fails fast with `IllegalStateException` when fake head tracking is
        disabled — it does **not** `Assume`-skip).
    *   **PC-5 Module Exception (`xr/arcore`, b/575892124)**: **Never** add
        `apply from: "$rootDir/xr/testutils/xr-device-tests.gradle"` to
        `xr/arcore/integration-tests/xr-integration-tests/build.gradle`, and do
        not default to `FakeHeadTrackingRule` there. Locally,
        `xr-device-tests.gradle` locks the head pose to `(0, 0, 0)` and breaks
        live-IMU tests (`DeviceTrackingTest`); in CI, the ARCore perception test
        target forces `persist.cpm.fake_headtracking false` for recorded
        perception playback, causing `FakeHeadTrackingRule.apply()` to fail fast
        with `IllegalStateException` rather than skip. When explicitly asked for
        a `FakeHeadTrackingRule` test in `xr/arcore`, leave `build.gradle`
        untouched and warn the developer about b/575892124 (manual local `adb
        root; adb shell "setprop cpm.fake_headtracking true && stop && start"`
        or a dedicated CI target).
*   **Rule bundling (aosp/4510482)**: pass
    `fakeHeadTrackingRule = FakeHeadTrackingRule()` into
    `createXrSessionRule(...)` (read via
    `checkNotNull(sessionRule.fakeHeadTrackingRule)`) or
    `createXrComposeRule(...)` (read via
    `composeTestRule.fakeHeadTrackingRule`). Do not annotate
    `FakeHeadTrackingRule` with a separate `@get:Rule`, which runs it twice;
    `XrSessionRule` nests it outside `permissionRule`, the activity/`Session`,
    and `timeoutRule` (behind the XR device `Assume` guard and any
    `screenshotRule`). Only on tests without `XrSessionRule` or pre-aosp/4510482
    checkouts, place it outermost via `RuleChain` or `@get:Rule(order = 0)` with
    explicit `order` on every `@get:Rule` (omitting `order` defaults to `-1`).
    It resets the head to `Pose.Identity` before and after each test, so do not
    add an `@After` reset.
*   **Threading**: `performHeadMovement { ... }` and `resetHeadMovement()` are
    `@WorkerThread` and block (one or two shell calls per frame). Call them in
    the test body on the instrumentation thread, never inside `onMainThread`.
*   **Timing is not synchronization**: after each move the helper only sleeps
    `settleDelayMs` (default 50 ms). Position and orientation are separate
    properties, so an intermediate frame can mix the new position with the old
    rotation. Always poll the observed pose until it arrives (§3).
*   **`@RequiresSpatialApi`**: `@XrDeviceTest` defaults to `SPATIAL_API_V2`, and
    the exact minimum level for fake head tracking alone is unconfirmed; do not
    add redundant `SPATIAL_API_V2` or invent `SPATIAL_API_V4` for head movement
    alone (follow the Device Filter Annotation guide for other features used).

## 2. `HeadMovementScope` API

| API | Frame / behavior |
| :--- | :--- |
| `currentPose`, `currentPosition`, `currentRotation` | Start from the current fake pose; carried over between `performHeadMovement` calls |
| `poseHeadTo(Pose)`, `moveHeadTo(Vector3)`, `rotateHeadTo(Quaternion)` | World space (OpenXR: +X right, +Y up, −Z forward) |
| `poseHeadBy(Pose)`, `rotateHeadBy(Quaternion)` | Head-local frame (−Z is forward) |
| `moveHeadBy(Vector3)` | World frame |
| `lookAt(Vector3)`, `lookAt(SnapshotXrSpace, offset, alignment)`, `lookAt(SnapshotXrSpace, boundsInWindow)` | Gravity-aligned gaze with zero roll |
| `animate(durationMs = 500, easing) { fraction -> ... }` | Frames on a fixed ~28 ms grid; the last frame is always `1.0` |
| `performHeadMovement(resetOnClose = true) { ... }` | Resets to identity when the block ends (mid-test isolation only) |

`performSpatialInteraction` with `SpatialDeviceType.Head` only injects a gaze
pointer ray; it does not move the viewpoint. Combine the two when a CUJ needs
both (walk up to a panel, then select it).

## 3. Verifying Outcomes

*   Assert the effect through public APIs: `ArDevice.state.value.devicePose`
    (needs the `HEAD_TRACKING` permission and `DeviceTrackingMode.SPATIAL`),
    Compose follow behavior
    (`Subspace(follow = FollowTarget.view(FollowMode.soft()))`) through
    `onSubspaceNodeWithTag` semantics or `semanticsEntity`, or a screenshot
    check. **Never** assert the head pose from `SnapshotXrScene.headPose` /
    `captureSpatialScene().headPose`.
*   Poll with `waitUntil` and tolerances (about 5 cm and 3°), not with a
    hand-written `SystemClock.sleep` loop. Retention checks ("the pose still
    holds") follow the No-op / Invariant rule: arrival anchor first, then a
    bounded settle window.

## 4. Template (`XrSessionRule` + `ArDevice`)

*(Intended for `xr/scenecore` and other `XrSessionRule` modules applying
`xr-device-tests.gradle`. In `xr/compose`, pass the same arguments into
`createXrComposeRule(...)` and read `composeTestRule.fakeHeadTrackingRule`; see
`xr_compose_testing.md` §6. See §1 for `xr/arcore` b/575892124 constraints.)*

```kotlin
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest // Defaults to SPATIAL_API_V2+ (omit redundant SPATIAL_API_V2).
class HeadMovementTest {
    @get:Rule
    val sessionRule =
        createXrSessionRule(
            fakeHeadTrackingRule = FakeHeadTrackingRule(),
            permissionRule =
                GrantPermissionRule.grant(*filterSupportedPermissions(HEAD_TRACKING)),
        )

    private val headTrackingRule: FakeHeadTrackingRule
        get() = checkNotNull(sessionRule.fakeHeadTrackingRule)

    @Test
    // Session.configure and ArDevice are thread-agnostic; performHeadMovement blocks on the instrumentation thread.
    fun moveHeadTo_updatesArDevicePose() {
        val result =
            sessionRule.session.configure(
                Config.Builder().setDeviceTracking(DeviceTrackingMode.SPATIAL).build()
            )
        check(result is SessionConfigureSuccess)
        val arDevice = ArDevice.getInstance(sessionRule.session)
        waitUntil("ArDevice to track", POSE_TIMEOUT) {
            arDevice.state.value.trackingState == TrackingState.TRACKING
        }

        headTrackingRule.performHeadMovement {
            val start = currentPosition
            animate(durationMs = 650L) { fraction -> moveHeadTo(Vector3.lerp(start, TARGET, fraction)) }
        }

        waitUntil("ArDevice pose to reach $TARGET", POSE_TIMEOUT) {
            Vector3.distance(arDevice.state.value.devicePose.translation, TARGET) <=
                POSITION_TOLERANCE_METERS
        }
    }

    private companion object {
        val TARGET = Vector3(0.4f, 0.1f, -0.3f)
        val POSE_TIMEOUT = 5.seconds
        const val POSITION_TOLERANCE_METERS = 0.05f
    }
}
```

## 5. Review Checklist

1.  `xr/scenecore` and `xr/compose` apply `xr/testutils/xr-device-tests.gradle`;
    **flag adding `xr-device-tests.gradle` to
    `xr/arcore/integration-tests/xr-integration-tests/build.gradle`**
    (b/575892124).
2.  Pass `fakeHeadTrackingRule` into `createXrSessionRule(...)` or
    `createXrComposeRule(...)` (no separate `FakeHeadTrackingRule` or duplicate
    `Timeout` `@get:Rule`, and no manual `@After` head reset).
3.  `performHeadMovement` / `resetHeadMovement` run on the instrumentation
    thread, never inside `onMainThread`.
4.  Outcomes are polled through `ArDevice`, Compose semantics, or screenshots
    with tolerances and `waitUntil`; no `SnapshotXrScene.headPose` /
    `SpatialScene.headPose` assertions and no fixed sleeps as synchronization.
5.  Review does not demand redundant `SPATIAL_API_V2` or unconfirmed
    `SPATIAL_API_V4` for head movement alone; checks `@RequiresSpatialApi` per
    the Device Filter Annotation guide for other features used.

