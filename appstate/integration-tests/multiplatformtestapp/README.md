# AppState multiplatform integration test app

"FocusFlow", a small Pomodoro timer, drives `androidx.appstate.*` the way a real app does. The
tests are the product of this module; the app is the vehicle. Analogous to
`room3/integration-tests/multiplatformtestapp`.

| Library surface | Where |
|---|---|
| `StateStore` as the shared source of truth | `FocusModel.kt`, `FocusSessionManager.kt` |
| App-scoped `transform` (derive once, read everywhere) | `FocusSessionManager.summary` |
| `transform` in a ViewModel: State read directly, a `Flow` via `collectAsState`, early return | `FocusScreenViewModel.kt` |
| Transform of a transform, plus ViewModel-local `mutableStateOf` | `MiniTimerViewModel.kt` |
| `statestore-datastore` (`PersistToDataStore`, `syncToDataStore`) | `FocusModel.kt` (`FocusConfigKey`), `FocusFlowGraph.kt` |
| Derived `State` read from outside any Activity (Glance) | `androidMain/.../widget/FocusWidget.kt` |
| `listener {}` driving a side effect | `androidMain/.../widget/FocusWidgetUpdater.kt` |

## Layout

* `commonMain`: the domain, the ViewModels and `FocusFlowGraph`, a hand-wired object graph that
  syncs the persisted keys to whatever `DataStore` it is given. Runs on every target the three
  libraries support.
* `androidMain`: the Compose UI, the Glance widget and the process-wide graph, backed by a
  file-based `DataStore`.
* `commonTest`: the integration tests that run on all targets (JVM, Android host, Android device,
  native, web), persistence included (against an in-memory `DataStore`).
* `androidDeviceTest`: UI, widget and file-backed persistence tests that need a device.

## Running the tests

```bash
# All targets except native/web, from the repository root
./gradlew :appstate:integration-tests:multiplatformtestapp:desktopTest \
    :appstate:integration-tests:multiplatformtestapp:testAndroidHostTest \
    :appstate:integration-tests:multiplatformtestapp:connectedAndroidDeviceTest \
    -Pandroidx.enabled.kmp.target.platforms=-native,-js,-wasm

# A single device test class
./gradlew :appstate:integration-tests:multiplatformtestapp:connectedAndroidDeviceTest \
    -Pandroid.testInstrumentationRunnerArguments.class=androidx.appstate.integration.multiplatformtestapp.test.FocusFlowUiTest
```

## Launching the app on a device

AndroidX has no multiplatform *application* plugin, so the Android target is a library and the
Activity and widget declared in `androidMain/AndroidManifest.xml` ship inside the
self-instrumenting device test APK. Installing that APK puts "FocusFlow" (and its home-screen
widget) on the device:

```bash
./gradlew :appstate:integration-tests:multiplatformtestapp:assembleAndroidDeviceTest
adb install -r ../../out/androidx/appstate/integration-tests/multiplatformtestapp/build/outputs/apk/androidTest/multiplatformtestapp-androidTest.apk
adb shell am start -n androidx.appstate.integration.multiplatformtestapp.test/androidx.appstate.integration.multiplatformtestapp.MainActivity
```

## Dependency notes

This project lives in `BuildType.KMP`, the only build that contains both `:appstate:statestore:*`
and `:appstate:transform:transform` as projects. Compose UI, Glance, Activity and the Compose
ViewModel bindings are therefore pinned prebuilts (the same approach `:appstate:transform:transform`
takes for `compose.runtime`); `lifecycle-viewmodel` and `kruth` are projects. The targets are those
of `statestore-datastore` (transform's minus `mingwX64`).

The tests run the transforms with the production configuration (recomposition on
`Dispatchers.Default`), so they wait for derived state in real time (`awaitValue`) instead of
advancing a test dispatcher. `FocusFlowGraph(tickMillis = ...)` shortens the timer for tests.
