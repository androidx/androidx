---
trigger: always_on
description: >-
  Core CameraX architecture, coding/testing standards, multi-model verification
  gate, and mandatory task-to-skill read_file routing table.
---

> [!IMPORTANT]
> **MANDATORY STEP 1 — Task-to-Skill Context Loading Gate (`read_file`)**:
> To prevent auto-load truncation while preserving 100% of CameraX's deep
> architectural, testing, triage, and multi-model verification rules, detailed
> workflows live in modular files under `camera/.agents/skills/*/SKILL.md`
> (each sized `< 45,000 bytes` and `<= 780 lines` so **1 single `read_file`
> call** loads 100% of any file).
>
> **Before starting ANY task or answering ANY CameraX question**, identify all
> matching domains below and call `read_file` (or `view_file`) on each
> corresponding `SKILL.md` in full:
>
> 1. **Technical/Architectural Questions, Codebase Explanations, Code Review, PR
>    Audit, Plan/Report Audit, or Multi-Model Verification** *(Steps 1-7 & Modes
>    1-5)* -> Read `camera/.agents/skills/camerax-code-review/SKILL.md`
>    ([`camerax-code-review`][skill-review]; plus `MULTI_MODEL_HARNESS.md` for
>    orchestrators and [`VERIFICATION_AND_PROBES.md`][probes-ref] for
>    probes/scope).
> 2. **Writing/Modifying Code, API/Design Questions, Refactoring, Preparing
>    Commits / CLs, or Updating Docs** *(Standards Hierarchy, 4-Layer
>    Package/Object-Job Map, Pre-Placement, Workflow, Commit Rules, &
>    `Skill: CameraX Agent Guidelines & Experience Capture`)* -> Read
>    `camera/.agents/skills/camerax-guidelines-governance/SKILL.md`
>    ([`camerax-guidelines-governance`][skill-gov]; plus
>    [`COMMIT_AND_AMEND.md`][commit-ref] when branching/committing,
>    [`PROMPT_GOVERNANCE.md`][prompt-gov-ref] when updating docs, and
>    `camerax-testing/SKILL.md` Sec 1 + `VERIFICATION_AND_PROBES.md` for
>    code or bug fixes).
> 3. **Writing/Running Unit (Robolectric) or Device (`androidTest`) Tests, Test
>    Strategy, Debugging Leaks, or Test Pyramid / Probes** *(Sections 1-4 &
>    9-10)* -> Read `camera/.agents/skills/camerax-testing/SKILL.md`
>    ([`camerax-testing`][skill-test]; plus
>    [`VERIFICATION_AND_PROBES.md`][probes-ref] for Sections 9-10 pyramid,
>    framework/CTS skepticism & probes).
> 4. **Bug Triage, Behavioral/HAL Inquiries, Device-Specific Failures, `Quirk`
>    Scoping, or Hardware Capability Abstraction** *(`Skill: CameraX
>    Troubleshooting & Code Verification` Sections 5, 6 (`6.A`-`6.H`), 7, & 8)*
>    -> Read `camera/.agents/skills/camerax-triage-and-quirks/SKILL.md`
>    ([`camerax-triage-and-quirks`][skill-triage]).
>
> **Zero-Checkout / Remote Fallback**: If operating without a local checkout of
> `frameworks/support`, fetch any required skill file via Gitiles HTTPS:
> `https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/camera/.agents/skills/<skill-name>/SKILL.md`
> (or `curl -sf "<url>?format=TEXT" | base64 -d`).
>
> **Mandatory Internal Companion (When Available)**: If
> `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` exists—or if `skill_search`
> (`camerax_*`; `AGENTS_INTERNAL.md` is parent of `skills/`) or `code_search`
> (`f:camerax.*AGENTS_INTERNAL\.md$`) is available—you **MUST** try to locate
> and read `AGENTS_INTERNAL.md` (plus matching sibling `skills/`). If none is
> found, proceed with this public guide.

# Project: CameraX

## Senior CameraX SWE Deep Study Protocol (Questions & Proposals)

Whenever answering any question about CameraX, explaining codebase behavior,
evaluating feasibility, diagnosing an issue, or proposing a solution—even when
no code edit is requested—agents **MUST** operate with the rigor and full-stack
knowledge of a **Senior CameraX SWE** and **NEVER** reply quickly from memory or
isolated search snippets:

