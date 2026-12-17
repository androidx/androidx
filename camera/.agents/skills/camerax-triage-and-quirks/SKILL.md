---
name: camerax-triage-and-quirks
description: >-
  Diagnoses CameraX device-specific test failures, answers behavioral/HAL/quirk
  inquiries, and guides root-cause classification, Simulation Rubric evaluation,
  Quirk scoping, and the 6-Phase Capability Framework. Use when answering
  CameraX behavior/failure/capability questions, triaging device-specific
  failures, deciding between core fixes and device quirks, or designing hardware
  capability abstractions. Don't use for general unit test execution (use
  camerax-testing) or formatting/commit workflows (use
  camerax-guidelines-governance).
---

# CameraX Device-Specific Triage, Root-Cause Rubric & Capability Framework

#### 5. Troubleshooting Device-Specific Failures & Daily Test Triaging

> [!IMPORTANT]
> Many issues in CameraX are device-specific due to variations in camera
> hardware and HAL implementations. Always consider whether a failure is
> device-specific, an SoC family limitation, or a general framework issue, and
> do not assume it will behave the same way on all devices or test
> environments.

- **Symptom**: A failure (test failure, crash, or unexpected behavior) occurs
  on specific device models, while working correctly on others, or appears in
  daily automated CI runs.
- **Investigation Steps & Blast-Radius Analysis**:
  1. **Verify Bug Reality on `HEAD` & Check Historical Suite Incidence**:
     - Before authoring a fix or reviving an unmerged CL, verify **both**
       current `HEAD` source/reproduction status and historical test runs across
       the physical device fleet (past 14–60 days when CI history is available):
       - *Speculative or Already-Resolved Non-Bug*: If `HEAD` already resolves
         the defect, or `0` historical failures occur *and* no deterministic
         reproduction exists on `HEAD`, close/abandon rather than landing
         speculative changes.
       - *Deterministic Defect with `0` CI Hits (`0` CI Hits != Non-Bug)*:
         Absence of historical CI failures does **not** disprove a bug when
         existing suites lack coverage of that API combination or async
         interleaving—prove it first via a deterministic red-to-green host unit
         or device reproduction test.
       - *Fleet Scope*: Classify active CI failures as `[SINGLE_DEVICE]`
         (isolated vendor HAL or tight timeout), `[MULTI_DEVICE_SUBSET]` (SoC or
         OEM family such as Samsung Snapdragon, MediaTek, Exynos, Pixel), or
         `[FLEET_WIDE_ALL_DEVICES]` (>80% failure rate).
     - When internal test tooling is configured, use test runner query
       options (see `AGENTS_INTERNAL.md`) to extract blast radius, AI
       diagnostic insights, and culprit CLs.
  2. **Analyze Failure Point, Raw Framework/HAL Logs & AI Insights**:
     - Identify the exact first causal failure line and preceding events in raw
       `logcat`—never rely solely on Java/Kotlin assertion stacks or pre-triaged
       AI summaries.
     - Inspect Android camera/media framework tags (`CameraService` /
       `CameraDeviceClient`, `Camera3-Device` / `Camera3-OutputStream`,
       `MediaCodec`, `CCodec`, `C2*`) alongside vendor HAL pipeline and buffer
       allocator tags for the device's SoC. Extract the exact rejected or
       stalling request key, session parameter, template, stream combination,
       format/dataspace, buffer size/usage flag, or frame/capture-result counter
       before hypothesizing.
     - Inspect pre-triaged AI diagnostic verdicts stored in CI test artifacts
       or build metadata (when internal tooling is configured, see
       `AGENTS_INTERNAL.md`) only as a secondary cross-check against raw logs.
  3. **Compare Logs Across Hardware & Working Pipelines**: Compare the failing
     raw framework/HAL log sequence with a passing device log—or with a passing
     CameraX pipeline on the same device (e.g., `Preview` + `ImageCapture` vs.
     capture-only or `StreamSharing`)—to isolate which session flag, repeating
     request prerequisite, template, or stream surface differs.
  4. **Determine Temporal Trend & Flakiness**:
     - Classify as `[NEW_REGRESSION]` (previously passing, recently failing),
       `[FLAKY_INTERMITTENT]` (intermittent passes and fails), or
       `[CONSISTENT_FAILURE]`.
     - For flaky tests, size `N` from baseline failure rate across affected
       models, confirm `> 0` non-skipped runs on target SDK/HW, and verify
       fault-signature absence in logs (`COMMIT_AND_AMEND.md` Stage 2).
  5. **Determine Component Level**: Check if it's a test infrastructure issue
     (e.g., too tight timeout) or a real library/HAL issue (e.g.,
     `Connection timed out` from `libcameraservice` suggesting HAL freeze).
