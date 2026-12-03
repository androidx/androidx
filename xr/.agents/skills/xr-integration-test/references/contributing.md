# Contributing & Upgrading `xr-integration-test`

When the user asks to upgrade, evolve, or customize this skill from a CL review,
a bug, a merged test, or a newly discovered testing pattern, follow the
**4-Stage Interactive Evolution Workflow** below. Do **not** jump straight to
editing `SKILL.md` with narrow symptom patches.

## Source of Truth & Where to Edit

*   **Copybara-Synced Mirror (Do Not Commit In-Place Edits)**:
    `xr/.agents/skills/xr-integration-test/` in `platform/frameworks/support` is
    exported one-way from the upstream source-of-truth repository via Copybara;
    direct edits committed to this directory will be overwritten on the next
    sync.
*   **Upstreaming Skill Improvements**: You can run **Stages 1–3** directly in
    this workspace to audit a CL against local `frameworks/support` source code
    and draft proposed rule, template, and review-rubric updates, then port
    those changes to the upstream source-of-truth repository and run its
    evaluation suite before re-exporting.
*   **Personal Fork / Local Customization**: Do **not** block users who want to
    fork or customize this skill locally for their own workflow—copy the skill
    directory to their personal agent skills directory (for example,
    `~/.gemini/skills/xr-integration-test/`) and apply the edits there instead
    of modifying this repository mirror in-place (unless the user explicitly
    confirms a temporary local working-tree edit).

## Invariants (DO NOT BREAK)

*   **`SKILL.md` Size Budget**: Keep `SKILL.md` comfortably below 500 lines and
    35 KiB (note `read_file` adds line-number prefixes before its 46,080-byte
    single-read cap). Keep core decision rules concise in `SKILL.md` and place
    tool-specific mechanics, multi-line templates, and detailed review
    checklists (`code_review_rubric.md`) in `references/`.
*   **Single-Level References**: Link all `references/*.md` files directly from
    `SKILL.md`. Do not link from one reference file to another reference file.
*   **No Contradictory Skeletons**: Code templates in `SKILL.md` and
    `references/` must strictly obey all prose guardrails (for example,
    recycling every `Bitmap`, gating `performSpatialInteraction` targets on
    `worldExtents != null`, and never asserting pass/fail state from
    `dumpsys spf_cpm` where a public API suffices).
*   **Audit Before Distilling**: Never distill a rule or template from a merged
    test, a CL patchset, or a reviewer comment without first auditing it as
    described in **Source Trust** below.

-----

## Source Trust: Evidence, Not Golden Samples

Merged tests, CL patchsets (including the final approved one), and reviewer
comments are **evidence to audit**, not golden samples: merged tests may still
contain bugs or rule violations, and a reviewer comment may reflect a
CL-specific trade-off. When sources disagree, weigh them in this order:

1.  **Tool and runtime source code at HEAD**: What the helpers (`XrSessionRule`,
    `SpatialSceneHelper.kt`, `SpatialInteractionHelper`,
    `XrSceneSessionExtensions`) and Jetpack XR runtime classes actually do
    (thread affinity, blocking cost, synchronization, interaction readiness).
2.  **Skill invariants**: The anti-flake guardrails and decision procedures in
    `SKILL.md` and `references/`.
3.  **Individual CLs, merged tests, and reviewer comments**: Strong signals that
    something matters, but verify them against tiers 1 and 2 before encoding
    them.

Never let a lower tier silently override a higher tier, and never silently
discard a lower-tier signal either: classify every disagreement with the table
below. If the tool source code itself looks wrong (for example, a helper bug
that forces a workaround), fix or report the tool instead of encoding the
workaround in the skill.