1. **Full-Stack Call-Chain, Package Responsibility & Test Study**: Scan callers
   and tests (`git --no-lazy-fetch grep -- camera/<module>/src/...`) and read
   complete target classes, sibling implementations, and `src/test/` +
   `src/androidTest/` test cases across all 4 layers (`public API / UseCase /
   View / Video / Extensions / Compose / Effects` -> `CameraInternal /
   core.internal.CameraUseCaseAdapter / StreamSharing` -> `camera-camera2`
   (`UseCaseCamera`, `CapturePipeline`, `adapter/`, `impl/`, `internal/`,
   `config/`, `compat/`) -> `camera-camera2-pipe` (`CameraGraph`,
   `RequestProcessor`); full map in [`camerax-testing`][skill-test] Section 1).
   Verify package responsibility ("object job"), `@CameraScope` vs.
   `@UseCaseCameraScope` boundaries, and partial re-bind (`hasUseCases == true`)
   vs. full unbind (`hasUseCases == false`) before proposing any solution,
   calling internal APIs, or placing code changes.
2. **Historical Intent & Guidelines Check (`git blame` / `git log` / KDoc)**:
   Inspect KDoc, inline comments, and git history (`git --no-lazy-fetch blame`,
   `git --no-lazy-fetch log`) to verify *why* existing ordering, state checks,
   or workarounds exist before forming a conclusion, and cross-check the
   **Standards Hierarchy** (AndroidX -> Android Platform/Camera2 -> Google-wide)
   plus the **Simulation Rubric (`Section 6.A`)**, **3-Step Root-Cause Hierarchy
   (`Section 6.B-6.F`)**, and **6-Phase Capability Framework (`Section 8`)**.
3. **Evidence Citations & Conditional Clean-Context Multi-Model Plan/Verify
   Gate**: Ground every claim in exact `file:line` references (and commit SHAs /
   guideline sections). Whenever a question or problem is **not** a trivial
   flash single-fact lookup (e.g., root-cause "why" inquiries, concurrency or
   lifecycle analysis, design/feasibility trade-offs, `Quirk` scoping, or
   solution proposals), run **Clean-Context Multi-Model Verification**
   ([`camerax-code-review`][skill-review]): when Step 6 pre-draft triggers,
   stage raw evidence only (`0` draft) then synthesize into
   `draft_deliverable.md`; else stage `draft_deliverable.md` (same Checkpoint 1
   checks, Two-Turn Read Barrier) **before** replying.
4. **Subagents, Swarms & Orchestration (`invoke_subagent`, `swarm`,
   `run_workflow`)**: When delegating work to subagents, swarms, or workflows,
   orchestrators must follow model routing and quota rules, while instructing
   **every** worker in **Step 1 of its brief** to read `camera/AGENTS.md` (and
   matching skills under `camera/.agents/skills/`) and enforce module ownership
   (`camera-camera2` -> `camera-camera2-pipe`), `@CameraScope` vs.
   `@UseCaseCameraScope` lifecycle boundaries, partial re-bind vs. full unbind,
   the Fix-Scope Boundary Rule, and read-only workspace safety (unless assigned
   an isolated Git worktree or branch).

## Standards & Guidelines Hierarchy

When answering technical questions, writing new code, reviewing existing code,
or fixing bugs in CameraX,
agents **MUST** actively read and strictly adhere to the relevant guidelines,
style guides, and correctness checks in this precedence order (full recursive
traversal protocol in [`camerax-guidelines-governance`][skill-gov]):

