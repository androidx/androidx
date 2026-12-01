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
  4. Unified axis-polymorphic containers (`Box`, `Linear`, `Collapsible`, `Flow`, `FitBox`)
     with proven `Row <-> Column` transpose duality, `GONE` transparency, and `alignBy`.
  5. Dual-box layout-vs-render animation separation (`LayoutSnapshot` immutable during
     animation), elapsed-time geometry `Track`, `C^0`-continuous `PresenceTrack`, and
     top-down `ComponentValue` (`POS_ROOT_X/Y`) propagation.
  6. Compose-style dynamic relayout boundary soundness.
- `LeanCompositionalTestGen.lean`: Deterministic generator producing 210 exact rational
  oracle vectors consumed by `CompositionalMeasureLeanOracleTest.kt`.

## Building & Running

Requires Lean 4 (`lean-toolchain`: `leanprover/lean4:v4.36.0`). There are no external
package dependencies (`lake-manifest.json` has `"packages": []`), so everything builds
offline:

```bash
cd compose/remote/remote-core/lean
lake build
lake exe lean-compositional-test-gen
```
