# CameraX Multi-Model Verification Harness

This companion reference to
`camera/.agents/skills/camerax-code-review/SKILL.md` (Step 6) defines
orchestrator/coordinator trigger scope, 4-role model routing, fail-closed
execution runner gates, live model discovery, billing-aware effort and
quota-floor policies, user notifications, and raw evidence/draft handoff
mechanics. Read-only leaf verifiers skip this file and read
`camerax-code-review/SKILL.md` directly; delegated `runner` workers read
only the *Phase-Matched Search, Fail-Closed Test Runner & `architect`
Authoring* bullet below alongside the fail-closed contract in their brief.

*   **Smart & Flexible Trigger Scope (When to Auto-Invoke vs. Skip):**
    - **Auto-Trigger at Both Investigation/Design Time AND Pre-Delivery Time
      (Mandatory by Default)**: Automatically trigger for (1) Code Review /
      Pre-Upload Self-Review, (2) Issue Investigation, Root-Cause Triage &
      Non-Trivial Technical/Behavioral Questions, (3) Implementation,
      Solution Proposals & Architectural Planning, (4) Test / Verification
      Reports & Data Summaries, and (5) Open-Ended Design Trade-Offs, Quirk
      Scoping, Complex Test Synthesis, or any question/task where high
      quality or multiple independent perspectives can uncover a better
      solution.
      - *Checkpoint 1 — Hard Pre-Coding Investigation & Design Gate (Before
        Implementing Production Fixes or Finalizing Any Plan/Triage):*
        When investigating a non-trivial bug, race condition, HAL failure,
        or multi-class change, you may add temporary diagnostic logging or
        write a failing reproduction test first (staging their output as
        raw evidence), but do **not** implement the production fix or
        finalize an investigation/plan without running this gate first.
        Spawn independent clean-context cross-family verifiers (Modes 2, 3,
        and 5) to explicitly verify: (a) the true first causal failure in
        the raw logs, (b) the **Section 6.A User-Impact vs. Test-Only Gate**
        (rejecting test-only workarounds when real application users can
        trigger the issue in library code), (c) **Deep-Module Simplicity &
        Object Job** (selecting the simplest minimal-state design before
        coding the fix), and (d) for any proposed code fix or plan, **Change
        Blast Radius & Disproof Conditions** (what the changed path reaches
        and which device, API, and lifecycle conditions could disprove the
        design, per `VERIFICATION_AND_PROBES.md` Section 10, *Scope Tests by
        What the Change Reaches*).
        - *Configurable Pre-Draft Parallel Co-Investigation & Co-Planning
          (`CAMERAX_EARLY_MULTI_FAMILY` & Anti-Waste Merge Rule):* Before
          writing `draft_deliverable.md` or locking onto one hypothesis when
          cross-family quota is healthy (`>= 35%` on daily quota-limited pools),
          evaluate the early multi-family threshold (configured via the
          `CAMERAX_EARLY_MULTI_FAMILY` environment variable—read from the shell
          when available—or user instruction; default `complicated`):
          1. **`complicated` (Default — Covers All Necessary High-Risk Cases):**
             Triggers on (a) multi-module or cross-layer boundary bugs
             (`camera-core` <-> `camera-camera2` <-> `camera-camera2-pipe`, or
             app <-> CameraX <-> HAL/`MediaCodec`/GL), (b)
             `@CameraScope`/`@UseCaseCameraScope`, lock-order DAG, or async
             executor/teardown state-machine races, (c) public API or dual-path
             spec-divergence puzzles (`FeatureCombinationQuery`, `DynamicRange`,
             `StreamConfigurationMap`, legacy parity, or negotiation-time
             geometry/coordinate/transform pipelines), and (d) multi-device
             stress/A/B harnesses, `DeviceQuirk` vs. `workaround/` `Rungs W1-W4`
             trade-offs, non-trivial review-comment architectural redesigns, or
             `>= 2`-class behavioral changes with non-obvious root cause or
             layer ownership.
          2. **`moderate` (`somewhat_complicated` — Proactive Opt-In):** Also
             triggers early/multi-stage parallel cross-family co-investigation
             on somewhat-complicated tasks (single-module multi-method fixes,
             subtle capability/quirk boundaries, non-trivial fake/test design,
             or multi-hypothesis "why" inquiries).
          3. **`not_easy` (`proactive` — Broadest Quality Opt-In):** Triggers on
             any non-easy problem (anything beyond a trivial typo, single-fact
             lookup, mechanical format/rename, or obvious 1-line fix).
          When triggered on pre-draft Investigation, Diagnosis, Planning, or
          Architectural Redesign, the coordinator first gathers complete,
          untruncated read-only raw evidence (`raw_evidence.md`: logs, full
          linked-issue thread, earlier or abandoned CLs, per-piece
          `git --no-lazy-fetch blame` provenance, and source paths)
          with **`0` coordinator hypothesis or draft** and spawns **2 parallel
          cross-family cold investigators** briefed with Checkpoint 1's (a)-(d)
          checks upfront (comparing `>= 2` candidate placements and prioritizing
          `camera-core`/`camera-camera2` over `camera-camera2-pipe`; e.g., an
          `AudioSource` pause/flush case where one family caught latch
          happens-before timing while the other traced upstream encoder state
          transitions and an OEM timestamp quirk exception). When merging
          reports, keep a finding raised by only one report until it is
          disproved at `file:line`, raw logs, or spec. **Branch-Safe Invariant
          Parity & Anti-Waste Merge Rule:** Both the pre-draft co-investigation
          branch and the post-draft Checkpoint 1 branch converge through the
          **exact same unconditional Checkpoint 1 (a)-(d) invariants** and
          downstream sequential Stage 1 / Stage 2 pre-upload gates—pre-draft
          changes only *when* cross-family models join (before single-model
          drafting), never *which* invariants execute. Those 2 parallel reports
          **directly satisfy** Checkpoint 1's cross-family gate
          via `1` coordinator synthesis step into `draft_deliverable.md` (**`0`
          extra Checkpoint 1 verifier rounds**) unless they disagree on the
          first causal failure or owning layer, or the synthesized draft adopts
          a fix placement/design not proposed by either report (`1` focused
          adjudication check). **Anti-Waste Exemptions (Zero Dropped Checks):**
          Keep **`0` upfront co-investigators** below the active threshold, on
          standalone **Mode 1 CL reviews** (where Turn 1 blind review of the raw
          CL already runs a cold independent audit), on lightweight `0`-edit
          Q&A, and on obvious 1-line localized fixes or comment nits (never when
          a `complicated` (a)-(d) trigger matches)—while still enforcing
          post-draft Checkpoint 1 (Modes 2/3/5) on every non-flash answer or
          plan and Checkpoint 2 / Stage 2 sequential gates on every edit.
          *User Option Hint:* When `complicated` is active and a task is
          "somewhat complicated / not easy" below that bar (with healthy quota),
          include a 1-line note in the mode notification letting the user know
          they can opt into `CAMERAX_EARLY_MULTI_FAMILY=moderate` or `not_easy`
          (or ask in chat) for proactive early/multi-stage cross-family
          exploration.
      - *Checkpoint 2 — Deterministic Pre-Gate & Recursive Post-Fix
        Convergence Audit:* Run deterministic checks first—formatting
        (`./gradlew :ktCheckFile --format`), compilation/ErrorProne, and
        relevant unit tests—*before* spawning clean-context verifiers (and
        after every fix pass) so reviewers focus 100% on logic, concurrency,
        and architecture rather than syntax or build noise. Then run the
        clean-context verification loop (Modes 1–5), autonomously applying
        fixes and re-verifying in fresh clean contexts until the
        convergence exit gate is satisfied (`0` `OPEN`
        `Critical`/`High`/`Medium` or factual/architectural issues, `0`
        `REGRESSED` issues, and `0` `PATCHED_PENDING_REAUDIT` items).
    - **Skip (Lightweight Flash Single-Fact Lookup or Direct Status
      Check)**: Skip **only** for simple, single-step operational commands
      or status checks (e.g., listing devices, checking device status, or
      initializing a workspace) or a flash single-fact lookup (e.g., a
      single file path, constant value, or exact method signature verified
      via `read_file`) where no root-cause analysis, concurrency/lifecycle
      reasoning, architectural trade-off, solution proposal, or code diff is
      being delivered. Whenever a user question asks *why* a CameraX
      behavior occurs, how to solve/design a feature or fix, or spans
      multiple interacting layers, do **not** skip—run Checkpoint 1 (Modes 2, 3,
      or 5): when early co-investigation triggers (`CAMERAX_EARLY_MULTI_FAMILY`
      + healthy quota), stage raw evidence only (`0` draft) then synthesize into
      `draft_deliverable.md`; otherwise stage
      `<scratch_or_tmp>/draft_deliverable.md` before replying.
