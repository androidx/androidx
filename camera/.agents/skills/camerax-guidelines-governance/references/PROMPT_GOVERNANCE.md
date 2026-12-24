# CameraX Prompt, Skill & Tool Governance Reference

This companion reference to
`camera/.agents/skills/camerax-guidelines-governance/SKILL.md` defines the full
governance rules for updating `camera/AGENTS.md`,
`camera/.agents/skills/*/SKILL.md`, companion `.md` guides, and helper
scripts/tests. Read-only leaf verifiers skip this file unless auditing prompt,
skill, or tool-governance changes.

## Skill: CameraX Agent Guidelines & Experience Capture

### Use when:
- Capturing lessons, troubleshooting workflows, compiler checks, or decision
  rubrics from a coding session into `camera/AGENTS.md` (public) or
  `AGENTS_INTERNAL.md` (internal companion).
- The user requests to update agent guidelines based on recent findings.

### Workflow & Long-Term Governance:

#### 0. Prompt Update Precedence: Project `.md` First -> Google -> AndroidX
When updating any prompt (`AGENTS.md`, `SKILL.md`) or helper script, prioritize
standards in this strict order:
0. **Prioritize Checked-In Project `.md` & `SKILL.md` Files Over Local
   Workstation Rules (Last Resort Only)**:
   - Always land workflow, triage, and governance updates in checked-in project
     `.md` and `SKILL.md` files in the repository (`camera/AGENTS.md`,
     `camera/.agents/skills/*/SKILL.md`, and
     `$CAMERAX_INTERNAL_TOOLS_DIR/AGENTS_INTERNAL.md` + sibling `skills/` when
     internal tools are configured) so all team members and future sessions in
     either repository automatically inherit them. Treat local user/workstation
     rules strictly as a last resort for personal environment bootstrapping.
1. **Prompt Update Precedence — 1st: Google-Wide Skill, Customization &
   Readability Standards**:
   - **Automatic Discovery & Canonical Referencing (No Manual `../` Links /
     DRY)**: Rely on upward directory traversal (`AGENTS.md`, `.agents/skills/`,
     `skills.json`, `rules.json`) and reference shared skills by their
     registered skill name (`manage_commits`, `run_tests`) or repo-root /
     canonical URLs. Never write fragile `../` parent-traversal links, `file://`
     URLs, or hardcoded workstation paths, and never duplicate parent rules or
     leave `< 50`-line redirect stubs.
   - **YAML Frontmatter & Progressive Disclosure**: Use `description: >-` in
     third person (`< 1024` chars) with explicit `"Use when..."` and `"Don't use
     for..."` trigger contracts; never expose executable binary paths, CLI
     subcommands, or flag syntax (`--flag`) in frontmatter descriptions so
     agents do not bypass reading `SKILL.md`.
   - **Theory of Mind & Generalization**: Explain the *why* behind non-obvious
     rules instead of relying on bare ALL-CAPS directives, generalize from
     specific incidents with open-ended examples (`e.g.`), and follow Google
     Python/Bash/Markdown readability standards for helper scripts and docs.
2. **Prompt Update Precedence — 2nd: Parent Repository (`AndroidX`) Baseline**:
   - Defer to repo-wide `AGENTS.md` and `.agents/skills/` when present,
     recording only the CameraX-specific delta/overrides.
3. **Prompt Update Precedence — 3rd: CameraX Project Prompt Governance (Sections
   1–6 Below)**.

#### 1. The 3-Tier Signal Filter (Signal vs. Noise)
Before proposing documentation updates, filter session findings through three
levels of abstraction and durability:
* **Tier 1 (Transient Noise — DO NOT ADD)**: Temporary workarounds, specific
  bug IDs, daily flake reports, or raw log traces belong in issue tracker
  comments and CL descriptions, not in long-term guidelines.
* **Tier 2 (Implementation Details & Local Skills — Keep in Code/KDoc or
  Lowest-Priority Tooling)**: Specific device model strings, OEM build
  identifiers, private helper mechanics, or quirk class implementation details
  belong in source code KDoc and Quirk classes where they evolve with the code.
  Treat tool-specific local skills as a lowest-priority fallback—prefer
  explaining durable design and implementation principles in `AGENTS.md` over
  relying on local skills.
