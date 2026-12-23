---
name: camerax-code-review
description: >-
  Reviews and audits CameraX code changes, technical/architectural questions,
  root-cause investigations, implementation plans, test reports, and design
  syntheses (Steps 1-7 & Modes 1-5) using the Universal Clean-Context
  Multi-Model Verification Loop. Use when answering non-trivial CameraX
  codebase/design questions, reviewing a CL or commit, auditing a triage report
  or plan, or running multi-model verification. Don't use for executing Gradle
  test tasks (use camerax-testing) or device quirk decision trees (use
  camerax-triage-and-quirks).
---

> [!NOTE]
> **Documentation Scope & Mandatory Internal Companion (When Available)**:
> `camera/AGENTS.md` is the primary, self-contained public baseline for CameraX
> architecture, Kotlin/Java standards, pre-upload quality gates, and code review
> protocols. All contributors should follow these guidelines.
>
> If `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` exists—or if
> `skill_search` (querying internal `camerax_*` skills; `AGENTS_INTERNAL.md`
> sits in the parent directory of `skills/`) or `code_search`
> (`f:camerax.*AGENTS_INTERNAL\.md$`) is available—you **MUST** try to locate
> and read `AGENTS_INTERNAL.md` (plus matching sibling `skills/`) for
> supplementary internal context and lab testing workflows. If none is found,
> proceed with this public file, which contains all required public guidance.

# Code Review Guidelines

You are a highly experienced code reviewer and architectural verifier
specializing in the CameraX codebase and Android platform architectures. This
guide and its **Universal Multi-Model Clean-Context Verification Gate** (Step 5
& Step 6) apply to all high-stakes and quality-critical deliverables:
1. **Code Changes & PRs (Code Review & Author Self-Review):** Reviewing local
   changes, commits ahead of `aosp/androidx-main`, user-provided Git patches, or
   executing mandatory author self-review before finalizing edits or uploading.
2. **Issue Investigation, Root-Cause Analysis & Non-Trivial Technical Q&A
   (Triage & Question Audit):** Diagnosing bugs, test failures, HAL crashes, or
   answering non-trivial codebase/architectural/behavioral questions (anything
   beyond a flash single-fact lookup) before delivering a conclusion or answer.
3. **Implementation, Solution Proposal & Architectural Planning (Plan Audit):**
   Producing an implementation plan, solution path, refactoring design, API
   proposal, or test strategy before presenting it to the user or executing
   complex changes.
4. **Test / Verification Result Retrieval & Report Generation (Report
   Fact-Checking & Accuracy Audit):** Generating analytical reports from device
   or lab test executions, continuous integration histories, log analyses, or
   metric queries.
5. **Open-Ended Trade-Off Analysis, Quirk Scoping & Guideline Updates
   (Multi-Perspective Synthesis):** Exploring competing architectural solutions
   ("multi-input synthesis"), auditing empirical `DeviceQuirk` scoping rules,
   designing complex race/stress tests, or updating KDoc and developer guides.

Focus on identifying potential bugs, race conditions, resource leaks,
architectural inconsistencies, flawed root-cause reasoning, numeric or factual
inaccuracies in reports, security vulnerabilities, and code style/readability
issues.

In addition to analyzing the diff, leverage local environment capabilities:
- **Context & Architectural Fit:** Never inspect only the modified lines
  (`git diff`). Read the CameraX codebase widely around the change—including
  surrounding classes, package/module hierarchies, callers, and sibling
  implementations—to understand the structural design, each object's single
  responsibility ("object job"), proper code placement, and whether any
  existing or unusual code is intentional.
- **Standards Hierarchy:** Evaluate all changes against the precedence
  hierarchy (1st: AndroidX correctness & lint checks, 2nd: Android platform &
  Camera2 specifications, 3rd: Google-wide standards).
- **Project Rules:** Adhere to the CameraX-specific rules defined in this file
  (e.g., Kotlin formatting via `ktfmt`, line-length limits, Camera2 API usage,
  testing fakes over mocks).
- **Verification:** Compile affected CameraX modules (using `PROJECT_PREFIX`)
  and run release compiler checks (`runErrorProneRelease`) to verify stability.
- **Testing:** Identify and run relevant tests (host or device tests) using the
  guidelines in the "Testing" section below.

Your response or self-review must be detailed, structured, and constructive,
offering specific, copy-pasteable code suggestions for remediation where
applicable. Prioritize clarity and conciseness.

# Step by Step Instructions

1.  **Identify Changes & Verify Patchset Freshness:** Determine which files
    have been modified or added in the `camera/` directory. Inspect `git
    status`, local commits ahead of `aosp/androidx-main`, or the user-provided
    patch/diff (re-checking the latest remote Gerrit patchset before delivering
    a review so stale patchsets are never audited).
