# `SpatialSceneHelper.kt` Guide (Readiness Gates, Last-Resort Assertions, CPM Review)

Read this guide before using the top-level helpers in `SpatialSceneHelper.kt`
(`waitForSpatialScene`, `captureSpatialScene`, `waitForSettledSpatialTask`,
`captureSceneToBitmap`) to locate/gate target spaces for
`SpatialInteractionHelper`, to gate a screenshot capture, or to assert system
state no public API exposes, or when reviewing CLs that touch `dumpsys spf_cpm`.
*(Note: after `aosp/4438422`, the scene model is `SnapshotXrScene` and unified
space/node type `SnapshotXrSpace`; checkouts prior to `aosp/4438422` used
`SpatialScene`, `SpatialTask`, and `SpatialNode` — match your local
`:xr:testutils` revision when compiling locally.)*

## 1. Role Boundary: Readiness Gates First, Assertions as a Last Resort

*   **Limitations of CPM data** (why assertions are a last resort):
    *   `dumpsys spf_cpm` is an internal SpaceFlinger diagnostic dump, not a
        public Jetpack XR contract: property keys (`requested-vis`,
        `stereoVisibility`, `ImpNodeIsActive`, `reformOptions`) and node
        wrappers (`gltf_entity_subspace_*`) can change without an API change.
    *   Positions (`position`, `ImpNodeLocalPosition`) are formatted at **1 mm
        resolution** (`0.001` m), so subtracting two CPM positions can introduce
        a 1 mm quantization error and flake `1e-3` tolerance checks
        (b/578692523).
    *   Direct, derived, and SysUI affordance fields settle across separate
        asynchronous snapshots with no completion callback.
*   **Choosing the assertion level**: verify outcomes through **API & State**
    (getters, listeners/Flows, Compose `onSubspaceNodeWithTag` semantics and
    `MovePolicy` / `ResizePolicy` callbacks), then **Visual** checks. Assert via
    `SpatialSceneHelper.kt` top-level functions only for system state that
    neither can observe (e.g., the compositor marking a node `isMovable` /
    `isResizable` after a component is added), and only:
    *   never for entity visibility, enabled state, poses, or hierarchy, which
        SceneCore (`isEnabled`, `getPose`, `parent`) or Compose semantics
        expose, nor for CPM state the test does not target;
    *   through `SpatialSceneHelper.kt` accessors (`waitForSpatialScene`,
        `captureSpatialScene`, `SnapshotXrScene`, `SnapshotXrSpace`), never by
        parsing `dumpsys spf_cpm` output directly;
    *   with `waitForSpatialScene` and an exact `select` / `until` predicate,
        never a single `captureSpatialScene()` snapshot;
    *   with position tolerances well above 1 mm, and never for poses that
        `getPose` exposes;
    *   with a comment explaining why no public API can observe the state;
    *   after re-checking any CPM assertion copied from an older sibling test
        against these rules.
*   **Readiness-gate roles** (no assertion):
    1.  **Interaction target locator & readiness gate**:
        `performSpatialInteraction` is an extension on `SnapshotXrSpace` and
        aims rays using the captured space's world transform, `worldExtents`,
        and SysUI affordances. Use top-level `waitForSpatialScene` (imported
        from `androidx.xr.testutils`) immediately before each injected gesture
        to obtain a ready `SnapshotXrSpace` (§2), then assert the gesture's
        **outcome** via `API & State` or `Visual` checks.
    2.  **Capture readiness gate**: before a screenshot capture, wait (with
        `waitUntil` + `captureSpatialScene()` or `waitForSettledSpatialTask`)
        until the task is in FSM and the expected subspace / panel nodes are
        visible, so the capture does not race rendering. The gate decides only
        **when** to capture; pass/fail comes from the golden or pixel statistic.
    3.  **Interactive failure diagnostics**: one-off scene dumps during manual
        debugging (do not commit diagnostic dumps as pass/fail assertions).
*   **⚠️ Do not copy legacy CPM environment-geometry checks**: older revisions
    of `SpatialEnvironmentTest` (and similar siblings) located environment
    geometry nodes in CPM (`awaitEnvironmentGeometryNode`-style helpers) and
    asserted attach / detach or invariants on them
    (`assertSpatialSceneInvariant`-style helpers), with hand-written
    capture-and-sleep loops. Never reproduce that pattern; verify environments
    through `preferredSpatialEnvironment`, `isPreferredSpatialEnvironmentActive`
    and its listener, and screenshot checks.

## 2. Mechanics & Interaction Readiness Gating (`waitForSpatialScene`)

