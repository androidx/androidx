# CameraX Verification, Framework Skepticism, Probes & Test Pyramid

Companion reference for `camera/.agents/skills/camerax-testing/SKILL.md`
(**Sections 1, 3, and 9**) and
`camera/.agents/skills/camerax-code-review/SKILL.md` (**Step 5 Mode 1 and Step
6 Checkpoint 1**).

## 9. Solution Engineering & Test Pyramid Modernization Protocol

When evolving CameraX architecture, refactoring legacy components, or
optimizing test execution across the development lifecycle, apply this 4-step
protocol to engineer robust, maintainable solutions while preserving hardware
testability:

1. **Deconstruct Algorithmic Logic from Hardware Platform Dependencies**:
   - Complex configuration pipelines (e.g. video/audio profile resolvers, stream
     combination sort algorithms, dynamic range mapping, format selection)
     often entangle pure algorithmic calculations with physical HAL queries.
   - Separate pure deterministic calculations (resolving bitrates, sample
     rates, clamping ranges, sorting candidate resolutions) from hardware state
     accessors (`CamcorderProfile`, `CameraCharacteristics`, `MediaCodecList`).
   - Pure algorithmic and resolver logic can be tested deterministically across
     dozens of permutations on the host JVM without device flakiness, while
     hardware interaction is cleanly isolated behind minimal interfaces.

2. **Review-Driven Refactoring & Domain Boundary Hygiene**:
   - Maintain strict domain boundaries: constants and domain semantics
     belonging to one media format (e.g. video profile bitrates vs. audio
     bitrates, or camera sensor properties vs. encoder profiles) must never
     leak across format boundaries.
   - Heed reviewer signals: when code reviews reveal out-of-place constants,
     leaky abstractions, or misplaced defaults, resist applying ad-hoc patches
     or local suppressions. Instead, treat reviewer feedback as a prompt for
     structural refactoring that places domain knowledge in its rightful owner.

3. **Two-Tier Test Modernization & The Single Smoke Test Guardrail**:
   - To optimize CI lab resources and accelerate local developer velocity,
     apply the test pyramid:
     a. **Host-Side Migration (Robolectric / JVM)**: Migrate pure calculation,
        data specification (`MediaSpec`, `OutputOptions`), buffer
        manipulations, and profile resolver permutation suites from
        `androidTest/` to `test/`.
     b. **The Single Smoke Test Guardrail**: When migrating resolver or config
        test suites from `androidTest` to `test` (Robolectric), NEVER
        completely eliminate device-level testing if the component interfaces
        with real OEM framework profiles (`CamcorderProfile`,
        `MediaCodecList`). Always retain at least **one end-to-end smoke test
        on real devices** in `androidTest/` (e.g. verifying that resolving
        profiles against real device hardware produces valid, non-crashing
        configurations). This ensures real OEM hardware idiosyncrasies remain
        guarded while offloading combinatorial testing to fast host unit tests.

4. **Cross-Repository Downstream CI Synchronization**:
   - Maintain lifecycle awareness across repository boundaries. When migrating,
     renaming, or deleting test classes in `androidTest/`, downstream
     continuous testing suites may depend on these target mappings.
   - When internal tooling is configured, refer to `AGENTS_INTERNAL.md`
     (Section 4.5) to audit and synchronize downstream test target definitions
     simultaneously to prevent broken references in daily CI pipelines.

## 10. Framework & CTS Skepticism, Condition Scoping & Probes

1. **Do Not Trust Android Framework Javadoc, Fakes, or CTS Alone**:
   - Reading official Camera2, MediaCodec, or Extensions Javadoc is necessary
     for API compliance, but **real OEM HALs and framework implementations
     frequently diverge from Javadoc and host fakes** (`CameraManager`,
     `CameraDevice`, `CameraCaptureSession`, `OutputConfiguration`,
     `CameraExtensionSession`, `MediaCodec`, `Surface`).
   - Even **CTS-verified** platform behavior increases confidence without
     guaranteeing 100% uniform behavior in production: OEM waivers, older OS
     builds, vendor HAL quirks, logical-vs-physical camera metadata
     divergences, and multi-stream or partial-rebind combinations outside CTS
     matrices still fail on real devices.
   - Any non-test library change whose correctness depends on framework or HAL
     behavior must be empirically verified across **`>= 3` distinct OEMs and
     `>= 2` API levels (including min/max boundaries)** plus exact bug-repro
     devices, unless the blast radius is provably narrow (single-device, quirk,
     or chart-only; see `camerax-testing` Section 3).

2. **Changed-Path Coverage Beyond Existing Happy-Path Suites**:
   - Passing existing instrumentation suites does **not** prove newly added
     branches, error/timeout fallbacks, or partial-rebind paths were executed.
   - For behavioral library CLs, verify a concrete branch-to-test mapping
     confirming every new or changed path has `> 0` non-skipped executions
     backed by either: (a) an assertion on the changed branch outcome, (b) a
     forced fault/delay exercising the fallback or recovery path, or (c) a
     Before/After failing-to-passing delta on parent vs. patchset.