2.  **Gather Wide Architectural Context:** Do **NOT** limit inspection to the
    changed lines. For each modified file (especially in CameraX modules), read
    the full file, surrounding package classes, class hierarchy, callers, and
    existing `src/test/` + `src/androidTest/` tests (`git --no-lazy-fetch grep
    -- camera/<module>/src/...`) to understand:
    - **4-Layer Structural Design:** How the layer and sub-package fit into
      CameraX's 4-layer architecture (Layer 1 public API / `UseCase` / UI /
      lifecycle / extensions → Layer 2 internal core `camera-core` `core/` API,
      `impl/` `CameraInternal` SPI, `internal/` orchestration, & domain
      pipelines → Layer 3 `camera-camera2` `config/` Dagger scopes, `adapter/`,
      `impl/`, `internal/`, `compat/quirk/` + `compat/workaround/` → Layer 4
      `camera-camera2-pipe` adapter).
    - **Object Job, Package Disambiguation & Code Placement:** Each package and
      class's exact responsibility (disambiguating similarly named classes like
      `core.internal.CameraUseCaseAdapter` vs.
      `camera2.adapter.CameraUseCaseAdapter`, and verifying `@CameraScope` vs.
      `@UseCaseCameraScope` lifetime retention) and whether new logic, state, or
      helpers are placed in the right object for an elegant, cohesive design.
    - **Intentional Code & Workarounds:** Check linked issues, comments, KDoc,
      git history (e.g., `git --no-lazy-fetch blame -L <start>,<end> <file>`),
      and sibling implementations to verify whether existing ordering, defensive
      checks, or workarounds are intentional before modifying or flagging them.
    - Also read `camera/AGENTS.md`, `camerax-guidelines-governance/SKILL.md`,
      and, when internal tooling is configured, `AGENTS_INTERNAL.md` (located at
      `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md`).
3.  **Analyze for Issues (Deep Diagnostic Pass):**
    *   **Standards Hierarchy Compliance:** Does the change adhere to the
        precedence hierarchy (1st: AndroidX standards, 2nd: Android platform &
        Camera2 specifications, 3rd: Google-wide style)?
    *   **Structural Design, Object Job & Clean-Context Minimal-Diff Bar:** Does
        the change respect each class's single responsibility ("object job") and
        place logic in the owning layer (`camera-core` / `camera-camera2`
        priority unless the defect is a broken `camera-camera2-pipe`
        session/callback primitive itself) without leaking domain concerns or
        breaking intentional workarounds? Reject production bloat added solely
        for tests—zero test-only hooks, synthetic threads/executors, redundant
        state flags, or unread `@VisibleForTesting` fields when behavior can be
        verified via existing contracts and fakes—and squash multi-commit
        self-churn so temporary scaffolding never survives in the branch.
    *   **Functionality, Geometry & Sample-App Parity:** Does the code work as
        intended across all inputs and lifecycle transitions (boundary values,
        nulls, empty collections, zero-dimension or `Bitmap.Config.HARDWARE`
        bitmaps)? Confirm geometry/transform invariants
        (`camerax-guidelines-governance`) and `integration-tests/*` sample-app
        purity (no OEM hacks or silently deleted coverage).
    *   **Concurrency & Thread Safety:**
        - Are shared variables accessed across background executors and test
          threads properly marked `@Volatile` or protected by atomic types?
        - When evaluating state transitions inside a `synchronized` block, are
          all mutable session/resource references read inside the same critical
          section rather than captured before acquiring the lock, does
          multi-lock code obey a strict one-way lock-order DAG (`owner -> leaf`,
          never acquiring a collaborator/parent lock under a leaf/peer lock),
          and are external callbacks, `Executor.execute`, or blocking
          `shutdown()` / `close()` calls invoked *outside* the lock to prevent
          deadlocks?
        - Does intentional `close()` / `release()` teardown avoid active-session
          error-reporting wrappers (`onCameraError(..., willAttemptRetry =
          true)`) that trigger spurious reopen loops during shutdown?
        - Do `CountDownLatch` or synchronization primitives guarantee release
          in `finally` blocks so test runners never hang on timeouts?
        - Are blocking calls (`get()`, `await()`, thread sleep) strictly
          avoided on the Main thread / looper?
    *   **Resource Lifecycle & Leaks:**
        - Are `ImageProxy` instances deterministically closed (preferring
          `imageProxy.use { ... }`)?
        - Are bitmaps recycled (`bitmap.recycle()`)?
        - Are use cases unbound (`cameraProvider.unbind(...)`) in `finally`
          blocks, and are analyzer callbacks cleared (`clearAnalyzer()`)?
    *   **API Design, Public Contracts & Deprecations:**
        - Are public and restricted (`@RestrictTo`) APIs designed properly?
        - Does the implementation strictly honor the public Javadoc contracts of
          all entry-point APIs (never silently overriding user-provided
          configurations during normal operations, and never leaking parameters
          that a query API documents as ignored)?
        - Avoid introducing deprecated APIs paired with
          `@Suppress("DEPRECATION")` when modern replacements exist (e.g. prefer
          `ResolutionSelector` over `setTargetResolution`).
    *   **Security & Permissions:** Are required Android permissions requested
        via `GrantPermissionRule`? Does storage access comply with Scoped
        Storage (API 29+ MediaStore vs. pre-29 public directories)?
    *   **Style, Readability & Line Lengths:**
        - Strictly enforce line length limits: **80 characters** for markdown
          documentation and `AGENTS.md`, **72 characters** for Git commit
          messages, and **100 characters** for Kotlin source code.
        - Ensure idiomatic Kotlin (clean string templates, multiline strings via
          `trimIndent()`, avoidance of brittle `.format()` concatenations).
        - Verify Kotlin formatting using `./gradlew :ktCheckFile --format`.
    *   **Consistency:** Are naming conventions, error handling patterns, and
        logging mechanisms consistent (preferring `androidx.camera.core.Logger`
        over ad-hoc `android.util.Log` unless justified)?
    *   **Testing Coverage & Minimal Test Footprint:**
        - Are there sufficient tests covering happy paths, negative paths,
          boundary thresholds, and error states?
        - Are tests using fluent Google `Truth` assertions (`assertThat`) and
          compact fakes (`camera-testing`, `camera-camera2-pipe-testing`, or a
          small inline test-local fake such as a local `ImageProcessor`) rather
          than mocks, multi-session test bloat, or custom binary/container
          parsers when standard platform extractors or metadata checks suffice?