*   **Runtime Capability Detection, Live Model Query & Notification:** Check
    whether the agent console/harness supports spawning independent
    sub-agents across distinct model families or tiers (see
    `AGENTS_INTERNAL.md` when configured).
    - **Prefer Cross-Family Multi-Model Verification Over Same-Family
      Tiers:** Do **not** default to different reasoning tiers of the same
      model family if the harness (or `AGENTS_INTERNAL.md` when configured)
      supports dispatching or dynamically registering verifier sub-agents
      across genuinely distinct model families. Fall back to same-family
      reasoning tiers only when cross-family model selection is unavailable
      in the current environment.
    - **Zero-Cost Live Catalog, 4-Role Definitions, Billing-Aware Effort &
      Quota-Floor Stability:** When the harness provides a lightweight
      model-catalog or quota query (zero token cost), always query the live
      catalog before Round 1 to dynamically discover and select, **per role and
      per model family**, the highest-capability healthy model within that
      role's capability class without hardcoding static model versions or
      codenames:
      1. `monitor` *(high-throughput utility class)*: Periodic board/task
         liveness watchdog (`0` code/triage decisions; never extra-high
         effort).
      2. `runner` *(high-throughput utility class)*: Mechanical `./gradlew`
         builds, test execution, and raw log collection (`0` fault attribution
         or code edits).
      3. `architect` *(frontier class)*: Architecture design, state-machine
         implementation, non-PASS test-failure attribution, and code fixes.
      4. `verifier-r{1..5}` *(frontier class)*: Clean-context cross-vendor
         reviewers (with same-family tier fallback when cross-vendor is
         unavailable) for zero-priming Mode 1–5 audits and convergence
         adjudication.
      - *Eligibility & Deterministic Ordering:* Gate eligibility using boolean
        quota health floors rather than sorting by fluctuating remaining-quota
        percentages, honor explicit operator model-preference overrides first at
        rank `#0` within each role's healthy pool, and order remaining
        candidates deterministically by capability tier, semantic generation,
        and output token capacity—strictly excluding lite, image, non-thinking,
        router/compaction, or untiered redirect aliases across all roles (and,
        for frontier `architect` / `verifier-*` roles, also excluding
        utility-class models)—so default selections remain stable across runs
        for reproducible comparison.
      - *Billing-Aware Reasoning Effort:* On per-call/request-billed utility
        pools, `runner` defaults to `high` effort because `high` consumes the
        same single call unit as lower tiers while improving command/log
        fidelity (and may opt into extra-high effort when deep multi-log
        synthesis outweighs latency; on token-weighted utility pools, down-tier
        `runner` to `medium` for routine builds). On token-weighted frontier
        pools and daily quota-limited model families, `architect` and
        `verifier-*` select `high` effort for complex code changes,
        concurrency/lifecycle audits, deep root-cause investigations, or
        architectural plans, down-tier to `medium` for conserving quota or
        routine/lightweight tasks (e.g., documentation edits, simple test/quirk
        updates, or numeric test report fact-checking), and reserve opt-in
        extra-high effort strictly for bounded single-turn adjudication or
        synthesis (`0` multi-turn file-read loops; never auto-select maximum
        tiers unless explicitly requested).
    - **Role Specialization, Fail-Closed `runner` & Opposite-Vendor-First
      Routing:** Read-only post-hoc reviews alone cannot turn a flawed initial
      architecture into clean code if the primary authoring model repeatedly
      patches around its own design (see `AGENTS_INTERNAL.md` when configured):
      1. *Phase-Matched Search, Fail-Closed Test Runner & `architect`
         Authoring:*
         - When distinct utility and frontier capability tiers/classes or model
           families are available, use fast high-throughput utility models
           first for codebase exploration and log/query ingestion while keeping
           single-command checks inline on the coordinator. For long
           multi-module/device `./gradlew` runs or bulk log collection, you may
           delegate mechanical execution to a healthy `runner` worker under a
           single-flight workspace lock (no workspace edits or concurrent
           builds while `runner` runs), arming a watchdog scaled to expected
           build time (e.g., `600s`) and confirming it has stalled (not
           actively compiling or running tests) before any recovery or kill
           action. On `PASS` (`0` exit code, and `> 0` executed non-skipped
           tests for test tasks—generalized across all direct/device runs in
           `COMMIT_AND_AMEND.md` Stage 2), `runner` returns concise pass counts
           and the raw CLI log path without frontier escalation.
         - *Fail-Closed Escalation:* Include this fail-closed contract
           verbatim in every delegated `runner` brief. Any non-PASS test
           status, `0` non-skipped executed tests on a test task, or non-zero
           exit code escalates deterministically to the frontier `architect`
           role with verbatim exit codes and raw CLI/test log file paths (never
           replacing raw logs with a summary, and allowing at most `1` retry on
           explicit device-busy allocation timeout on the exact same requested
           device without swapping device models). `runner` never classifies,
           attributes, or fixes failures; `architect` owns root-cause
           attribution and fixes, then re-verifies via a fresh `runner` pass.
         - *Frontier Code-Authoring Escalation Gate:* After the Mandatory
           Pre-Coding Study & Solution-Cooking Gate
           (`camerax-guidelines-governance`) and *before* designing and writing
           non-trivial multi-class, concurrency, or lifecycle state-machine
           code—whenever a stronger frontier-class coding model than the active
           coordinator is healthy—check live quota (preferring cross-vendor
           strongest coding/architecture families when healthy) and switch the
           coordinator model in-place (or delegate code authoring to a dedicated
           `architect` worker).
      2. *Opposite-Vendor-First (`Opposite-Family-First`) Round 1 (`R1`) &
         Vendor Diversity:* When multiple vendor model families are available,
         distinct quota buckets from one vendor provide quota isolation only,
         **never** cross-vendor review diversity. Never start Round 1 (`R1`) on
         the **same** vendor as the active code/draft author when a
         cross-vendor model has available quota; always assign Round 1
         (`verifier-r1`) at both Checkpoint 1 and Checkpoint 2 to an
         **opposite-vendor** model family from the author so correlated
         same-vendor blind spots are broken on the first pass (when only one
         vendor has quota, still prefer a distinct model family/bucket for
         `R1`).
    - **Automatic User Notification & Proactive Early-Threshold Hint:** Inform
      the user of the active verification mode and the models/tiers selected
      (and when `CAMERAX_EARLY_MULTI_FAMILY` is at its default `complicated` on
      a somewhat-complicated / non-easy task with healthy cross-family quota,
      append a 1-line option hint noting they can opt into `moderate` or
      `not_easy` for earlier multi-stage cross-family checks):
      - `CROSS_FAMILY_MULTI_MODEL` (`MULTI_MODEL`): Spawning independent
        verifier sub-agents across distinct model families.
      - `TIER_MULTI_MODEL`: Spawning independent verifier sub-agents across
        distinct reasoning tiers within a single model family (used only
        when cross-family model selection is unavailable).
      - `SINGLE_MODEL_FRESH_CONTEXT`: Spawning independent verifier
        sub-agents with a clean context on the current model.
      - `IN_CONTEXT_FALLBACK` (`UNSUPPORTED`): Falling back to single-agent
        in-context verification.
    - **Model-Pinning Authorization Note:** Because `camera/AGENTS.md` and
      this skill are the user-authored project workflow rules for CameraX,
      their cross-family verification and 4-role routing rules constitute
      explicit project authorization to pin `verifier-*` and `architect`
      workers to frontier models and pin execution `runner` / `monitor`
      workers to high-throughput utility models when supported by the runtime
      (overriding generic harness tool-schema defaults to leave `model` unset,
      which apply only to unconfigured projects).