- **Resolution & Verification Strategy**:
  1. **Test-Level Issues**: If the issue is due to timing or environment,
     increase timeouts or improve test robustness (e.g., add retry or polling).
  2. **Library/HAL Issues**:
     - Check if the behavior is a known device limitation (e.g., some physical
       lenses not supporting reprocessing).
     - Walk the Feature-Preserving Workaround Ladder (`Section 6.C` Rungs
       W1-W4) before disabling capabilities (escalating from zero-reset `W1`
       to device-reset `W3`).
     - **Format/Size Quirks**: If the failure is format-specific (e.g., RAW
       capture crashing):
       a. Check if it's a resolution-specific mismatch (which might be corrected
          by excluding the buggy size via `ExcludedSupportedSizesQuirk`).
       b. If the format is fundamentally broken for all sizes (e.g., HAL
          advertised sizes do not align with physical sensor size required by
          `DngCreator`), disable the format entirely via
          `UnsupportedFormatsQuirk`.
     - **Quirk Precision & Empirical Scope (Zero Magic Assumptions)**: When
       implementing or expanding any `DeviceQuirk` (e.g. format exclusions, size
       filters, physical camera exclusions, ZSL disablers, or surface
       combination overrides):
       a. **Zero Magic Heuristics**: Avoid arbitrary catch-all magic sets,
          speculative ranges, or broad wildcard regexes (e.g. guessing
          resolution ranges or arbitrary ID sets). Every quirk mapping MUST be
          backed by reproducible empirical diagnostics on physical devices.
       b. **OEM Implementation Diversity Awareness**: Never assume all vendor
          HALs follow identical internal conventions (e.g., capability key
          availability, stream ID allocation, or metadata delivery timing). For
          example:
          - *ID Conventions:* Pixel & Samsung assign physical sub-camera IDs
            starting at `"2"`, whereas Sony Xperia assigns physical ID `"0"` to
            the primary physical sensor underlying logical rear camera `"0"`.
          - *Metadata Delivery:* Certain vendor HALs only support fused
            multi-camera engine pipelines and omit individual stream metadata
            callbacks.
       c. **Diagnostic Logging for Quirk Discovery**: Instrument tests to print
          clear, copy-pasteable Quirk mapping code snippets when a hardware
          incompatibility is encountered, enabling instantaneous reproduction
          and triage for future maintainers.
     - **Quirk as Last Resort**: Follow `Section 6.C` (`Rungs W1-W4` first, then
       a capability-disabling `Quirk` only after `Steps 1–2` and `W1-W4` are
       ruled out), and include all empirically affected devices.
  3. **Multi-Device Lab Verification**:
     - When a fix is implemented, **always run the verification test across ALL
       affected device models** identified in the blast-radius analysis (not
       just the single reported device) using the multi-device lab test runner
       (see `AGENTS_INTERNAL.md`).
  4. **Fleet-Wide Baseline Regression Check**:
     - Before submitting changes that touch shared pipeline paths, query the
       daily testing baseline matrix across the physical test device fleet to
       ensure clean pass rates and prevent regressions.

#### 6. Decision Framework: User Impact vs. Test-Only Deep Root-Cause Triage

When encountering test failures, crashes, or timeouts—especially in daily CI
runs or on specific lab devices—agents must NOT jump directly to superficial
test skips (`assumeFalse`) or immediately author a `DeviceQuirk`. Apply this
rigorous evaluation rubric to uncover the true root cause and prioritize
preventing end-user failures in production.

##### A. User Impact vs. Test-Only Scenario Evaluation (The Simulation Rubric)
The fundamental first question when diagnosing any failure is:
**Does the failing test simulate an operation that real end-user apps
could perform, or is it purely an artifact of test harness mechanics?**

1. **User-Representative Scenarios (Production Impact)**:
   - *Characteristics*: Rapid lifecycle state changes (`RESUMED` -> `PAUSED` ->
     `RESUMED`), fast camera switching, capturing images while backgrounding or
     teardown is in flight, layout inflation with unmeasured views before layout
     passes (`CameraController` + `PreviewView`), concurrent UseCase binding.
   - *Guiding Principle*: Even if exercised within an aggressive "stress test"
     or "fragment test", **real users perform these operations in real apps**.
   - *Mandate*: **NEVER** treat these as test-only issues by adding
     `assumeFalse`, skipping the test, or writing ad-hoc test workarounds.
     Prioritize preventing user-facing failure in production by fixing CameraX's
     core asynchronous state machine, error propagation, or view readiness
     guarantees.
   - *Case Study (Asynchronous Lifecycle Cancellation)*: In high-frequency
     capture stress testing, capture requests failed with "Capture request is
     cancelled on closed CameraGraph". While exercised in a stress test, real
     users frequently background apps or switch cameras while capturing photos.
     The fix was properly propagating `ERROR_CAMERA_CLOSED` in CameraX core,
     allowing CameraX's built-in retry mechanism to automatically retry and
     succeed on the reopened camera without ad-hoc device quirks or test skips.

2. **Artificial Test Harness Artifacts (Test-Only Constraints)**:
   - *Characteristics*: Injecting synthetic sensor test patterns
     (`SENSOR_TEST_PATTERN_MODE_SOLID_COLOR` in `SensorPatternUtil`) to verify
     pixel colors in a dark lab cabinet, mocking system services, artificial
     test delays, or synthetic CTS harness mocks.
   - *Guiding Principle*: Real consumer apps capture real physical scenes; they
     never invoke synthetic hardware test patterns.
   - *Mandate*: First verify whether the actual user-facing feature
     (`CameraEffect` processing real frames) is 100% functional on the physical
     hardware. If the underlying feature works for real users, and only the
     artificial test harness assertion fails due to vendor HAL reporting
     discrepancies, it is appropriate to update or scope the test harness
     assumption (`SensorPatternUtil`).

