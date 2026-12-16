# RemoteCompose Compositional Layout Specification (Lean 4)

Machine-checked Lean 4 formal specification for RemoteCompose's compositional layout
and layout-animation engine (`LayoutManager.COMPOSITIONAL_MEASURE`), aligned with
Jetpack Compose (`NodeChain`, `RowColumnMeasurePolicy`, `Placeable`, and dynamic
relayout boundaries).

## Contents

All library modules compile offline with zero `sorry`, zero `partial def`, zero
`native_decide`, zero warnings, and standard Lean 4 axioms only (`propext`,
`Classical.choice`, `Quot.sound`), totaling **210 public machine-checked theorems**:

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
  `Column`/`Box` bounds, `[fixed, autosize]` and padded `Box` non-squish bounds, multi-item
  adapt-before-collapse liveness, true-overflow collapse, `autosize(h, h) ≡ fixed(h)` continuity,
  range-widening monotonicity, explicit `exactH` non-squish, and formal `ErrorLayout` 32dp-vs-12dp
  pre-fix refutation),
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
- `RemoteLayout/Incremental.lean`: The *incremental* (dynamic partial relayout) protocol of
  `COMPOSITIONAL_MEASURE`, as opposed to the pure layout function the other modules specify:
  in-tree `mNeedsMeasure`/cache state, `measureInc` (cache guard), `layoutInc`, `invalidate`
  (nearest `LayoutManager` ancestor registered as dirty boundary), `partialPass` (queue drain +
  size-change escalation to the nearest tight ancestor), and the producer/variable-store model
  of `FloatExpression` ordering. Laws: `layoutInc_dirtyList` (layout never clears
  `mNeedsMeasure`), `measureInc_sound` (cache-guarded measure is the denotational measure and
  leaves the subtree clean), `enqueueIfNotInTail_mem` (escalation re-queues processed tight
  ancestors), `measureOrdered_congr` (producers-first evaluation is a function of its inputs),
  plus decidable regression witnesses: the pre-aosp/4505173 variants are refuted on the
  b/594293995 tree (`buggyLayoutClearing_isUnsound`, `buggyContainsWholeQueue_isUnsound`) while
  the fixed protocol is sound on it (`partialPass_sound_regression`), and children-first
  expression evaluation is refuted on the b/594295306 shape (`late_firstPass_stale`).
  Also models the frame-loop visibility quiescence protocol (`VTree`, `evalLayoutCompute`,
  `layoutVis`, `layoutVisLegacyPoisoned`, `paintFrame`, `paintFrameN`, b/596730091): proves
  universal 1-frame fixed-point quiescence (`paintFrame_fixed_quiescent`,
  `paintFrame_fixed_idempotent`, `paintFrame_mv5_quiescent`,
  `paintFrame_mv4_poisoned_quiescent`) when `Component.setVisibility` normalizes and compares
  only base scheduled visibility, and refutes the pre-fix `visibility != mVisibility` check
  with proven infinite repaint loops (`∀ n : Nat`) across `CollapsibleRow` overflow,
  `CollapsibleRow` `selfHidden`, `FitBox` unselected children, and `GONE`-ancestor descendants
  (`buggySetVis_collapsibleRow_overflow_loops`, `buggySetVis_collapsibleRow_selfHidden_loops`,
  `buggySetVis_fitBox_unselected_loops`, `buggySetVis_goneAncestor_descendant_loops`).
  Also models post-layout paint-phase `VariableSupport` (`CoreText` / `TextMerge` /
  `ColorExpression`) updates and stably-`GONE` invalidation isolation (`GTree`, `evalVis`,
  `layoutG`, `paintPassG`, `paintFrameG`, `paintFrameGN`, b/597263636): proves universal
  idle-frame quiescence and exact fixed-point idempotence (`paintFrameG_fixed_quiescent`,
  `paintFrameG_fixed_idempotent`, `paintFrameG_fromLayout_quiescent`), stably-`GONE` isolation
  even under continuous/spurious variable notifications (`paintPassG_fixed_stablyGone_no_inv`,
  `fixedInv_carControls_quiescent_evenUnderBuggyStoreWrite`,
  `goneAncestor_directInvalidate_buggy_vs_fixed`), liveness & shrink-to-fit promotion
  (`fixed_goneCoreText_recovers_whenVisible`,
  `fixed_fitBox_overrideGone_coreText_promotes_whenShrunk`,
  `fixed_collapsibleRow_overrideGone_coreText_promotes_whenShrunk`), and pre-fix infinite
  repaint loops (`∀ n : Nat`) across `CarControlsWidget` `GONE` `CoreText`, `FitBox` unselected
  `OVERRIDE_GONE` `CoreText`, and `CollapsibleRow` overflowed-past `OVERRIDE_GONE` `CoreText`
  (`buggyInv_carControls_goneCoreText_loops`,
  `buggyStoreWrite_fitBox_overrideGone_coreText_loops`,
  `buggyStoreWrite_collapsibleRow_overrideGone_coreText_loops`).
- `RemoteLayout/IdealSpec.lean`: Umbrella module re-exporting all 7 submodules under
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
