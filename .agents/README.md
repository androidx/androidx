# AndroidX Agent Skills

Index of the agent skills in this repository. Each entry links to a `SKILL.md`
with a full, step-by-step workflow. Load a skill when its "use when" matches the
task. For the repo-wide build/test/commit/upload workflow, start from the root
[`AGENTS.md`](../AGENTS.md).

## Repo-wide skills (`.agents/skills/`)

| Skill | Use when |
| --- | --- |
| [`manage_cl_workspaces`](skills/manage_cl_workspaces/SKILL.md) | Provisioning isolated CoG or Git worktree session environments, isolating build outputs, and syncing refs. |
| [`manage_commits`](skills/manage_commits/SKILL.md) | Formatting code, updating APIs, drafting commit messages, and committing/uploading changes to Gerrit within a workspace. |
| [`run_tests`](skills/run_tests/SKILL.md) | Finding and running unit, connected (instrumentation), or Firebase Test Lab tests for a module. |
| [`api_review`](skills/api_review/SKILL.md) | Reviewing pending public-API changes against the Jetpack API guidelines. |
| [`benchmark`](skills/benchmark/SKILL.md) | Running, analyzing, or writing Compose micro/macrobenchmarks. |
| [`ktdoc_quality`](skills/ktdoc_quality/SKILL.md) | Improving Kotlin KDoc so it is concise, active, and linked to API elements. |
| [`create-feature-flag-cleanup-bug`](skills/create-feature-flag-cleanup-bug/SKILL.md) | Filing the cleanup (tracking) bug that a new Compose feature flag needs. Filing requires explicit approval from the user. |
| [`find-my-flags`](skills/find-my-flags/SKILL.md) | Finding Compose feature flags introduced by an author and mapping them to a library version. |
| [`remove-feature-flag`](skills/remove-feature-flag/SKILL.md) | Removing an obsolete feature flag and its dead code without behavior changes. |
| [`compose-catalog`](skills/compose-catalog/SKILL.md) | Building, installing, and running the Compose Material Catalog app on devices or emulators. |
| [`external-jetpack-compose-performance`](skills/external-jetpack-compose-performance/SKILL.md) | Reviewing Kotlin Compose UI code against Jetpack Compose performance best practices. |
| [`android-jetpack-compose-performance-internal`](skills/android-jetpack-compose-performance-internal/SKILL.md) | Diagnosing and optimizing Jetpack Compose performance in AndroidX framework code (coordinates, composition overhead, lazy init, boxing, collections). |
| [`health-connect`](skills/health-connect/SKILL.md) | Adding or modifying any Health Connect APIs (under `health/connect/`). |
| [`webkit-api-development`](skills/webkit-api-development/SKILL.md) | Adding or modifying WebKit APIs, feature flags, boundary interface plumbing, and testing in `webkit/`. |

## Module-scoped skills

These live inside a module's own `.agents/skills/` and apply only within that module.

| Skill | Module | Use when |
| --- | --- | --- |
| [`scaffold-remote-component`](../compose/remote/remote-creation-compose/.agents/skills/scaffold-remote-component/SKILL.md) | `compose/remote/remote-creation-compose` | Scaffolding a new RemoteCompose creation component with test, sample, and preview. |
| [`screenshot_testing`](../compose/remote/remote-creation-compose/.agents/skills/screenshot_testing/SKILL.md) | `compose/remote/remote-creation-compose` | Building Remote Compose screenshot tests with `RemoteScreenshotTestRule`. |
| [`grid_screenshot_testing`](../compose/remote/remote-creation-compose/.agents/skills/grid_screenshot_testing/SKILL.md) | `compose/remote/remote-creation-compose` | Building Remote Compose instrumented tests with `GridScreenshotUI`. |
| [`scaffold-remote-component`](../wear/compose/remote/remote-material3/.agents/skills/scaffold-remote-component/SKILL.md) | `wear/compose/remote/remote-material3` | Scaffolding a new RemoteCompose Wear Material 3 component with test, sample, and preview. |
| [`wear-compose-test-structure`](../wear/compose/.agents/skills/wear-compose-test-structure/SKILL.md) | `wear/compose` | Reviewing Wear Compose unit and instrumentation tests for Setup, Action, and Verification structure and multi-phase labeling. |

## External plugins (`.agents/plugins.json`)

Plugins only relevant to internal Google tools are registered in `plugins.json`.

| Plugin / Skill | Use when |
| --- | --- |
| `gob_vcs` | Version control |