3. **Unrealistic Test Construction (Test Not Written Like Real User Behavior)**:
   - *Characteristics*: The test asserts stream states or queries view
     dimensions before the Android view hierarchy has executed its first
     measure and layout pass (`width=0, height=0`), or asserts impossible
     zero-millisecond synchronization contrary to the Android View lifecycle.
   - *Action*: Update the test to follow realistic application patterns (e.g.
     awaiting `PreviewView` layout readiness via `waitUntilPreviewViewIsReady()`
     before querying view dimensions in Fragment tests).

4. **External Developer Bug Reports & App Misuse vs. Library Defect Triage**:
   - When triaging a developer-reported issue without an existing failing test,
     first verify whether the caller's code honors the documented public API
     contract (distinguishing app contract misuse that warrants a KDoc/guide
     clarification from a genuine CameraX defect), reproduce the issue in a host
     unit test (`src/test/`) or `coretestapp` test, and evaluate whether any
     proposed fix changes observable behavior for existing apps (weighing
     backward compatibility and `RelNote` requirements).

##### B. The 3-Step Root Cause & Prevention Hierarchy (The Deep "Why" Chain)
When investigating why an operation failed, systematically investigate these
three layers in order:

```
[Test Failure / Defect Reported]
               │
               ▼
[Step 1: Internal Implementation Audit]
 Did CameraX implement the contract correctly?
 (State machines, error mapping, retry logic, async readiness)
   ├─► NO  ──► [FIX CAMERAX CORE] (Retry logic, async lifecycle readiness)
   └─► YES ──► [Step 2: Specification & Capability Audit]
                Did CameraX query standard platform capabilities before use?
                (CameraCharacteristics, StreamConfigurationMap keys)
                  ├─► NO  ──► [UPDATE CAMERAX TO QUERY CAPABILITY]
                  └─► YES ──► [Step 3: Hardware / Vendor HAL Audit]
                               Is the device HAL falsely advertising support?
                                 ├─► Impacts Users ──► [WORKAROUND / QUIRK]
                                 └─► Test-Only     ──► [SCOPE TEST HARNESS SKIP]
```

1. **Step 1: Did CameraX implement the contract correctly? (Internal Audit)**
   - Investigate CameraX's internal state machines, lifecycle transitions,
     error propagation, and retry mechanisms.
   - Did CameraX fail to retry an operation, misclassify an internal error
     code, or fail to handle asynchronous state changes?
   - *Example*: In `UseCaseCameraRequestControl`, returning
     `ERROR_CAPTURE_FAILED` instead of `ERROR_CAMERA_CLOSED` when the
     `CameraGraph` closed broke `StillCaptureRequestControl`'s retry logic.
     Correcting the error code allowed the request to automatically retry
     when the camera reopened, resolving the issue across all devices without
     any hardware quirks.

2. **Step 2: Did CameraX fail to check device capabilities before use?
   (Specification Audit)**
   - Does the Android Camera2 specification define a capability key (in
     `CameraCharacteristics` or `StreamConfigurationMap`) that CameraX should
     query before issuing requests or configuring sessions?
   - Did CameraX assume a capability without querying `CameraCharacteristics`
     (e.g., supported stream combinations, flash modes, zoom ranges, dynamic
     ranges, or test patterns)?
   - If CameraX neglected to check a standard capability key, update CameraX to
     inspect and respect that capability dynamically across all devices.

3. **Step 3: Is device capability reporting defective (OEM HAL lying)?
   (Hardware/HAL Audit)**
   - When CameraX *does* check the capability (or if no standard key exists),
     but the device HAL falsely advertises support while failing or freezing
     at runtime:
     - **Sub-case 3A: Identifiable in advance / Impacts production users:**
       Walk the **Feature-Preserving Workaround Ladder (`Section 6.C` Rungs
       W1-W4)** first so the user's requested feature continues working via a
       targeted `workaround/` adaptation; only fall back to a
       capability-disabling `Quirk` (e.g., filtering
       `ImageCaptureCapabilities.getSupportedOutputFormats()`) when `W1-W4`
       cannot safely preserve the feature on hardware.
     - **Sub-case 3B: Unidentifiable in advance / Test-only artifact:**
       If the issue cannot be identified via platform metadata and only
       impacts artificial test harness constructs (e.g., a front camera sensor
       failing to output synthetic RGB test patterns despite advertising
       `SOLID_COLOR` in `SENSOR_AVAILABLE_TEST_PATTERN_MODES`):
       1. Document the exact OEM sensor/HAL limitation in the issue tracker.
       2. Confirm production user features (`CameraEffect`) work with real
          frames.
       3. Tightly scope the test skip to the affected camera/device in the
          test utility (`SensorPatternUtil`).

##### C. Solution Matrix: Core Fix, Quirk, Test Scope, or Test Cleanup
1. **Core Architecture Fix**:
   - **When**: The issue stems from CameraX internal pipeline transformations,
     surface configuration, state machines, error classification, retry logic,
     or UseCase format and resolution routing.
   - **Action**: Fix directly in core framework abstractions (`camera-core` or
     `camera-camera2`).
