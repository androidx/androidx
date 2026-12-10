# Screenshot Guide (Golden Diff & Color Sampling)

Read this guide before writing or reviewing a screenshot check: a golden-image
comparison (the default) or a pixel / color sampling check (fallback).

## 1. Choosing the Visual Check

| Check | Use when | Requires |
| :--- | :--- | :--- |
| **Golden diff** (`XrScreenshotTestRule` + `XrSsimMatcher`) | Default for visual checks: PBR / IBL lighting, material overrides, mesh detail, multi-panel or Compose spatial layouts | Module applies `xr-device-tests.gradle` (§2.1); goldens recorded in `platform/frameworks/support-golden` |
| **Color sampling** (fallback; `takeScreenshot()` + pixel statistics) | Only when a golden cannot apply: module cannot apply `xr-device-tests.gradle`, or check must pass on unprepared lab or physical headsets | High-contrast solid-color prebuilt assets (`skyboxes/BlueSkybox.zip`, `models/BoundingBoxBlue.glb`, ...) |

Out of reach for both: per-eye or SplitEngine-internal inspection. Validate
those via `API & State` and leave a `TODO(b/<id>)` linking a tracking bug.

**Common rules**:

*   **Dedicated `<Feature>ScreenshotTest.kt` file separation (Golden tests)**:
    visual golden screenshot tests (`XrScreenshotTestRule`,
    `assertAgainstGolden`) **must** live in dedicated
    `<Feature>ScreenshotTest.kt` files separate from behavioral
    `<Feature>Test.kt` files (e.g., `RotateToLookAtUserTest` vs.
    `RotateToLookAtUserScreenshotTest`, `GltfMaterialOverrideTest` vs.
    `GltfMaterialAndIblScreenshotTest`, `SpatialLayoutTest` vs.
    `SpatialLayoutScreenshotTest`). This isolates visual setup (`TOAST_WINDOW`
    AppOps suppression, studio IBL / black-void setup, density pinning, crop
    padding, golden assets, and `PlatformTestStorage` artifact pullers) from
    behavioral tests.
*   Isolate non-participating layers (main panel, passthrough, environment) and
    rely on per-test Activity teardown to reset them. Start from a deterministic
    background: an IBL skybox, or the black void
    `SpatialEnvironmentPreference(null, null)` (or `studio_lighting_ibl.zip`
    with `geometry = null`) rather than the system environment.
*   **Readiness gate before capture** (a permitted non-oracle CPM role):
    `sessionRule.captureToBitmap()` passes `requireFullSpace = false`
    internally, so after `sessionRule.waitForSpatialEnvironmentSettled()`,
    explicitly wait until the `SnapshotXrScene` / `SnapshotXrSpace` graph shows
    the expected FSM task and nodes (`waitUntil {
    captureSpatialScene().findTaskByActivity(sessionRule.activity)?.let {
    it.isFullSpace && it.taskWindowLeash?.isVisible != true &&
    it.subspaceNodes.count { n -> n.isVisible } == 1 } == true }` or
    `waitForSettledSpatialTask(activity, expectedEmbeddedPanelCount = n,
    expectedMainPanelVisible = false)`). The gate decides only **when** to
    capture; pass/fail comes from the golden or pixel statistic.
*   All capture and pixel work blocks: call on the instrumentation thread,
    outside `onMainThread`, without `withContext` or `suspend` helpers.

## 2. Golden Diff

### 2.1 Module Setup & Density Discipline

```groovy
androidx {
    addGoldenImageAssets()
}
dependencies {
    androidTestImplementation(project(":test:screenshot:screenshot"))
}
apply from: "$rootDir/xr/testutils/xr-device-tests.gradle"
```

`xr-device-tests.gradle` (and CI) prepares the device around test runs (fake
head tracking locked to identity, display density pinned deterministically via
`wm density`, capture stabilization, and DON/DOFF detection disabled) and
restores it afterward. **Never hardcode DPI conversion constants** (such as
assuming `1 dp == 1 px`) in test logic: compute spatial conversions through
`panel.size`, `session.scene.virtualPixelDensity`, or Compose `LocalDensity` /
`node.density`. Reuse the module's `GOLDEN_PATH` constant (`TestSessionUtils.kt`
in scenecore, `TestSubspaceUtils.kt` in compose).