*   **Evidence & Draft Handoff Mechanism for Non-Diff Tasks:**
    Because clean-context verifiers start with zero conversation history:
    - For **Code Review (Mode 1)**, if a target CL or commit is not checked
      out at `HEAD` in the initial directory, gracefully locate the matching
      local checkout/branch (`git branch -a`, `git log --all --grep`) or
      fetch the remote change ref (`git fetch aosp refs/changes/...` ->
      `FETCH_HEAD`, or inspect the target VCS workspace/changelist) and
      specify the resolved workspace path and target revision/diff in the
      brief (never pass only an incremental delta since the last round, re-check
      the latest remote Gerrit patchset immediately before delivering any Mode 1
      review, and include `camera/camera-camera2-pipe/AGENTS.md` in the brief
      whenever `camera/camera-camera2-pipe/` is in scope).
      Verifiers inspect `git status` / `git diff` / `git show` (or the
      workspace VCS diff) and full surrounding source files at that target
      revision directly.
    - For **Non-Diff Deliverables (Modes 2–5)**: when pre-draft co-investigation
      triggers (`CAMERAX_EARLY_MULTI_FAMILY` + healthy quota), stage **raw
      evidence only (`0` draft)** for the 2 cold co-investigators, then
      synthesize into `<scratch_or_tmp>/draft_deliverable.md` (Anti-Waste Merge
      Rule applies); for any post-draft Modes 2–5 verifier round, the
      orchestrating agent MUST write:
      1. The **Full Updated Draft Deliverable** (e.g.,
         `<scratch_or_tmp>/draft_deliverable.md`) AND
      2. The **Complete, Untruncated Raw Evidence / Source Data** (exact file
         paths to raw CLI or test runner outputs, saved log slices, source
         `file:line` references, plus the full linked-issue thread, earlier or
         abandoned CLs, and per-piece `git --no-lazy-fetch blame` provenance
         when relevant—never stage truncated evidence; verifiers flag missing
         or truncated evidence `UNVERIFIED`, never approving on incomplete
         data)
      so each clean-context verifier can independently cross-examine the
      complete draft against the raw ground truth without anchoring bias.