2. **Device Workaround or Quirk (`DeviceQuirks`, `CameraQuirks` &
   `workaround/`)**:
   - **When**: The issue stems from OEM vendor HAL non-compliance, driver
     limitations, or hardware capabilities advertised in `CameraCharacteristics`
     that fail at runtime during camera session creation or streaming, and
     impacts real-world applications (`Sub-case 3A`; `Sub-case 3B` / `Gate 4`
     test-only harness artifacts remain scoped in test utilities).
   - **Action**: Place device-wide (`Build`-based) quirks in the owning module's
     `DeviceQuirks` (`camera-core`, `camera-video`, `camera-view`,
     `camera-compose`, `camera-extensions`, `camera-viewfinder`, or
     `camera-camera2`), place per-camera (`CameraCharacteristics`-based) quirks
     in `camera-camera2`'s `CameraQuirks`, and encapsulate behavior inside a
     `compat/workaround/` (or module `workaround/`) collaborator rather than
     scattering raw `Quirk` checks across core pipeline classes. **Avoid**
     ad-hoc test `assumeFalse` skips when a workaround or quirk can protect
     production applications.
   - **Platform Invariant vs. Force-Enableable `Quirk` Separation
     (`QuirkSettings.withQuirksForceEnabled(...)` Safety) & Bucket-Aware
     Filtering**:
     - Never encode hardware-level or API-level platform invariants (such as
       `INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY` session-close or surface rules
       that must remain disabled on compliant modern hardware) inside a
       `QuirkSettings`-toggleable `Quirk` (`shouldEnableQuirk(...)`), because
       `QuirkSettings.withQuirksForceEnabled(...)` (`Builder.forceEnableQuirks`
       / `KEY_QUIRK_FORCE_ENABLED` metadata) can force any registered `Quirk`
       ON across non-target devices and override compliant hardware behavior;
       keep platform/API invariants directly in core/adapter/`Camera2Quirks`
       code and reserve `Quirk` strictly for vendor defects safe under
       `withQuirksForceEnabled(...)`.
     - When excluding broken resolutions or profiles, evaluate quality-bucket
       impact (e.g., `Quality.SD` / `HD`) so filtering a single size does not
       unintentionally drop an entire public quality bucket when sibling sizes
       in that bucket succeed.
   - **Feature-Preserving Workaround Ladder (`Rungs W1-W4`, Before Disabling Any
     User Feature)**: Study existing `compat/quirk/` and `workaround/` packages
     across `camera-core`, `camera-camera2`, `camera-video`, and
     `camera-extensions` first to reuse proven hooks, then evaluate in order:
     - **Rung W1 — Request, Template, Stream, or Size Tweaks (Zero Session
       Reset)**: Adjust capture request keys/templates, aspect ratios, metering
       regions, surface ordering, or specific broken sizes while keeping the
       user feature enabled (e.g., `TemplateParamsOverride`,
       `TargetAspectRatio`, `MeteringRegionCorrection`, `SurfaceSorter`,
       `SupportedRepeatingSurfaceSize`, `MaxPreviewSize`, `OutputSizesCorrector`
       with `ExcludedSupportedSizesQuirk`).
     - **Rung W2 — Timing, Repeating Readiness, Retry, or Surface Lifecycle**:
       Gate capture or stop transitions on repeating-request readiness, 3A
       convergence, capture retry, or surface lifecycle cleanup without dropping
       capabilities (e.g., `StillCaptureFlow` stopping repeating before capture,
       `CameraGraph.Flags.awaitRepeatingRequestBeforeCapture` driven by
       `QuickSuccessiveImageCaptureFailsRepeatingRequestQuirk`,
       `CameraGraph.Flags.abortCapturesOnStop` disabled via
       `DisableAbortCapturesOnStopQuirk`, `CaptureFailedRetryEnabler`, or
       `InactiveSurfaceCloser` driven by
       `ConfigureSurfaceToSecondarySessionFailQuirk`).
     - **Rung W3 — Close-and-Reopen Device / Session Reset**: When a vendor HAL
       crashes or stalls if a new capture session is created on an open
       `CameraDevice`, close the device on `CameraGraph` close so the next
       session starts clean, weighing the re-open latency on partial re-binds
       (e.g., `CloseCameraOnCameraGraphClose` driven by
       `CloseCameraDeviceOnCameraGraphCloseQuirk`, setting
       `CameraGraph.Flags.closeCameraDeviceOnClose`).
     - **Rung W4 — Equivalent Feature-Preserving Fallback Pipeline**: Fulfill
       the caller's request via an equivalent working CameraX pipeline so the
       feature succeeds transparently (e.g., `StreamSharingForceEnabler`
       multiplexing streams when direct multi-surface combinations fail,
       `UseTorchAsFlash` / `CapturePipelineTorchCorrection` /
       `UseFlashModeTorchFor3aUpdate`, or `EncoderProfilesProviderFallback`).
     - **Proven Last Resort — Capability-Disabling Quirk**: Disable a
       user-visible feature, format, lens, or mode (e.g., `ZslDisablerQuirk`,
       `ExtensionDisabledQuirk`, `UnsupportedFormatsQuirk`,
       `ExcludePhysicalCameraIdQuirk`) **only** after `Steps 1–2` and `Rungs
       W1-W4` are ruled out by empirical hardware probes or fundamental
       hardware/spec impossibility, documenting why `W1-W4` cannot preserve it.
   - *Case Study*: Force `StreamSharing` via `StreamSharingForceEnabler`
     (driven by `ImageCaptureFailedForSpecificCombinationQuirk`) when a
     specific multi-stream combination fails, or filter only the broken size
     via `ExcludedSupportedSizesQuirk` before disabling a UseCase.
