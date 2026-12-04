/-
  Copyright (C) 2026 The Android Open Source Project

  Licensed under the Apache License, Version 2.0 (the "License");
  you may not use this file except in compliance with the License.
  You may obtain a copy of the License at

       http://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS,
  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
  See the License for the specific language governing permissions and
  limitations under the License.
-/

/-
  Core geometric, constraint, unit, and algebraic visibility primitives for
  RemoteCompose's compositional layout engine (`LayoutManager.COMPOSITIONAL_MEASURE`).
  All coordinates and dimensions use exact rationals (`Rat`).
-/
import RemoteLayout.Arith

namespace RemoteLayout

/-- Visibility states from `Component.Visibility` (`Component.java`). -/
inductive Visibility where
  | visible
  | invisible
  | gone
deriving Repr, DecidableEq, Inhabited

def Visibility.isGone : Visibility → Bool
  | .visible => false
  | .invisible => false
  | .gone => true

namespace IdealSpec

/-- Unit-tagged length matching RemoteCompose's `DENSITY_BEHAVIOR_PIXELS` / `DENSITY_BEHAVIOR_DP`. -/
inductive Length where
  | px (v : Rat)
  | dp (v : Rat)
deriving Repr, DecidableEq, Inhabited

/-- Resolve a `Length` to physical pixels under display density `density`. -/
def Length.toPx (density : Rat) : Length → Rat
  | .px v => v
  | .dp v => v * density

/-- Layout axis: parameterizing linear containers by `Axis` eliminates `Row`/`Column`
    duplication and gives transpose duality by construction. -/
inductive Axis where
  | horizontal
  | vertical
deriving Repr, DecidableEq, Inhabited

def Axis.other : Axis → Axis
  | .horizontal => .vertical
  | .vertical => .horizontal

theorem axis_other_involutive (a : Axis) : a.other.other = a := by
  cases a <;> rfl

/-- 2D vector / size / point with axis-polymorphic projections. -/
structure Vec2 where
  x : Rat
  y : Rat
deriving Repr, DecidableEq, Inhabited

def Vec2.zero : Vec2 := ⟨0, 0⟩

def Vec2.main (a : Axis) (v : Vec2) : Rat :=
  match a with | .horizontal => v.x | .vertical => v.y

def Vec2.cross (a : Axis) (v : Vec2) : Rat :=
  match a with | .horizontal => v.y | .vertical => v.x

def Vec2.ofAxis (a : Axis) (m c : Rat) : Vec2 :=
  match a with | .horizontal => ⟨m, c⟩ | .vertical => ⟨c, m⟩

def Vec2.transpose (v : Vec2) : Vec2 := ⟨v.y, v.x⟩

theorem vec2_transpose_ofAxis (a : Axis) (m c : Rat) :
    (Vec2.ofAxis a m c).transpose = Vec2.ofAxis a.other m c := by
  cases a <;> rfl

/-- Canonical axis-aligned rectangle shared across layout, draw frames, hit-testing, and animation. -/
structure Rect where
  x : Rat
  y : Rat
  w : Rat
  h : Rat
deriving Repr, DecidableEq, Inhabited

def Rect.translate (dx dy : Rat) (r : Rect) : Rect :=
  { r with x := r.x + dx, y := r.y + dy }

def Rect.transpose (r : Rect) : Rect :=
  ⟨r.y, r.x, r.h, r.w⟩

def Rect.contains (r : Rect) (px py : Rat) : Bool :=
  decide (r.x ≤ px && px < r.x + r.w && r.y ≤ py && py < r.y + r.h)

/-- Single-axis constraint interval `[lo, hi]` where `hi = none` denotes `Constraints.Infinity`
    (unbounded, e.g., inside a `Scroll` container). -/
structure AxisBounds where
  lo : Rat
  hi : Option Rat
deriving Repr, DecidableEq, Inhabited

def AxisBounds.valid (b : AxisBounds) : Prop :=
  0 ≤ b.lo ∧ match b.hi with | none => True | some mx => b.lo ≤ mx

def AxisBounds.fixed (v : Rat) : AxisBounds :=
  let v' := max 0 v
  ⟨v', some v'⟩

def AxisBounds.unbounded (minV : Rat := 0) : AxisBounds :=
  ⟨max 0 minV, none⟩