### 2.2 Capture APIs & Pitfalls

| API | Behavior & Traps | Bitmap owner |
| :--- | :--- | :--- |
| `sessionRule.captureToBitmap()` | `waitForIdleSync()`, `waitForSettledSpatialTask(activity)` (`requireFullSpace = false`), then waits up to 5 s (`DEFAULT_SCREENSHOT_POLL_INTERVAL`) for `MSSIM >= 0.999` without re-polling `dumpsys`, returning the full uncropped `ARGB_8888` frame | Caller (`recycle()` only if releasing eagerly) |
| `captureSceneToBitmap()` *(top-level in `SpatialSceneHelper.kt`)* | Polls scene settlement and frame stability without the host-activity task wait, returning the full uncropped `ARGB_8888` frame *(pre-aosp/4457808 checkouts defaulted `autoCrop = true` vs. `false` on `sessionRule.captureToBitmap`)* | Caller |
| `Bitmap.trimUniformBackground(padding = 0, backgroundColor = null, recycleSource = false)` *(extension in `BitmapUtils.kt`, renamed from `cropForeground` in `aosp/4457808`)* | Compose onto a captured frame (`captureToBitmap().trimUniformBackground(padding = 16)`); trims uniform outer margins around the axis-aligned content bounding box while preserving interior gaps (uniform black-void backgrounds only; rejects negative `padding`) | Caller (`recycleSource = true` recycles source when distinct or on failure) |
| `Bitmap.crop(cropBounds: Rect, recycleSource = false)` *(extension in `BitmapUtils.kt`)* | Crops a captured `Bitmap` to explicit screen-pixel `cropBounds` clamped to bitmap bounds; throws if non-overlapping | Caller (`recycleSource = true` recycles source when distinct or on failure) |
| `captureSceneToBitmap(nodeSelector = { scene: SnapshotXrScene -> ... }, padding = 0)`, `captureSceneToBitmap(node, padding = 0)`, `SnapshotXrSpace.captureToBitmap(padding = 0)` | Crops to a `SnapshotXrSpace`'s projected bounds relative to head pose (`SnapshotXrScene.crop` and `SnapshotXrScene.captureToBitmap` were removed in `aosp/4457808`) | Caller |
| Compose: `setXrScreenshotContent`, `composeTestRule.captureToBitmap()`, `onSubspaceNodeWithTag(tag).captureToBitmap()` (`TestSubspaceUtils.kt`) | `composeTestRule.captureToBitmap` projects `SubspaceSemanticsInfo` from origin head pose: excludes non-Subspace popups (`SpatialDialog`, `SpatialPopup`, outer `Orbiter`) and mis-crops after head movement — use `captureSceneToBitmap().trimUniformBackground(padding = 16)` / `sessionRule.captureToBitmap().trimUniformBackground(padding = 16)` on uniform black-void backgrounds (or uncropped `captureSceneToBitmap()` / `sessionRule.captureToBitmap()` for full frames) instead | Caller |

**Watch these 2 capture traps**:

1.  **Uniform-background trim 4-corner & overlay limit**:
    `Bitmap.trimUniformBackground` *(formerly `cropForeground` /
    `autoCrop = true`)* trims only uniform outer margins by sampling the
    screenshot's 4 corners — so it works **only** on uniform black-void
    backgrounds (`SpatialEnvironmentPreference(null, null)` or
    `studio_lighting_ibl.zip` with `geometry = null`) and still keeps interior
    background gaps between panels. **Never** call `.trimUniformBackground()`
    when rendering a visible skybox such as `BlueSkybox.zip`; use uncropped
    `sessionRule.captureToBitmap()` or `captureSceneToBitmap()` directly. Also,
    heads-up system notification banners (such as Bluetooth Fast Pair popups on
    physical devices, which `XrScreenshotTestRule`'s SystemUI `TOAST_WINDOW`
    AppOps suppression does not block) will expand trimmed bounds if not
    silenced on the test device. *(On older checkouts predating `aosp/4457808`
    where `captureToBitmap` / `captureSceneToBitmap` took
    `(cropBounds, padding, autoCrop)`, `sessionRule.captureToBitmap` defaulted
    to `autoCrop = false` and ignored `padding` unless `autoCrop = true` was
    also passed.)*