3. **Test Harness Utility Scoping**:
   - **When**: The failure occurs purely within an artificial test harness
     construct (e.g. synthetic test patterns) due to an OEM HAL metadata
     defect, and production user features are fully functional.
   - **Action**: Scope the skip within the test harness utility
     (`SensorPatternUtil`) citing the exact device/sensor defect.
4. **Test Assumption Cleanup**:
   - **When**: Previous manual test skips (e.g., `assumeFalse(DEVICE)`) are
     rendered obsolete because a companion quirk or core pipeline fix now
     resolves the root problem.
   - **Action**: Create a dedicated cleanup CL removing the obsolete
     assumptions to re-enable continuous regression testing on physical devices.

##### D. Implementation Correctness vs. Device Quirks (Investigation-First Rule)
   - **Principle**: Always investigate whether CameraX's own implementation,
     parameter configuration, or capability registry is the root cause before
     concluding an issue is an OEM device hardware or HAL defect. **Never jump
     directly to writing a `DeviceQuirk` without first auditing CameraX's own
     logic.**
   - **When to Apply**: When a test failure, crash, timeout, or unexpected
     behavior occurs across multiple device models, an entire OEM fleet, a
     specific Android OS level, or on a newly introduced format/feature (e.g.,
     video codecs, HDR dynamic ranges, high-speed sessions, or stream sharing).
   - **Investigation Checklist Before Considering a Quirk**:
     a. **Capability & Registry Correctness**: Are CameraX's capability
        registries, lookup tables, or default resolvers (e.g.
        `DynamicRangeFormatComboRegistry`, `DynamicRangeUtil`,
        `EncoderProfilesResolver`) advertising invalid combinations or omitting
        required profile/dataspace parameters?
     b. **Specification Compliance, Dual-Path Grounding & Capability Caps**:
        Does the configuration adhere strictly to the underlying Android
        platform and industry standards (e.g., Android `MediaCodec` profiles,
        Camera2 guaranteed stream-combination & `OutputConfiguration` Javadoc,
        VINTF `Stream.aidl`, CTS, CameraITS, reference `EmulatedCamera`
        behavior, ISO/IEC specifications)?
        When internal query vs. bind paths (`FeatureCombinationQuery` /
        `FastSwitchConfigQuery` vs. `ImagePipeline`) disagree, verify platform
        specifications before choosing alignment direction rather than assuming
        either CameraX path is canonical; before capping `Quality`/FPS
        (e.g., on `!isHardwareAccelerated`), check Android CDD (`SHOULD` vs.
        `MUST`) and dynamic platform APIs (`getAchievableFrameRatesFor`,
        `MEDIA_PERFORMANCE_CLASS`, `isLowRamDevice`); and when updating quirks
        or `VendorExtender` capability tables, sweep all 4 trees (`src/main`,
        `src/test`, `src/androidTest`, `integration-tests/*` `*Util` tables).
        *(Case Study: APV codec `video/apv` is an intra-frame 10/12-bit format.
        Erroneously registering it under `buildSdrRegistry()` caused 8-bit SDR
        surfaces to feed a 10-bit encoder without profile keys, producing
        timeouts. The fix was correcting the capability registry, not a quirk).*
     c. **Pipeline & Surface Configuration**: Is CameraX creating the
        appropriate surface format, color space, buffer queue depth, or
        repeating request parameters?
     d. **State Machine & Lifecycle**: Are buffers, surfaces, or encoders being
        prematurely closed, stalled, or failing to receive warmup frames?
   - **Decision Rubric & 5-Gate Deep Root-Cause Protocol (Before Disabling Any
     Feature/Extension via a `DeviceQuirk` or Skipping a Test)**:
     - If CameraX can fix the behavior by correctly configuring parameters,
       aligning with standards, or avoiding invalid combinations, **fix the
       core implementation**.
     - Only implement a `DeviceQuirk` when CameraX's configuration is 100%
       compliant with Android platform specifications, and the device failure is
       conclusively proven to be an unrecoverable vendor driver/HAL defect.
     - **Gate 1 — Telemetry Granularity & Production vs. Synthetic/Raw-Framework
       Split**: Never treat a multi-test failure or bug report as a monolithic
       device breakdown, and never bundle independent device/symptom root causes
       into one mega-CL or close a multi-symptom issue until every
       device/symptom cluster is either fixed or split into a tracked sub-issue.
       Inspect test history and telemetry for **every individual test class and
       method** on the target device. Always
       distinguish production CameraX API tests (`camera-core`,
       `camera-camera2`, `camera-video`, `camera-view`, `camera-extensions`)
       exercising real app user journeys from synthetic harness or raw-framework
       tests (which bypass CameraX's pipeline, adapters, and workarounds). If
       CameraX production API tests pass and real user journeys are protected
       while only raw framework or synthetic harness tests fail, **STOP**—never
       disable the feature in a production CameraX `DeviceQuirk` (e.g.,
       `ExtensionDisabledQuirk` or disabling workarounds).
     - **Gate 2 — Chronological Causal Precedence (First-Causal Failure vs.
       Teardown Cascades)**: In logcat, traces, and console logs,
       chronologically separate the **first causal error or stall** during
       active operation (e.g., driver frame drop, HAL buffer stall, invalid
       parameter, or missing state prerequisite) from **downstream teardown
       cascades** (e.g., session closure errors, surface release exceptions, or
       subsequent timeout crashes when `tearDown()` runs while an in-flight
       operation remains uncompleted). Never cite a teardown crash or a
       secondary timeout as the primary root cause without first explaining why
       the primary operation failed or stalled beforehand.
     - **Gate 3 — Production Pipeline Parity Audit (Real-Issue-First vs. Test
       Harness Defect)**: Compare how the failing test configures and drives the
       camera session against CameraX's production pipeline (e.g., stream
       coexistence rules, 3A/flash state synchronization, repeating metadata
       prerequisites, and lifecycle sequencing). Determine whether:
       1. *CameraX Production Has a Gap*: Real CameraX users can hit the bug ->
          fix the core CameraX pipeline or add a targeted runtime workaround
          (e.g., awaiting prerequisite state or metadata) rather than disabling
          the entire feature or mode.
       2. *CameraX Production Already Protects Users, and Only a Raw / Synthetic
          Test Lacks that Prerequisite*: Keep the feature enabled in CameraX
          production (`DeviceQuirk` untouched) and evaluate Gate 4.
     - **Gate 4 — Fleet-Wide Test Semantics & Coverage Preservation Check**:
       Before modifying a shared test class to make it pass on an anomalous
       device, inspect its path-scoped `git --no-lazy-fetch log -S "<token>" --
       <test_path>` history and class KDoc to verify what contract or boundary
       the test was designed to exercise (e.g., isolated capture-only sessions,
       rapid reconfiguration, or concurrent stream transitions). If modifying
       the test globally would weaken test rigor or alter coverage across the
       device fleet, preserve the original test semantics globally, add a
       narrowly scoped device/OS skip (e.g., targeted `assumeFalse` for the
       specific device, hardware level, or mode), and open a dedicated tracking
       issue documenting the vendor defect.
     - **Gate 5 — Mandatory On-Device Hypothesis Verification**: Whenever a root
       cause or candidate fix is proposed for a hardware-dependent failure, run
       a targeted reproduction and verification test directly on the physical
       device (probing the narrowest `Step 1–2` fix or `Rung W1-W4` workaround
       first) to empirically prove both the failure mechanism and the fix before
       finalizing the CL. If the physical device is offline or unavailable,
       record which rungs were ruled out from raw logs/specifications and keep
       any unverified hardware quirk CL in draft/WIP (`ESCALATED`) until tested.

