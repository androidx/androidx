# Test Dependency Policy Guide (No Unit-Test Fakes in E2E Tests)

Read this guide before adding, copying, or reviewing dependencies of an
`xr-integration-tests` module.

## 1. Why the Fake Testing Modules Break E2E Tests

On-device E2E tests must exercise the real device runtime. The unit-test fake
modules (`:xr:runtime:runtime-testing`, `:xr:scenecore:scenecore-testing`,
`:xr:arcore:arcore-testing`) change runtime behavior merely by being on the
classpath:

*   **Spatial API version override** (`:xr:runtime:runtime-testing`):
    `SpatialApiVersionHelper` queries
    `providers.maxOfOrNull { it.spatialApiVersion }`, so
    `FakeSpatialApiVersionProvider` forcibly overrides the device or emulator
    Spatial API version to `LATEST_STABLE_API_LEVEL`.
*   **Silent `ServiceLoader` fallback to fakes**:
    `FakeXrDeviceCapabilityProviderFactory`, `FakeXrNativeInstanceProvider`, and
    `FakeSessionResultProviderFactory` (`:xr:runtime:runtime-testing`),
    `FakePerceptionRuntimeFactory` (`:xr:arcore:arcore-testing`), and
    `FakeSceneRuntimeFactory` / `FakeRenderingRuntimeFactory`
    (`:xr:scenecore:scenecore-testing`) all declare `requirements = emptySet()`.
    Because `features.containsAll(emptySet())` is always `true`,
    `selectProvider` silently falls back to a fake whenever no real provider
    matches: every `XrDevice` capability reports `false`, `XrInstanceManager`
    caches bogus native pointers (`1111L`, `2222L`, `3333L`), or fake runtimes
    are instantiated. `FakeStateExtender` (`:xr:arcore:arcore-testing`) also
    attaches itself to every `Session` update loop.
*   **Transitive and Robolectric contamination**:
    `:xr:scenecore:scenecore-testing` pulls in both
    `:xr:runtime:runtime-testing` and `:xr:arcore:arcore-testing`, and
    `XrDeviceTestRule` calls Robolectric `Shadows.shadowOf(...)`, which bundles
    `robolectric` into the APK.

## 2. Rules

*   Never add these modules to an `xr-integration-tests` `build.gradle`, and
    never import their rules or fakes (`XrDeviceTestRule`, `SessionTestRule`,
    `ArCoreTestRule`, `androidx.xr.runtime.testing.*`, including
    `androidx.xr.runtime.testing.math.*`).
*   Never copy `-testing` dependencies from low-level runtime library
    `androidTest` targets (such as `scenecore-spatial-core`, `scenecore-openxr`,
    or `arcore-openxr`); those targets use fakes for native JNI stub tests.
*   **Exception**: `:xr:compose:compose-testing` is safe and required in
    `xr/compose/integration-tests/xr-integration-tests`. It only provides 3D
    Subspace semantics matchers and assertions (`onSubspaceNodeWithTag`,
    `assertPositionInRootIsEqualTo`, `assertRotationInRootIsEqualTo`,
    `assertWidthIsEqualTo`, and similar), registers no `ServiceLoader` fakes,
    and does not depend on `runtime-testing`, `scenecore-testing`, or
    `arcore-testing`. Still never copy or use the Robolectric-based
    `SubspaceTestingActivity` from the unit-test `src/test` source set of
    `:xr:compose:compose`.

*   **`:xr:testutils` portability boundary (CRITICAL)**: `:xr:testutils` depends
    **only** on `:xr:runtime:runtime` (`xr/testutils/build.gradle`,
    `XrSessionRule.kt`). Never add `:xr:scenecore`, `:xr:compose`, or
    `:xr:arcore` dependencies, imports, or API references to `XrSessionRule` or
    any helper under `:xr:testutils`; keep feature-specific test helpers as
    extensions inside each feature's test module (e.g.,
    `XrSceneSessionExtensions.kt` in `xr/scenecore`).
*   **Allowed real-device test infrastructure**: `:xr:testutils`,
    `:test:screenshot:screenshot` with `androidx { addGoldenImageAssets() }`
    (golden screenshot tests), and
    `apply from: "$rootDir/xr/testutils/xr-device-tests.gradle"` (required by
    golden tests and `FakeHeadTrackingRule`) exercise the real device and do not
    register fake runtimes.

## 3. Review Checklist

1.  No `xr-integration-tests` `build.gradle` depends on a fake testing module,
    directly or through dependencies copied from another target.
2.  No test source imports a fake rule, a fake provider, or an
    `androidx.xr.runtime.testing.*` helper.
3.  `:xr:compose:compose-testing` appears only for Compose semantics assertions,
    without `SubspaceTestingActivity`.
4.  Any changes in `:xr:testutils` / `XrSessionRule` keep `:xr:testutils`
    dependent only on `:xr:runtime:runtime`, with zero SceneCore, Compose, or
    ARCore references or imports.

