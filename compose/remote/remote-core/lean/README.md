# RemoteCompose Compositional Layout Specification (Lean 4)

Machine-checked Lean 4 formal specification for RemoteCompose's compositional layout
and layout-animation engine (`LayoutManager.COMPOSITIONAL_MEASURE`), aligned with
Jetpack Compose (`NodeChain`, `RowColumnMeasurePolicy`, `Placeable`, and dynamic
relayout boundaries).

## Contents

- `RemoteLayout/Arith.lean`: Exact rational (`Rat`) clamping and interval arithmetic lemmas.
- `RemoteLayout/Types.lean`: Core geometric types (`Visibility`, `Padding`, `Axis`, `Rect`, `Size`).
- `RemoteLayout/IdealSpec.lean`: Self-contained compositional layout and animation specification
  plus machine-checked theorems (zero `sorry`, zero `partial def`, zero `native_decide`,
  standard Lean 4 axioms only):
  1. Explicit length units (`Px | Dp | Sp`) and unbounded-aware `AxisBounds` (`Option Rat`).
  2. Algebraic `EffectiveVis` and semilattice visibility fold (no override bitmask leakage).
  3. Declaration-order compositional modifier chain (`padding`, `width`/`height`, `widthIn`/
     `heightIn`, `requiredWidthIn`/`requiredHeightIn` coercion with `apparentToRealOffset`
     centering, `fillMax*`, single-pass `scroll`, and order-sensitive `offset`/`clickable`).
  4. Unified axis-polymorphic containers (`Box`, `Row`/`Column` Linear, `Collapsible`, `Flow`,
     `FitBox`, `State`) with proven `Row <-> Column` transpose duality, `GONE` transparency,
     `maxLines` bounds, `StateLayout` index safety, `alignBy`, and arbitrary-depth recursive
     same-axis `Collapsible` priority-budgeted partial collapse (`collapsibleSelectTree`, proven
     overflow-free for any nesting depth).
  5. Dual-box layout-vs-render animation separation (`LayoutSnapshot` immutable during
     animation), elapsed-time geometry `Track`, `C^0`-continuous `PresenceTrack` (with proven
     frozen-delay `AFTER` sequencing, linear midpoint, and completion snap laws), cross-state
     transition origin handoff (`IdealComponent.seedTransitionOrigin`, zero `(0, 0)` first-
     transition regression and mid-flight `C^0` continuity), tree-recursive multi-frame layout
     (`applyLayoutTree`, unmeasured `GONE` subtree preservation, arbitrary-depth first-mount &
     ancestor `GONE -> VISIBLE` descendant snap, arbitrary-subtree exit-fade paint lifecycle),
     mid-animation relayout stability, and top-down `ComponentValue` (`POS_ROOT_X/Y`) propagation.
  6. Compose-style dynamic relayout boundary soundness.
- `LeanCompositionalTestGen.lean`: Deterministic generator producing 2,000 exact rational
  oracle vectors (`../src/test/resources/lean_compositional_oracles.txt`) consumed by
  `CompositionalMeasureLeanOracleTest.kt` and `CompositionalMeasureWireAndBoundaryTest.kt`
  across 17 categories: modifier chains, linear containers, collapsible/fit-box containers,
  dual-box animations, hit-testing/z-order, DP density scaling, two-level nested containers,
  `BoxLayout`, `FlowLayout`, paint-phase decorator frames, single-pass scroll, `StateLayout`
  cross-state transitions, nested same-axis `Collapsible` & shrink-to-zero recovery,
  multi-frame tree layout & live animated decorator tracking (via `evalModChain` at
  `presentedBox`), custom visibility paint dispatch & sequencing (via `PresenceTrack`),
  visibility edge cases / 3-level parent–child visibility composition & depth-3 2D
  multi-ancestor `tickTree` / re-entry snap (`chainEffectiveVis`, `PresenceTrack`,
  `applyLayoutTree`, `tickTree`), and depth-3 nested same-axis `Collapsible` with weighted
  outer leaf + `CUBIC_OVERSHOOT`/`EASE_OUT_BOUNCE` non-linear easing timelines
  (`collapsibleSelectTree`, `Track`).

## Building & Running

Requires Lean 4 (`lean-toolchain`: `leanprover/lean4:v4.36.0`). There are no external
package dependencies (`lake-manifest.json` has `"packages": []`), so everything builds
offline:

```bash
cd compose/remote/remote-core/lean
lake build
lake exe lean-compositional-test-gen > ../src/test/resources/lean_compositional_oracles.txt
```