3. **Reviewer-Authored Temporary Repro & Device Probe Tests (Test Before
   Approving or Commenting)**:
   - When reviewing a production library CL whose author tests cover only
     isolated mocked/fake units or happy-path suites that miss changed paths,
     cross-component interactions (e.g. `CameraUseCaseAdapter` ->
     `SupportedSurfaceCombination` -> `SessionConfigAdapter` ->
     `CameraGraphConfigProvider`), or real OEM HAL behavior:
     a. In a clean isolated worktree (`git status --porcelain` empty before
        adding probes), write and run a **temporary end-to-end host repro
        test** (comparing parent vs. patchset Before/After) and/or a
        **temporary standalone `androidTest` probe** exercising the exact
        changed runtime path and corner cases across real multi-OEM devices.
     b. Use the empirical probe results to decide next steps: if the probe
        uncovers a real regression or corner-case defect, report the concrete
        reproduction scenario (attaching an adoptable test snippet where
        helpful) and ask the author to fix it and add permanent regression
        tests; if non-trivial production behavior has zero permanent coverage
        for the changed path, request targeted unit/device tests upfront.
     c. Always remove/revert temporary probe files cleanly before uploading or
        reusing the worktree (never upload temporary review probes).

4. **Test-Only CLs vs. High-Blast-Radius Library CLs**:
   - **Test-Only CLs**: Focus on confirming the fix is 100% proper
     (`camerax-testing` Section 2 non-tautological / anti-masking rules,
     `camerax-triage-and-quirks` Section 6.A, and determinism without masking)
     plus `> 0` non-skipped executions of modified `androidTest` classes on
     affected devices/emulators.
   - **High-Blast-Radius Library CLs & Multi-CL Stacks**: Changes touching
     `AndroidManifest.xml`, startup/component initializers, shared background
     executors that do not shut down on `CameraX.shutdown()`, unconditional
     `Logger.e` paths, `api/*current.txt`, or multi-CL stacks require
     stack-tip integration verification and downstream thread-leak / manifest
     impact checks in addition to full multi-OEM suite runs.

5. **Scope Tests by What the Change Reaches, Not by the Bug Report**:
   - A narrow bug report often leads to a change on a path that every device
     runs. Before choosing tests, write down what the changed path reaches
     (Change Blast Radius vs. narrow Bug Scope), which conditions below the
     diff touches, and what result would prove the fix wrong. The narrow-scope
     exemption in `camerax-testing` Section 3 applies to the changed path, not
     to the bug report.
   - Picking suites by module selects test *classes*, not devices or
     conditions, so a complete-looking suite list can still miss the changed
     behavior. Read the diff and add only the conditions that match:
     - *GL/EGL, shaders, readback*: `>= 3` distinct GPU vendors when in the
       fleet (e.g., Mali, Adreno, PowerVR/Xclipse) and driver generations,
       GLES 2.0/3.0, asymmetric texture vs. renderbuffer size limits, smallest
       and largest buffers (e.g., 1-row/odd-height boundaries), low-RAM
       devices, early/headless EGL init, and 32/64-bit JNI/native ABI & stride
       bounds when native code changes.
     - *3A, flash, torch*: interacting modes (torch, screen flash, low-light
       boost, metering, torch strength), cameras without a flash unit, template
       parity, and per-request metadata checks rather than final state only.
     - *Stream, size, format, dynamic-range, or use-case selection*: hardware
       levels, query vs. live session parity, sequential bind/unbind, stream
       sharing, effects, stabilization, and interop option priority.
     - *Session, surface, or close ordering*: partial re-bind, full unbind,
       camera switch, pause/resume, `ON_DESTROY`, and disconnect under load.
     - *Extensions or vendor post-processing*: Basic and Advanced OEM extenders
       (via `CameraExtensionSession` / stub), pipelines with and without
       capture results, mid-capture `onSessionStop`, late or missing failure
       callbacks, and vendor service version boundaries.
     - *Codec, audio, muxer*: hardware and software codecs
       (`COLOR_FormatSurface` vs. byte-buffer), SDR and 10-bit HDR,
       quality-bucket preservation, and stop/pause while frames are in flight.
     - *Device predicates (`Quirk`)*: every regional and carrier SKU variant
       (`Build.DEVICE` vs. `Build.MODEL`), unit-test rows copied from real
       device identities (never fabricated tuples), OS-ceiling persistence, and
       an unaffected sibling as a control.
     - *New caps, filters, or limits*: the most capable devices as well as the
       failing one. A documented "supported up to" minimum baseline is not a
       hardware ceiling, so prefer a runtime capability query over a static cap.
   - Cover each matching condition at least once, and test combinations only
     where the diff couples them.

6. **Find the Affected Devices Before Locking the Design**:
   - When specs and existing results cannot tell which devices take the changed
     path or hit driver limits, run one short temporary probe on the broadest
     available pool and log raw values (limits, latency, driver version,
     outcome). Stage the output as raw evidence for Checkpoint 1. A surprise
     found here changes a plan once; the same surprise after review forces a
     redesign and repeats every device run. Skip the probe only when every
     device hitting the changed path's driver/hardware limit (not merely the
     bug-reported device) is already known; keep probes low-RAM safe (log caps
     before heavy allocations) and remove them before the clean final build.

7. **Run the Cheapest Disproof First**:
   - Start with the repro, boundary, and newly found devices (paired
     Before/After; on a multi-CL stack, `Before` is the parent commit `HEAD~1`
     for incremental fixes), then broad multi-OEM suites, then chart and
     full-fleet stress runs. Do not widen while a narrower run has an
     unexplained failure, and hold wide runs until review stops changing
     production code, because each rewrite voids them (`COMMIT_AND_AMEND.md`
     Stage 2).
   - For races, deadlocks, timeouts, and `OOM`/`lmkd`, the Before run must show
     the fault signature in its logs under realistic load or fault injection.
     If Before never reaches the fault, a passing After proves nothing.
