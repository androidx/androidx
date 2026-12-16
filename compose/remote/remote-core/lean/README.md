# RemoteCompose Compositional Layout Specification (Lean 4)

Machine-checked Lean 4 formal specification for RemoteCompose's compositional layout
and layout-animation engine (`LayoutManager.COMPOSITIONAL_MEASURE`), aligned with
Jetpack Compose (`NodeChain`, `RowColumnMeasurePolicy`, `Placeable`, and dynamic
relayout boundaries).

## Contents

All library modules compile offline with zero `sorry`, zero `partial def`, zero
`native_decide`, zero warnings, and standard Lean 4 axioms only (`propext`,
`Classical.choice`, `Quot.sound`), totaling **131 public machine-checked theorems** (112
universal specification laws across 8 spec modules + 19 concrete regression/liveness witnesses in
`Regressions.lean`, supported by 105 `private` induction lemmas):

- `RemoteLayout/Arith.lean`: Exact rational (`Rat`) clamping, non-negativity, division,
  and linear interpolation (`ratLerp`) lemmas.
- `RemoteLayout/Types.lean`: Core geometric and algebraic types (`Visibility`, explicit
  `Length` units `px | dp` via `Length.toPx`, `Axis` with involutive duality, `Vec2`,
  `Rect`, unbounded-aware `AxisBounds` (`Option Rat`), `IdealConstraints` with viewport
  propagation, `EffectiveVis`, and commutative/associative/idempotent `visCombine` +
  `chainEffectiveVis` semilattice laws).
- `RemoteLayout/ModChain.lean`: Declaration-order compositional modifier chain
  (`padding`, `sizeIn` / `required*` coercion with `apparentToRealOffset` centering,
  `fill`, `fillParentMax` viewport resolution, `intrinsic` (`INTRINSIC_MIN`/`MAX`) via
  `evalIntrinsicChain`, single-pass `scroll`, `offset`, `draw`, `clickable`), with
  universal theorems for constraint preservation, padding-vs-exact ordering, required
  overflow centering, offset/clickable order sensitivity, scroll-viewport `fillParentMax`,
  and intrinsic non-negativity/padding additivity.
- `RemoteLayout/Linear.lean`: Unified axis-polymorphic `Row`/`Column` measurement
  (`measureLinear`), `Arrange` (`aligned`, `spaceBetween`, `spaceEvenly`, `spaceAround`),
  weights, `alignBy` baseline alignment, `computeLinearIntrinsic`, and proven `Row ↔ Column`
  transpose duality, `GONE` transparency, unbounded-scroll weight-zero guard, `alignBy`
  equal-baseline law, and dynamic relayout boundary soundness.
- `RemoteLayout/Containers.lean`: `stableSortBy`, unified arbitrary-depth axis-polymorphic
  `Collapsible` (`CollapsibleNode` covering fixed/weighted leaves, nested same-axis groups, and
  adaptive vertical `AdaptiveNode` autosize subtrees from b/564054337 via
  `collapsibleSelectTree` / `collapsibleSelectTreeWith` — proven budget-sound,
  `INVISIBLE`-preserving, overflow self-hiding, non-adaptive zero-regression, sequential Compose
  `Column`/`Box` bounds, `[fixed, autosize]` and padded `Box` non-squish bounds, and multi-item
  adapt-before-collapse liveness, true-overflow collapse, `autosize(h, h) ≡ fixed(h)` continuity,
  range-widening monotonicity, and explicit `exactH` non-squish),
  `FitBox` (`fitBoxSelect`, proven empty/no-fit self-hiding and selection soundness),
  `BoxLayout` (`measureBox`, 9-way alignment + fractional `fillMax*`), `FlowLayout`
  (`measureFlow`, per-row `alignBy` baseline preservation via `placeFlowRow`,
  `maxItemsInEachRow` and `maxLines` bounds), `StateLayout` (`selectStateIndex` bounds
  safety), and `zOrderPaintOrder` / `zOrderHitTest` (proven soundness and
  last-painted-first-hit).