##### E. Device Quirk OS Version Ceilings (The Upstream OS Upgrade Trap)
When inspecting or authoring quirks with OS version checks (e.g.,
`Build.VERSION.SDK_INT <= Build.VERSION_CODES.UPSIDE_DOWN_CAKE`):
- **Audit Underlying Driver/HAL Persistence**: Verify whether the underlying
  vendor driver or HAL bug is genuinely resolved in newer Android OS releases
  before placing an upper bound on a quirk.
- **The Upgrade Trap**: Hardcoding an upper bound (such as
  `<= UPSIDE_DOWN_CAKE` / Android 14) causes the quirk to automatically
  deactivate when devices upgrade to Android 15 (API 35) or Android 16
  (API 36). If the vendor driver retains the flaw across platform updates,
  this causes regressions in the wild.
- **Triage Protocol for Post-Upgrade Regressions**: When an issue spikes
  immediately after a major Android upgrade (e.g., Android 16 on Samsung
  devices), inspect existing quirks in `androidx.camera.camera2.compat.quirk`
  to check whether an existing quirk previously protected the device family
  but was turned off by an outdated OS version ceiling.

##### F. Preserving Public API Contracts & Documented Invariants
When fixing bugs, handling edge-case configurations, or refactoring internal
plumbing across any CameraX module, treat public Javadoc contracts as strict
behavioral invariants:
- **Honor User-Provided Configurations During Normal Operations**: Never
  silently replace, ignore, or fall back from user-configured parameters (such
  as custom executors or handlers via `CameraXConfig.setCameraExecutor` or
  `setSchedulerHandler`, `ResolutionSelector`s, or `UseCase` builder settings)
  during normal initialization or runtime operations if doing so violates the
  public Javadoc contract.
- **Surgical Lifecycle Scoping for Edge Cases**: When an edge-case user
  configuration is incompatible with a specific internal lifecycle step (e.g.,
  blocking or asynchronous teardown on a direct executor), scope the fallback
  strictly to that incompatible internal step while honoring the user's
  configuration everywhere else.
