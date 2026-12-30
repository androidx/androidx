---
name: wear-compose-test-structure
description: >-
  Reviews Wear Compose tests for Setup, Action, and Verification section
  structure, unchained assertions, and multi-phase comments. Use when reviewing
  Kotlin test files under `wear/compose/compose-*`. Don't use for screenshot
  tests (`*ScreenshotTest.kt`), benchmarks, samples, Remote Compose
  (`wear/compose/remote/`), or production code.
---

# Wear Compose Test Structure Review

Check only `@Test` functions (and verification helpers) added or substantially
modified in non-screenshot `*Test.kt` files under
`wear/compose/compose-*/src/(test|*Test)/`. Skip trivial 1–2 line tests,
single-expression helper delegations, and non-verification test utilities.

Stay strictly on test structure: do not comment on coverage, assertion quality,
naming, or production code.

## Rules

1. **Separate Setup, Action, and Verification with a single blank line.**
   - Keep each section contiguous — avoid stray blank lines inside Setup,
     Action, or Verification (a blank line between leading variable
     declarations and `setContent*` or a wrapper lambda is fine).
   - In **interactive Compose tests**, `setContent*`, initial `waitForIdle()`,
     and initial-state precondition checks belong in **Setup**, before the
     interaction/mutation (**Action**) and assertions (**Verification**).
   - In **render-only Compose tests** (no interaction or mutation after
     composition), treat `setContent*` as **Action**, separated by blank lines
     from any preceding setup variables and from the assertions.
2. **Unchain mixed action and verification calls.**
   - Split `setContent*ForSizeAssertions { ... }.assert...()` into a local
     `val node = ...` followed by a blank line and `node.assert...()`.
   - Split chains mixing actions with assertions (e.g.,
     `.assertIsOff().performClick().assertIsOn()` or
     `.assertExists().performClick()`) into Setup, Action, and Verification.
   - Leave pure verification chains (e.g.,
     `.assertExists().assertHasClickAction()` or
     `.captureToImage().assertContainsColor(...)`) intact.
3. **Label sequential phases in multi-action tests.**
   - When a test runs multiple sequential actions after setup without phase
     comments, separate each phase with a blank line, lead it with a short
     descriptive comment (e.g., `// Press the item and verify it expands`),
     and keep each phase's action and assertions together.
   - Stay silent when clear descriptive phase comments are already present.

## Reporting

- Report violations on a changed line in the affected test function; stay
  silent on compliant tests or genuinely ambiguous grouping choices.
- Do not suggest boilerplate `// Setup`, `// Action`, or `// Verification`
  comments on ordinary tests; blank lines carry the structure.