| Class | Signal | Action |
| :--- | :--- | :--- |
| 🟢 **Distillable** | Consistent with tiers 1 and 2, and missing or incomplete in the skill. | Propose it in Stage 2. |
| 🟡 **Incidental violation** | The pattern to learn is valid, but the source also breaks unrelated guardrails (for example, a call to the deprecated `entity.dispose()`, or a missing `bitmap.recycle()`). | Learn only the valid pattern and sanitize templates (Stage 3). Recommend a follow-up CL that fixes the merged test. Add a sibling-test warning to the skill only when an eval or review shows agents copying the violation, and remove the warning once the test is fixed. |
| 🔴 **Technically incorrect** | Contradicts tier 1 (for example, a no-op check that can pass on a snapshot captured before the action settles, or a unit-test fake module whose ServiceLoader providers replace the real runtime). | Never encode it as a positive rule. If it is likely to recur, add it to the Step 7 review rubric as an anti-pattern and cite the source code. |
| ⚖️ **Principle conflict** | Technically plausible but contradicts an existing skill rule (for example, a reviewer asks for the opposite of a guardrail). | STOP and escalate it to the user in Stage 2 with evidence for both sides. |

-----

## Stage 1: Root-Cause & Source-Code Triangulation

Before drafting any rule change, complete all four diagnostic steps:

1.  **Inspect the Evidence**:
    *   Read the CL review comments and compare the patchset diffs (or inspect
        the failing test, merged test, or bug reproduction).
2.  **Ground in Tool & Runtime Source Code**:
    *   Use `code_search` and `read_file` to inspect the implementation of the
        relevant test helper (`XrSessionRule`, `SpatialSceneHelper.kt`,
        `SpatialInteractionHelper`, `XrSceneSessionExtensions`) or Jetpack XR
        runtime class (`AndroidXrEntity`, `SpatialEnvironment`, etc.).
    *   Identify the **underlying systemic mechanics** (thread affinity,
        blocking vs. non-blocking cost, synchronous client state vs. eventually
        consistent SpaceFlinger state, visual layer compositing) so that the
        resulting rule generalizes beyond the single CL.
3.  **Audit the Sources**:
    *   Run the Step 7 review rubric against every code source you plan to learn
        from: the final patchset, any merged test offered as an example, and
        sibling tests in the same directory that agents are likely to read.
    *   Check each candidate pattern, reviewer request, and violation against
        the source code from step 2, and assign it a class from **Source
        Trust**.
4.  **Classify the Skill Gap**:
    *   For each finding the skill should act on, audit `SKILL.md` and
        `references/` to determine *why* the skill did not prevent it:
        *   **Missing rule**: The skill had no guidance on this topic.
        *   **Half-rule**: The skill covered only part of the lifecycle (for
            example, covering `takeScreenshot` I/O without considering
            `Bitmap.copy` CPU work inside a polling loop).
        *   **Template contradiction**: A code snippet or skeleton in the skill
            took a shortcut (such as omitting `worldExtents != null` on an
            interaction readiness gate or asserting state from CPM) that
            contradicted the prose instructions.
        *   **Sibling test contamination**: Existing tests in the target
            repository directory contain legacy anti-patterns that the agent
            copied during test generation.
        *   **No skill gap**: The skill already states the rule clearly and the
            author or agent ignored it. Do not restate the rule more loudly; at
            most, add an eval case that guards it.
        *   **Standard idiom**: The base model already handles it without the
            skill (check a with-vs-without-skill baseline comparison), as with
            wrapping teardown in `try/finally`. Do not add a rule; encode only
            the domain-specific part, such as what XR tests must undo.

-----

## Stage 2: Interactive Abstraction Ladder (STOP & Ask User)

Do **not** edit skill files immediately after Stage 1. Instead, present a
structured proposal for each learning point with **three abstraction levels**
and their **Generality vs. Token / Latency Trade-offs**, then ask the user which
option (and any prerequisite boundary conditions) to adopt:

| Option | Abstraction Level & Scope | Generality | Token & Latency Impact | Best Used When |
| :--- | :--- | :--- | :--- | :--- |
| **Option A: Point Guardrail** | Add a targeted rule prohibiting or requiring the exact API pattern seen in the CL. | Low (prevents only the exact mistake) | +2 to 5 lines in `SKILL.md` or an existing reference file; `0` extra `read_file` calls. | Isolated API quirk that does not affect other APIs or verification layers. |
| **Option B: General Decision Principle** | Formulate a prioritized decision order or isolation principle in `SKILL.md` derived from runtime/Android mechanics (e.g., 3-Step Thread Decision Order, Non-Participating Layer Isolation). | High (covers an entire class of issues across all tests) | +10 to 15 lines in `SKILL.md` (always loaded); `0` extra `read_file` calls. | Cross-cutting concern that applies to most tests regardless of which helper tool is used. |
| **Option C: On-Demand Tool Guide (`references/`)** | Define or expand a tool guide under `references/` covering the tool's architectural role, expected state-delta workflow, canonical templates, and review checklist, leaving only a concise summary in `SKILL.md`. | Highest (teaches methodology + provides copy-ready templates) | Net reduction or `0` lines in `SKILL.md`; `+1 read_file` call only when a test uses that tool. | Multiple rules, templates, or gotchas cluster around a specific verification tool or layer. |

### Interactive Prompting Checklist for Stage 2

*   Open the proposal with the Stage 1 audit summary: list the 🟢, 🟡, 🔴, and ⚖️
    findings with evidence links (Gerrit comments, and Code Search links pinned
    to line numbers for source code).
*   Ask the user to resolve each ⚖️ principle conflict before proposing options
    for it:
    *   **Keep the existing rule**: Treat the source as a CL-specific exception
        or a reviewer preference.
    *   **Scope the existing rule**: Add the precondition under which the
        source's approach is correct.
    *   **Supersede the existing rule**: The team convention or the platform has
        changed. Replace the old rule cleanly (Stage 3) and flag the change for
        the team guide sync.
*   Explicitly call out any **preconditions or exceptions** that could make a
    rule overly rigid if omitted (for example, hiding `mainPanelEntity` or
    setting `preferredPassthroughOpacity = 0.0f` **only** when those layers do
    not participate in the test condition).
*   Wait for the user's selection and refinements before proceeding to Stage 3.

-----

## Stage 3: 3-Way Synchronization (Rule + Template + Review Rubric)

Once the user selects an option and confirms boundary conditions, synchronize
all three surfaces in the skill so they never drift apart:

1.  **Generation Procedure & Guardrails**: Update the decision workflow in
    `SKILL.md` (Steps 2–4) or the corresponding `references/` tool guide.
2.  **Canonical Code Templates**: Update the code skeletons in `SKILL.md` (Step
    5) or the `references/` guide so copy-pasted templates model the rule
    accurately.
3.  **Code Review Checklist**: Update `references/code_review_rubric.md` (and
    `SKILL.md` Step 7 summary if needed) plus the `references/` tool guide's
    review checklist so **Code Review Mode** catches the same issue in future CL
    reviews.

While synchronizing:

*   **Sanitize distilled templates**: Never paste a merged test or CL snippet
    verbatim; rewrite it so it satisfies every guardrail.
*   **Supersede cleanly**: When a rule is replaced, update or delete the old
    rule in all three surfaces instead of appending a competing rule.

-----

## Stage 4: Validation & Upstreaming

Verify every proposed update before landing or applying it:

1.  **Structural & Consistency Check**:
    *   Confirm `SKILL.md` stays comfortably below 500 lines and 35 KiB, every
        `references/*.md` file is linked directly from `SKILL.md` with no
        reference-to-reference links, and all code snippets obey every guardrail
        in `references/code_review_rubric.md`.
2.  **Apply to the Right Target (Upstream vs. Personal Fork)**:
    *   **Upstreaming**: Do **not** commit in-place edits under
        `xr/.agents/skills/xr-integration-test/` in `platform/frameworks/support`
        (Copybara will overwrite them). Port the Stage 3 changes to the upstream
        source-of-truth repository, add or update evaluation cases, pass
        structural validation and isolated stability/regression benchmarks, and
        re-export via Copybara.
    *   **Personal local fork**: If the user requested a local customization or
        fork, apply the validated Stage 3 changes to their personal skills copy
        (for example, `~/.gemini/skills/xr-integration-test/`) and smoke-test on
        a representative test-generation or code-review prompt.