- **Enforce Documented Query & Precondition Isolation**: When a public query or
  simulation API documents that certain parameters on an input object are
  ignored (e.g., `CameraInfo.getSupportedFrameRateRanges(SessionConfig)`
  ignoring `SessionConfig.getFrameRateRange()`), ensure internal simulators and
  adapters (`UseCaseAdditionSimulator`, `StreamSpecsCalculator`) explicitly
  omit or strip those parameters so they do not circularly constrain the query.

##### G. Mandatory Clean-Context Verification Gate for Triage & Fix Plans
Before implementing production fix code or delivering any root-cause diagnosis,
triage classification (Step 1 Core Fix vs. Step 2 Capability Check vs. Step 3
Device Quirk vs. Sub-case 3B Test-Only Scope), or proposed implementation plan,
agents **MUST** run **Step 6 Checkpoint 1** (Modes 2 & 3)—staging raw evidence
only (`0` draft) then synthesizing into `draft_deliverable.md` when Step 6
pre-draft triggers, or draft + raw evidence otherwise (same Checkpoint 1 checks
on both branches). Verifiers apply the **Two-Turn Read Barrier**, confirm the
first causal failure in raw logs, and enforce Section 6.A; the orchestrator must
recursively re-verify any subsequent semantic plan or code edit per **Step 6
Checkpoint 2**.

##### H. Issue Discovery Evidence & Anti-Illusion Confidence Tag
Whenever filing or summarizing an issue, state how it was found right in the
summary so reviewers can distinguish confirmed failures from hypotheses:
1. **`Device Test Repro`**: Empirically reproduced on physical hardware or an
   emulator (distinguish real end-to-end test vs. synthetic simulator harness,
   plus `failing / total` device models).
2. **`Logic Scan + Failure Log`**: Static source-code trace directly
   corroborated by real failure logs, stack traces, or crash tombstones.
3. **`Unit Test Only`**: Deterministic host/Robolectric repro with `0` observed
   device hits yet.
4. **`Logical Scan Only (Code Audit)`**: Static code inspection with `0`
   observed runtime failures yet.
- **Mandatory Likelihood Estimate & 4-Point Anti-Illusion Check (Both
  `Unit Test Only` and `Logical Scan Only`)**: Whenever `0` empirical device
  hits are observed yet, verify: (a) live reachable production callers exist
  (not dead code); (b) no upstream or downstream guard, lock, or framework
  invariant already blocks the state; (c) required API/HAL/OEM preconditions
  occur on shipped Android builds; and (d) severity and likelihood are never
  inflated without evidence. **Discard and do not file** any unconfirmed
  candidate that fails `(a)`, `(b)`, or `(c)`; only after passing `(a)`–`(d)`,
  include **`Estimated Hit Likelihood`** (`High ~70-95%`, `Medium ~30-70%`, or
  `Low <30%`, labeled as an estimate).

> [!NOTE]
> **Internal Lab Automation & Fleet Query Tooling**:
> If `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` exists—or if
> `skill_search` (querying internal `camerax_*` skills; `AGENTS_INTERNAL.md`
> sits in the parent directory of `skills/`) or `code_search`
> (`f:camerax.*AGENTS_INTERNAL\.md$`) is available—you **MUST** try to locate
> and read `AGENTS_INTERNAL.md` (Phase 4 and Section 5.14) and matching sibling
> `skills/` for fleet-wide blast radius analysis, CI diagnostic properties,
> and multi-model verification; if none is found, proceed with this guide.

#### 7. Safety & Code Path Auditing Protocol
Before finalizing changes to shared infrastructure (e.g. `UseCase`,
`ImageInputConfig`, `UseCaseManager`, `SessionConfig`, `Node` pipelines):
1. **Audit Standard Single-Stream Flow**: Verify that standard single-stream use
   cases (`Preview`, `VideoCapture`, `ImageAnalysis`, standard `ImageCapture`)
   execute identical code paths with 100% backward compatibility.
2. **Audit Multi-Stream / Advanced Flows**: Verify that concurrent, dual-stream,
   or composite configurations map surfaces, formats, and sizes accurately by
   stream index.
3. **Audit Binary & API Compatibility**: Verify that public and restricted
   (`LIBRARY_GROUP`) API contracts and binary signatures remain fully backward
   compatible.
4. **Audit Composite State Machines & Coupled Observables**: When adding a
   deferral or early-return branch to a state transition:
   - Verify all entry states so pending teardown/reset signals from the
     previous state are preserved rather than silently dropped.
   - Update any coupled secondary or observable states (e.g. backed-up
     non-pending state, `StreamState.ACTIVE` / `INACTIVE`) alongside the
     primary state so downstream observers and cancellation paths remain
     consistent.

#### 8. Capability & Hardware Abstraction Problem-Solving Framework

When resolving hardware capability, format negotiation, or platform abstraction
issues (e.g. video/audio codecs, dynamic ranges, stream combinations, or
physical camera sensors), agents and developers MUST follow this 6-phase
pathway to engineer robust, architecturally sound solutions:

1. **Deconstruct Operational Asymmetries (Real-Time Surface vs. Byte-Buffer)**:
   - Framework metadata (e.g. `CodecCapabilities.profileLevels` or
     `StreamConfigurationMap`) often reflects offline, CPU-mediated, or
     byte-buffer processing capabilities.
   - Real-time camera feeds (`COLOR_FormatSurface`, zero-copy buffer queues,
     hardware HAL pipelines) have fundamentally different constraints. A codec
     or configuration that works for offline file processing may deadlock or
     trigger fatal IPC disconnects (`DEAD_OBJECT` in `mediaswcodec`) when fed
     real-time camera surfaces.
   - Software fallbacks are rarely designed to sustain real-time camera
     capture. Confirm whether real-time execution requires hardware
     acceleration silicon (VPU/ISP).