2.  **Active animations / videos return stale frames silently**:
    `waitForSettledSoftwareScreenshot` waits up to 5 s for consecutive frames
    (`MSSIM >= 0.999`) and **does not throw** if visuals never settle — pause
    glTF animations or seek video to frame `0L` before capturing.

Call `bitmap.recycle()` in `finally` for polling-loop screenshots and
intermediate `BitmapUtils` copies/scales (`!== source`; or pass
`recycleSource = true` on `Bitmap.crop` / `Bitmap.trimUniformBackground`).
(`BitmapUtils.kt` provides `Bitmap.crop`, `Bitmap.trimUniformBackground`,
`toSoftwareBitmap`, `toPixelArray`, `detectBackgroundColor`,
`isForegroundPixel`, `findForegroundBounds`, and `scaleBilinear`.)

### 2.3 Asserting and Recording (`XrSsimMatcher`, `aosp/4436371`)

*   In `xr/compose`, pass `screenshotRule = XrScreenshotTestRule(GOLDEN_PATH)`
    into `createXrComposeRule(...)` (backed by `XrTestRuleSet`, which nests it
    outermost) and reference `composeTestRule.screenshotRule` at call sites. In
    `xr/scenecore` (until migrated to `XrTestRuleSet`), declare
    `@get:Rule(order = 0) val screenshotRule = XrScreenshotTestRule(GOLDEN_PATH)`
    with explicit outermost `order = 0` before `XrSessionRule` so `Assume` skips
    non-XR devices and suppresses SystemUI `TOAST_WINDOW` overlays before any
    activity launches. Both default `defaultMatcher` to **`XrSsimMatcher()`**
    with `DEFAULT_XR_SSIM_THRESHOLD = 0.95` and
    `DEFAULT_XR_MIN_PERCENTILE_SSIM_THRESHOLD = 0.90`.
*   Import **`androidx.xr.testutils.assertAgainstGolden`** and call the
    2-argument helper
    **`bitmap.assertAgainstGolden(screenshotRule, "snake_case_id")`** (fall back
    to `androidx.test.screenshot.assertAgainstGolden` only on checkouts
    predating `aosp/4436371`).
*   Golden PNGs are `<goldenIdentifier>_<deviceId>.png` under `GOLDEN_PATH` in
    `platform/frameworks/support-golden`. **Always explain in your final
    response (even when told not to run Gradle)** how to record goldens with
    `-Pandroid.testInstrumentationRunnerArguments.updateGoldens=true` and upload
    staged PNGs in `../../golden/` to `platform/frameworks/support-golden` as a
    companion CL in the same topic.

### 2.4 Template (`xr/scenecore` — `GltfDragonScreenshotTest.kt`)

```kotlin
@RunWith(AndroidJUnit4::class)
@LargeTest
@XrDeviceTest // Defaults to SPATIAL_API_V2+ (covers GltfModel / IBL rendering).
class GltfDragonScreenshotTest {

    @get:Rule(order = 0) val screenshotRule = XrScreenshotTestRule(GOLDEN_PATH)
    @get:Rule(order = 1) val sessionRule = createXrSessionRule()
    @get:Rule(order = 2) val timeout: Timeout = Timeout.seconds(30)

    @Before
    fun setUp() {
        sessionRule.requestFullSpace()
    }

    @Test
    fun gltfModelWithBlueSkyboxIbl_rendersInFullSpace() {
        sessionRule.onMainThread {
            val ibl =
                ImageBasedLightingAsset.createFromZip(
                    session,
                    Paths.get("skyboxes", "BlueSkybox.zip"),
                )
            val model = GltfModel.create(session, Paths.get("models", "Dragon_Evolved.gltf"))
            session.scene.mainPanelEntity.setEnabled(false)
            session.scene.spatialEnvironment.preferredPassthroughOpacity = 0.0f
            session.scene.spatialEnvironment.preferredSpatialEnvironment =
                SpatialEnvironmentPreference(ibl, null)
            val entity =
                GltfModelEntity.create(
                    session,
                    model,
                    pose = MODEL_POSE,
                    parent = session.scene.activitySpace,
                )
            entity.loadNodesBeforeTeardown() // Until b/584771482 fixes lazy teardown (pre-aosp/4449747: entity.nodes).
        }

        // Readiness gates decide when to capture; the golden decides pass/fail.
        sessionRule.waitForSpatialEnvironmentSettled()
        waitUntil("glTF subspace visible") {
            val task = captureSpatialScene().findTaskByActivity(sessionRule.activity)
            task != null &&
                task.isFullSpace &&
                task.taskWindowLeash?.isVisible != true &&
                task.subspaceNodes.count { it.isVisible } == 1
        }
        // Visible skybox: use uncropped captureToBitmap() (trimUniformBackground() is for uniform black-void backgrounds only).
        sessionRule
            .captureToBitmap()
            .assertAgainstGolden(screenshotRule, "gltf_dragon_with_blue_skybox_ibl")
    }

    private companion object {
        val MODEL_POSE = Pose(Vector3(0f, 0f, -2f))
    }
}
```