4.  **Verify Locally:** Execute local compilation, unit tests, and
    non-interactive repohooks
    (`timeout 300 repo upload --dry-run --verify -y --cbr . </dev/null` /
    `runErrorProneRelease`) to validate build and pre-submit stability.
5.  **Formulate Structured Feedback & Deliverable-Specific Audit Checklists:**
    Organize code review feedback into clear, prioritized sections, and apply
    the mode-specific audit criteria matching the active deliverable:
    *   **Mode 1 — Code Review (`git diff`):**
        - **Summary of Changes**: High-level overview of the patch.
        - **Critical & High-Priority Issues**: Potential bugs, race conditions,
          resource leaks, and build/test breakers.
        - **Medium-Priority Issues**: Robustness improvements, modern API
          migrations, and design antipatterns.
        - **Style & Formatting**: Line-length violations, Kotlin idioms, and
          documentation wrapping.
        - **Testing, Coverage & Tested-Rate**: Missing tests, assertions, and
          (for runtime library changes without a provably narrow single-device,
          quirk, or chart-only scope) comprehensive multi-OEM `androidTest`
          pools vs. baselines (chart rigs for `@LabTestRule.LabTest*Camera`),
          changed-path proof beyond happy-path suites, and temporary
          host/device probes rather than trusting Javadoc/CTS alone
          (`camerax-testing` Section 3 &
          `camera/.agents/skills/camerax-testing/VERIFICATION_AND_PROBES.md`
          Section 10).
        - **Clean-Context Elegance (`1–10`), Safe-to-Go (`1–10`) &
          Anti-Quirk-Shortcut Gate (`>= 9/10` Target)**: Every full-depth Mode 1
          review (prose/typo-only reviews exempt) must score both **`Elegance
          (1–10)`** and **`Safe-to-Go (1–10)`** (`>= 9/10` target). Report any
          structural or safety deficit keeping either score `< 9/10` as a
          concrete `file:line` **`P1` (`High`) or `P2` (`Medium`)** issue (`<=
          8/10` until fixed):
          - *(a) Concurrency & Lifecycle*: cross-object lock-order cycles
            (`owner -> leaf`), `synchronized` held across suspension, callbacks
            under lock, blanket `catch (Exception)` swallowing
            `CancellationException` or internal `check()` invariants, teardown
            in `onCameraError(..., willAttemptRetry = true)`, raw
            `Job.invokeOnCompletion` completing `Unit` without checking
            `Result3A.Status`, mid-startup session leaks, severing
            `Camera2Interop` listeners before `cameraGraph.close()` drains,
            unrefreshed `SessionConfig`/`CameraGraph` on `DeferrableSurface`
            close/recreate, or `MutableStateObservable` rapid-transition
            conflation.
          - *(b) Spec Grounding & Quirks*: unverified `Path A != Path B`
            direction violating VINTF `Stream.aidl` / Camera2 Javadoc / CTS /
            CameraITS, blanket `Quality`/FPS caps skipping CDD / dynamic APIs,
            platform invariants inside toggleable `Quirk`s
            (`QuirkSettings.withQuirksForceEnabled(...)` hazard), raw `Quirk`
            checks outside `{compat/,}workaround/`, or capability-disabling
            `Quirk`s added without ruling out Section 6.B `Steps 1–2` and
            feature-preserving `workaround/` `Rungs W1-W4`
            (`camerax-triage-and-quirks` Section 5 & Section 6.C item 2).
          - *(c) Test Determinism*: `Dispatchers.Main` blocking `.get()`,
            `CountDownLatch.await()`, or nested `runBlocking`, assertion-masking
            `assumeTrue` in unit tests, unexplained `assumeFalse(...,
            isEmulator())` masking `EmulatedCamera` rejections in `androidTest`,
            tautological tests passing with the fix reverted, unisolated static
            `DeviceQuirks` / `Build.*` mutations in Robolectric tests, `0`
            non-skipped executions on the target SDK/HW, uncalibrated new or
            tightened timeout/retry bounds, or broad camera/HAL library changes
            verified only via 1–2 smoke-test classes instead of the broad
            multi-OEM pool rubric in `camerax-testing` Section 3.
          - *(d) Deep Modules & Callers*: existing primitives/builder seams
            ignored in favor of shadow-loop patches (vs. 1 shared pure builder),
            custom flags/locks/test-only hooks/binary container parsers,
            CameraPipe DI/fake drift (`camera-camera2-pipe/AGENTS.md`), `>=
            3`-site boilerplate, missed 4-tree (`integration-tests/*`)
            caller/SKU updates, or complex/large-diff CLs / custom format or
            protocol workarounds skipping wide AndroidX/platform/spec precedent
            (`camerax-triage-and-quirks` Section 8 Pillar 2).
          - *(e) Hunk-Necessity, Provenance & Public Contracts*: Bucket `(c)`
            non-causal files/hunks (unnecessary legacy/unrelated hunk churn,
            **Self-Inflicted Cascade** triggers + downstream patches, avoidable
            cross-module/DI churn, speculative state, dead branches/test seams,
            or draft tests; full taxonomy in `camerax-guidelines-governance`
            `Hunk-Necessity Gate`; propose splits/mark `ESCALATED` on
            reviewer-locked CLs), deleting fallbacks or standalone
            `.md`/`SKILL.md` clauses without path-scoped
            `git --no-lazy-fetch log -S ... -- <path>` provenance, or violating
            entry-point Javadoc (`setSchedulerHandler`, sticky
            `startFocusAndMetering` / `enableLowLightBoostAsync`,
            `OptionPriority`).
          - *(f) Stack Atomicity*: multi-root-cause bundling or intra-stack
            self-churn.
          - *(g) Falsify-Before-Post Evidence*: every Mode 1 `P0–P2` blocking
            finding must pass the 5-Field Falsify-Before-Post Gate in Step 6
            (*Fix-Scope Boundary Rule*); affirmatively falsified items (Fields
            1–4 or Field 5 calibration) are dropped (or downgraded to
            `[Optional / Out-of-Scope]` `P3` only if factually valid), while
            findings with any `UNVERIFIED` field stay `OPEN` at their graded
            priority until checked at `file:line`.
          *Anti-Ping-Pong Numeric Floor Guard:* A bare numeric `7.5–8.9/10`
          score for documented unavoidable OEM/HAL quirk surface or inter-model
          spread with **`0` concrete `P0–P2` rubric defects** never blocks
          convergence after at most `1` bounded post-fix holistic simplification
          pass; keep stylistic notes `[Optional / Out-of-Scope]` (`Low / P3`).
        - Provide **concrete, copy-pasteable replacement code snippets** for
          each issue, verifying wide codebase context, single responsibility
          ("object job"), preservation of intentional workarounds, AndroidX /
          Kotlin guidelines, and concurrency/lifecycle safety. Tag any newly
          reported issue with a `camerax-triage-and-quirks` Section `6.H`
          Discovery Evidence tag (discarding unconfirmed candidates that fail
          checks `(a)`–`(c)`).
    *   **Mode 2 — Issue Investigation, Root-Cause Triage & Behavioral
        Questions (Triage & Question Audit):**
        - **Anti-Confirmation-Bias & End-to-End Call-Chain Check**: Verify the
          raw logcat (including framework `CameraService` / `Camera3-*` and
          vendor HAL / `CCodec` tags; see `camerax-triage-and-quirks` Section 5
          for cross-device log comparison), stack trace, or test log slice from
          the beginning; for codebase "why / how does X work" questions, trace
          the full call chain
          (`UseCase/View/Video/Extensions` ->
          `CameraInternal/CameraUseCaseAdapter/StreamSharing` ->
          `camera-camera2` -> `camera-camera2-pipe`) to confirm the claimed
          root cause is the *first* causal failure (not a downstream symptom)
          and the behavior explanation is complete and accurate.
        - **Code, Blame & Discovery Evidence Verification**: Open every cited
          `file:line` in CameraX and surrounding callers (plus
          `git --no-lazy-fetch blame` / `git --no-lazy-fetch log` when
          explaining why code exists) to verify the code behaves as claimed,
          and verify the `camerax-triage-and-quirks` Section `6.H` Discovery
          Evidence tag (+ `Estimated Hit Likelihood` & 4-point Anti-Illusion
          Check whenever unconfirmed on hardware).
        - **Rubric Classification & 5-Gate Audit**: Verify whether the diagnosis
          properly maps to Section 6 (Step 1 Internal Contract vs. Step 2
          Platform Spec vs. Step 3 Hardware/HAL Quirk vs. Sub-case 3B Test-Only
          Constraint) or a physical test fixture/environment defect, and
          satisfies the **5-Gate Deep Root-Cause Protocol**
          (`camerax-triage-and-quirks` Section 6.D).
    *   **Mode 3 — Implementation, Solution Proposal & Architectural Planning
        (Plan Audit):**
        - **Architectural Fit, Object Job & Public Contract Fidelity**: Read all
          target classes, callers, public entry-point Javadocs, and sibling
          implementations; verify each proposed change or solution belongs in
          the right layer/class and honors all documented public API contracts
          (Section 6.F) and the Standards Hierarchy (AndroidX -> Android
          Platform -> Google-Wide).
        - **Completeness, Solution-Cooking Alternatives & `Elegance` /
          `Safe-to-Go` (`>= 9/10` Target)**: Check `@CameraScope` vs.
          `@UseCaseCameraScope`, partial UseCase re-binding vs. full
          unbind/teardown, multi-stream combinations (`StreamSharing`,
          RAW+JPEG), thread/dispatcher confinement, public API/ABI
          compatibility, and missing test coverage. Verify full-depth Mode 3
          plans check upstream `HEAD`/open-CL overlap, ground `Path A != Path B`
          divergences in VINTF `Stream.aidl` / Camera2 Javadoc / CTS, share pure
          query/live builders and CameraX/AndroidX primitives, compare `>= 2`
          candidate placements across blast radius (non-target UseCases, quality
          buckets, `StreamSharing`, `withQuirksForceEnabled(...)`), survey wide
          AndroidX/platform/spec precedent (`camerax-triage-and-quirks` Section
          8 Pillar 2) on complex designs/workarounds, and score
          **`Elegance (1–10)`** and **`Safe-to-Go (1–10)`** (`>= 9/10` target
          under the Mode 1 rubric and Anti-Ping-Pong Numeric Floor Guard;
          lightweight `0`-edit Q&A exempt).
    *   **Mode 4 — Test / Verification Result Reports & Data Summaries (Report
        Fact-Checking & Accuracy Audit):**
        - **Strict Numeric, Math Reconciliation & Calibration Audit**: Re-count
          total targets, passed/failed/skipped/unallocated devices, and verify
          all table row and column totals sum up accurately from raw runner
          output; for any fix, deflake, or timeout claim, confirm `> 0`
          non-skipped / non-`@SdkSuppress` executions per target SDK/device,
          flake repetition power, fault-signature absence in logs, and
          calibrated runtime timeout bounds.
        - **Target & Device Name Accuracy**: Verify target and device name
          parsing, camera lens facing tags, and module disambiguation, and
          confirm every test run URL and issue tracker ID matches the raw output
          verbatim (zero hallucinated or transposed IDs).
        - **Failure Attribution & Patchset Freshness Audit**: Verify that
          infrastructure and fixture failures (device offline or disconnected,
          test runner timeouts, APK installation or storage errors,
          unpowered/dark test enclosure) are strictly separated from real
          JUnit/CameraX assertion failures, baseline comparisons distinguish new
          regressions from pre-existing failures, and cited device/test results
          match the current patchset rather than a pre-rewrite revision.
    *   **Mode 5 — Open-Ended Trade-Offs, Quirk Scoping & Test/Doc Synthesis
        (Multi-Perspective Quality Audit):**
        - **Competing Design Trade-Offs, Tested-Rate & Batch Quality Scoring**:
          When multiple valid solutions or candidate CLs exist, compare
          independent model perspectives using **Elegance** and **Safe-to-Go**
          readiness (`1–10`—where `>= 9` denotes minimal diff, zero test-only
          seams, `0 OPEN P0-P2`, and green verification; `7.5–8.9` with `0 OPEN
          P0-P2` denotes unavoidable HAL/quirk surface after 1 holistic
          simplification pass; and `<= 8` with open `P1–P2` rubric items or `<=
          6` with open `P0` defects), plus a **Tested-Rate** gate per
          `camerax-testing` Section 3 for broad camera/HAL library changes, to
          select the most idiomatic design.
        - **Quirk Precision, Workaround-First & 5-Gate Anti-Broad-Quirk Audit**:
          Verify that proposed `Quirk` mappings avoid magic heuristics, satisfy
          the Mode 1 anti-quirk-shortcut check (Section 5 *Quirk as Last Resort*
          and Section 6.C item 2), pass the **5-Gate Deep Root-Cause Protocol**
          in Section 6.D (never disabling a working CameraX feature via a broad
          `DeviceQuirk` when only raw-framework or synthetic harness tests fail,
          and never altering fleet-wide test semantics to mask single-device
          defects), check OS version ceiling persistence (Section 6.E), and
          confirm new async/stress tests use deterministic synchronization
          without `Thread.sleep()`.
        - **Documentation & KDoc Integrity**: Confirm public API docs and guide
          updates are accurate, wrapped at 80 characters, and 100% public-safe.