def AxisBounds.clampVal (b : AxisBounds) (v : Rat) : Rat :=
  let v1 := max b.lo v
  match b.hi with
  | none => v1
  | some mx => min mx v1

/-- Exact model of Jetpack Compose `Constraints.offset(-delta)` (`Constraints.kt:548-562`):
    subtracts `delta` clamped at `0`, preserving `none` (`Infinity`) and `lo ≤ hi`. -/
def AxisBounds.shrink (b : AxisBounds) (delta : Rat) : AxisBounds :=
  let mn' := max 0 (b.lo - delta)
  match b.hi with
  | none => ⟨mn', none⟩
  | some mx =>
    let mx' := max 0 (mx - delta)
    ⟨min mn' mx', some mx'⟩

/-- Exact model of Jetpack Compose `Constraints.constrain(target)` (`Constraints.kt:511-522`)
    for non-required constraints, and `SizeNode(enforceIncoming = false)` (`Size.kt:893-924`)
    for `required = true`. -/
def AxisBounds.applyConstraint (b : AxisBounds) (minOpt maxOpt : Option Rat)
    (required : Bool) : AxisBounds :=
  if required then
    match minOpt, maxOpt with
    | none, none => b
    | some mn, none =>
      let mn' := max 0 mn
      ⟨mn', b.hi.map (fun mx => max mn' mx)⟩
    | none, some mx =>
      let mx' := max 0 mx
      ⟨min b.lo mx', some mx'⟩
    | some mn, some mx =>
      let mx' := max 0 mx
      ⟨min (max 0 mn) mx', some mx'⟩
  else
    let mn' := match minOpt with
      | none => b.lo
      | some mn => b.clampVal mn
    let mx' := match maxOpt with
      | none => b.hi
      | some mx =>
        let clamped := b.clampVal mx
        some (max mn' clamped)
    ⟨mn', mx'⟩

theorem axisBounds_shrink_valid (b : AxisBounds) (delta : Rat) :
    (b.shrink delta).valid := by
  unfold AxisBounds.shrink AxisBounds.valid
  cases h : b.hi with
  | none => simp; grind
  | some mx => simp; grind

theorem axisBounds_clampVal_in_bounds (b : AxisBounds) (v : Rat) (hv : b.valid) :
    b.lo ≤ b.clampVal v ∧ match b.hi with | none => True | some mx => b.clampVal v ≤ mx := by
  unfold AxisBounds.valid at hv
  unfold AxisBounds.clampVal
  cases h : b.hi with
  | none => simp [h] at hv ⊢; grind
  | some mx => simp [h] at hv ⊢; grind

theorem axisBounds_clampVal_le_hi (b : AxisBounds) (v mx : Rat)
    (hb : b.valid) (hm : b.hi = some mx) : b.clampVal v ≤ mx := by
  have h := (axisBounds_clampVal_in_bounds b v hb).2
  rw [hm] at h
  exact h

theorem axisBounds_applyConstraint_valid (b : AxisBounds) (mn mx : Option Rat)
    (req : Bool) (hv : b.valid) :
    (b.applyConstraint mn mx req).valid := by
  unfold AxisBounds.valid at hv ⊢
  unfold AxisBounds.applyConstraint
  by_cases hr : req = true
  · simp only [hr, ↓reduceIte]
    cases mn <;> cases mx <;> cases hb : b.hi <;> simp [hb] at hv ⊢ <;> grind
  · simp only [hr, Bool.false_eq_true, ↓reduceIte]
    cases mn <;> cases mx <;> cases hb : b.hi <;>
      simp [hb, AxisBounds.clampVal] at hv ⊢ <;> grind

/-- 2D measurement constraints carrying a finite enclosing `viewport`
    (populated by `.scroll` and consumed by `.fillParentMax`). -/
structure IdealConstraints where
  horiz : AxisBounds
  vert : AxisBounds
  viewport : Option Rat × Option Rat := (none, none)
deriving Repr, DecidableEq, Inhabited

def IdealConstraints.valid (c : IdealConstraints) : Prop :=
  c.horiz.valid ∧ c.vert.valid

def IdealConstraints.axis (a : Axis) (c : IdealConstraints) : AxisBounds :=
  match a with | .horizontal => c.horiz | .vertical => c.vert

def IdealConstraints.withAxis (a : Axis) (c : IdealConstraints) (b : AxisBounds) :
    IdealConstraints :=
  match a with
  | .horizontal => { c with horiz := b }
  | .vertical => { c with vert := b }

def IdealConstraints.viewportAxis (a : Axis) (c : IdealConstraints) : Option Rat :=
  match a with | .horizontal => c.viewport.1 | .vertical => c.viewport.2

def IdealConstraints.withViewport (a : Axis) (c : IdealConstraints) (vp : Option Rat) :
    IdealConstraints :=
  match a with
  | .horizontal => { c with viewport := (vp, c.viewport.2) }
  | .vertical => { c with viewport := (c.viewport.1, vp) }

def IdealConstraints.transpose (c : IdealConstraints) : IdealConstraints :=
  ⟨c.vert, c.horiz, (c.viewport.2, c.viewport.1)⟩

/-- Clean algebraic visibility replacing Java's 8-bit bitmask (`Component.Visibility`).
    Conflicting override states are unrepresentable by type. -/
structure EffectiveVis where
  base : Visibility
  override : Option Visibility := none
deriving Repr, DecidableEq, Inhabited

def EffectiveVis.effective (v : EffectiveVis) : Visibility :=
  v.override.getD v.base

/-- Join-semilattice parent-child visibility composition (`gone > invisible > visible`). -/
def visCombine : Visibility → Visibility → Visibility
  | .gone, _ => .gone
  | _, .gone => .gone
  | .invisible, _ => .invisible
  | _, .invisible => .invisible
  | .visible, .visible => .visible

def chainEffectiveVis (chain : List EffectiveVis) : Visibility :=
  chain.foldl (fun acc v => visCombine acc v.effective) .visible

theorem visCombine_comm (a b : Visibility) : visCombine a b = visCombine b a := by
  cases a <;> cases b <;> rfl

theorem visCombine_assoc (a b c : Visibility) :
    visCombine (visCombine a b) c = visCombine a (visCombine b c) := by
  cases a <;> cases b <;> cases c <;> rfl

theorem visCombine_idem (v : Visibility) : visCombine v v = v := by
  cases v <;> rfl

theorem visCombine_absorb_gone (v : Visibility) :
    visCombine .gone v = .gone ∧ visCombine v .gone = .gone := by
  cases v <;> exact ⟨rfl, rfl⟩

theorem visCombine_id_visible (v : Visibility) :
    visCombine .visible v = v ∧ visCombine v .visible = v := by
  cases v <;> exact ⟨rfl, rfl⟩

private theorem foldl_visCombine_gone (init : Visibility) (chain : List EffectiveVis) :
    chain.foldl (fun acc v => visCombine acc v.effective) init = .gone ↔
      init = .gone ∨ ∃ v ∈ chain, v.effective = .gone := by
  induction chain generalizing init with
  | nil => simp
  | cons x xs ih =>
    simp only [List.foldl_cons, ih, List.mem_cons, exists_eq_or_imp]
    cases init <;> cases x.effective <;> simp [visCombine]

/-- **Chain `GONE` Characterization**: a visibility chain resolves to `.gone` if and only if
    some ancestor or self in the chain has effective visibility `.gone`. -/
theorem chainEffectiveVis_gone_iff (chain : List EffectiveVis) :
    chainEffectiveVis chain = .gone ↔ ∃ v ∈ chain, v.effective = .gone := by
  unfold chainEffectiveVis
  rw [foldl_visCombine_gone]
  simp

private theorem foldl_visCombine_visible (init : Visibility) (chain : List EffectiveVis) :
    chain.foldl (fun acc v => visCombine acc v.effective) init = .visible ↔
      init = .visible ∧ ∀ v ∈ chain, v.effective = .visible := by
  induction chain generalizing init with
  | nil => simp
  | cons x xs ih =>
    simp only [List.foldl_cons, ih, List.mem_cons, forall_eq_or_imp]
    cases init <;> cases x.effective <;> simp [visCombine]

/-- **Chain `VISIBLE` Characterization**: a visibility chain resolves to `.visible` if and only if
    EVERY element in the chain has effective visibility `.visible`. -/
theorem chainEffectiveVis_visible_iff (chain : List EffectiveVis) :
    chainEffectiveVis chain = .visible ↔ ∀ v ∈ chain, v.effective = .visible := by
  unfold chainEffectiveVis
  rw [foldl_visCombine_visible]
  simp

end IdealSpec

end RemoteLayout