*   **Orchestrator Convergence State Machine, Autonomous Execution,
    Auto-Extension (Rounds 4–5), Post-Fix Holistic Simplification,
    Unreviewed-CL Re-Evaluation & Fast-Paths:**
    - **Autonomous Multi-Turn Execution (No Conversational Yielding Between
      Rounds):** Never pause to ask the user for permission between intermediate
      review-and-fix rounds. Autonomously execute the state machine (`Spawn
      Clean-Context Verifier -> Triage & Priority-Fix -> Pattern Sweep &
      Deterministic Gate -> Spawn Next Clean-Context Verifier`) in a continuous
      loop until the convergence exit gate is satisfied.
    - **Ephemeral Convergence Defect Ledger
      (`<scratch_or_tmp>/convergence_ledger.md`):**
      Maintain a state-machine ledger in a scratch/temp file (never committed
      to the repository and never shown to verifiers during their initial cold
      audit) tracking every finding across rounds:
      - `OPEN (R{n})` -> `PATCHED_PENDING_REAUDIT (v{n+1})` ->
        `VERIFIED_RESOLVED (R{n+1})` or `REGRESSED (R{n+1})`
      - `REVERTED_VERIFICATION_FAILURE` (when a candidate fix breaks
        compilation or tests: revert only your own candidate hunks immediately
        —never file-level on a dirty worktree—log the failed approach so later
        rounds do not re-attempt it, and return the finding to `OPEN` so it
        still blocks the exit gate until an alternative fix lands, it is
        `DISMISSED_WITH_PROOF` and `UPHELD`, or it is marked `ESCALATED` to the
        user)
      - `DISMISSED_WITH_PROOF` (requires exact `file:line` or specification
        proof; must be adjudicated in Round `n+1`'s Post-Blind Adjudication
        Turn as `UPHELD` or `REJECTED` -> `OPEN`)
      - `ESCALATED` (unresolved trade-off or stalled defect surfaced to the
        user after reaching the cap or failing progress; ends the loop rather
        than converging—never report a CL with an `ESCALATED` `P0-P2` item as
        converged or `Presubmit-Ready+1` until the user or reviewer decides,
        except reviewer-locked Bucket `(c)` split/revert proposals)
      The ledger exists to prevent context compaction or memory drift across
      rounds. Apply fixes in priority order (`P0 Architectural/Lifecycle` ->
      `P1 Functional/Concurrency` -> `P2 Local Logic` -> `P3 Style`), sweeping
      the diff/stack and surrounding class for every instance of any fixed
      anti-pattern and any unguarded sibling path (every caller, retry,
      fallback, query/bind sibling, or default interface overload sharing the
      modified state/contract must hold the same guard or a `file:line` reason;
      an unguarded sibling counts as an incomplete fix, not pre-existing `P3`)
      so rounds are never wasted polishing code that is about to be
      restructured. Running parallel verifiers on the same snapshot counts as
      **1 round** (not sequential rounds). Every semantic edit applied in Round
      `n` (including Stage 2 compile/ErrorProne/lint/test/rebase fixes;
      mechanical `ktfmt`/`javaFormat`/import/typo edits exempt) transitions to
      `PATCHED_PENDING_REAUDIT`, invalidates prior sign-offs, and must be
      confirmed `VERIFIED_RESOLVED` in Round `n+1`, and any dismissal in the
      final round receives the `+1` focused check or is marked `ESCALATED`.
    - **Gate-Failure Loopback (How Far Back to Go):** Do not restart every gate
      by default, and do not keep patching a design that a failure has
      disproved. When a build, test, device run, or review fails, answer two
      questions from the raw failure before editing: does the recorded root
      cause and design still hold, and did the failure come from a condition
      that the test scope left out?
      1. *Mechanical or environment failure* (format, unused or reordered
         imports, comment/doc typo, device-busy allocation timeout): fix or
         retry (at most 1 retry on the same requested device without swapping
         models; never retry offline devices indefinitely), then re-run only
         that gate (exempt from the round cap; `PSn+1` invalidation follows
         `COMMIT_AND_AMEND.md` Stage 2 exemptions).
      2. *Design still holds*: patch it (`PATCHED_PENDING_REAUDIT`), then
         re-run deterministic checks, the original failing test, affected
         suites on the new patchset (holding wide device runs until review
         stops changing production code), and the next clean-context round. If
         the scope missed the condition, add it and re-measure that whole
         device family or condition, not only the device that failed.
      3. *Design disproved*: the defect still reproduces on a path and
         condition the fix already covers (a missed path or condition is case
         2), the fix belongs in another layer, `Self-Inflicted Cascade`
         (successive patches only repair side effects of the fix, or `>= 2`
         consecutive rounds uncover new unmodeled cases in a shadow copy or
         allow/deny-list of an existing source of truth—not a local slip in an
         otherwise sound patch), or the third attempt at one defect failed. On
         unlocked author-owned CLs: stop patching, revert the patch, log
         `REVERTED_VERIFICATION_FAILURE`, add the failure to raw evidence,
         re-enter Checkpoint 1 with `0` draft, redo the test scope, and run
         every later gate on a clean build (earlier sign-offs and device passes
         do not carry over). On CLs locked by any assigned human reviewer or
         human comment, other-author CLs, or worktrees with uncommitted user
         edits: do not revert or rewrite the uploaded design or user edits
         (drop only your own failed local patch)—mark `ESCALATED` and keep
         Checkpoint 1 read-only to propose the redesign.
      *Bounds:* Highest case wins when one round has mixed failures (do not
      patch or retry when case 3 applies). Allow **1** automatic Checkpoint 1
      re-entry per change. Code rounds keep counting toward the 5-round cap
      (the read-only Checkpoint 1 pass is not a code round). This one re-entry
      may use Rounds 4–5 even when `progress_made == false` at Round 3, and the
      replacement design's first post-reentry audit round (e.g., Round 3 or
      Round 4) establishes the fresh `Auto-Extension` baseline and advances to
      the next round within the 5-round cap rather than comparing against the
      reverted design; `Auto-Extension` applies to every other case. If fewer
      than 2 rounds remain (drop your own failed local patch; keep Checkpoint 1
      read-only), or the replacement design is also disproved, mark the item
      `ESCALATED` and give the user the evidence and a recommended design
      instead of recoding. Scope the user adds later is new work with its own
      ledger.
    - **Auto-Extension (Rounds 4–5 While Fixes Are Converging):** If Round 3
      (or Round 4) applies a valid semantic fix (`PATCHED_PENDING_REAUDIT`)
      that actively reduces open defects without oscillating (`progress_made ==
      true`, meaning the count of open `Critical`/`High`/`Medium` items
      decreased from the prior round or all prior `PATCHED_PENDING_REAUDIT`
      items resolved without new regressions), automatically extend the loop up
      to 5 rounds (`verifier-r4`, `verifier-r5`, cycling across model families)
      so post-fix changes are audited to true convergence. Otherwise (if a
      semantic fix was applied with `progress_made == false`), or if Round 5
      still has a semantic edit or unadjudicated `DISMISSED_WITH_PROOF`, run at
      most **1 focused post-fix clean-context check**; if any
      `Critical`/`High`/`Medium`, `PATCHED_PENDING_REAUDIT`, or unadjudicated
      item remains, stop and mark the remaining items `ESCALATED` to the user
      (never deliver as converged while `PATCHED_PENDING_REAUDIT` > 0).
    - **Anti-Sunk-Cost Dismissal, CL-History Seeding & Anti-Oscillation Lock:**
      Never silently ignore or discard a verifier's `Critical`, `High`, or
      `Medium` finding; every such finding must be fixed
      (`PATCHED_PENDING_REAUDIT`) or explicitly rebutted
      (`DISMISSED_WITH_PROOF`) with `file:line` evidence in the final user
      report and adjudicated in the next round. Reject any Round `n+1`
      suggestion that contradicts or reverts a prior round's verified fix
      unless it proves a concrete failure mode (reproducible race, crash, test
      failure, or API violation) or a new specification constraint. Document
      non-obvious ordering, lock, or lifecycle invariants in concise inline
      comments alongside a deterministic regression test so subsequent
      verifiers see the constraint; if a design choice returns to a previously
      rejected state (`v1 -> v2 -> v1`), lock the state and surface the
      trade-off (`ESCALATED`) to the user. Before modifying an existing CL or
      applying verifier refactors, inspect patchset/commit history (`git
      --no-lazy-fetch log -p`, `git reflog`, or fetched Gerrit patchsets) and
      seed prior resolved findings into `convergence_ledger.md` so solved bugs
      never ping-pong back across revisions. During coordinator synthesis on
      `PS >= 2` read-only reviews, likewise reconcile `PS1..PSn` interdiffs,
      prior review comments, linked-issue history, and per-piece provenance so
      resolved comments stay satisfied without bloat or regressions; treat a
      non-obvious behavioral, ordering, or guard change in `PS1..PSn` as
      settled only when an inline comment, test, commit message, or review/bug
      thread states the failure mode it prevents (otherwise ask the author
      rather than requesting a blind revert or assuming it is verified; routine
      cleanups need no failure-mode note; keep Turn 1 leaf verifiers cold).
    - **Pre-Finalization Hunk-Necessity Gate, Post-Fix Holistic Simplification &
      Unreviewed-CL Re-Evaluation:** Before launching final Mode 1 sign-off (and
      after resolving multi-round `R2+` findings), run the Pre-Finalization
      `Hunk-Necessity Gate` (`camerax-guidelines-governance/SKILL.md`) across
      `base..HEAD` (`git log -p` per commit across stacks) to collapse patch-on-
      patch scaffolding and strip Bucket `(c)` non-causal files/hunks (any
      stripped hunk is a semantic edit `PATCHED_PENDING_REAUDIT` requiring
      re-test and a clean-context check). For author-owned unreviewed CLs (`0`
      human reviewers/comments) scoring `< 9/10` vs. assigned-reviewer or
      other-author CLs, follow the canonical rule in
      `camerax-guidelines-governance/references/COMMIT_AND_AMEND.md`
      (*Unreviewed-CL Holistic Re-Evaluation vs. Assigned/Active Review Lock*).
      For complex or large-diff CLs, custom format/protocol workarounds, or
      major design docs, also verify a proportional **Wide Ecosystem &
      Standard-Spec Precedent** check (`camerax-triage-and-quirks/SKILL.md`
      Section 8 Pillar 2). Unconditionally confirm any newly reported issue
      carries an accurate **Discovery Evidence & Anti-Illusion Confidence Tag**
      (`camerax-triage-and-quirks/SKILL.md` Section 6.H) and that unconfirmed
      candidates failing checks (a)–(c) are discarded rather than filed.
    - **Flexible Early Exit for Read-Only Deliverables (`0` Repository Files
      Modified — Mode 1 CL Reviews & Modes 2–5 Non-Code Q&A/Triage/Plans/
      Reports):** Adapt review depth by complexity:
      1. *Lightweight / Localized Reviews* (typos, single-function logic, doc
         updates, localized test additions): **1 cross-family blind pass** (`1`
         opposite-family verifier + coordinator direct `file:line` &
         `git --no-lazy-fetch blame` verification) suffices for early exit.
      2. *Non-Trivial / Architectural Reviews* (concurrency, lifecycle state
         machines, cross-class audio/video pipelines, multi-class boundary
         changes, public API, or `DeviceQuirk`/HAL/5-Gate root causes): Mandate
         spawning **2 distinct vendor families in parallel** (`1` turn on the
         same snapshot, zero sequential ping-pong or token waste) to capture
         complementary cross-family perspectives on full call chains and OEM
         device quirks (see Checkpoint 1 above).
      R1 findings merged into `<scratch_or_tmp>/draft_deliverable.md` after
      direct `file:line` verification are logged `VERIFIED_RESOLVED
      (coordinator-verified)` rather than `PATCHED_PENDING_REAUDIT` and satisfy
      the exit gate without R2–R5 codebase re-audits. *Fundamental-Pivot
      Anti-Ping-Pong Guard:* Spawn a focused Round 2 clean-context check on a
      non-code deliverable **only** when R1 **overturned the core root cause or
      replaced the proposed Checkpoint 1 fix architecture**, or when parallel R1
      verifiers have an **unresolved factual contradiction** on `file:line` /
      specification behavior. *Pre-Delivery Author's-Advocate Falsification Pass
      (Read-Only Mode 1 CL Reviews):* Before delivering or posting Mode 1
      blocking comments on a CL or stack, resolve the stack tip upfront (`git
      log` or code-review related-changes metadata). For `1–2` drafted blocking
      items on a standalone CL, verify all 5 fields of the **5-Field
      Falsify-Before-Post Gate** directly against base/tip files, tests, and
      specs; whenever a review drafts **`>= 3` blocking items or spans a
      multi-CL stack**, run **exactly 1 bounded clean-context Author's-Advocate
      pass** (`1` opposite-family falsifier, or `2` parallel cross-family
      falsifiers on large stacks) given ONLY the verbatim draft comments and
      repo/stack refs (zero reviewer rationale) to try to disprove each item
      (`0` extra cost on clean CLs; **never** iterate multi-round comment-review
      loops). Drop affirmatively falsified items (or downgrade to `P3` only if
      factually valid), revise infeasible suggested fixes without dropping real
      defects, keep `UNVERIFIED` items `OPEN` (never silently approve), and
      collapse cross-CL duplicates onto one thread at the surviving site.
    - **Post-Review Fix Sign-Off Fast-Path & Cold Newly-Authored R2 Gate:**
      When applying localized code fixes to a CL after a prior cross-family
      clean-context review or Gerrit review (seeding `convergence_ledger.md`
      from prior review threads & patchset history so solved bugs never
      ping-pong back, with green Stage 2 compiler/ErrorProne/lint/repohook
      checks), **1 fresh clean-context full-diff round on the opposite model
      family from the fix author** (+ inline Turn 2 `Post-Blind Adjudication
      Turn` confirming `100% VERIFIED_RESOLVED`, `0` `OPEN` `P0-P2`, `0`
      `REGRESSED`, and `0` unadjudicated `DISMISSED_WITH_PROOF` with each
      `UPHELD`) satisfies convergence immediately (extending to Round 2+ only
      if that pass finds a new `P0-P2` defect or regression). *Localized*
      covers finding-scoped test, doc, and build fixes (not rewritten stress
      harnesses), plus production fixes staying inside the methods named by the
      findings that change no lock, coroutine, lifecycle, teardown-order,
      session-state, or stream-spec/query-eligibility logic. Any other
      post-review fix gets **2 cross-family cold passes in parallel on the
      exact final commit** (still 1 round; standard fallback tiers apply
      when cross-family quota is unavailable), because a family that read an
      earlier patchset has not reviewed this one. For newly authored
      production, test, or doc/skill changes, run Round 2 on a second model so
      R1 and R2 span distinct model families, and stop once cross-family
      coverage + the Hard Convergence Exit Gate hold (auto-scaling through
      R3–R5 while fixes continue converging).