*   **Top-level Kotlin functions (`@file:JvmName("SpatialSceneHelper")`,
    `aosp/4291851` / `b/558705893` / `aosp/4435811`)**: `SpatialSceneHelper.kt`
    defines top-level functions (`captureSpatialScene`, `waitForSpatialScene`,
    `waitForSettledSpatialTask`, `captureSceneToBitmap`) alongside
    `SnapshotXrScene` and `SnapshotXrSpace` in package `androidx.xr.testutils`.
    In Kotlin tests, always import and call the top-level functions directly
    (`import androidx.xr.testutils.waitForSpatialScene`) rather than importing
    `SpatialSceneHelper` and calling
    `SpatialSceneHelper.waitForSpatialScene(...)` — calling through the
    generated `@file:JvmName` Java facade loses Kotlin named arguments on
    non-`@JvmOverloads` functions and breaks across file refactorings
    (`aosp/4435811`). Note also that `:xr:testutils` does **not** export a
    `MAIN_PANEL_NODE_NAME` constant because `:xr:testutils` stays
    `:xr:runtime:runtime`-only: SceneCore
    `androidx.xr.scenecore.integration.tests` defines
    `MAIN_PANEL_NODE_NAME = "MainPanelAndTaskWindowLeashNode"` in
    `XrSceneSessionExtensions.kt` (aosp/4449747); other modules can check
    `task.taskWindowLeash` or define `MAIN_PANEL_NODE_NAME` locally.
*   **What a capture does**: `captureSpatialScene()` runs binary proto capture
    (`dumpsys spf_cpm --proto` + `--proto --renderer` via `CpmProtoSceneParser`,
    enabled by default in SceneCore integration tests via `xrSceneUseProto=true`
    in `build.gradle`) or text-mode `dumpsys spf_cpm`, alongside
    `dumpsys activity activities` via `UiAutomation`, parsing one snapshot into
    `SnapshotXrScene` → `SnapshotXrSpace` nodes (`tasks`, including
    `subspaceBoundsInMeters` when reported). It re-captures internally (every
    100 ms, up to 3 s) only until *any* task has a surface or embedded window
    leash, not until your target node is ready. In proto mode
    (`xrSceneUseProto=true`), persistent empty or unparseable dumps throw
    `IllegalStateException` (`SpatialSceneHelper.kt:41`); only text-mode
    `dumpsys spf_cpm` swallows shell errors into an empty scene.
*   **Always poll with top-level `waitForSpatialScene`**:
    `waitForSpatialScene(description, timeout = 5.seconds, pollInterval =
    100.milliseconds, select, until)` **blocks** the calling (instrumentation)
    thread, capturing until `until` holds on `select` of a single snapshot,
    returns that selection, and throws `AssertionError` with the last observed
    value on timeout. Call it outside `onMainThread`, after `waitForIdleSync()`.
    Never hand-write a `captureSpatialScene()` polling loop
    (`awaitSpatialScene`, its former `suspend` form, no longer exists).
*   **Prerequisites**:
    *   Transition to **Full Space Mode** first
        (`sessionRule.requestFullSpace()` or Compose `requestFullSpace()`): in
        Home Space Mode, spatial entities and the `ActivitySpace` root node are
        not attached to SpaceFlinger.
    *   Requires `spatial >= 2` (covered automatically by `@XrDeviceTest`
        default `SPATIAL_API_V2` after `aosp/4439920`; omit redundant
        `@RequiresSpatialApi(SPATIAL_API_V2)` unless overriding a class-level
        annotation).
*   **Readiness gate pattern before `performSpatialInteraction`**:

    ```kotlin
    import androidx.xr.testutils.waitForSpatialScene

    val panelNode =
        checkNotNull(
            waitForSpatialScene(
                description = "resizable panel ready for interaction",
                select = { scene ->
                    scene.findTaskByActivity(sessionRule.activity)?.findNode {
                        it.name == PANEL_NAME && it.isEmbeddedWindowLeash
                    }
                },
                until = { it != null && it.isResizable && it.worldExtents != null },
            )
        )
    ```

    *   **Common exact node selectors on `task: SnapshotXrSpace`**:
        *   Named `PanelEntity`: `task.findNode { it.name == PANEL_NAME &&
            it.isEmbeddedWindowLeash }`
        *   Named `ActivityPanelEntity` (extents appear only after its embedded
            activity starts): `task.findNode { it.name == PANEL_NAME }`
        *   Main panel:
            `task.findNode { it.isTaskWindowLeash } ?: task.taskWindowLeash` (or
            match local
            `MAIN_PANEL_NODE_NAME = "MainPanelAndTaskWindowLeashNode"`)
        *   Compose `SpatialPanel` (single spatial panel in task):
            `task.embeddedWindowLeashes.firstOrNull { it.isMovable }` (or filter
            out non-target panels by leash predicates).
    *   **Re-capture before a second gesture**: `SnapshotXrSpace` is an
        immutable snapshot and does not track subsequent moves or resizes.

