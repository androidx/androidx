# Spatial Interaction Guide (`SpatialInteractionHelper` & `ScenePose.hitTest`)

Read this guide before injecting input with `SpatialInteractionHelper` or
performing SceneCore `ScenePose.hitTest` raycasts.

## 1. `SpatialInteractionHelper` Mechanics & Limits

*   **What it does**: write-side counterpart of `SpatialSceneHelper.kt`.
    `performSpatialInteraction { ... }` injects system-level raycast input
    through `xr_inject_input_cli` via `UiAutomation` so input travels the real
    XR input pipeline (hover, press, drag, release).
*   **CLI source & device filter caveat (`aosp/4435914`, `aosp/4439920`)**:
    raycast injection requires `spatial >= 2` (covered by `@XrDeviceTest`
    default `SPATIAL_API_V2`; omit redundant
    `@RequiresSpatialApi(SPATIAL_API_V2)`). **Note**: even when calling
    `performSpatialInteraction` with `SpatialDeviceType.Controller`,
    `xr_inject_input_cli` currently reports `InputEvent.Source.HANDS` on
    synthesized `InputEvent`s (left/right `pointerType` is preserved) — never
    assert `InputEvent.Source.CONTROLLER`.
*   **Strict CLI execution vs. missed-collider outcomes**: `performRayAction`
    runs via `executeShellCommandStrict` (`SpatialInteractionHelper.kt:114`) and
    throws `IllegalStateException` on CLI failure, timeout, or non-warning
    stderr rather than swallowing shell errors (whereas
    `resetSpatialInteraction(strict = false)` swallows teardown errors by
    default). Always verify outcomes (§4), because a syntactically valid raycast
    can miss or be occluded from the target collider without producing a CLI
    error.
*   **Coordinates, blocking IPC & auto-reset**: anchored to a `SnapshotXrSpace`
    (legacy checkouts: `SpatialNode` / `SpatialTask`); offsets are meters in
    that space's local frame (+X right, +Y up, +Z toward user) as captured in
    the snapshot. Every call blocks on shell IPC — always call on the
    instrumentation thread, never inside `onMainThread`.
    `performSpatialInteraction { ... }` automatically calls
    `resetSpatialInteraction()` in `SpatialInteractionScopeImpl.close()` via
    `.use { ... }`, so manual `@After { resetSpatialInteraction() }` is only
    strictly required when calling low-level `performRayAction` directly.

## 2. Readiness Before Interacting

The aiming math uses the target snapshot's transform, `worldExtents`, and SysUI
affordance nodes, so gate targets right before every gesture:

*   Poll CPM with blocking top-level `waitForSpatialScene` (imported from
    `androidx.xr.testutils`): exact predicate on
    `scene.findTaskByActivity(sessionRule.activity)` (e.g.,
    `task.findNode { it.name == PANEL_NAME && it.isEmbeddedWindowLeash }`; for
    the main panel,
    `task.findNode { it.isTaskWindowLeash } ?: task.taskWindowLeash` —
    `:xr:testutils` does **not** export `MAIN_PANEL_NODE_NAME`), capability flag
    (`isMovable` or `isResizable`), and `worldExtents != null`.
*   **SplitEngine entities (`SurfaceEntity`, `GltfModelEntity`, `MeshEntity`)**:
    *   `SurfaceEntity` has no CPM `worldExtents`; pass `marginMeters =
        (quadHeight / 2f) * scale.y + DEFAULT_MOVE_HANDLE_MARGIN` to
        `moveNodeBy` (`aosp/4436432`).
    *   `MeshEntity` / `GltfModelEntity` reform controls are drawn by Impress,
        so CPM `isMovable` / `isResizable` remain `false`. After injecting input
        on a glTF/Mesh entity, call `waitForIdleSync()` on the instrumentation
        thread before `removeComponent(interactable)` (b/584926158).
    *   `PointerCaptureComponent` enters `POINTER_CAPTURE_STATE_ACTIVE` only
        after the task has active hover/focus input — call `pointAt(...)` on the
        entity first (`aosp/4435914`).
*   **Re-capture before a second gesture**: a `SnapshotXrSpace` snapshot does
    not track moves or resizes. Call `waitForIdleSync()` before the gate and
    sample initial state afterward.

## 3. Aiming, Occlusion & Gestures

*   Unless you set an origin, rays start 2 m (`DEFAULT_RAY_DISTANCE`) in front
    of the target along its normal, so any occluder (main panel, sibling panels,
    SysUI) intercepts the ray. Disable or move non-participating occluders first
    (Activity teardown resets them unless needed again later in the same test).

| Goal | API |
| :--- | :--- |
| Move by the system drag affordance | `moveNodeBy(delta)` *(meters, node-local; pass `marginMeters` for `SurfaceEntity`)* |
| Resize by a corner or edge | `resizeNodeBy(delta, alignment = SpatialAlignment.BottomRight)` |
| Click a point | `pointAt(offset, alignment)` + `select()` |
| Click a 2D `View` inside a panel | `pointAt(boundsInWindow)` *(needs surface pixel bounds)* |
| Custom drag or easing | `pointAt(...)` + `press()` + `animate { fraction -> ... }` + `release()` |
| Aim relative to another node | `localPointOf(targetNode, offset, alignment)` |

## 4. Verifying Outcomes & App-Level `ScenePose.hitTest`

Verify every injected gesture via two pieces of evidence on the instrumentation
thread (never assert outcomes from `dumpsys spf_cpm` /
`SnapshotXrSpace.position`):

