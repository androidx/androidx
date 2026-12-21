# CameraX Verification, Framework Skepticism, Probes & Test Pyramid

Companion reference for `camera/.agents/skills/camerax-testing/SKILL.md`
(**Sections 1, 3, and 9**) and
`camera/.agents/skills/camerax-code-review/SKILL.md` (**Step 5 Mode 1**).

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

## 10. Android Framework & CTS Skepticism, Changed-Path Proof & Reviewer Probes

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
