# Device Filter Annotation Guide (`@XrDeviceTest`, `@RequiresSpatialApi`)

Read this guide before adding or reviewing `@XrDeviceTest` and
`@RequiresSpatialApi` annotations. It explains how `XrDeviceFilter` resolves
both annotations and which Spatial API level applies.

## 1. `@XrDeviceTest` Placement & Class-vs-Method Resolution

*   **Default `@XrDeviceTest` on the test class** when generating new test
    classes whose `@Test` methods share the same `include`/`exclude` config;
    place `@XrDeviceTest` on individual `@Test` methods when overriding
    `include`/`exclude` for specific tests (`TestRequestBuilder.CustomFilters`
    checks class annotations after b/573501234, and
    `XrDeviceFilter.evaluateTest` resolves method then class via
    `findAnnotation`, b/584870435 / aosp/4435915).
*   **Resolution semantics (`findAnnotation`, `aosp/4435915` &
    `aosp/4439920`)**:
    *   `XrDeviceFilter` resolves `@XrDeviceTest` and `@RequiresSpatialApi`
        **independently** (checking the `@Test` method first, then falling back
        to the test class).
    *   A method-level annotation **completely replaces** the class-level
        annotation (array parameters such as `include`/`exclude` are not
        merged). Superclass annotations are not inherited.
    *   When `@RequiresSpatialApi` is absent from **both** the `@Test` method
        and the test class, `XrDeviceFilter` defaults the minimum required
        Spatial API version to **`SpatialApiVersions.SPATIAL_API_V2`**
        (`aosp/4439920`).
    *   At least one `@XrDeviceTest` must exist on the class or method so
        `XrDeviceFilter` runs (preventing non-XR phones/tablets from running the
        test; b/567452767). Keep `@RunWith(AndroidJUnit4::class)` and
        `@LargeTest` at class level.
*   `@XrDeviceTest(include = [XrDeviceConfig.PHYSICAL_DEVICE])` excludes
    emulators. Reserve it for tests that need real hardware sensors (camera
    streams, physical room scanning, optical calibration, or HSM
    `PerceivedResolution` listener affected by b/434252357); everything else
    uses plain `@XrDeviceTest` so it also runs on emulators.

### No Manual `Assume` Rules for XR Devices or Tracking Startup

*   `@XrDeviceTest` (`XrDeviceFilter`), `@RequiresSpatialApi`, and
    `XrSessionRule` already gate `FEATURE_XR_API_SPATIAL`, emulator vs. physical
    targets, Spatial API version, and `SessionCreateSuccess`.
*   **Never** write manual `Assume.assumeTrue(...)` or `TruthJUnit.assume()`
    checks in test bodies or `@Before` for:
    *   XR device or spatial feature presence (`hasSystemFeature`,
        `SpatialConfiguration.hasXrSpatialFeature`, `SystemInspector` / CPM
        availability), Spatial API version, or emulator vs. physical device.
    *   `SessionCreateResult` / `SessionConfigureResult` outcomes, Full Space
        Mode `SpatialCapability` flags (`SPATIAL_UI`, `EMBED_ACTIVITY`,
        `APP_ENVIRONMENT`, `PASSTHROUGH_CONTROL`), or Layer A deterministic
        contracts in `xr/arcore` — assert them with `assertThat` /
        `assertFailsWith` so regressions fail instead of silently skipping.
    *   Core tracking/anchoring startup (`ArDevice` `TrackingState.TRACKING`,
        `Anchor.create`, `PlaneTrackingMode`, `AnchorPersistenceMode.LOCAL`):
        catching tracking startup failures with
        `assumeTrue("Spatial device tracking unsupported...", false)` hides real
        device regressions.
*   **Narrow exceptions (`xr/arcore` optional hardware & external stimulus)**:
    1.  Pure hardware capability queries via `XrDevice.is*Supported(...)` before
        `configure` (for `Hand`, `Eye`, `Depth`, `Geospatial`).
    2.  Wrapping a **single-feature** `Config` (never composite configs,
        b/581124636) to turn `UnsupportedOperationException` into
        `AssumptionViolatedException` **only** for the 3 features that lack
        `XrDevice.is*Supported` APIs (`FaceTrackingMode`,
        `AugmentedObjectCategory`, `QrCodeTrackingMode`).
    3.  Bounded `waitUntilFoundOrNull` timeouts + narrow `assumeTrue` with a
        linked `TODO(b/<id>)` when awaiting live ambient/wearer/prop/VPS
        stimulus (`Plane`, `AugmentedObject`, `Hand`, `Eye`, `Face`, `QrCode`,
        `AugmentedImage`, `Geospatial`), while **failing via `assertThat`** if a
        tracker enters `ERROR_*` or detects a QR code that fails to decode.