1.  **Completion (when an end event exists)**: count down a fresh
    `CountDownLatch(1)` in the move/resize end listener or `InputEvent` up
    action and assert `latch.await(timeout, unit)` after every gesture.
2.  **Effect**: poll public state with `waitUntil { ... }` (SceneCore
    `getPose()` / `sizeInPixels`, Compose `MovePolicy` / `ResizePolicy` end
    events or `onSubspaceNodeWithTag` semantics). For **No-op** checks, prove an
    input arrival anchor first, then hold unchanged across a `>= 300 ms` settle
    window.

**App-level `ScenePose.hitTest` (`aosp/4436431`) vs. other hit tests**:

*   Do not confuse SceneCore's **`suspend fun ScenePose.hitTest`** (async IPC
    raycast into SpaceFlinger) with ARCore's synchronous
    `androidx.xr.arcore.hitTest(session, ray)` or `SpatialInteractionHelper`
    system input injection.
*   Run `ScenePose.hitTest` on the **instrumentation thread** with `runBlocking
    { withTimeout(5.seconds) {
    sessionRule.session.scene.activitySpace.hitTest(...) } }` inside a
    `waitUntil` loop after creating entities (SpaceFlinger colliders register
    asynchronously; hide `mainPanelEntity` so it does not occlude).
*   **Collider prerequisites**: `PanelEntity` → `PLANE`; `SurfaceEntity` →
    `OBJECT` *only after drawing at least one frame* (use thread-safe
    `SurfaceEntity.renderSolidColorFrame(...)` from
    `XrSceneSessionExtensions.kt` per aosp/4449747, or `lockHardwareCanvas()` +
    `unlockCanvasAndPost()`); `GltfModelEntity` & `MeshEntity` disable colliders
    by default and require an attached `InteractableComponent` to hit
    (`OBJECT`).
*   **Platform quirks and recent fixes**: (1) b/476249571 (open): misses return
    `distance = Float.POSITIVE_INFINITY` & `SurfaceType.UNKNOWN` instead of
    `null`; (2) b/584953104 (fixed, aosp/4449505): `result.distance` was scaled
    by `sceneParentScale` (validate `result.hitPosition` on pre-fix checkouts);
    (3) b/584956584 (open): bare `ComponentActivity` `MainPanelEntity` hits
    `OBJECT` via `ActivityRecordInputSink`; (4) b/584958031 (client checks
    mitigated, aosp/4449525): passing `OTHER_SCENES` without
    `ACCESS_XR_OVERLAY_SPACE` now throws an immediate `SecurityException`, and
    an empty `hitTestFilter` returns an immediate miss (keep `withTimeout` on
    older builds).

## 5. Template (`xr/scenecore`)

```kotlin
@get:Rule(order = 0) val sessionRule = createXrSessionRule()
@get:Rule(order = 1) val timeout: Timeout = Timeout.seconds(30)

// In the test body (instrumentation thread), after sessionRule.requestFullSpace().
// performSpatialInteraction auto-resets via .use; add @After { resetSpatialInteraction() } only for raw performRayAction.
val resizeEnded = CountDownLatch(1)
val panelEntity =
    sessionRule.onMainThread {
        session.scene.mainPanelEntity.setEnabled(false)
        createResizablePanel(PANEL_NAME) { resizeEnded.countDown() }
    }

InstrumentationRegistry.getInstrumentation().waitForIdleSync()
val panelSpace =
    checkNotNull(
        waitForSpatialScene(
            description = "resizable panel ready",
            select = { scene ->
                scene.findTaskByActivity(sessionRule.activity)?.findNode {
                    it.name == PANEL_NAME && it.isEmbeddedWindowLeash
                }
            },
            until = { it != null && it.isResizable && it.worldExtents != null },
        )
    )
val initialSize = panelEntity.sizeInPixels

panelSpace.performSpatialInteraction {
    resizeNodeBy(RESIZE_DELTA, alignment = SpatialAlignment.BottomRight)
}
assertWithMessage("resize end event")
    .that(resizeEnded.await(INTERACTION_TIMEOUT.inWholeMilliseconds, TimeUnit.MILLISECONDS))
    .isTrue()
waitUntil("panel to grow", INTERACTION_TIMEOUT) {
    val size = panelEntity.sizeInPixels
    size.width > initialSize.width && size.height > initialSize.height
}
```

## 6. Review Checklist

1.  Target passes a readiness gate (exact predicate, capability flag,
    `worldExtents != null`, or `marginMeters` for `SurfaceEntity`) right before
    each gesture, and is re-captured before any second gesture.
2.  Gates and interactions run on the instrumentation thread (never inside
    `onMainThread`), and `resetSpatialInteraction()` runs in `@After` whenever
    raw `performRayAction` is called directly
    (`performSpatialInteraction { ... }` and `performSpatialClickOn2dNode`
    auto-reset on scope close).
3.  Non-target occluders are hidden or moved; `PointerCaptureComponent` has
    pre-hover (`pointAt`); `waitForIdleSync()` precedes
    `removeComponent(interactable)` on glTF/mesh; no assertions on
    `InputEvent.Source.CONTROLLER`.
4.  Every gesture awaits a fresh timeout latch when exposed and polls public
    state or Compose semantics via `waitUntil` (never fixed sleeps or CPM
    position oracles); `ScenePose.hitTest` runs on the instrumentation thread
    with `withTimeout` and accounts for the 4 active bugs.