## Zero-Priming Coordinator Brief Construction & Handoff Rules

Moved from `camerax-code-review/SKILL.md` Step 6 so read-only leaf
verifiers preserve single-call read headroom while coordinators load full
brief-construction mechanics:

*   **Zero Author Narrative in All Verifier Briefs (Modes 1–5)**: In every
    verifier brief, include: (a) the user's original problem statement or bug
    symptoms verbatim, (b) the workspace path and target `git diff` / `git show`
    command or raw evidence/draft file paths, and (c) standing onboarding rules
    (`camera/AGENTS.md` scope invariants, read-only discipline, and for
    Checkpoint 1 Modes 2/3/5 briefs,
    `camera/.agents/skills/camerax-testing/VERIFICATION_AND_PROBES.md` Section
    10 for (d) Change Blast Radius & Disproof Conditions since leaf verifiers
    skip `MULTI_MODEL_HARNESS.md`). **Never** include the author's hypothesis,
    design pitch, rationale for why the fix is right, defect ledger, or a list
    of prior review items asking the verifier to "confirm the fix is clean"—let
    the verifier inspect the raw evidence, commit message, and full updated
    code cold.
*   **Evidence-First Blind Diagnosis & Two-Turn Read Barrier in Modes 2–5**: For
    non-diff audits (investigations, plans, test reports, and trade-offs),
    instruct the verifier to read the raw failure logs, query outputs, and
    surrounding source files **first** in its initial tool-call turn and record
    its own independent diagnosis or numbers *before* reading
    `<scratch_or_tmp>/draft_deliverable.md` in a subsequent turn.