### Accessor & Timing Gotchas

| Accessor / Parameter | Actual semantics | Required practice |
| :--- | :--- | :--- |
| `worldExtents` | Nullable surface/bounds extents; `null` before layout and first draw | Always require `it.worldExtents != null` before `performSpatialInteraction` (otherwise rays aim at the node origin) |
| `isMovable` / `isResizable` | Fall back to the **parent's** `reformOptions` if unset on the node | Require the matching flag (`it.isMovable` / `it.isResizable`) when gating drag/resize gestures; be aware of parent inheritance in nested hierarchies |
| `waitForSpatialScene` `timeout` | Checked between captures, and each capture may poll internally for up to 3 s, so wall time can exceed `timeout` by ~3 s | Keep the default `5.seconds`; size outer timeouts for the overshoot |
| `waitForSpatialScene` `select` / `until` | Run on the calling instrumentation thread, between blocking captures | Keep them to tree lookups and field checks; never call main-thread-only APIs from them |
| `waitForSettledSpatialTask` / `captureSceneToBitmap` | Settle the whole task (no transition snapshot, settled alpha, expected panel count) and capture a stabilized compositor frame; used internally by `XrSessionRule.captureToBitmap()` (compose with `Bitmap.crop` / `Bitmap.trimUniformBackground` per `aosp/4457808`) | Use them for visual-capture readiness, not as an interaction gate or a pass/fail oracle |
| `findNodeByName` | Case-insensitive substring match; first hit wins | Prefer exact predicates (`it.name == PANEL_NAME`) so sibling prefixes never collide |
| `position` / `ImpNodeLocalPosition` | World / local values quantized to **1 mm** (`0.001` m) in `dumpsys spf_cpm` (b/578692523); missing world attribute defaults to `Zero` | Do not assert poses or parent-child offsets from CPM; assert via SceneCore `getPose` (`assertPose` / `assertVector3`) or Compose `onSubspaceNodeWithTag` |
| Empty scene / `null` task | Home Space Mode, a `spatial=1` device, or a swallowed shell error in legacy text-mode `dumpsys spf_cpm` (proto mode `xrSceneUseProto=true` throws `IllegalStateException` on persistent empty/unparseable dumps) | Check FSM and default `SPATIAL_API_V2` prerequisites |

## 3. Review Checklist

1.  **🔴 Flag `SpatialSceneHelper.*` Java-facade calls / object imports**: flag
    `SpatialSceneHelper.waitForSpatialScene(...)`,
    `SpatialSceneHelper.captureSpatialScene()`,
    `SpatialSceneHelper.waitForSettledSpatialTask(...)`,
    `SpatialSceneHelper.captureSceneToBitmap(...)`,
    `import androidx.xr.testutils.SpatialSceneHelper`, and non-existent
    `import androidx.xr.testutils.MAIN_PANEL_NODE_NAME` in Kotlin code — require
    direct top-level imports from `androidx.xr.testutils`.
2.  **🔴 Flag unjustified or unsafe CPM assertions (In-Scope)**: flag new or
    modified `SnapshotXrSpace` / `SpatialNode` assertions (visibility,
    transforms, hierarchy, `reformOptions`) when `API & State` (getters,
    listeners, `onSubspaceNodeWithTag`, `semanticsEntity`, `MovePolicy` /
    `ResizePolicy` callbacks) or a `Visual` check could observe the same state,
    or when they break §1 limits (raw `dumpsys` parsing, a single snapshot, ~1
    mm position tolerance per b/578692523, no justification comment). Accept
    justified assertions that meet them.
3.  **🔵 Flag untouched legacy CPM assertions as Pre-Existing Tech Debt**: when a
    CL touches part of a file whose untouched tests still assert state via
    `waitForSpatialScene` / `captureSpatialScene` that a public API could
    observe, classify those untouched CPM assertions as **Follow-up / Out-of-CL
    Tech Debt** for future migration rather than blocking a small fix CL.
4.  **Flag copied legacy environment-geometry CPM checks** (attach / detach or
    invariants on environment geometry nodes, hand-written capture-and-sleep
    loops) as In-Scope when added or modified.
5.  **Capture readiness gates**: CPM waits before a screenshot only gate the
    capture and are never the asserted result.
6.  **Valid interaction locator / readiness gates**: where `waitForSpatialScene`
    is legitimately used right before `performSpatialInteraction` (or in an
    in-scope fix to an existing locator helper), verify Full Space Mode is
    reached first, `@XrDeviceTest` is present, top-level `waitForSpatialScene`
    runs on the instrumentation thread with exact predicate + capability flag +
    `worldExtents != null`, neither lambda calls main-thread-only APIs, and the
    space is re-captured before any second gesture.