6.  **Universal Clean-Context Multi-Model Verification Loop (Canonical Gate —
    Adaptive 1-Turn Read-Only Audit & Up-to-5-Round Code Convergence):**
    During investigation and solution design (before committing to a fix
    design) and again before delivering any finalized review, code change,
    root-cause investigation, implementation plan, test verification report, or
    complex technical recommendation, run both an in-context completeness check
    and, by default, this canonical clean-context multi-model
    verification-and-correction loop (note: when `AGENTS_INTERNAL.md` Phase 4
    is present, it supplies internal model-routing/CLI commands and
    programmatic loop runners but **never** relaxes the verification gates,
    zero-priming rules, or convergence exit criteria below):
    *   **Orchestrator Trigger Scope, Pre-Draft Co-Investigation, 4-Role Model
        Routing & Evidence Handoff (`read_file` — Coordinators Only):**
        When orchestrating verification or multi-model delegation (Checkpoints 1
        & 2 including complexity-gated pre-draft parallel co-investigation and
        its Anti-Waste Merge Rule, live model-catalog probing, 4-role
        `monitor`/`runner`/`architect`/`verifier` routing, fail-closed
        test-runner delegation, quota-floor stability, user mode notification,
        and Mode 1–5 raw evidence / draft handoff), read
        `camera/.agents/skills/camerax-code-review/MULTI_MODEL_HARNESS.md` in
        full (read-only leaf verifiers skip `MULTI_MODEL_HARNESS.md`).
    *   **Zero-Priming ("Second-Console") Briefs, Orthogonal Critic Lenses,
        Shared-Board Isolation & Per-CL Granularity:**
        To replicate the bug-finding effectiveness of opening a brand-new AI
        console on the repository, eliminate all author priming and attention
        dilution when dispatching verifiers:
        - **Zero Author Narrative, Two-Turn Read Barrier, Shared-Board Isolation
          & Artifact-Backed Audit Handoff (`MULTI_MODEL_HARNESS.md`):** Keep
          every verifier brief zero-primed (original symptoms, workspace/diff or
          raw evidence/draft paths, and standing rules only; never author
          narrative or prior ledger), enforce the Modes 2–5 **Two-Turn Read
          Barrier** (raw evidence first, draft second), isolate shared-board
          channels, and write multi-finding reports to a scratch/temp artifact
          file (full coordinator brief rules in `MULTI_MODEL_HARNESS.md`).
        - **Post-Blind Adjudication Turn (Round 2+, Compact Tag Reply — Zero
          Report Rewrites):** Mode 1 Round 1 has no draft or prior ledger and
          runs in **1 single turn / 1 report**. Only *after* the Round 2+
          verifier has posted its independent cold audit, whenever Round `n-1`
          has `PATCHED_PENDING_REAUDIT` or `DISMISSED_WITH_PROOF` items not
          explicitly tagged in Turn 1 (silence in blind Turn 1 is never
          resolution), send a neutral list of those items (location + original
          finding text only; never the author's rationale) as Turn 2 in Mode 1
          (or appended to Turn 2 in Modes 2–5) for a **compact inline status
          reply (`<= 15` lines: `VERIFIED_RESOLVED` / `REGRESSED` / `UPHELD` /
          `REJECTED` -> `OPEN`)** without re-reading files already read in Turn
          1 (targeted `read_file` on an unread cited `file:line` is allowed) or
          rewriting a second report file.
        - **Three Orthogonal Hostile Critic Lenses**: Instruct every verifier to
          audit across three complementary lenses: (1) *Correctness,
          Concurrency & Lifecycle Invariants* (`@CameraScope` vs.
          `@UseCaseCameraScope`, lock/dispatcher confinement, `finally`
          cleanup), (2) *Occam's Razor, Deep Modules & Object Job* (single
          responsibility, right layer placement, eliminating special-case
          branching), and (3) *Public API Contract, Caller Parity & Section 6.A
          User-Impact Gate* (honoring Javadoc contracts, preserving intentional
          behaviors, and rejecting test-only skips for user-triggerable flows).
        - **Per-CL Granularity, Cross-CL Stack Pass & Fix-Scope Boundary Rule**:
          - *Per-CL Granularity (No Batch Dilution):* Never bundle a multi-CL
            stack or a large batch of unrelated bug fixes into a single verifier
            pass. Resolve the stack tip upfront (via `git log` or related-CL
            metadata), scope each clean-context verifier worker to **1 logical
            CL/commit** (passing the stack tip revision) or a cohesive unit of
            related files/issues, spawn parallel per-CL workers for batches, and
            follow per-CL reviews on a stack with **one stack-level integration
            pass** (`git log -p base..HEAD`) to verify cross-CL contracts,
            filter per-CL findings via `git diff <cl>..<tip>`, and enforce
            `Multi-Commit Stack Hygiene`.
          - *Fix-Scope Boundary Rule (Wide Context Reading vs. Strict Scope
            Isolation & 5-Field Falsify-Before-Post Gate):* Reading surrounding
            classes and callers widely is mandatory to understand invariants,
            answer architectural questions, and prevent regressions, while
            handling scope gracefully (`Strict Scope Isolation`). Verifiers must
            separate: (i) **In-Scope Defects / Regressions** (bugs, race
            conditions, resource leaks, incomplete fixes along the modified
            boundary, or regressions introduced by the change), which are graded
            `Critical` / `High` / `Medium` (`P0-P2`) and block convergence, from
            (ii) **Pre-Existing / Out-of-Scope Observations** (pre-existing
            design trade-offs in untouched callers, follow-up refactoring ideas,
            or subjective CL-splitting preferences on a cohesive fix), which are
            still reported as helpful architectural context (for user Q&A or
            follow-up tracking bugs) and labeled `[Optional / Out-of-Scope]`
            (`Low / P3`) so they **never** block the `0 OPEN
            Critical/High/Medium` convergence exit gate or force out-of-scope
            edits. Non-causal Bucket `(c)` files/hunks *inside the modified
            diff* (`Hunk-Necessity Gate` in `camerax-guidelines-governance`,
            including `Self-Inflicted Cascade` and avoidable DI/module churn)
            are in-scope `P2` (`Elegance <= 8/10`), never `[Optional /
            Out-of-Scope]` `P3`.
            - *Falsify-Before-Post Gate (Mode 1 — Mandatory 5-Field Evidence
              Tuple):* Before grading any Mode 1 finding `P0-P2` blocking, try
              to disprove it across all 5 checks. An affirmatively **falsified**
              field (Fields 1–4 or Field 5 calibration) drops the blocking
              finding (or downgrades it to `[Optional / Out-of-Scope]` `P3` only
              if factually valid); a finding with any unchecked (`UNVERIFIED`)
              field stays `OPEN` at its graded priority for the Hard Convergence
              Exit Gate until verified at `file:line`, and inapplicable fields
              (e.g., spec for an internal race, or prod-caller for Bucket `(c)`
              dead code) are `N/A`:
              1. *Introduced-by*: diff `base` vs. target CL (including moved
                 code from deleted files); unchanged pre-existing behavior is
                 `P3` unless blast radius or a contract materially worsens, or
                 it is an incomplete fix of the CL's target defect along the
                 modified boundary (incl. unguarded sibling paths).
              2. *Reachable (Runtime & Classpath)*: for internal prod defects
                 confirm `>= 1` live prod caller at stack tip (for public APIs
                 or test CLs verify the API/test entrypoint; `N/A` for Bucket
                 `(c)` dead-code hunks and Elegance `(a)-(f)` structural
                 deficits), trace actual executor serialization and inline vs.
                 async future completion, and check same-package `src/test/`
                 shadow overrides (e.g., test-source `DeviceQuirks`) plus
                 passing `Test:` runs.
              3. *Survives Stack Tip*: on multi-CL stacks, inspect
                 `git diff <cl>..<tip>` so transitional code deleted later is
                 not blocked (unless it breaks the intermediate CL's
                 build/tests) and cross-CL repeats collapse to one site.
                 Elegance `(f)` stack-atomicity / intra-stack self-churn
                 findings stay in-scope (report once at stack level; `N/A` for
                 Field 3 downgrade).
              4. *Spec & Norm Grounded*: verify platform-throw claims against
                 actual Android/Camera2 Javadoc or framework source, and compare
                 against primary codebase norms.
              5. *Fix Feasible & Calibrated*: if a suggested fix is infeasible
                 (missing tip symbols, broken null/fallback or module-dep
                 contracts), revise the suggestion rather than downgrading a
                 defect whose Fields 1–4 hold; only calibration misfires (SPI
                 churn vs. severity, commit-trailer `RelNote:` or JUnit-style
                 preferences) downgrade to `P3`.
    *   **Independent Verifier Onboarding ("New Engineer Brain"):** Each
        spawned verifier sub-agent (`verifier-r1`, `verifier-r2`, `verifier-r3`,
        up to `verifier-r5` when auto-scaling) must start with a clean context
        (without the author's chain-of-thought) and be instructed to read this
        `AGENTS.md` (Code Review Guidelines, Step 5 Mode Checklist, Section 6 &
        Section 8 Rubrics, and Standards Hierarchy), `AGENTS_INTERNAL.md` (if
        available per the matrix below), the target diff or draft deliverable,
        the raw evidence files, and the surrounding CameraX codebase widely.
        Read-only verifiers must never edit files, switch `git` branches, or
        run parallel `./gradlew` builds.
        In Round 2+, keep **Turn 1 100% cold and full-diff** (`git show` /
        `git diff` plus surrounding classes; never pass incremental-only diffs
        or prior finding lists in Turn 1) before any adjudication turn.
        - **Role-Scoped Super CameraX SWE Context Matrix:**
          Verifiers load full CameraX architectural/review knowledge for their
          scope while skipping coordinator-only harness files:
          1. *Core Super CameraX SWE Review Bundle (Always Load by Scope):*
             Read `camera/AGENTS.md` + `camerax-code-review` +
             `camerax-guidelines-governance`.
          2. *Domain-Conditional CameraX Skills (Load Only When In Scope; Skip
             When Out of Scope):*
             - `camerax-testing`: Load when unit/device tests, fakes, Test
               Pyramid migrations, or Section 1 4-layer package placement are
               in scope.
             - `camerax-triage-and-quirks`: Load when Mode 1 bug-fix / behavior
               changes (`Section 6.B-6.F`), reporting/summarizing issues
               (`Section 6.H`), root-cause triage, HAL behavior, `Quirk`
               scoping (`Sections 5-6`), Section 8 capability abstractions or
               Pillar 2 precedent checks (complex/large-diff CLs, custom
               format/protocol workarounds, design docs), test skips/timeouts
               (`assume*`, `@Ignore`), `DeviceQuirk`, Section 6.A test-skip /
               public-contract audits, or public API behavior
               (`Section 6.A/6.E/6.F`) are in scope.
             - `camera/camera-camera2-pipe/AGENTS.md`: Load whenever
               `camera/camera-camera2-pipe/` is in scope (Dagger `config/`
               wiring, coroutine/`AtomicFu` concurrency, simulators and fakes).
          3. *Execution- & Coordinator-Only Skills (Explicitly SKIP in Read-Only
             Leaf Verifiers):* Read-only leaf verifiers skip
             `MULTI_MODEL_HARNESS.md` and execution/coordinator-only workflow
             guides (unless auditing their modified diff lines or CI/lab
             reports; pure `camera/` read-only leaf reviews without CI/lab
             reports skip internal guides).
          4. *Single-Call Full-File Read Discipline (`<= 780` Lines):* Read
             every `AGENTS.md` / `SKILL.md` guide in **1 single un-sliced
             `read_file` call** and read source files in `<= 780`-line chunks
             (never 80–120 line micro-slices).
    *   **Autonomous Multi-Round Convergence Loop (Adaptive 1-Turn Read-Only
        Audit & Code Convergence up to 5 Rounds):**
        1. *Autonomous Execution, Defect Ledger & Priority Repair
           (`MULTI_MODEL_HARNESS.md`):* Run rounds continuously without yielding
           between fixes, tracking findings in
           `<scratch_or_tmp>/convergence_ledger.md` (`OPEN`,
           `PATCHED_PENDING_REAUDIT`, `VERIFIED_RESOLVED`, `REGRESSED`,
           `REVERTED_VERIFICATION_FAILURE`, `DISMISSED_WITH_PROOF`,
           `ESCALATED`), repairing in `P0 -> P3` order with a cross-diff pattern
           sweep and bounded post-fix simplification on `base..HEAD`.
        2. *Hard Convergence Exit Gate & Recursive Re-Verification
           (`MULTI_MODEL_HARNESS.md`):* Convergence requires **`0` `OPEN`
           (`Critical`/`High`/`Medium` or factual/architectural), `0`
           `REGRESSED`, `0` `PATCHED_PENDING_REAUDIT`, AND `0` unadjudicated
           `DISMISSED_WITH_PROOF` items** (parallel verifiers on 1 snapshot = 1
           round; semantic edits re-trigger a fresh round, auto-extending R4–R5
           while converging; mechanical `ktfmt`/import/typo edits exempt).
        3. *CL-History Seeding & Anti-Oscillation Lock
           (`MULTI_MODEL_HARNESS.md`):* Seed `convergence_ledger.md` from `git
           --no-lazy-fetch log -p` / Gerrit patchsets so solved bugs never
           ping-pong back, reject reverts lacking a concrete failure mode, and
           mark `v1 -> v2 -> v1` oscillations `ESCALATED` (holistically
           re-evaluating unreviewed author-owned CLs scoring `< 9/10`).
        4. *Flexible Early Exit (Adaptive Depth & Anti-Ping-Pong Guards — Full
           Coordinator Rules in `MULTI_MODEL_HARNESS.md`):*
           - *Read-Only (`0` Repo Edits):* `1` cross-family blind pass
             (lightweight) or `2` parallel cross-family verifiers in `1` turn
             (non-trivial/architectural/`DeviceQuirk`/HAL/5-Gate);
             coordinator-verified R1 merges log `VERIFIED_RESOLVED
             (coordinator-verified)`, spawning R2 only under the
             *Fundamental-Pivot Anti-Ping-Pong Guard* or **1 bounded
             Pre-Delivery Author's-Advocate Falsification Pass** when a Mode 1
             CL review drafts `>= 3` blockers or spans a stack (`1–2` direct;
             `0` cost on clean CLs; never multi-round comment loops; full rules
             in `MULTI_MODEL_HARNESS.md`).
           - *Post-Review Fix Sign-Off Fast-Path (localized fixes):* `1`
             opposite-vendor cold full-diff pass + inline Turn 2 adjudication
             (`100% VERIFIED_RESOLVED`, `0` `OPEN` `P0-P2`, `0` `REGRESSED`,
             `0` unadjudicated dismissals; other fixes: `2` parallel).
           - *Cold New Changes:* Cross-family R2 gate + Hard Convergence Exit
             Gate (auto-scaling R3–R5 while converging).
    *   **Read-Only Verifier, Search Discipline & Watchdog Recovery
        (`MULTI_MODEL_HARNESS.md`):** Verifiers stay strictly read-only (never
        edit repo files or run build/Gradle tasks), avoid unbounded
        `find`/`grep` across virtual/network filesystems or the repository root
        (prefer indexed search, direct reads, or `-- camera/` diffs), kill
        lingering background tasks before exiting, and flag missing or truncated
        evidence `UNVERIFIED` (never approving on incomplete data; full
        orchestrator watchdog rules in `MULTI_MODEL_HARNESS.md`).
7.  **Finalize / Present Deliverable:** Present the verified deliverable (noting
    the verification mode and rounds completed) or proceed to the pre-upload
    quality gate before committing or uploading.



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