- `RemoteLayout/Animation.lean`: Exact rational `BounceCurve` (with 3 knot-continuity
  theorems) and `CubicEasing(CUBIC_OVERSHOOT)`, stateless `Track`, `C^0`-continuous
  `PresenceTrack` (with frozen-delay `AFTER` sequencing, `computeSequenceDelay` /
  `applyLayoutSequenced` ignoring completed geometry tracks, hidden-to-hidden silence,
  linear midpoint, and `0 ≤ dur` completion snap), dual-box `IdealComponent` layout/render
  separation, `StateLayoutDriver` cross-state handoff (`seedTransitionOrigin`), generic
  rose-tree `IdealTree` (`applyLayoutTree`, `paintVisibleIds`, `tickTree`), arbitrary-depth
  first-mount & ancestor `GONE → VISIBLE` descendant snap, mid-animation relayout
  stability, and top-down `POS_ROOT_X/Y` ancestor propagation.
- `RemoteLayout/Incremental.lean`: Dynamic partial relayout protocol (`ITree`: `mNeedsMeasure`,
  `measureInc` cache guard, `layoutInc`, `invalidate`, `partialPass`, size-change escalation)
  and `FloatExpression` producer ordering (`PTree`: `WellScoped`, `measureOrdered`). Public laws:
  `layoutInc_dirtyList`, `measureInc_sound`, `enqueueIfNotInTail_mem`, and
  `measureOrdered_congr`.
- `RemoteLayout/Quiescence.lean`: Unified frame-loop visibility & post-layout paint-phase
  `VariableSupport` quiescence protocol (`GTree`: `ComponentVisibilityOperation` via `SetVisFn`,
  MV=5 `layoutG`, MV≤4 `layoutGLegacyPoisoned`, `CoreText` / `TextMerge` / `ColorExpression`
  `paintPassG`, and `isStablyGone` invalidation gating, b/596730091 & b/597263636). Public laws:
  `paintFrameG_fixed_quiescent`, `paintFrameG_fixed_idempotent`,
  `paintFrameG_fromLayout_quiescent`, `paintFrameG_mv4_poisoned_quiescent`,
  `paintPassG_fixed_stablyGone_no_inv`, and `paintFrameGNWith_infinite_loop`.
- `RemoteLayout/Regressions.lean`: Concrete regression refutations and liveness witnesses
  separated from the core specs across 5 bugs:
  - b/594293995 (`partialPass_sound_regression`, `buggyLayoutClearing_isUnsound`,
    `buggyContainsWholeQueue_isUnsound`)
  - b/594295306 (`ordered_firstPass`, `ordered_child_sees_producer`, `late_firstPass_stale`)
  - b/596730091 (`buggySetVis_collapsibleRow_overflow_loops`,
    `buggySetVis_collapsibleRow_selfHidden_loops`, `buggySetVis_fitBox_unselected_loops`,
    `buggySetVis_goneAncestor_descendant_loops`)
  - b/597263636 (`buggyInv_carControls_goneCoreText_loops`,
    `fixedInv_carControls_quiescent_evenUnderBuggyStoreWrite`,
    `goneAncestor_directInvalidate_buggy_vs_fixed`,
    `buggyStoreWrite_fitBox_overrideGone_coreText_loops`,
    `buggyStoreWrite_collapsibleRow_overrideGone_coreText_loops`,
    `fixed_goneCoreText_recovers_whenVisible`,
    `fixed_fitBox_overrideGone_coreText_promotes_whenShrunk`,
    `fixed_collapsibleRow_overrideGone_coreText_promotes_whenShrunk`)
  - b/564054337 (`buggyCollapsible_errorLayout_32f_collapses_while_12f_fits`)
- `RemoteLayout/IdealSpec.lean`: Umbrella module re-exporting all 9 submodules under
  `RemoteLayout.IdealSpec`.