## 3. Color Sampling (Fallback)

Use only when §1 rules out a golden: downscale first (`SAMPLE_WIDTH = 32`, at
least 2 sample rows), classify HSV pixels with saturation/brightness floors
(`hue 190..250`, `sat >= 0.25f`, `val >= 0.25f`), sample both top and bottom
halves with `maxOf` for headset symmetry and narrow-FOV thresholds (`>= 0.25f`
vs. `<= 0.1f`), hide non-participating layers from a black void baseline (or use
`SurfaceEntity.renderSolidColorFrame(...)` from `XrSceneSessionExtensions.kt`
when priming `SurfaceEntity` solid-color visuals), and poll on the
instrumentation thread via one blocking `waitUntil` helper that recycles every
bitmap in `finally`:

```kotlin
private fun <T> pollScreenshot(description: String, select: (Bitmap) -> T, until: (T) -> Boolean): T {
    var lastValue: T? = null
    var matched = false
    try {
        waitUntil(description, 8.seconds, 200.milliseconds) {
            val screenshot =
                InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                    ?: return@waitUntil false
            val value =
                try {
                    select(screenshot)
                } finally {
                    screenshot.recycle()
                }
            lastValue = value
            until(value).also { matched = it }
        }
    } catch (e: AssertionError) {
        throw AssertionError("${e.message} Last value: $lastValue", e)
    }
    check(matched)
    @Suppress("UNCHECKED_CAST")
    return lastValue as T
}
```

## 4. Review Checklist

1.  Check type fits (§1): golden by default (`XrSsimMatcher` via
    `androidx.xr.testutils.assertAgainstGolden`); color sampling only when a
    golden cannot apply; no `TODO(Future-VisualDiff)`.
2.  Golden tests live in dedicated `<Feature>ScreenshotTest.kt` files, wire
    `XrScreenshotTestRule` via `createXrComposeRule(screenshotRule = ...)` in
    `xr/compose` (or at explicit outermost `order = 0` before `XrSessionRule` in
    `xr/scenecore`), apply §2.1 setup with density-agnostic assertions (no
    hardcoded DPI conversion math), gate capture via `SnapshotXrScene` /
    `waitForSettledSpatialTask`, and note the companion `support-golden` CL.
3.  `Bitmap.trimUniformBackground` (or `cropForeground` / `autoCrop = true`
    pre-`aosp/4457808`) appears only on uniform black-void backgrounds (never
    visible skyboxes), and removed `SnapshotXrScene.crop` /
    `SnapshotXrScene.captureToBitmap` are not used; animations/videos are paused
    / seeked to `0L`; Compose popups and head-moved scenes use
    `captureSceneToBitmap().trimUniformBackground(...)` /
    `sessionRule.captureToBitmap().trimUniformBackground(...)` (or uncropped
    `captureSceneToBitmap()` / `sessionRule.captureToBitmap()`).
4.  Only non-participating layers are hidden; CPM only gates capture time, never
    pass/fail; polling/intermediate bitmaps (`!== source`) recycle in `finally`.