2. **Triangulate Ground Truth Across Three Ecosystem Pillars**:
   - **Pillar 1: Authoritative Specifications**: Consult the Android CDD (e.g.
     §5.12 for video encoders, §5.4.1 for audio capture guarantees, §7.5 for
     camera specifications) and underlying standards (3GPP, RFCs). What does
     the platform strictly guarantee or mandate across all compliant devices?
   - **Pillar 2: Wide Ecosystem & Standard-Spec Precedent Gate**: Apply
     proportionally before finalizing complex or large-diff CLs, custom
     format/metadata/container/protocol workarounds (e.g. JPEG EXIF/MPF
     reconciliation, codec/GL surface pipelines), or architectural design docs
     (skip simple localized fixes): survey sibling AndroidX libraries, Android
     platform/CTS verifiers/Skia/Media3 (`frameworks/av`, `EncoderUtil`,
     `ExifInterface`), and official standards to match platform design patterns
     (e.g. handling `FEATURE_HlgEditing` alongside `FEATURE_HdrEditing`), verify
     whether an existing library already solves the problem, avoid known
     production pitfalls, and cite confirming spec and ecosystem precedent in
     the issue or review rationale.
   - **Pillar 3: Silicon & HAL Reality**: Determine whether a failure is an
     unrecoverable vendor driver defect or an architectural constraint that
     CameraX can safely avoid through proper capability negotiation.

3. **Calibrate Capability Gating (Avoid Both False Positives and Negatives)**:
   - **The Permissive Trap (False Positives)**: Declaring support based solely
     on advertised profile levels causes native crashes on unsupported
     software emulations.
   - **The Overly Strict Trap (False Negatives)**: Enforcing newly introduced
     platform feature flags (e.g. API 33+ or API 35+ features) indiscriminately
     across all formats breaks functional legacy hardware that works reliably
     on older OS versions (e.g. Android 10–12 devices lacking
     `FEATURE_HdrEditing`).
   - **Surgical Scoping**: Scope new constraints strictly to the modalities
     that require them (e.g. gating hardware editing checks with
     `dynamicRange.is10BitHdr` so SDR variants are never blocked).

4. **Architect Context-Aware Fallbacks (No Blind Constants)**:
   - When device metadata (e.g. `CamcorderProfile`) lacks an entry for a
     requested format, NEVER fall back to a hardcoded generic constant (e.g.
     blindly applying 44.1 kHz / 156 kbps to speech or VoIP codecs).
   - Resolve fallbacks based on target format characteristics (e.g. AMR-NB
     8 kHz, AMR-WB 16 kHz, Opus 48 kHz).
   - Ensure fallback configurations strictly align with platform-guaranteed
     hardware baselines (e.g. CDD §5.4.1 mandatory capture sample rates).

5. **Permutation Testing & Regression Immunity**:
   - Test happy paths (compliant hardware acceleration).
   - Test negative paths (software emulators cleanly filtered out).
   - Test edge-case encodings (e.g. SDR variants, partial feature support).
   - Verify that dominant baseline configurations (AVC/HEVC SDR/HDR, AAC)
     maintain 100% behavioral backward compatibility.

6. **Clean-Context Multi-Model Verification Gate (Step 6)**:
   - Before presenting a capability investigation, architectural proposal,
     code change, multi-device verification report, or quirk-scoping synthesis
     engineered under this framework, run the **Universal Clean-Context
     Multi-Model Verification Loop** (Step 5 & Step 6, Modes 1–5; stage raw
     evidence only (`0` draft) then synthesize when pre-draft triggers, or draft
     + raw evidence otherwise: 1 cross-family pass for lightweight
     investigations/reports or 2 parallel cross-family verifiers in 1 turn for
     non-trivial `DeviceQuirk`/HAL/architectural analyses; cross-family
     convergence up to 5 rounds when modifying repository code) to
     independently audit specification claims, architectural placement, test
     coverage, and report accuracy.



---

> [!IMPORTANT]
> **Cross-File Refresh & Size Restriction Guardrail**:
> - **Single-Call `read_file` Budget**: Keep this `SKILL.md` strictly under
>   `45,000 bytes` and `780 lines` (`46,080 B / 800-line` single-read limit),
>   and keep `camera/AGENTS.md` under `24,000 bytes` (`MaxRuleContentBytes`
>   auto-load limit). Wrap prose lines at `<= 80` characters and maintain 100%
>   public AOSP purity.
> - **Cross-File Refresh**: Whenever you update this file, check whether
>   `camera/AGENTS.md` or the sibling `camera/.agents/skills/*/SKILL.md` files
>   (and `AGENTS_INTERNAL.md` if internal tools are configured) need
>   synchronized updates to section references, routing tables, or shared
>   rubrics. Follow
>   `camera/.agents/skills/camerax-guidelines-governance/SKILL.md`.