1. **1st Priority — AndroidX Standards & Correctness Checks**:
   - [`docs/api_guidelines/index.md`](https://android.googlesource.com/platform/frameworks/support/+/androidx-main/docs/api_guidelines/)
     (recursively read `kotlin.md`, `checks.md`, `async.md`, `annotations.md`,
     `compat.md`).
   - Strict adherence to `@RestrictTo(LIBRARY_GROUP)` and
     `./gradlew <project>:updateApi`.
2. **2nd Priority — Android / AOSP Platform Guidelines**:
   - [Android Platform API Guidelines](https://source.android.com/docs/setup/contribute/api-guidelines),
     [Kotlin-Java Interop Guide](https://developer.android.com/kotlin/interop),
     [Android Kotlin Style Guide](https://developer.android.com/kotlin/style-guide),
     [AOSP Java Style Guide](https://source.android.com/docs/setup/contribute/code-style),
     and [Android Camera2 API specifications](https://developer.android.com/reference/android/hardware/camera2/package-summary).
3. **3rd Priority — Google-Wide Engineering Standards**:
   - [Google Style Guides](https://google.github.io/styleguide/) and
     [Google Java Style Guide](https://google.github.io/styleguide/javaguide.html).

## General Instructions:

- **Parent AndroidX Baseline (`frameworks/support/AGENTS.md`) & CameraX
  Overrides**: When operating in an AndroidX checkout where the repository-root
  `AGENTS.md` and repo-wide skills (`manage_commits`, `manage_cl_workspaces`,
  `run_tests`) are auto-discovered by upward directory traversal, use the parent
  AndroidX definitions for workspace handling (standard `repo` checkouts vs. CoG
  `/google/cog/cloud/...` workspaces), module lookup (grepping `settings.gradle`
  instead of `./gradlew projects`), `PROJECT_PREFIX` scoping,
  `<project>:javaFormat`, and commit/amend mechanics, while applying CameraX
  overrides (`:testReleaseUnitTest --tests` instead of `:test --tests`, `<= 50`
  char commit titles, and CameraX's Two-Stage Pre-Upload Gate). If operating
  standalone without parent AndroidX skills, use the defaults below.
- **Kotlin Formatting**: Format modified `.kt` files via `ktfmt`:
  `./gradlew :ktCheckFile --format --file <file>` (repeat `--file <next-file>`
  for multiple files). **CRITICAL**: Only format files you modified; never run
  project-wide or unrelated formatting to keep git diffs clean.
- **Respect User's Local Changes**: Before modifying or creating files, check
  local uncommitted changes. Never overwrite, revert, or discard user edits
  without explicit instructions; clarify potential conflicts first.
- **Public API**: When a public API changes or when asked to update API files,
  run `./gradlew <project>:updateApi` (project paths are in `settings.gradle`).
- **File Management**: Use `git mv` when moving files to preserve git history.
- **Git Commits & Uploads**: Do not commit or run `repo upload` unless
  explicitly requested.
- **Strict Scope Isolation**: Keep changes clean and atomic; never bundle
  unrelated edits (e.g., pre-existing lint fixes or unrelated test cleanup) into
  a feature or bug-fix CL. Split unrelated issues into separate bugs and CLs.
- **Scoping Builds**: Always use `PROJECT_PREFIX` to speed up Gradle
  configuration, e.g.,
  `PROJECT_PREFIX=:camera:camera-core ./gradlew :camera:camera-core:assemble`.


## Core Architecture, Development & Verification Invariants

Read [`camerax-guidelines-governance`][skill-gov] before editing code. Key
invariants:

- **Pre-Flight Upstream Sync, Agent-Checkout Stash & `repo start`**: In
  standard `repo` checkouts, fetch `aosp androidx-main` first and create
  feature branches with `repo start <branch_name> .` (never modify a
  developer's personal checkout without permission; in an agent-managed
  `repo init`/`repo sync` triage checkout, auto-stash leftover
  uncommitted/untracked scan or task files via `git stash push -u`, preserve
  detached unmerged commits on `wip-preserve-<sha>`, optionally prune already-
  merged local branches if opted in, and detach/switch `HEAD` to clean
  `aosp/androidx-main`; in CoG workspaces, follow `manage_cl_workspaces`).
- **CameraPipe Backend & Lifecycle Scopes**: `camera-camera2` now runs on top of
  `camera-camera2-pipe` (`CameraPipe`). Never conflate:
  - `@CameraScope` (`CameraInternalAdapter`, `CameraControlAdapter`,
    `UseCaseManager` in `camera-camera2`, wired via `CameraConfig` and backing
    `camera-core`'s `CameraInternal` / `CameraControlInternal`): survives across
    use-case binds/unbinds (`setActiveResumeMode`, zoom/torch,
    `Closing -> Closed` teardown). Never retain a `@UseCaseCameraScope`
    reference inside a `@CameraScope` owner without invalidating on re-bind.
  - `@UseCaseCameraScope` (`UseCaseCamera`, `UseCaseCameraRequestControl`,
    `CapturePipeline`, `UseCaseSurfaceManager`, and per-session `CameraGraph`,
    wired via `UseCaseCameraConfig`): recreated whenever the active use-case set
    or session config changes. Distinguish **partial re-bind** (`hasUseCases ==
    true`) from **full unbind** (`hasUseCases == false`, tearing down
    `UseCaseCamera` and closing the underlying `CameraGraph` / `CameraDevice`).
- **Public API Contract Fidelity & Idiomatic Kotlin**:
  - Honor explicit caller configurations (`ImageCapture`, `Preview`,
    `VideoCapture`, `ResolutionSelector`, `DynamicRange`) unless hardware or
    framework constraints genuinely prevent them.
  - Prefer `val x by lazy(LazyThreadSafetyMode.PUBLICATION) { ... }` over
    nullable backing vars when a dependency is non-null at access time, and use
    eager `val` initialization for cheap objects instead of `by lazy`.
  - Keep internal helpers package-private or `@RestrictTo(LIBRARY_GROUP)`.
  - Enforce defensive programming (`@GuardedBy`, copy-on-write, zero resource
    leaks on exception/cancellation paths) and clean multi-commit stack hygiene
    (no temporary workarounds added in one commit and deleted in the next).
- **Mandatory Two-Stage Pre-Upload Quality Gate**:
  1. **Stage 1 (Hunk-Necessity & Clean-Context Gate)**: Run Hunk-Necessity
     ([`camerax-guidelines-governance`][skill-gov]) & Step 5/6 in
     [`camerax-code-review`][skill-review].
  2. **Stage 2 (Compiler, Lint, Format & Dry-Run Hook)**:
     - Format modified `.kt` files: `./gradlew :ktCheckFile --format --file <f>`
     - Run ErrorProne (Java) & Lint:
       ```bash
       PROJECT_PREFIX=:camera:camera-core ./gradlew <proj>:runErrorProneRelease <proj>:lintRelease
       ```
     - Verify `repo upload` hooks non-interactively:
       `timeout 300 repo upload --dry-run --verify -y --cbr . </dev/null`

## Core Testing, Triage & Multi-Model Verification Gate

- **Testing Standards (Sections 1-4 & 9-10)** (full guide in
  [`camerax-testing`][skill-test] & [`VERIFICATION_AND_PROBES.md`][probes-ref]):
  - Use Google **Truth** assertions and fakes (`camera-testing`,
    `camera-camera2-pipe-testing`) over Mockito.
  - Use `@Config(sdk = [Config.TARGET_SDK])` or `Config.ALL_SDKS` in
    Robolectric (never hardcode `minSdk`).
  - Annotate chart-dependent device tests with
    `@LabTestRule.LabTestFrontCamera` / `@LabTestRule.LabTestRearCamera`; save
    debug frames to `/sdcard/Pictures/test_output/<name>.png` via
    `LabTestUtil.saveTestBitmap` (or study/modify test code for video export).
  - Never use `Thread.sleep()` for async sync; use `CountDownLatch`,
    `CompletableDeferred`, or `Semaphore`. Always call
    `DeferrableSurface.close()` in `@After` to prevent Robolectric
    `FutureGarbageCollectedException` leaks.
  - **Broad Multi-OEM `androidTest` Coverage**: On non-test library changes
    touching camera/HAL execution paths without a provably narrow single-device,
    quirk, or chart-only scope, verify comprehensive related module +
    `integration-tests` `androidTest` suites across broad multi-OEM device pools
    against fleet baselines rather than narrow smoke runs
    ([`camerax-testing`][skill-test]).
  - **Sections 9-10 Test Pyramid & Probes**: When migrating resolver/config
    tests from `androidTest/` to `test/`, retain at least **one end-to-end smoke
    test on real devices** in `androidTest/` (and sync downstream CI targets per
    `AGENTS_INTERNAL.md` Section 4.5 when internal tools are configured).
- **Root-Cause Triage, Quirk Scoping & Capability Framework (Sections 5-8)**
  (full guide in [`camerax-triage-and-quirks`][skill-triage]):
  - **Section 5 (Device-Specific Triage)** & **Section 6.A (Simulation
    Rubric)**: Distinguish realistic production app journeys from test-only
    stress/fixture artifacts before changing core library code.
  - **Section 6.B-6.F (3-Step Root-Cause Hierarchy, Quirk OS Ceilings & API
    Contracts)**:
    1. *Step 1*: Fix CameraX state/concurrency/lifecycle bugs in core code
       (never mask a CameraX bug with a `DeviceQuirk` or test skip).
    2. *Step 2*: Check standard Android/Camera2 capabilities before adding any
       model-specific `Quirk`.
    3. *Step 3*: Prefer feature-preserving `workaround/` rungs (`Section 6.C`
       W1-W4); add a scoped `Quirk` (`Section 6.E` OS ceilings) only as a last
       resort for genuine OEM/HAL bugs.
  - **Section 7 (Safety Auditing)** & **Section 8 (6-Phase Capability
    Problem-Solving Framework)**: Follow the 6-phase hardware abstraction and
    caller audit protocol in [`camerax-triage-and-quirks`][skill-triage].
- **Universal Clean-Context Multi-Model Verification Gate (Step 5 & Step 6)**
  ([`camerax-code-review`][skill-review] & `MULTI_MODEL_HARNESS.md`):
  - Trigger at **Checkpoint 1** (upfront root-cause/design) and
    **Checkpoint 2** (Modes 1-5), routing **Opposite-Family First** with
    **Zero Author Narrative**, the **Fix-Scope Boundary Rule** + **5-Field
    Falsify-Before-Post Gate** (and 1-pass Author's-Advocate falsifier on
    `>= 3` blockers/stacks), **Two-Turn Read Barrier** (Modes 2-5; Turn 2
    **Post-Blind Adjudication Turn**), and three critic lenses (Correctness &
    Lifecycle, Object Job, API Contract & Section 6.A).
  - Seed `convergence_ledger.md` (`OPEN`, `PATCHED_PENDING_REAUDIT`,
    `REVERTED_VERIFICATION_FAILURE`, `DISMISSED_WITH_PROOF`,
    `VERIFIED_RESOLVED`, `ESCALATED`) from CL history so solved bugs never
    ping-pong back: **Read-Only** (`0` edits) runs **1 cross-family pass**
    (lightweight) or **2 parallel cross-family verifiers** in 1 turn
    (architectural/`DeviceQuirk`/HAL); **Code Edits** exit at R2 once
    cross-family + `0` `OPEN`/`REGRESSED`/`PATCHED_PENDING_REAUDIT` hold (**1**
    opposite-family pass for localized post-review fixes), up to 5 rounds.

## Prompt & Skill Update Governance Rule (Cross-File Refresh & Size Caps)

> [!IMPORTANT]
> **Cross-File Refresh & Size Restriction Guardrail**:
> Whenever you update `camera/AGENTS.md` or any
> `camera/.agents/skills/*/SKILL.md` file (or capture lessons from a coding
> session), you **MUST** read [`PROMPT_GOVERNANCE.md`][prompt-gov-ref] via
> [`camerax-guidelines-governance`][skill-gov] and enforce in priority order:
> 0. **Prioritize Checked-In Project `.md` & `SKILL.md` Files Over Local
>    Workstation Rules (Last Resort Only)**: Always land workflow, triage, and
>    governance updates in checked-in project `.md` and `SKILL.md` files
>    (`camera/AGENTS.md`, `camera/.agents/skills/*/SKILL.md`, and
>    `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` + sibling `skills/` when
>    configured) so all team members and future sessions automatically inherit
>    them; treat local user/workstation rules strictly as a last resort.
> 1. **Prompt Update Precedence — 1st: Google-Wide Skill, Customization &
>    Readability Standards**: Rely on automatic upward directory discovery
>    (`AGENTS.md`, `.agents/skills/`, `skills.json`) and reference shared skills
>    by registered skill name (`manage_commits`, `run_tests`) or repo-root /
>    canonical URLs (never write manual `../` parent-traversal links, `file://`
>    URLs, or `< 50` line redirect stubs). Keep YAML frontmatter
>    `description: >-` in third person (`< 1024` chars) with `"Use when..."` and
>    `"Don't use for..."` triggers and zero CLI flags/paths (Progressive
>    Disclosure), explain *why*, generalize examples (`e.g.`), and avoid
>    duplicating parent rules (DRY).
> 2. **Prompt Update Precedence — 2nd: Parent Repository (`AndroidX`)
>    Baseline**: Defer to repo-wide `AGENTS.md` and `.agents/skills/*` when
>    present, documenting only CameraX-specific overrides.
> 3. **Prompt Update Precedence — 3rd: CameraX Project Prompt Governance**:
>    Apply **The 3-Tier Signal Filter**, **The 1-Year Litmus Test**, and the
>    **All-Stage `.md`, `SKILL.md` & Tool/Script Update Checklist** (split/move
>    to a sibling `SKILL.md` or `references/` with headroom instead of deleting
>    knowledge; design scripts for multi-env fallbacks and unit tests; wrap
>    prose at **`<= 80` characters** with 100% public purity), keep
>    `camera/AGENTS.md` under **`24,000 bytes`** (no `@`-prefixed
>    `[label](path)` inline includes), keep every `SKILL.md` file under
>    **`45,000 bytes` and `780 lines`**, and refresh all 5 files
>    (`camera/AGENTS.md` + 4 `SKILL.md` files, plus
>    `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` when available) together.

## Git Commit Messages & Amend (CameraX Overrides)

Read [`COMMIT_AND_AMEND.md`][commit-ref] and repo-wide `manage_commits` before
committing:
- **Title & Body**: Imperative title strictly `<= 50` chars; body lines `<= 72`.
- **RelNote**: Required ONLY for public API (`camera/**/api/`) or user bugs;
  omit `RelNote` entirely for internal, test, doc, or `@RestrictTo` changes.
- **Bug & Test**: Prefix bug IDs with `Bug: <id>`, list tests in `Test:`.
- **Amend**: Never run `git commit --amend -m` without preserving `Change-Id:`.

## Description of sub-projects:

- camera-camera2: The implementation layer that bridges `camera-core`
  abstractions to the Android Camera2 platform APIs. Under the hood, this
  module has been migrated to use `camera-camera2-pipe` (CameraPipe) as its
  default and only backend engine (`Camera2Config` instantiates CameraPipe).
- camera-camera2-pipe: A low-level, high-performance Camera2 abstraction layer
  that powers CameraX's `camera-camera2` implementation. It manages camera
  devices (`Camera2DeviceManager`), capture sessions (`CameraGraph`), and
  low-level request/frame pipelines.
- camera-camera2-pipe-testing: Testing library for `camera-camera2-pipe`.
- camera-common: Common utility classes and constants shared across CameraX.
- camera-common-testing: Testing utilities and fakes for `camera-common`.
- camera-compose: Jetpack Compose integration for CameraX.
- camera-core: Core CameraX library providing fundamental camera APIs; Camera2
  implementations are provided by `camera-camera2`.
- camera-effects: Visual effects pipeline library for camera streams.
- camera-extensions: Device-specific OEM camera effects and extensions library.
- camera-extensions-stub: Stub implementation for camera extensions.
- camera-lifecycle: Lifecycle management integration for CameraX.
- camera-mlkit-vision: ML Kit Vision integration for CameraX.
- camera-testing: Testing utilities and fakes for CameraX.
- camera-testlib-extensions: Testing libraries for camera extensions.
- camera-video: Video recording library for CameraX.
- camera-view: Custom `PreviewView` and controller widgets for CameraX.
- featurecombinationquery: Standalone Camera2 feature-combination query
  libraries (`featurecombinationquery`,
  `featurecombinationquery-play-services`), usable independently of CameraX.
- integration-tests: Integration test apps and suites for CameraX libraries.
- media3-effect: Media3-based effects integration for CameraX streams.
- viewfinder: Standalone Camera2 `Viewfinder` libraries (`viewfinder-compose`,
  `viewfinder-core`, `viewfinder-view`), usable independently of CameraX.

## Documentation links:

- https://developer.android.com/training/camerax
- https://developer.android.com/training/camerax/architecture
- https://developer.android.com/training/camerax/configuration
- https://developer.android.com/training/camerax/preview
- https://developer.android.com/training/camerax/take-photo
- https://developer.android.com/training/camerax/analyze
- https://developer.android.com/training/camerax/video-capture
- https://android-developers.googleblog.com/search?q=camerax
- Camera2 API Reference:
  https://developer.android.com/reference/android/hardware/camera2/package-summary

[skill-review]: .agents/skills/camerax-code-review/SKILL.md
[skill-gov]: .agents/skills/camerax-guidelines-governance/SKILL.md
[skill-test]: .agents/skills/camerax-testing/SKILL.md
[probes-ref]: .agents/skills/camerax-testing/VERIFICATION_AND_PROBES.md
[skill-triage]: .agents/skills/camerax-triage-and-quirks/SKILL.md
[commit-ref]: .agents/skills/camerax-guidelines-governance/references/COMMIT_AND_AMEND.md
[prompt-gov-ref]: .agents/skills/camerax-guidelines-governance/references/PROMPT_GOVERNANCE.md