## 2. `@RequiresSpatialApi` Filtering Policy (`aosp/4439920`)

`@XrDeviceTest` already enforces `SPATIAL_API_V2` as the baseline minimum when
`@RequiresSpatialApi` is omitted:

1.  **Step A: understand how `XrDeviceFilter` reads it.** `XrDeviceFilter` in
    `xr/testutils/src/main/kotlin/androidx/xr/testutils/XrDeviceTest.kt` reads
    `RequiresSpatialApi` via `description.findAnnotation<RequiresSpatialApi>()`
    (method first, falling back to class) and falls back to `SPATIAL_API_V2`
    when neither is annotated (`aosp/4439920`).
2.  **Step B: choose the lowest sufficient level and avoid over-restriction**:
    *   Omit `@RequiresSpatialApi` for standard V2 tests (do **not** write
        redundant `@RequiresSpatialApi(SPATIAL_API_V2)` unless a method must
        override a class-level `@RequiresSpatialApi(SPATIAL_API_V4)`).
    *   If a class mixes default V2 tests with V4 tests, put
        `@RequiresSpatialApi(SPATIAL_API_V4)` **only on the V4 `@Test` methods**
        — putting it on the class skips V2 tests on V2 images!

| Level | Use when the test... | Why |
| :--- | :--- | :--- |
| `SPATIAL_API_V4` | directly calls a `@RequiresSpatialApi(SPATIAL_API_V4)` API (`MeshBuffer.createDynamic`, `updateVertexData`, `PointSourceParams` / `DistanceAttenuation`, `SurfaceEntity.blendingMode`), or asserts V4-only behavior (`SurfaceEntity` `OPAQUE` blending, `Shape.Quad` `cornerRadius`) | unavailable or silently ignored below V4 |
| *(omit — defaults to `SPATIAL_API_V2`)* | is a standard `xr/scenecore`, `xr/compose`, or `xr/arcore` test, including `PanelEntity` `API & State`, `performSpatialInteraction`, `waitForSpatialScene`, SplitEngine `GltfModel` / `GltfModelEntity` / `GltfAnimation` / `ImageBasedLightingAsset`, static `CustomMesh` / `MeshBuffer.create`, or legacy CPM checks | `@XrDeviceTest` defaults to `SPATIAL_API_V2`; adding `SPATIAL_API_V2` is redundant unless overriding a class-level V4 annotation |
| `SPATIAL_API_V1` | explicitly targets `spatial=1` early launch-image compatibility for baseline V1 `API & State` behavior (no `xr_inject_input_cli` or glTF/IBL rendering) | opts back into `spatial=1` builds that `@XrDeviceTest`'s V2 default now filters out |

### How the level is determined

A device's level comes from `XrExtensions.getSpatialApiVersion()`. That method
reads the device_config flag
`com_android_xr/com.android.xr.flags.system_api_version` (system property
`persist.device_config.com_android_xr.com.android.xr.flags.system_api_version`)
and caps it at the image's compile-time `API_VERSION`. Note that only early
launch system images report `spatial=1`; newer XR system images default to
`spatial=4` unless downgraded by the flag. The Split Engine IPC schema tags
features `requires_api: 1` or `requires_api: 4`, so levels 2 and 3 add no Split
Engine rendering features over 1. Inspect with `adb shell getprop
persist.device_config.com_android_xr.com.android.xr.flags.system_api_version`
(empty means image default).

## 3. Review Checklist

1.  `@XrDeviceTest` is present on the test class (recommended default when tests
    share config) or on every `@Test` method.
2.  `PHYSICAL_DEVICE` appears only on real-sensor tests (or emulator-blocked
    checks like HSM `PerceivedResolution`, b/434252357).
3.  Default `@XrDeviceTest` tests omit redundant
    `@RequiresSpatialApi(SPATIAL_API_V2)` (except when overriding a class-level
    V4 annotation on one method). Flag `@RequiresSpatialApi(SPATIAL_API_V4)` on
    V2/V1 tests (such as `PanelEntity`, `performSpatialInteraction`, `GltfModel`
    / IBL, static `CustomMesh`, or legacy CPM tests), and flag class-level V4
    annotations on classes that mix V2 and V4 tests (`b/584870435`).
4.  No manual `Assume` (`assumeTrue`, `assume()`) checks for XR device
    qualification, Spatial API version, Full Space Mode `SpatialCapability`
    flags, `Session` create/configure results, CPM availability, Layer A
    contracts, or core `ArDevice` `TRACKING` / `Anchor.create` startup
    (`assumeTrue("Spatial device tracking unsupported...", false)`); allow only
    the 3 narrow `xr/arcore` sensor/stimulus exceptions in §1.