*   **Shared Message Board / Channel Isolation**: In multi-agent board or
    shared-channel environments, explicitly instruct clean-context verifiers
    **never** to read prior board messages or earlier verifier threads so their
    audit remains uncontaminated.
*   **Artifact-Backed Audit Handoff**: For detailed multi-finding audits,
    instruct verifiers to write the full structured report (complete code
    snippets and `file:line` proofs) to a scratch/temp file (e.g.,
    `<scratch_or_tmp>/verifier_<name>_r<N>.md`) and return a concise summary
    table + file path so communication channels remain high-signal without
    losing detail.
*   **Read-Only Verifier, Search Discipline & Watchdog Recovery**: Verifier
    sub-agents must never edit repository files, run build/Gradle tasks, or run
    unbounded `find` / recursive `grep` commands across virtual/network
    filesystems or the repository root (prefer indexed code search, direct file
    reads, or path-scoped `git status -- camera/` and `git diff
    aosp/androidx-main...HEAD -- camera/`). Verifiers must terminate any
    lingering background shell tasks before exiting so parent sessions never
    hang waiting on child processes, and orchestrators should use a watchdog
    timeout to recover if a sub-agent stalls on an orphaned background process
    (see `AGENTS_INTERNAL.md` when configured).

---

> [!IMPORTANT]
> **Cross-File Refresh & Size Restriction Guardrail**:
> - **Single-Call `read_file` Budget**: Keep this companion `.md` strictly
>   under `45,000 bytes` and `780 lines` (`46,080 B / 800-line` single-read
>   limit), and keep `camera/AGENTS.md` under `24,000 bytes`.
>   Wrap prose lines at `<= 80` characters and maintain 100% public purity.
> - **Cross-File Refresh**: Keep synchronized with `camera/AGENTS.md` and
>   `camera/.agents/skills/camerax-code-review/SKILL.md`.
