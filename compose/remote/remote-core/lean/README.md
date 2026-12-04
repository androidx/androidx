# RemoteCompose Compositional Layout Specification (Lean 4)

Machine-checked Lean 4 formal specification for RemoteCompose's compositional layout
and layout-animation engine (`LayoutManager.COMPOSITIONAL_MEASURE`), aligned with
Jetpack Compose (`NodeChain`, `RowColumnMeasurePolicy`, `Placeable`, and dynamic
relayout boundaries).

## Contents

All library modules compile offline with zero `sorry`, zero `partial def`, zero
`native_decide`, zero warnings, and standard Lean 4 axioms only (`propext`,
`Classical.choice`, `Quot.sound`), totaling **90 public machine-checked theorems**:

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
- `RemoteLayout/Containers.lean`: `stableSortBy`, arbitrary-depth same-axis
  `Collapsible` (`collapsibleSelectTree` + `collapsibleSelect`, proven budget-sound,
  `INVISIBLE`-preserving, and overflow self-hiding), `FitBox` (`fitBoxSelect`, proven
  empty/no-fit self-hiding and selection soundness), `BoxLayout` (`measureBox`, 9-way
  alignment + fractional `fillMax*`), `FlowLayout` (`measureFlow`, per-row `alignBy`
  baseline preservation via `placeFlowRow`, `maxItemsInEachRow` and `maxLines` bounds),
  `StateLayout` (`selectStateIndex` bounds safety), and `zOrderPaintOrder` /
  `zOrderHitTest` (proven soundness and last-painted-first-hit).
- `RemoteLayout/Animation.lean`: Exact rational `BounceCurve` (with 3 knot-continuity
  theorems) and `CubicEasing(CUBIC_OVERSHOOT)`, stateless `Track`, `C^0`-continuous
  `PresenceTrack` (with frozen-delay `AFTER` sequencing, `computeSequenceDelay` /
  `applyLayoutSequenced` ignoring completed geometry tracks, hidden-to-hidden silence,
  linear midpoint, and `0 ≤ dur` completion snap), dual-box `IdealComponent` layout/render
  separation, `StateLayoutDriver` cross-state handoff (`seedTransitionOrigin`), generic
  rose-tree `IdealTree` (`applyLayoutTree`, `paintVisibleIds`, `tickTree`), arbitrary-depth
  first-mount & ancestor `GONE → VISIBLE` descendant snap, mid-animation relayout
  stability, and top-down `POS_ROOT_X/Y` ancestor propagation.
- `RemoteLayout/IdealSpec.lean`: Umbrella module re-exporting all 6 submodules under
  `RemoteLayout.IdealSpec`.
- `LeanCompositionalTestGen.lean`: Deterministic generator producing **2,100** exact
  rational oracle vectors (`../src/test/resources/lean_compositional_oracles.txt`) consumed
  by `CompositionalMeasureLeanOracleTest.kt` and `CompositionalMeasureWireAndBoundaryTest.kt`
  across **19 categories**:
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

## Building & Running

Requires Lean 4 (`lean-toolchain`: `leanprover/lean4:v4.36.0`). There are no external
package dependencies (`lake-manifest.json` has `"packages": []`), so everything builds
offline:

```bash
cd compose/remote/remote-core/lean
lake build
lake exe lean-compositional-test-gen > ../src/test/resources/lean_compositional_oracles.txt
```