* **Tier 3 (Universal Engineering Patterns — ADD to AGENTS.md by Durability
  Priority)**: Prioritize additions from longest-lived to most specific,
  integrating into existing sections rather than duplicating them:
  1. *1st Priority — Universal Design Principles & Public Specifications*
     (`Standards & Guidelines Hierarchy`, `Code Elegance & Idiomatic Design`):
     official API/style guides, deep modules, single responsibility ("object
     job"), separating general-purpose core from special-purpose quirks, and
     eliminating special cases.
  2. *2nd Priority — High-Level Architecture & Timeless Domain Contracts*
     (`Backend Architecture & CameraPipe Migration`, `@CameraScope` vs.
     `@UseCaseCameraScope`, Section 6.F public contracts, concurrency).
  3. *3rd Priority — High-Level Implementation Rationale & Decision Rubrics*
     (Section 6 Root-Cause Hierarchy, Section 8 Capability Framework, Section 9
     Test Pyramid, pre-upload quality gates, and commit anti-churn rules—explain
     the *why*, not fragile method-by-method traces).

#### 2. The 1-Year Litmus Test
Evaluate every prospective rule against this long-term criterion:
> *"Will this guideline save time and prevent regressions for an engineer
> working on an unrelated CameraX feature 1–2 years from now?"*
* If **Yes**: Distill into a generalized principle with a concise case study.
  Diagnostic signatures (exception names, log strings) may accompany a
  general principle as compact examples; keep OEM- or lab-specific signatures
  in `AGENTS_INTERNAL.md`.
* If **No**: Preserve it in the issue tracker.

#### 3. Consolidate & Refine (Prevent Unbounded Growth)
Do not infinitely append new bullet points. When updating guidelines:
1. Locate existing relevant sections (`General Instructions`, `Testing`,
   `Troubleshooting`).
2. Refine, clarify, or consolidate existing guidelines with new insights.
3. Maintain clean Markdown formatting wrapped strictly at **80 characters**.

#### 4. Target Repository Routing & CL Staging
Route documentation updates according to repository scope:
* **Public Guidelines (`frameworks/support/camera/AGENTS.md`)**:
  Public architecture, Kotlin/Java style, Checkstyle, ErrorProne release
  checks, pre-upload quality gates, commit hygiene, and general troubleshooting.
* **Internal Extension Guidelines (`AGENTS_INTERNAL.md`)**:
  Internal lab test runners, host memory concurrency estimation, physical lab
  device health triage, and environment protocols.

#### 5. Modular Size Budgets & Cross-File Refresh Protocol
* **Hard Size & Line Restrictions (Zero Truncation Invariant)**:
  - Keep `camera/AGENTS.md` strictly under `24,000 bytes` (`<= 450 lines`) so
    agent hosts auto-load 100% of the root rules without truncation. Never use
    `@`-prefixed `[label](path)` inline includes in `AGENTS.md` (they expand
    before the 24 KB limit check).
  - Keep every `camera/.agents/skills/*/SKILL.md` file strictly under `45,000
    bytes` raw, `<= 46,080` wire bytes (including `"N: "` line-number
    prefixes), and `<= 780 lines` (`46,080 B / 800-line` single-call
    `read_file` limit) so 1 `read_file` call loads 100% of any skill file.
* **Mandatory Cross-File Refresh Check**:
  Whenever updating any `.md` file in `camera/`, inspect `camera/AGENTS.md` and
  all 4 `camera/.agents/skills/*/SKILL.md` files (plus `AGENTS_INTERNAL.md` and
  its companion skills when internal tools are configured) to refresh any
  affected routing tables, chapter/section numbers, or shared rubrics.

#### 6. All-Stage `.md`, `SKILL.md` & Tool/Script Update Checklist
Whenever updating any `.md` guide, `SKILL.md` skill, helper script/tool, or its
tests, enforce this 5-stage checklist:
1. **Stage 1 — Pre-Update Sync & Zero-Knowledge-Loss Splitting**:
   - Sync target repositories to latest `HEAD` before editing.
   - **Never Delete Valid Existing Knowledge to Fit Size Caps**: When a `.md` or
     `SKILL.md` file nears its byte/line budget, **never strip or gut valid
     existing rules, examples, or capabilities** (remove content *only* if
     genuinely obsolete or contradicted by current architecture). Instead,
     **split or move** self-contained sections to a sibling `SKILL.md` or
     `references/` file that has headroom and leave a clear cross-reference
     pointer.
2. **Stage 2 — Long-Term Durability (`1-Year Litmus Test`)**:
   - Express rules in terms of durable architectural roles, package contracts
     ("object jobs"), and dynamic verification steps using representative `e.g.`
     anchors rather than brittle line numbers or transient IDs.
3. **Stage 3 — Multi-Environment & Infra-Resilient Tool/Script Design**:
   - When creating or updating any script or CLI tool (`.sh`, `.py`), design for
     diverse team member machines, headless/container/team-agent environments,
     and future infra/folder shifts: avoid hardcoded personal usernames, `$HOME`
     paths, or single-environment assumptions; implement multi-tier discovery
     and fallback chains (e.g., CLI flag -> env var -> upward CWD walk -> MRU
     state file -> standard default / bounded marker scan) with automatic
     self-healing when a cached folder or marker is moved or deleted.
4. **Stage 4 — Agent-Infra Pre-Finalization Check**:
   - *Capability, Flag & Provenance Parity*: Preserve capabilities, CLI flags,
     defaults, caller/test contracts, and `git blame` fixes;
   - *Proportional Verification & Economy*: Match depth to risk (keep required
     cross-family checks; skip extra rounds, heavy reads, or polling on
     light/idle paths);
   - *General, Single-Source & Scoped*: Use one canonical rule source and
     CLI/env/config overrides over magic constants (respecting local changes and
     scope isolation in `camera/AGENTS.md`).
5. **Stage 5 — Test Coverage, Behavioral Dry-Run, Cross-File Refresh &
   Multi-Model Audit**
   *(re-run if Stage 4, dry-run, or audit feedback introduces semantic edits)*:
   - Add/update unit and edge-case tests (e.g., Gradle `test` tasks or script
     unit test suites) covering normal flows, non-default environments, and
     recovery paths, and run all tests plus doc bundle format/alignment checks
     (including AOSP Gerrit presubmit legal-contract keyword checks).
   - *Behavioral Scenario Trace (Dry-Run — Before Final Multi-Model Sign-Off)*:
     Skip edits that do not change agent action (typos, formatting/wrap, or
     lossless splits/moves that add or change no pointer, route, or
     frontmatter). Whenever a `.md` or `SKILL.md` edit changes agent behavior,
     exemptions/caps, or routing/frontmatter discovery, have **1 cold worker**
     per tested version trace **2–4 concrete scenarios** (splitting further
     only if raw inputs are too large). Isolate dry-run workers from the
     modified checkout: explicitly exempt them from workspace `AGENTS.md`/skill
     loading, forbid reading `git diff` or edited workspace paths, pass only
     the staged/inlined full **Old** or **New** doc bundle (never the diff),
     and run `Old`/discovery outside the modified tree if the host auto-loads
     root `AGENTS.md`. Source scenarios dynamically from **shared sources** (no
     local-session dependency: `git --no-lazy-fetch log`, review history, or
     issue descriptions with known resolutions, comments, and verdicts stripped
     -> diff-derived boundary pairs -> optional current-session incident, never
     as the held-out case): `>= 1` positive (should trigger/catch), `>= 1`
     negative (adjacent valid case that must not false-block), and `>= 1`
     **held-out** case not used while drafting (may double as the positive or
     negative case; when adding an exemption or cap, include the positive case
     it could suppress; if a held-out failure drives an edit, keep it as a
     regression check and swap in a fresh unseen held-out case on re-run when
     available). Write expected outcomes down beforehand and hide them from the
     worker. For new gates, state machines, loops, exemptions/caps, or
     routing/frontmatter edits, run separate cold workers on the full **Old vs.
     New** doc bundles to compare outcomes (if outcomes match across all cases
     for a new or changed behavioral rule, first verify the positive scenario
     exposes the `Old` failure mode—sharpen the case if not, or revert/drop or
     tighten the rule once confirmed `Old` already handles it or `New` still
     misses it; a lossless split with updated routing should match) and run the
     discovery case first, before exposing edited bodies (in a prior turn or
     its own cold worker), starting from **root `camera/AGENTS.md` + a raw
     task** (for frontmatter edits, from all sibling skills' `name` +
     `description` metadata alone) to verify 1-hop discovery. Pass requires
     matching expected outcomes on all cases (including held-out and
     discovery); fix only when a reasonable cold reader reaches a **wrong
     outcome** (prefer rewording or deleting over adding clauses, and keep
     scenario cases out of `.md` guides). Cap dry-run fix retries at `<= 2`
     per pass before escalating to the user (pre-`R1` retries do not consume
     Step 6 rounds; post-`R1` semantic edits stay `PATCHED_PENDING_REAUDIT`
     within Step 6's existing 5-round cap, with no separate loop).
   - Complete the Step 6 Clean-Context Multi-Model Verification Loop before
     upload.

---

> [!IMPORTANT]
> **Cross-File Refresh & Size Restriction Guardrail**:
> - **Single-Call `read_file` Budget**: Keep this companion `.md` strictly
>   under `45,000 bytes` raw (`<= 46,080` wire bytes) and `780 lines`, and keep
>   `camera/AGENTS.md` under `24,000 bytes`. Wrap prose lines at `<= 80`
>   characters and maintain 100% public purity.
> - **Cross-File Refresh**: Keep synchronized with `camera/AGENTS.md` and
>   `camera/.agents/skills/camerax-guidelines-governance/SKILL.md`.