- `LeanCompositionalTestGen.lean`: Deterministic generator producing **2,550** exact
  rational oracle vectors (`../src/test/resources/lean_compositional_oracles.txt`) consumed
  by `CompositionalMeasureLeanOracleTest.kt`, `CompositionalMeasureIncrementalOracleTest.kt`,
  and `CompositionalMeasureWireAndBoundaryTest.kt` across **23 categories**:
  1. `MOD_CHAIN` (250)
  2. `LINEAR` (250)
  3. `COLLAPSIBLE_FITBOX` (150)
  4. `ANIMATION` (100)
  5. `HIT_TEST` (100)
  6. `DENSITY` (80)
  7. `NESTED` (70)
  8. `BOX` (100)
  9. `FLOW` (150)
  10. `DRAW_FRAMES` (100)
  11. `SCROLL` (50)
  12. `STATE_TRANSITION` (100)
  13. `NESTED_COLLAPSIBLE` (100)
  14. `MULTI_FRAME_TREE` (100)
  15. `CUSTOM_VISIBILITY` (100)
  16. `VISIBILITY_AND_HIERARCHY` (100)
  17. `DEEP_COLLAPSIBLE_AND_EASING` (100)
  18. `INTRINSIC` (50)
  19. `FILL_PARENT_MAX` (50)
  20. `INCREMENTAL_RELAYOUT` (150) — multi-frame edit/invalidate sequences on random nested
      trees; the generator also asserts that the `Incremental` model's `partialPass` reproduces
      `layoutFull` on every vector. Consumed by `CompositionalMeasureIncrementalOracleTest.kt`
      at `OPTIMIZATION_ALL` (partial relayout) and `OPTIMIZATION_NONE` (full relayout control).
  21. `FRAME_QUIESCENCE` (100) — multi-frame wire documents (`CollapsibleRow`,
      `CollapsibleColumn`, `FitBox`, and `GONE`-ancestor nested hierarchies) with explicit
      `ComponentVisibilityOperation`s on every variable-driven component (including `VISIBLE`
      children). The generator asserts both MV=5 and MV≤4-poisoned 1-frame quiescence on every
      frame; consumed by `CompositionalMeasureIncrementalOracleTest.kt` under both MV=5
      (`COMPOSITIONAL_MEASURE`, checking exact effective visibilities and `needsRepaint() == -1`)
      and MV=4 (`ENFORCE_CONSTRAINTS`, checking `needsRepaint() == -1`).
  22. `PAINT_VAR_QUIESCENCE` (100) — multi-frame wire documents combining `Column`, `Box`,
      `FitBox`, and `CollapsibleRow` with dynamic `CoreText` leaves driven by `TextMerge`,
      `ColorExpression`, and `ComponentVisibilityOperation` (`CarControlsWidget` `GONE` `CoreText`,
      `GONE`-ancestor `CoreText`, `FitBox` unselected `OVERRIDE_GONE` `CoreText`, and
      `CollapsibleRow` overflow/shrink-to-fit `CoreText`, b/597263636). Consumed by
      `CompositionalMeasureIncrementalOracleTest.kt` under both MV=5 (checking exact effective
      visibilities, measured `CoreText` widths, and `needsRepaint() == -1`) and MV=4 (checking
      `needsRepaint() == -1`).
  23. `COLLAPSIBLE_AUTOSIZE` (100) — adaptive autosize `CoreText` subtrees inside
      `CollapsibleColumn` (`ErrorLayout` multi-frame resize + range-widening monotonicity,
      padded/spaced `Column { fixed; autosize }`, multi-item priority cascade with `spacedBy`,
      and `Box(padding)` / `Column(exactH)` / non-autosize overflow-collapse controls,
      b/564054337). Consumed by `CompositionalMeasureLeanOracleTest.kt`.

## Building & Running

Requires Lean 4 (`lean-toolchain`: `leanprover/lean4:v4.36.0`). There are no external
package dependencies (`lake-manifest.json` has `"packages": []`), so everything builds
offline:

```bash
cd compose/remote/remote-core/lean
lake build
lake exe lean-compositional-test-gen > ../src/test/resources/lean_compositional_oracles.txt
```
