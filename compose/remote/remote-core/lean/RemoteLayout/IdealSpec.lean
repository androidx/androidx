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
  `IdealSpec` — Minimal, Compositional, Compose-Aligned Reference Specification for
  RemoteCompose Layout & Layout Animations (`LayoutManager.COMPOSITIONAL_MEASURE`).

  Models the layout and layout-animation engine from six orthogonal mathematical primitives:
    1. Explicit Length Units (`Px | Dp | Sp`) & Unbounded-Aware `AxisBounds` (`Option Rat`).
    2. Algebraic `EffectiveVis` + 3-Line Semilattice Parent Fold (zero bitmasks).
    3. True Compositional Modifier Chain (`Constraints → Inner → PlaceResult`) matching
       Jetpack Compose `NodeChain` (`padding.fill`, `padding.widthIn`, `requiredWidth`
       centering via `apparentToRealOffset`, and order-sensitive `offset`/`clickable`).
    4. Unified Axis-Polymorphic Containers (`Box`, `Linear`, `Collapsible`, `Flow`, `FitBox`)
       with mutually exclusive `Arrange`, non-negative overflow gaps, `weight(w, fill)`,
       Compose-exact `targetSpace` under unbounded scroll, and `Row ↔ Column` duality by
       construction.
    5. Strict Layout-vs-Render Split (`LayoutSnapshot` immutable during animation) +
       Stateless Functional `Track α` & C0-Continuous `PresenceTrack` over an abstract
       easing interface.
    6. Compose-Style Dynamic Relayout Soundness (stops upward propagation whenever outer
       size is unchanged, even for `WRAP` containers).

  Zero `sorry`, zero `partial def`, zero `native_decide`, standard Lean 4 axioms only.
-/
import RemoteLayout.Arith
import RemoteLayout.Types

namespace RemoteLayout.IdealSpec

open RemoteLayout

/-! ============================================================================
    SECTION 1: Explicit Length Units, `Axis`, & Unbounded-Aware `AxisBounds`
    ============================================================================ -/

/-- Explicitly unit-tagged length (replaces the 3×5 `DensityBehavior` legacy matrix). -/
inductive Length where
  | px (v : Rat)
  | dp (v : Rat)
  | sp (v : Rat)
deriving Repr, DecidableEq, Inhabited

/-- Unit-clean resolution to physical pixels: 3 lines, identical for constants & variables. -/
def Length.toPx (density fontScale : Rat) : Length → Rat
  | .px v => v
  | .dp v => v * density
  | .sp v => v * density * fontScale

theorem length_dp_scales_uniformly (v density fontScale : Rat) :
    (Length.dp v).toPx density fontScale = v * density := rfl

theorem length_px_invariant (v d1 d2 fs1 fs2 : Rat) :
    (Length.px v).toPx d1 fs1 = (Length.px v).toPx d2 fs2 := rfl

/-- Layout axis: parameterizing linear containers by `Axis` eliminates all `Row`/`Column`
    duplication and makes transpose duality hold by construction. -/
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

/-- Axis-aligned rectangle (the ONE canonical rectangle type across layout, draw, hit, anim). -/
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

/-- 2D measurement constraints carrying an explicit, non-circular finite `viewport`
    (used by `fillParentMax*` inside scrollable containers, matching Compose `LazyList`). -/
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

def IdealConstraints.transpose (c : IdealConstraints) : IdealConstraints :=
  ⟨c.vert, c.horiz, (c.viewport.2, c.viewport.1)⟩

def IdealConstraints.relaxMin (c : IdealConstraints) : IdealConstraints :=
  ⟨⟨0, c.horiz.hi⟩, ⟨0, c.vert.hi⟩, c.viewport⟩

/-! ============================================================================
    SECTION 2: Algebraic Visibility (Zero 8-Bit Bitmasks!)
    ============================================================================ -/

/-- Clean algebraic visibility replacing Java's 7-constant bitmask (`0,1,2,16,32,64,128`).
    Illegal states (simultaneous `GONE + VISIBLE`, garbage high bits) are unrepresentable. -/
structure EffectiveVis where
  base : Visibility
  override : Option Visibility := none
deriving Repr, DecidableEq, Inhabited

def EffectiveVis.effective (v : EffectiveVis) : Visibility :=
  v.override.getD v.base

/-- Semilattice parent-child visibility composition (`gone > invisible > visible`):
    replaces all three recursive `specChainIs*` functions and guarantees trichotomy by type! -/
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

theorem visCombine_absorb_gone (v : Visibility) :
    visCombine .gone v = .gone ∧ visCombine v .gone = .gone := by
  cases v <;> exact ⟨rfl, rfl⟩

theorem visCombine_id_visible (v : Visibility) :
    visCombine .visible v = v ∧ visCombine v .visible = v := by
  cases v <;> exact ⟨rfl, rfl⟩

/-- Trichotomy holds unconditionally for ANY chain, WITH or WITHOUT overrides! -/
theorem chainEffectiveVis_trichotomy (chain : List EffectiveVis) :
    let v := chainEffectiveVis chain
    (v = .visible ∨ v = .invisible ∨ v = .gone) := by
  cases chainEffectiveVis chain <;> simp

/-! ============================================================================
    SECTION 3: True Compositional Modifier Chain (Jetpack Compose `NodeChain`)
    ============================================================================ -/

/-- Unified ordered modifier language (no `LayoutMod`/`InteractMod` split, no `totalPadding`,
    no `modifierDefinedWidth`, no `paddingOffsetBefore`, no global `totalOffset`). -/
inductive IdealMod where
  | padding (l t r b : Rat)
  | sizeIn (axis : Axis) (minVal maxVal : Option Rat) (required : Bool)
  | fill (axis : Axis) (fraction : Rat)
  | offset (dx dy : Rat)
  | draw (tag : Nat)
  | clickable (tag : Nat)
  | scroll (axis : Axis)
deriving Repr, DecidableEq

/-- A placed child box inside a container's coordinate space. -/
structure PlacedChild where
  id : Nat
  rect : Rect
  vis : Visibility
  zIndex : Rat := 0
  interactive : Bool := false
deriving Repr, DecidableEq, Inhabited

/-- Result of measuring a node through its compositional modifier chain:
    - `(w, h)`: parent-visible coerced size (ALWAYS inside incoming constraints!).
    - `(contentW, contentH)`: real measured content size (differs from `(w, h)` on `required*`
      overflow, automatically centered by `apparentToRealOffset`!).
    - `drawRects` & `hitRects`: exact modifier-local rectangles in the node's own frame.
    - `scrollMax`: `(maxScrollX, maxScrollY)` for scrollable axes. -/
structure PlaceResult where
  w : Rat
  h : Rat
  contentW : Rat
  contentH : Rat
  contentOrigin : Vec2 := Vec2.zero
  drawRects : List (Nat × Rect) := []
  hitRects : List (Nat × Rect) := []
  scrollMax : Vec2 := Vec2.zero
  children : List PlacedChild := []
deriving Repr, DecidableEq, Inhabited

/-- Shift every local geometry inside a `PlaceResult` by `(dx, dy)`. -/
def PlaceResult.shiftLocal (dx dy : Rat) (r : PlaceResult) : PlaceResult :=
  { r with
    contentOrigin := ⟨r.contentOrigin.x + dx, r.contentOrigin.y + dy⟩
    drawRects := r.drawRects.map fun (t, rc) => (t, rc.translate dx dy)
    hitRects := r.hitRects.map fun (t, rc) => (t, rc.translate dx dy)
    children := r.children.map fun ch => { ch with rect := ch.rect.translate dx dy } }

/-- Single compositional modifier-chain evaluator matching Jetpack Compose `NodeCoordinator`
    (`PaddingNode`, `SizeNode`, `FillNode`, `OffsetNode`, `BackgroundNode`, `ClickableNode`,
    `ScrollingLayoutNode`) in ~55 lines! -/
def evalModChain (inner : IdealConstraints → PlaceResult) :
    List IdealMod → IdealConstraints → PlaceResult
  | [], c =>
    let r := inner c
    let cw := c.horiz.clampVal r.w
    let ch := c.vert.clampVal r.h
    let ox := (cw - r.w) / 2
    let oy := (ch - r.h) / 2
    let shifted := r.shiftLocal ox oy
    { shifted with w := cw, h := ch }
  | .padding l t r b :: rest, c =>
    let pl := max 0 l; let pt := max 0 t; let pr := max 0 r; let pb := max 0 b
    let cInner : IdealConstraints :=
      { horiz := c.horiz.shrink (pl + pr)
        vert := c.vert.shrink (pt + pb)
        viewport := (c.viewport.1.map (fun v => max 0 (v - (pl + pr))),
                     c.viewport.2.map (fun v => max 0 (v - (pt + pb)))) }
    let res := evalModChain inner rest cInner
    let outerW := c.horiz.clampVal (res.w + pl + pr)
    let outerH := c.vert.clampVal (res.h + pt + pb)
    let shifted := res.shiftLocal pl pt
    { shifted with w := outerW, h := outerH }
  | .sizeIn axis mn mx req :: rest, c =>
    let b' := (c.axis axis).applyConstraint mn mx req
    let res := evalModChain inner rest (c.withAxis axis b')
    -- Jetpack Compose `Placeable.onMeasuredSizeChanged` (`Placeable.kt:76-89`):
    -- coerce parent-visible size back into incoming constraints & center via `apparentToRealOffset`!
    let visW := c.horiz.clampVal res.w
    let visH := c.vert.clampVal res.h
    let ox := (visW - res.w) / 2
    let oy := (visH - res.h) / 2
    let shifted := res.shiftLocal ox oy
    { shifted with w := visW, h := visH }
  | .fill axis frac :: rest, c =>
    let f := clamp 0 1 frac
    let b := c.axis axis
    let b' := match b.hi with
      | none => b -- Compose `FillNode.measure` (`Size.kt:732`): unbounded axis is unchanged!
      | some mx => AxisBounds.fixed (b.clampVal (mx * f))
    let res := evalModChain inner rest (c.withAxis axis b')
    { res with w := c.horiz.clampVal res.w, h := c.vert.clampVal res.h }
  | .offset dx dy :: rest, c =>
    let res := evalModChain inner rest c
    res.shiftLocal dx dy
  | .draw tag :: rest, c =>
    let res := evalModChain inner rest c
    { res with drawRects := (tag, ⟨0, 0, res.w, res.h⟩) :: res.drawRects }
  | .clickable tag :: rest, c =>
    let res := evalModChain inner rest c
    { res with hitRects := (tag, ⟨0, 0, res.w, res.h⟩) :: res.hitRects }
  | .scroll axis :: rest, c =>
    -- Single-pass Compose `ScrollingLayoutNode` (`Scroll.kt:456-473`) + non-circular finite
    -- viewport propagation (`LazyList.kt:307-310`) for `fillParentMax*`!
    let b := c.axis axis
    let vp : Option Rat := b.hi
    let cInner : IdealConstraints :=
      match axis with
      | .horizontal =>
        { horiz := ⟨b.lo, none⟩, vert := c.vert, viewport := (vp, c.viewport.2) }
      | .vertical =>
        { horiz := c.horiz, vert := ⟨b.lo, none⟩, viewport := (c.viewport.1, vp) }
    let res := evalModChain inner rest cInner
    let hostW := c.horiz.clampVal res.w
    let hostH := c.vert.clampVal res.h
    let sMax := match axis with
      | .horizontal => ⟨max 0 (res.w - hostW), res.scrollMax.y⟩
      | .vertical => ⟨res.scrollMax.x, max 0 (res.h - hostH)⟩
    { res with w := hostW, h := hostH, scrollMax := sMax }

/-- **Universal Compositional Law (Parent Constraints Always Respected — Even With `required*`!)**:
    For ANY modifier chain `ms` and ANY inner layout `inner`, the parent-visible size `(w, h)`
    returned by `evalModChain` ALWAYS lies inside valid incoming constraints `c`! -/
theorem ideal_modChain_respects_constraints (inner : IdealConstraints → PlaceResult)
    (ms : List IdealMod) (c : IdealConstraints) (hc : c.valid) :
    let res := evalModChain inner ms c
    (c.horiz.lo ≤ res.w ∧ match c.horiz.hi with | none => True | some mx => res.w ≤ mx) ∧
    (c.vert.lo ≤ res.h ∧ match c.vert.hi with | none => True | some my => res.h ≤ my) := by
  induction ms generalizing c with
  | nil =>
    simp only [evalModChain]
    exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1, axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
  | cons m rest ih =>
    cases m with
    | padding l t r b =>
      simp only [evalModChain]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1, axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
    | sizeIn axis mn mx req =>
      simp only [evalModChain]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1, axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
    | fill axis frac =>
      simp only [evalModChain]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1, axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
    | offset dx dy =>
      simp only [evalModChain, PlaceResult.shiftLocal]
      exact ih c hc
    | draw tag =>
      simp only [evalModChain]
      exact ih c hc
    | clickable tag =>
      simp only [evalModChain]
      exact ih c hc
    | scroll axis =>
      simp only [evalModChain]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1, axisBounds_clampVal_in_bounds c.vert _ hc.2⟩

/-- **Compose-Exact Modifier Composition Witnesses** (directly proving all 4 order-sensitivity
    properties that RemoteCompose v5's flattened bag missed!):
    1. `padding(10).width(100)` → outer `120`, content `100`; `width(100).padding(10)` → outer `100`, content `80`.
    2. `padding(10).fillMaxWidth(0.5)` in `200` → outer `110`, content `90` (Compose exact!);
       `fillMaxWidth(0.5).padding(10)` in `200` → outer `100`, content `80`.
    3. `requiredWidth(150)` in `[0, 100]` → parent-visible `w = 100`, content `150`, centered at `x = -25`!
    4. `offset(20, 0).clickable` → hit rect at `x = 20`; `clickable.offset(20, 0)` → hit rect at `x = 0`! -/
theorem ideal_compose_modifier_order_laws :
    let leafInner : IdealConstraints → PlaceResult := fun c =>
      let w := c.horiz.clampVal 0
      let h := c.vert.clampVal 0
      { w := w, h := h, contentW := w, contentH := h }
    let c200 : IdealConstraints := ⟨⟨0, some 200⟩, ⟨0, some 200⟩, (none, none)⟩
    let c100 : IdealConstraints := ⟨⟨0, some 100⟩, ⟨0, some 100⟩, (none, none)⟩
    let padBeforeExact :=
      evalModChain leafInner [.padding 10 0 10 0, .sizeIn .horizontal (some 100) (some 100) false] c200
    let exactBeforePad :=
      evalModChain leafInner [.sizeIn .horizontal (some 100) (some 100) false, .padding 10 0 10 0] c200
    let padBeforeFill :=
      evalModChain leafInner [.padding 10 0 10 0, .fill .horizontal (1 / 2)] c200
    let fillBeforePad :=
      evalModChain leafInner [.fill .horizontal (1 / 2), .padding 10 0 10 0] c200
    let reqOverflow :=
      evalModChain leafInner [.sizeIn .horizontal (some 150) (some 150) true] c100
    let offBeforeClick :=
      evalModChain leafInner [.offset 20 0, .clickable 1, .sizeIn .horizontal (some 40) (some 40) false] c200
    let clickBeforeOff :=
      evalModChain leafInner [.clickable 1, .offset 20 0, .sizeIn .horizontal (some 40) (some 40) false] c200
    (padBeforeExact.w = 120 ∧ padBeforeExact.contentW = 100) ∧
    (exactBeforePad.w = 100 ∧ exactBeforePad.contentW = 80) ∧
    (padBeforeFill.w = 110 ∧ padBeforeFill.contentW = 90) ∧
    (fillBeforePad.w = 100 ∧ fillBeforePad.contentW = 80) ∧
    (reqOverflow.w = 100 ∧ reqOverflow.contentW = 150 ∧ reqOverflow.contentOrigin.x = -25) ∧
    (offBeforeClick.hitRects = [(1, ⟨20, 0, 40, 0⟩)]) ∧
    (clickBeforeOff.hitRects = [(1, ⟨0, 0, 40, 0⟩)]) := by
  decide +kernel

/-! ============================================================================
    SECTION 4: Unified Axis-Polymorphic Containers (`Linear`, `Collapsible`, `Flow`, `FitBox`)
    ============================================================================ -/

/-- Axis-agnostic alignment (replaces separate `HAlign` and `VAlign`). -/
inductive Align where
  | start
  | center
  | end_
deriving Repr, DecidableEq, Inhabited

def Align.offset (a : Align) (containerSize childSize : Rat) : Rat :=
  match a with
  | .start => 0
  | .center => (containerSize - childSize) / 2
  | .end_ => containerSize - childSize

/-- Mutually exclusive main-axis arrangement (eliminates `spacedBy` vs `SPACE_*` conflict!). -/
inductive Arrange where
  | aligned (align : Align) (spacedBy : Rat := 0)
  | spaceBetween
  | spaceEvenly
  | spaceAround
deriving Repr, DecidableEq, Inhabited

/-- Effective inter-item spacing used during measurement (ZERO for `space*`, `max 0 sp` for `aligned`). -/
def Arrange.measureSpacing : Arrange → Rat
  | .aligned _ sp => max 0 sp
  | .spaceBetween | .spaceEvenly | .spaceAround => 0

/-- Clean Compose/CSS main-axis arrangement returning `(startOffset, stepGap)`:
    - `spaceBetween` with `n == 1` places at `START (0)` (matching Jetpack Compose & CSS!).
    - Overflow (`totalSize > containerSize`) clamps `free := max 0 (containerSize - totalSize)`
      so `stepGap` is NEVER negative (no backwards child overlap!). -/
def Arrange.params (arr : Arrange) (containerSize totalSize : Rat) (n : Nat) : Rat × Rat :=
  let free := max 0 (containerSize - totalSize)
  match arr with
  | .aligned align sp =>
    let g := max 0 sp
    let gaps := if n ≤ 1 then 0 else ((n - 1 : Nat) : Rat) * g
    let startPos := align.offset containerSize (totalSize + gaps)
    (startPos, g)
  | .spaceBetween =>
    if n > 1 then (0, free / ((n - 1 : Nat) : Rat))
    else (0, 0) -- Compose `Arrangement.SpaceBetween` (`Arrangement.kt:680-702`)!
  | .spaceEvenly =>
    let g := free / ((n + 1 : Nat) : Rat)
    (g, g)
  | .spaceAround =>
    if n > 0 then
      let g := free / (n : Rat)
      (g / 2, g)
    else (0, 0)

theorem ideal_spaceBetween_single_at_start (cSize itemSize : Rat) :
    Arrange.spaceBetween.params cSize itemSize 1 = (0, 0) := by
  simp [Arrange.params]

theorem ideal_arrange_stepGap_nonneg (arr : Arrange) (cSize totalSize : Rat) (n : Nat) :
    0 ≤ (arr.params cSize totalSize n).2 := by
  unfold Arrange.params
  cases arr with
  | aligned align sp => simp; grind
  | spaceBetween =>
    by_cases h : n > 1
    · simp only [h, ↓reduceIte]
      exact rat_div_nonneg (by grind) (by
        have h1 : (1 : Nat) ≤ n - 1 := by omega
        have h2 : ((1 : Nat) : Rat) ≤ ((n - 1 : Nat) : Rat) := by exact_mod_cast h1
        grind)
    · simp [h]
  | spaceEvenly =>
    exact rat_div_nonneg (by grind) (by
      have h1 : (1 : Nat) ≤ n + 1 := by omega
      have h2 : ((1 : Nat) : Rat) ≤ ((n + 1 : Nat) : Rat) := by exact_mod_cast h1
      grind)
  | spaceAround =>
    by_cases h : n > 0
    · simp only [h, ↓reduceIte]
      exact rat_div_nonneg (by grind) (by
        have h1 : (1 : Nat) ≤ n := by omega
        have h2 : ((1 : Nat) : Rat) ≤ ((n : Nat) : Rat) := by exact_mod_cast h1
        grind)
    · simp [h]

/-- A child item with optional traits (unifies `Node`, `WeightedChild`, `CollapsibleChild`,
    `FlowChild`, `FitBoxChild`, and `AlignByChild` into ONE record!). -/
structure IdealItem where
  id : Nat
  size : Vec2                 -- intrinsic/fixed `(w, h)`
  minSize : Vec2 := Vec2.zero -- minimum intrinsic size (for `FitBox`/`Flow`)
  weight : Option (Rat × Bool) := none -- `(weight > 0, fill : Bool)` matching Compose `RowScope.weight`
  priority : Option Rat := none        -- `Collapsible` priority (`none = +∞`)
  alignBy : Option Rat := none         -- cross-axis alignment line (works in BOTH `Row` and `Column`!)
  vis : Visibility := .visible
  zIndex : Rat := 0
  interactive : Bool := false
deriving Repr, DecidableEq, Inhabited

def IdealItem.transpose (it : IdealItem) : IdealItem :=
  { it with size := it.size.transpose, minSize := it.minSize.transpose }

/-- Axis-projected item fed to the axis-agnostic linear layout core. -/
structure LinearInput where
  id : Nat
  mainSz : Rat
  crossSz : Rat
  weight : Option (Rat × Bool)
  alignBy : Option Rat
  vis : Visibility
  zIndex : Rat
  interactive : Bool
deriving Repr, DecidableEq, Inhabited

def LinearInput.ofItem (axis : Axis) (it : IdealItem) : LinearInput :=
  { id := it.id, mainSz := it.size.main axis, crossSz := it.size.cross axis,
    weight := it.weight, alignBy := it.alignBy, vis := it.vis,
    zIndex := it.zIndex, interactive := it.interactive }

theorem linearInput_ofItem_transpose (axis : Axis) (it : IdealItem) :
    LinearInput.ofItem axis.other it.transpose = LinearInput.ofItem axis it := by
  cases axis <;> rfl

/-- Exact tight cross-axis span `(before, after)` over aligned items (no `0` phantom inflation
    when `alignBy > crossSize`, and works identically for `Row` and `Column`!). -/
def alignedCrossSpan (items : List (LinearInput × Rat × Rat)) : Option (Rat × Rat) :=
  items.foldl (fun acc (it, _, cr) =>
    if it.vis.isGone then acc
    else match it.alignBy with
      | none => acc
      | some b =>
        match acc with
        | none => some (b, cr - b)
        | some (bef, aft) => some (max bef b, max aft (cr - b))) none

/-- Pass 1 of Compose `RowColumnMeasurePolicy.kt:107-149`: measures non-weighted active children
    sequentially against remaining main-axis space (`mainMin = 0, crossMin = 0, crossMax = crossB.hi`). -/
def measureLinearFixedPass (mainMax crossMax : Option Rat) (sp : Rat) :
    Option Rat → List LinearInput → Rat × List (LinearInput × Option (Rat × Rat))
  | _, [] => (0, [])
  | rem, it :: rest =>
    if it.vis.isGone then
      let (fRest, outRest) := measureLinearFixedPass mainMax crossMax sp rem rest
      (fRest, (it, some (0, 0)) :: outRest)
    else if it.weight.isSome then
      let (fRest, outRest) := measureLinearFixedPass mainMax crossMax sp rem rest
      (fRest, (it, none) :: outRest)
    else
      let m := match rem with
        | none => max 0 it.mainSz
        | some r => min (max 0 r) (max 0 it.mainSz)
      let cr := (AxisBounds.mk 0 crossMax).clampVal (max 0 it.crossSz)
      let rem' := rem.map fun r => max 0 (r - m - sp)
      let (fRest, outRest) := measureLinearFixedPass mainMax crossMax sp rem' rest
      (m + fRest, (it, some (m, cr)) :: outRest)

/-- Pure axis-agnostic linear layout core: takes already-projected `(main, cross)` bounds
    and items, returning `(finalMain, finalCross, placedMainCross)`. -/
def measureLinearCore (mainB crossB : AxisBounds) (arr : Arrange) (crossAlign : Align)
    (inputs : List LinearInput) : Rat × Rat × List (LinearInput × Rat × Rat × Rat × Rat) :=
  let sp := arr.measureSpacing
  let active := inputs.filter fun it => !it.vis.isGone
  let totalWt := active.foldl (fun acc it =>
    match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) 0
  let (fixedMain, pass1) := measureLinearFixedPass mainB.hi crossB.hi sp mainB.hi inputs
  let gaps := if active.length ≤ 1 then 0 else ((active.length - 1 : Nat) : Rat) * sp
  -- Compose `RowColumnMeasurePolicy.kt:157`: `targetSpace = if max != Infinity then max else min`
  let targetSpace := match mainB.hi with | some mx => mx | none => mainB.lo
  let remForWeights := max 0 (targetSpace - fixedMain - gaps)
  let measured : List (LinearInput × Rat × Rat) := pass1.map fun (it, res?) =>
    match res? with
    | some (m, cr) => (it, m, cr)
    | none =>
      let cr := (AxisBounds.mk 0 crossB.hi).clampVal (max 0 it.crossSz)
      match it.weight with
      | none => (it, 0, cr)
      | some (wt, fill) =>
        let alloc := if totalWt > 0 then (max 0 wt * remForWeights) / totalWt else 0
        let m := if fill then alloc else min alloc (max 0 it.mainSz)
        (it, m, cr)
  let sumMain : Rat := measured.foldl (fun acc (it, m, _) => if it.vis.isGone then acc else acc + m) 0
  let maxUnalignedCross : Rat := measured.foldl (fun acc (it, _, cr) =>
    if it.vis.isGone || it.alignBy.isSome then acc else max acc cr) 0
  let (alignedSpan, alignedBefore) := match alignedCrossSpan measured with
    | none => (0, 0)
    | some (bef, aft) => (max 0 (bef + aft), bef)
  let finalMain := mainB.clampVal (sumMain + gaps)
  let finalCross := crossB.clampVal (max maxUnalignedCross alignedSpan)
  let (startM, stepGap) := arr.params finalMain sumMain active.length
  let rec place (curM : Rat) : List (LinearInput × Rat × Rat) →
      List (LinearInput × Rat × Rat × Rat × Rat)
    | [] => []
    | (it, m, cr) :: rest =>
      if it.vis.isGone then
        place curM rest
      else
        -- Compose `Row.kt:222-229` / `Column.kt:176-188`: `alignBy` overrides `crossAlign`!
        let posC := match it.alignBy with
          | some b => alignedBefore - b
          | none => crossAlign.offset finalCross cr
        (it, curM, posC, m, cr) :: place (curM + m + stepGap) rest
  (finalMain, finalCross, place startM measured)

/-- Unified axis-polymorphic `Linear` layout (`Row` when `axis = .horizontal`, `Column` when
    `axis = .vertical`) matching Jetpack Compose `RowColumnMeasurePolicy`:
    - Unbounded main axis (`max = none`, e.g., inside `Scroll`): `targetSpace = mainMin`
      (so weighted children get `0` instead of `∞`!).
    - Supports `weight(w, fill = true/false)`.
    - `alignBy` overrides container `crossAlign` (anchoring aligned group to `0`) in BOTH axes! -/
def measureLinear (axis : Axis) (arr : Arrange) (crossAlign : Align)
    (items : List IdealItem) (c : IdealConstraints) : PlaceResult :=
  let (finalMain, finalCross, placed) :=
    measureLinearCore (c.axis axis) (c.axis axis.other) arr crossAlign
      (items.map (LinearInput.ofItem axis))
  let outSz := Vec2.ofAxis axis finalMain finalCross
  let children := placed.map fun (it, posM, posC, m, cr) =>
    let p := Vec2.ofAxis axis posM posC
    let sz := Vec2.ofAxis axis m cr
    { id := it.id, rect := ⟨p.x, p.y, sz.x, sz.y⟩, vis := it.vis,
      zIndex := it.zIndex, interactive := it.interactive }
  { w := outSz.x, h := outSz.y, contentW := outSz.x, contentH := outSz.y, children := children }

/-- **Row ↔ Column Full Transpose Duality by Construction (Container + Every Child Box!)**:
    Measuring a `Row` under `c` and transposing both container dimensions AND every placed
    child rectangle equals measuring a `Column` of transposed items under `c.transpose`! -/
theorem ideal_linear_transpose_duality (axis : Axis) (arr : Arrange) (crossAlign : Align)
    (items : List IdealItem) (c : IdealConstraints) :
    let r1 := measureLinear axis arr crossAlign items c
    let r2 := measureLinear axis.other arr crossAlign (items.map IdealItem.transpose) c.transpose
    r1.w = r2.h ∧ r1.h = r2.w ∧
      r1.children.map (fun ch => { ch with rect := ch.rect.transpose }) = r2.children := by
  have hMap : (items.map IdealItem.transpose).map (LinearInput.ofItem axis.other) =
      items.map (LinearInput.ofItem axis) := by
    rw [List.map_map]
    exact List.map_congr_left fun it _ => linearInput_ofItem_transpose axis it
  have hB1 : c.transpose.axis axis.other = c.axis axis := by cases axis <;> rfl
  have hB2 : c.transpose.axis axis.other.other = c.axis axis.other := by cases axis <;> rfl
  dsimp only
  unfold measureLinear
  rw [hMap, hB1, hB2]
  cases axis <;>
    simp [Axis.other, Vec2.ofAxis, Rect.transpose, List.map_map, Function.comp_def]

/-- **Compose Unbounded-Scroll Guard Law**: inside a scrollable axis (`max = none`, `min = 0`),
    a weighted item receives `0` main-axis size (never `∞`!). -/
theorem ideal_linear_unbounded_weight_zero :
    let it : IdealItem := { id := 1, size := ⟨50, 30⟩, weight := some (1, true) }
    let res := measureLinear .horizontal (.aligned .start 0) .start [it]
      ⟨AxisBounds.unbounded 0, ⟨0, some 100⟩, (none, none)⟩
    res.w = 0 ∧ res.children = [⟨1, ⟨0, 0, 0, 30⟩, .visible, 0, false⟩] := by
  decide +kernel

/-- Arbitrary-depth node in a same-axis `Collapsible` tree: either a flat leaf `IdealItem` or a
    nested same-axis collapsible group with main-axis inset `padMain` and inner spacing `sp`. -/
inductive CollapsibleNode where
  | leaf (item : IdealItem)
  | group (id : Nat) (padMain : Rat) (sp : Rat) (priority : Option Rat)
      (vis : Visibility) (children : List CollapsibleNode)
deriving Repr, Inhabited

def CollapsibleNode.id : CollapsibleNode → Nat
  | .leaf it => it.id
  | .group id .. => id

def CollapsibleNode.priority : CollapsibleNode → Option Rat
  | .leaf it => it.priority
  | .group _ _ _ p .. => p

def CollapsibleNode.vis : CollapsibleNode → Visibility
  | .leaf it => it.vis
  | .group _ _ _ _ v _ => v

mutual
def CollapsibleNode.size : CollapsibleNode → Nat
  | .leaf _ => 1
  | .group _ _ _ _ _ chs => 1 + CollapsibleNode.listSize chs

def CollapsibleNode.listSize : List CollapsibleNode → Nat
  | [] => 0
  | n :: ns => 1 + n.size + CollapsibleNode.listSize ns
end

def collapsiblePrioGe (a b : CollapsibleNode) : Bool :=
  match a.priority, b.priority with
  | none, _ => true
  | some _, none => false
  | some pa, some pb => decide (pb ≤ pa)

def collapsibleInsert (x : CollapsibleNode) : List CollapsibleNode → List CollapsibleNode
  | [] => [x]
  | y :: ys => if collapsiblePrioGe x y then x :: y :: ys else y :: collapsibleInsert x ys

def collapsibleSort : List CollapsibleNode → List CollapsibleNode
  | [] => []
  | x :: xs => collapsibleInsert x (collapsibleSort xs)

private theorem collapsibleInsert_listSize (x : CollapsibleNode) (ys : List CollapsibleNode) :
    CollapsibleNode.listSize (collapsibleInsert x ys) =
      1 + x.size + CollapsibleNode.listSize ys := by
  induction ys with
  | nil => rfl
  | cons y ys ih =>
    unfold collapsibleInsert
    split
    · rfl
    · simp only [CollapsibleNode.listSize, ih]; omega

private theorem collapsibleSort_listSize (xs : List CollapsibleNode) :
    CollapsibleNode.listSize (collapsibleSort xs) = CollapsibleNode.listSize xs := by
  induction xs with
  | nil => rfl
  | cons x xs ih =>
    simp only [collapsibleSort, collapsibleInsert_listSize, CollapsibleNode.listSize, ih]

/-- Per-node selection outcome for arbitrary-depth same-axis `Collapsible` selection. -/
structure CollapsibleTreeSelection where
  id : Nat
  kept : Bool
  usedMain : Rat
  children : List CollapsibleTreeSelection := []
deriving Repr, Inhabited

/-- Result of arbitrary-depth priority-ordered same-axis `Collapsible` selection. -/
structure CollapsibleTreeResult where
  selections : List CollapsibleTreeSelection
  usedMain : Rat
  selfHidden : Bool
deriving Repr, Inhabited

mutual
/-- Unified arbitrary-depth axis-polymorphic `Collapsible` selector:
    - Sorts children in descending priority (`none` first), preserving declaration order on ties.
    - Accounts for `max 0 sp` spacing and uses `minSize` for weighted leaves.
    - Probes nested same-axis groups against the remaining main-axis budget `max 0 (limit - used - gap)`
      so nested collapsible containers collapse progressively rather than all-or-nothing.
    - Exposes `selfHidden = (cnt == 0)` explicitly without mutating visibility state. -/
def collapsibleSelectTree (axis : Axis) (limit sp : Rat)
    (nodes : List CollapsibleNode) : CollapsibleTreeResult :=
  let effSp := max 0 sp
  let (used, cnt, sortedSels) :=
    collapsibleSelectTreeGo axis limit effSp 0 0 false (collapsibleSort nodes)
  let lookup (nid : Nat) : CollapsibleTreeSelection :=
    (sortedSels.find? fun s => s.id == nid).getD ⟨nid, false, 0, []⟩
  { selections := nodes.map fun n => lookup n.id,
    usedMain := used,
    selfHidden := cnt == 0 }
termination_by 2 * CollapsibleNode.listSize nodes + 1
decreasing_by
  rw [collapsibleSort_listSize]; omega

def collapsibleSelectTreeGo (axis : Axis) (limit effSp : Rat)
    (used : Rat) (cnt : Nat) (overflow : Bool) :
    (nodes : List CollapsibleNode) → Rat × Nat × List CollapsibleTreeSelection
  | [] => (used, cnt, [])
  | ch :: rest =>
    if ch.vis.isGone then
      let (u, k, sel) := collapsibleSelectTreeGo axis limit effSp used cnt overflow rest
      (u, k, ⟨ch.id, false, 0, []⟩ :: sel)
    else if overflow then
      let (u, k, sel) := collapsibleSelectTreeGo axis limit effSp used cnt true rest
      (u, k, ⟨ch.id, false, 0, []⟩ :: sel)
    else
      let gap := if cnt > 0 then effSp else 0
      let rem := max 0 (limit - used - gap)
      match ch with
      | .leaf it =>
        let cost := match it.weight with
          | some _ => max 0 (it.minSize.main axis)
          | none => max 0 (it.size.main axis)
        if used + gap + cost > limit then
          let (u, k, sel) := collapsibleSelectTreeGo axis limit effSp used cnt true rest
          (u, k, ⟨it.id, false, 0, []⟩ :: sel)
        else
          let (u, k, sel) :=
            collapsibleSelectTreeGo axis limit effSp (used + gap + cost) (cnt + 1) false rest
          (u, k, ⟨it.id, true, cost, []⟩ :: sel)
      | .group id padMain innerSp _ _ innerChildren =>
        let effPad := max 0 padMain
        let innerBudget := max 0 (rem - effPad)
        let innerRes := collapsibleSelectTree axis innerBudget innerSp innerChildren
        if innerRes.selfHidden then
          let (u, k, sel) := collapsibleSelectTreeGo axis limit effSp used cnt true rest
          (u, k, ⟨id, false, 0, innerRes.selections⟩ :: sel)
        else
          let cost := effPad + innerRes.usedMain
          if used + gap + cost > limit then
            let (u, k, sel) := collapsibleSelectTreeGo axis limit effSp used cnt true rest
            (u, k, ⟨id, false, 0, innerRes.selections⟩ :: sel)
          else
            let (u, k, sel) :=
              collapsibleSelectTreeGo axis limit effSp (used + gap + cost) (cnt + 1) false rest
            (u, k, ⟨id, true, cost, innerRes.selections⟩ :: sel)
termination_by nodes => 2 * CollapsibleNode.listSize nodes
decreasing_by
  all_goals simp only [CollapsibleNode.listSize, CollapsibleNode.size]; omega
end

mutual
/-- **Universal Arbitrary-Depth Collapsible Budget Soundness**:
    For ANY axis, ANY non-negative outer limit, ANY spacing, and ANY arbitrary-depth tree of leaf
    and nested same-axis collapsible groups (in any priority order), the total consumed main-axis
    span ALWAYS lies in `[0, limit]` (zero overflow!). -/
theorem ideal_collapsible_tree_budget_sound (axis : Axis) (limit sp : Rat)
    (nodes : List CollapsibleNode) (hLimit : 0 ≤ limit) :
    let r := collapsibleSelectTree axis limit sp nodes
    0 ≤ r.usedMain ∧ r.usedMain ≤ limit := by
  unfold collapsibleSelectTree
  exact collapsibleSelectTreeGo_bounds axis limit (max 0 sp) (by grind)
    0 0 false (collapsibleSort nodes) (by decide) hLimit
termination_by 2 * CollapsibleNode.listSize nodes + 1
decreasing_by
  rw [collapsibleSort_listSize]; omega

private theorem collapsibleSelectTreeGo_bounds (axis : Axis) (limit effSp : Rat)
    (hSp : 0 ≤ effSp) (used : Rat) (cnt : Nat) (overflow : Bool)
    (nodes : List CollapsibleNode) (h0 : 0 ≤ used) (hle : used ≤ limit) :
    let r := collapsibleSelectTreeGo axis limit effSp used cnt overflow nodes
    0 ≤ r.1 ∧ r.1 ≤ limit := by
  cases nodes with
  | nil => unfold collapsibleSelectTreeGo; exact ⟨h0, hle⟩
  | cons ch rest =>
    unfold collapsibleSelectTreeGo
    by_cases hG : ch.vis.isGone = true
    · simp only [hG, ↓reduceIte]
      exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt overflow rest h0 hle
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      by_cases hOv : overflow = true
      · simp only [hOv, ↓reduceIte]
        exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt true rest h0 hle
      · simp only [hOv, Bool.false_eq_true, ↓reduceIte]
        have hGap : 0 ≤ (if cnt > 0 then effSp else 0) := by split <;> grind
        cases ch with
        | leaf it =>
          dsimp only
          generalize hGapEq : (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hCost : 0 ≤ (match it.weight with
            | some _ => max 0 (it.minSize.main axis)
            | none => max 0 (it.size.main axis)) := by cases it.weight <;> grind
          generalize hCostEq : (match it.weight with
            | some _ => max 0 (it.minSize.main axis)
            | none => max 0 (it.size.main axis)) = cost at hCost ⊢
          by_cases hFit : used + gap + cost > limit
          · simp only [hFit, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hFit, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds axis limit effSp hSp
              (used + gap + cost) (cnt + 1) false rest (by grind) (by grind)
        | group id padMain innerSp prio vis innerChildren =>
          dsimp only
          generalize hGapEq : (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hEffPad : 0 ≤ max 0 padMain := by grind
          generalize hPadEq : max 0 padMain = effPad at hEffPad ⊢
          have hInner :=
            ideal_collapsible_tree_budget_sound axis
              (max 0 (max 0 (limit - used - gap) - effPad)) innerSp innerChildren (by grind)
          generalize hResEq :
            collapsibleSelectTree axis (max 0 (max 0 (limit - used - gap) - effPad)) innerSp
              innerChildren = innerRes at hInner ⊢
          by_cases hHid : innerRes.selfHidden = true
          · simp only [hHid, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hHid, Bool.false_eq_true, ↓reduceIte]
            have hCost : 0 ≤ effPad + innerRes.usedMain := by grind
            generalize hCostEq : effPad + innerRes.usedMain = cost at hCost ⊢
            by_cases hFit : used + gap + cost > limit
            · simp only [hFit, ↓reduceIte]
              exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt true rest h0 hle
            · simp only [hFit, ↓reduceIte]
              exact collapsibleSelectTreeGo_bounds axis limit effSp hSp
                (used + gap + cost) (cnt + 1) false rest (by grind) (by grind)
termination_by 2 * CollapsibleNode.listSize nodes
decreasing_by
  all_goals simp only [CollapsibleNode.listSize, CollapsibleNode.size]; omega
end

/-- Clean flat-list `Collapsible` result carrying explicit `selfHidden : Bool`. -/
structure CollapsibleResult where
  items : List IdealItem
  selfHidden : Bool
deriving Repr, DecidableEq, Inhabited

/-- Flat-list specialization of `collapsibleSelectTree` (preserves `INVISIBLE` on survivors). -/
def collapsibleSelect (axis : Axis) (limit sp : Rat) (items : List IdealItem) : CollapsibleResult :=
  let r := collapsibleSelectTree axis limit sp (items.map CollapsibleNode.leaf)
  let keptIds := (r.selections.filter (·.kept)).map (·.id)
  { items := items.map fun it =>
      if keptIds.contains it.id then it else { it with vis := .gone }
    selfHidden := r.selfHidden }

def collapsibleFilter (axis : Axis) (limit sp : Rat) (items : List IdealItem) : List IdealItem :=
  (collapsibleSelect axis limit sp items).items

/-- **Collapsible Preserves `INVISIBLE`**: a surviving `INVISIBLE` item keeps `vis = .invisible`! -/
theorem ideal_collapsible_preserves_invisible :
    let it : IdealItem := { id := 1, size := ⟨40, 20⟩, priority := some 5, vis := .invisible }
    let r := collapsibleSelect .horizontal 100 0 [it]
    r.items.map IdealItem.vis = [.invisible] ∧ r.selfHidden = false := by
  decide +kernel

/-- **Collapsible Empty/Overflow Self-Hide Contract**: when 0 items fit, `selfHidden = true`. -/
theorem ideal_collapsible_overflow_selfHides :
    let it : IdealItem := { id := 1, size := ⟨200, 20⟩, priority := some 5 }
    (collapsibleSelect .horizontal 150 0 [it]).selfHidden = true := by
  decide +kernel

/-- Clean `FitBox` selector: picks first non-GONE candidate fitting `(maxW, maxH)`,
    exposing `selfHidden = true` when no candidate fits (honoring `testFitBoxSelection`). -/
structure FitBoxResult where
  selectedId : Option Nat
  selfHidden : Bool
deriving Repr, DecidableEq, Inhabited

def fitBoxSelect (maxW maxH : Rat) (candidates : List IdealItem) : FitBoxResult :=
  let picked := candidates.find? fun it =>
    !it.vis.isGone && decide (it.size.x ≤ maxW && it.size.y ≤ maxH)
  { selectedId := picked.map IdealItem.id, selfHidden := picked.isNone }

theorem ideal_fitBox_none_fits_selfHides :
    let cs : List IdealItem := [{ id := 1, size := ⟨400, 100⟩ }, { id := 2, size := ⟨100, 100⟩ }]
    fitBoxSelect 50 200 cs = ⟨none, true⟩ := by
  decide +kernel

/-- Child specification for `BoxLayout` (fixed size or fractional `fillMaxWidth`/`fillMaxHeight`). -/
structure BoxItem where
  id : Nat
  size : Vec2
  fillW : Option Rat := none
  fillH : Option Rat := none
  vis : Visibility := .visible
deriving Repr, DecidableEq, Inhabited

/-- Measure a single `BoxItem` under loose `(0..maxW, 0..maxH)` bounds matching `BoxLayout`. -/
def BoxItem.measureIn (maxW maxH : Option Rat) (it : BoxItem) : Vec2 :=
  let w := match it.fillW, maxW with
    | some f, some mx => AxisBounds.clampVal ⟨0, some mx⟩ (mx * f)
    | _, _ => AxisBounds.clampVal ⟨0, maxW⟩ (max 0 it.size.x)
  let h := match it.fillH, maxH with
    | some f, some my => AxisBounds.clampVal ⟨0, some my⟩ (my * f)
    | _, _ => AxisBounds.clampVal ⟨0, maxH⟩ (max 0 it.size.y)
  ⟨w, h⟩

/-- Unified `BoxLayout` measurement & 9-way alignment placement:
    - Measures every non-`GONE` child under loose `(0..c.horiz.hi, 0..c.vert.hi)`.
    - Wraps to the max `(w, h)` over non-`GONE` children, then clamps into incoming `c`.
    - Places each non-`GONE` child via `(Align.offset hAlign selfW cw, Align.offset vAlign selfH ch)`. -/
def measureBox (hAlign vAlign : Align) (items : List BoxItem) (c : IdealConstraints) : PlaceResult :=
  let active := items.filter fun it => !it.vis.isGone
  let measured := active.map fun it => (it, it.measureIn c.horiz.hi c.vert.hi)
  let maxW := measured.foldl (fun acc (_, s) => max acc s.x) (0 : Rat)
  let maxH := measured.foldl (fun acc (_, s) => max acc s.y) (0 : Rat)
  let selfW := c.horiz.clampVal maxW
  let selfH := c.vert.clampVal maxH
  let placed := measured.map fun (it, s) =>
    let px := Align.offset hAlign selfW s.x
    let py := Align.offset vAlign selfH s.y
    { id := it.id, rect := ⟨px, py, s.x, s.y⟩, vis := it.vis : PlacedChild }
  { w := selfW, h := selfH, contentW := selfW, contentH := selfH, children := placed }

private theorem axisBounds_clampVal_le_hi (b : AxisBounds) (v mx : Rat)
    (hb : b.valid) (hm : b.hi = some mx) : b.clampVal v ≤ mx := by
  have h := (axisBounds_clampVal_in_bounds b v hb).2
  rw [hm] at h
  exact h

/-- **`BoxLayout` Constraint Adherence**: output `(w, h)` always satisfies valid parent `c`. -/
theorem ideal_box_respects_constraints (hAlign vAlign : Align) (items : List BoxItem)
    (c : IdealConstraints) (hc : c.valid) :
    let res := measureBox hAlign vAlign items c
    c.horiz.lo ≤ res.w ∧ (∀ mx, c.horiz.hi = some mx → res.w ≤ mx) ∧
    c.vert.lo ≤ res.h ∧ (∀ my, c.vert.hi = some my → res.h ≤ my) := by
  dsimp only [measureBox]
  exact ⟨(axisBounds_clampVal_in_bounds c.horiz _ hc.1).1,
         fun mx hm => axisBounds_clampVal_le_hi c.horiz _ mx hc.1 hm,
         (axisBounds_clampVal_in_bounds c.vert _ hc.2).1,
         fun my hm => axisBounds_clampVal_le_hi c.vert _ my hc.2 hm⟩

/-- **`BoxLayout` `GONE` Transparency**: stripping `GONE` items leaves `measureBox` identical. -/
theorem ideal_box_gone_transparent (hAlign vAlign : Align) (items : List BoxItem)
    (c : IdealConstraints) :
    measureBox hAlign vAlign (items.filter fun it => !it.vis.isGone) c =
      measureBox hAlign vAlign items c := by
  have hIdem :
      (items.filter fun it => !it.vis.isGone).filter (fun it => !it.vis.isGone) =
        items.filter fun it => !it.vis.isGone := by
    induction items with
    | nil => rfl
    | cons x xs ih =>
      by_cases h : (!x.vis.isGone) = true <;> simp [List.filter, h, ih]
  simp only [measureBox, hIdem]

private def flowExceedsW (maxW : Option Rat) (candW : Rat) : Bool :=
  match maxW with | none => false | some mw => decide (candW > mw)

private def flowExceedsH (maxH : Option Rat) (candH : Rat) : Bool :=
  match maxH with | none => false | some mh => decide (candH > mh)

private def flowItemW (maxW : Option Rat) (it : IdealItem) : Rat :=
  match it.weight with
  | some _ => max 0 it.minSize.x
  | none => AxisBounds.clampVal ⟨0, maxW⟩ (max 0 it.size.x)

private def flowItemH (maxH : Option Rat) (it : IdealItem) : Rat :=
  match it.weight with
  | some _ => max 0 it.size.y
  | none => AxisBounds.clampVal ⟨0, maxH⟩ (max 0 it.size.y)

private def flowCandW (curRow : List IdealItem) (curW gap compW : Rat) : Rat :=
  if curRow.isEmpty then compW else curW + gap + compW

/-- Line segmentation for `FlowLayout` matching `FlowLayout.segmentComponentsCompositional`:
    - Skips `GONE` items cleanly without affecting row counts or spacing.
    - Respects `maxItems` (`maxItemsInEachRow`), `maxLines`, `maxW`, `maxH`, and
      `gap = arr.measureSpacing` (`0` for `SPACE_*`).
    - Weighted items use `max 0 it.minSize.x` for segmentation width.
    - Overflowing items past `maxLines` or `maxH` are dropped (`OVERRIDE_GONE` in Java). -/
def segmentFlowLoop (maxW maxH : Option Rat) (gap : Rat) (maxItems maxLines : Nat)
    (rows : List (List IdealItem)) (curRow : List IdealItem)
    (curW curRowMaxH curTotalH : Rat) (overflow : Bool) :
    List IdealItem → List (List IdealItem)
  | [] => rows ++ [curRow]
  | it :: rest =>
    if it.vis.isGone then
      segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH overflow rest
    else if overflow then
      segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH true rest
    else
      let compW := flowItemW maxW it
      let compH := flowItemH maxH it
      let candW := flowCandW curRow curW gap compW
      if !curRow.isEmpty && (flowExceedsW maxW candW || decide (curRow.length ≥ maxItems)) then
        if decide (rows.length + 1 ≥ maxLines) || flowExceedsH maxH (curTotalH + curRowMaxH + compH) then
          segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH true rest
        else
          segmentFlowLoop maxW maxH gap maxItems maxLines (rows ++ [curRow]) [it] compW compH (curTotalH + curRowMaxH) false rest
      else if curRow.isEmpty && (maxLines == 0 || maxItems == 0 || flowExceedsH maxH (curTotalH + compH)) then
        segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH true rest
      else
        segmentFlowLoop maxW maxH gap maxItems maxLines rows (curRow ++ [it]) candW (max curRowMaxH compH) curTotalH false rest

/-- Segment non-`GONE` flow items into non-empty rows. -/
def segmentFlow (maxW maxH : Option Rat) (hArr : Arrange) (maxItems maxLines : Nat)
    (items : List IdealItem) : List (List IdealItem) :=
  (segmentFlowLoop maxW maxH hArr.measureSpacing maxItems maxLines [] [] 0 0 0 false items).filter
    fun row => !row.isEmpty

/-- Place one already-measured row of `FlowLayout` children across `selfW` at vertical offset `posY`. -/
def placeFlowRow (hArr : Arrange) (vAlign : Align) (selfW rowH posY : Rat)
    (chs : List PlacedChild) : List PlacedChild :=
  let sumW := chs.foldl (fun acc ch => acc + ch.rect.w) (0 : Rat)
  let (startX, stepGap) := hArr.params selfW sumW chs.length
  let rec go (curX : Rat) : List PlacedChild → List PlacedChild
    | [] => []
    | ch :: rest =>
      let py := posY + Align.offset vAlign rowH ch.rect.h
      let placed : PlacedChild :=
        { ch with rect := ⟨curX, py, ch.rect.w, ch.rect.h⟩ }
      placed :: go (curX + ch.rect.w + stepGap) rest
  go startX chs

/-- Unified `FlowLayout` measurement & multi-row placement:
    - Segments active items into rows via `segmentFlow`.
    - Measures each row with `measureLinear .horizontal hArr vAlign`.
    - Wraps `(totalW, totalH)` = `(max rowW, sum rowH)` and clamps into `c`.
    - Aligns the vertical stack via `Align.offset vAlign selfH rowsH` and places each row
      across `selfW` via `placeFlowRow`. -/
def measureFlow (hArr : Arrange) (vAlign : Align) (maxItems maxLines : Nat)
    (items : List IdealItem) (c : IdealConstraints) : PlaceResult :=
  let rows := segmentFlow c.horiz.hi c.vert.hi hArr maxItems maxLines items
  let rowMeasures := rows.map fun row =>
    measureLinear .horizontal hArr vAlign row ⟨⟨0, c.horiz.hi⟩, ⟨0, c.vert.hi⟩, (none, none)⟩
  let totalW := rowMeasures.foldl (fun acc r => max acc r.w) (0 : Rat)
  let totalH := rowMeasures.foldl (fun acc r => acc + r.h) (0 : Rat)
  let selfW := c.horiz.clampVal totalW
  let selfH := c.vert.clampVal totalH
  let startY := Align.offset vAlign selfH totalH
  let rec placeAll (curY : Rat) : List PlaceResult → List PlacedChild
    | [] => []
    | r :: rs => placeFlowRow hArr vAlign selfW r.h curY r.children ++ placeAll (curY + r.h) rs
  { w := selfW, h := selfH, contentW := selfW, contentH := selfH,
    children := placeAll startY rowMeasures }

/-- **`FlowLayout` Constraint Adherence**: output `(w, h)` always satisfies valid parent `c`. -/
theorem ideal_flow_respects_constraints (hArr : Arrange) (vAlign : Align)
    (maxItems maxLines : Nat) (items : List IdealItem)
    (c : IdealConstraints) (hc : c.valid) :
    let res := measureFlow hArr vAlign maxItems maxLines items c
    c.horiz.lo ≤ res.w ∧ (∀ mx, c.horiz.hi = some mx → res.w ≤ mx) ∧
    c.vert.lo ≤ res.h ∧ (∀ my, c.vert.hi = some my → res.h ≤ my) := by
  dsimp only [measureFlow]
  exact ⟨(axisBounds_clampVal_in_bounds c.horiz _ hc.1).1,
         fun mx hm => axisBounds_clampVal_le_hi c.horiz _ mx hc.1 hm,
         (axisBounds_clampVal_in_bounds c.vert _ hc.2).1,
         fun my hm => axisBounds_clampVal_le_hi c.vert _ my hc.2 hm⟩

private theorem segmentFlowLoop_gone_transparent (maxW maxH : Option Rat) (gap : Rat)
    (maxItems maxLines : Nat) (items : List IdealItem) :
    ∀ rows curRow curW curRowMaxH curTotalH overflow,
      segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH overflow
        (items.filter fun it => !it.vis.isGone) =
      segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH overflow
        items := by
  induction items with
  | nil => intros; rfl
  | cons x xs ih =>
    intro rows curRow curW curRowMaxH curTotalH overflow
    by_cases hg : x.vis.isGone = true
    · simp [List.filter, hg, segmentFlowLoop, ih]
    · have hgf : x.vis.isGone = false := by
        cases h : x.vis.isGone <;> simp_all
      simp only [List.filter_cons, hgf, Bool.not_false, ↓reduceIte]
      simp only [segmentFlowLoop, hgf, Bool.false_eq_true, ↓reduceIte, ih]

/-- **`FlowLayout` `GONE` Transparency**: stripping `GONE` items leaves `measureFlow` identical. -/
theorem ideal_flow_gone_transparent (hArr : Arrange) (vAlign : Align)
    (maxItems maxLines : Nat) (items : List IdealItem) (c : IdealConstraints) :
    measureFlow hArr vAlign maxItems maxLines (items.filter fun it => !it.vis.isGone) c =
      measureFlow hArr vAlign maxItems maxLines items c := by
  simp only [measureFlow, segmentFlow, segmentFlowLoop_gone_transparent]

private theorem segmentFlowLoop_row_count_le (maxW maxH : Option Rat) (gap : Rat)
    (maxItems maxLines : Nat) (items : List IdealItem) :
    ∀ rows curRow curW curRowMaxH curTotalH overflow,
      (curRow.isEmpty = true → rows = []) →
      rows.length + (if curRow.isEmpty then 0 else 1) ≤ maxLines →
      ((segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH
          overflow items).filter fun r => !r.isEmpty).length ≤ maxLines := by
  induction items with
  | nil =>
    intro rows curRow curW curRowMaxH curTotalH overflow _ hle
    simp only [segmentFlowLoop, List.filter_append, List.length_append]
    have hrows : (rows.filter fun r => !r.isEmpty).length ≤ rows.length :=
      List.length_filter_le _ _
    cases curRow with
    | nil =>
      simp only [List.isEmpty_nil, ↓reduceIte, Nat.add_zero] at hle
      simp [List.filter]
      omega
    | cons _ _ =>
      simp only [List.isEmpty_cons, Bool.false_eq_true, ↓reduceIte] at hle
      simp [List.filter]
      omega
  | cons x xs ih =>
    intro rows curRow curW curRowMaxH curTotalH overflow hemp hle
    simp only [segmentFlowLoop]
    by_cases hg : x.vis.isGone = true
    · simp only [hg, ↓reduceIte]; exact ih _ _ _ _ _ _ hemp hle
    · simp only [hg, Bool.false_eq_true, ↓reduceIte]
      by_cases hov : overflow = true
      · simp only [hov, ↓reduceIte]; exact ih _ _ _ _ _ _ hemp hle
      · simp only [hov, Bool.false_eq_true, ↓reduceIte]
        split
        · split
          · exact ih _ _ _ _ _ _ hemp hle
          · rename_i hNotOver
            have hlt : rows.length + 1 < maxLines := by
              simp only [Bool.or_eq_true, decide_eq_true_eq, not_or] at hNotOver
              omega
            apply ih
            · intro h; exact Bool.noConfusion h
            · simp only [List.length_append, List.length_singleton, List.isEmpty_cons,
                Bool.false_eq_true, ↓reduceIte]
              omega
        · split
          · exact ih _ _ _ _ _ _ hemp hle
          · rename_i hEmptyOver
            apply ih
            · intro h
              cases curRow <;> exact Bool.noConfusion h
            · cases curRow with
              | nil =>
                have hrowsNil : rows = [] := hemp rfl
                subst hrowsNil
                simp only [List.isEmpty_nil, Bool.true_and, Bool.or_eq_true, beq_iff_eq,
                  not_or] at hEmptyOver
                simp only [List.length_nil, List.nil_append, List.isEmpty_cons,
                  Bool.false_eq_true, ↓reduceIte]
                omega
              | cons _ _ =>
                simp only [List.isEmpty_cons, Bool.false_eq_true, ↓reduceIte] at hle ⊢
                exact hle

/-- **`FlowLayout` `maxLines` Bound**: `segmentFlow` never emits more than `maxLines` rows. -/
theorem ideal_flow_respects_maxLines (maxW maxH : Option Rat) (hArr : Arrange)
    (maxItems maxLines : Nat) (items : List IdealItem) :
    (segmentFlow maxW maxH hArr maxItems maxLines items).length ≤ maxLines := by
  unfold segmentFlow
  exact segmentFlowLoop_row_count_le maxW maxH hArr.measureSpacing maxItems maxLines items
    [] [] 0 0 0 false (fun _ => rfl) (by simp)

/-- Safe normalized state index for `StateLayout` (falls back to `0` on out-of-bounds index,
    matching `StateLayout.normalizeLayoutIndex` and preventing OOB crash D40/D45). -/
def selectStateIndex (count : Nat) (rawIdx : Int) : Option Nat :=
  if count == 0 then none
  else if rawIdx < 0 || rawIdx ≥ (count : Int) then some 0
  else some rawIdx.toNat

/-- **`StateLayout` Index Safety**: any returned index is strictly in-bounds (`k < count`). -/
theorem ideal_state_index_in_bounds (count : Nat) (rawIdx : Int) (k : Nat)
    (hk : selectStateIndex count rawIdx = some k) : k < count := by
  unfold selectStateIndex at hk
  by_cases hz : count = 0
  · simp [hz] at hk
  · have hne : (count == 0) = false := by simp [hz]
    simp only [hne, Bool.false_eq_true, ↓reduceIte] at hk
    split at hk
    · simp only [Option.some.injEq] at hk
      subst hk
      omega
    · rename_i hIn
      simp only [Option.some.injEq] at hk
      subst hk
      simp only [Bool.or_eq_true, decide_eq_true_eq, not_or] at hIn
      omega

/-- Clean topmost-visible-interactive z-order hit-test (fixes D33 & M1.5). -/
def zOrderHitTest (children : List PlacedChild) (px py : Rat) : Option Nat :=
  let rec insertZ (x : PlacedChild) : List PlacedChild → List PlacedChild
    | [] => [x]
    | y :: ys => if decide (x.zIndex ≤ y.zIndex) then x :: y :: ys else y :: insertZ x ys
  let rec sortZ : List PlacedChild → List PlacedChild
    | [] => []
    | x :: xs => insertZ x (sortZ xs)
  let painted := sortZ (children.filter fun c => c.vis == .visible)
  (painted.reverse.find? fun c => c.interactive && c.rect.contains px py).map PlacedChild.id

/-! ============================================================================
    SECTION 5: Strict Layout-vs-Render Split & Pure Functional Animation Tracks
    ============================================================================ -/

/-- Pure layout snapshot owned EXCLUSIVELY by Measure/Layout (NEVER overwritten by animation!).
    `GONE` has `box? = none` — eliminating garbage `GONE` coordinates and all 4 `isGone` guards! -/
structure LayoutSnapshot where
  box? : Option Rect
  vis : Visibility
deriving Repr, DecidableEq, Inhabited

/-- Abstract easing curve interface: universal theorems hold for EVERY curve with `e 0 = 0 ∧ e 1 = 1`
    (including `CUBIC_OVERSHOOT`, `EASE_OUT_ELASTIC`, `EASE_OUT_BOUNCE`, `CUBIC_CUSTOM`). -/
structure EasingFn where
  eval : Rat → Rat
  atZero : eval 0 = 0
  atOne : eval 1 = 1

def linearEasing : EasingFn :=
  { eval := fun x => x, atZero := rfl, atOne := rfl }

/-- Pure stateless 5-field interpolation track (replaces 19-field imperative `SpecAnimMeasure`
    AND eliminates `RootAnimateMeasure` as a separate 3-clock subclass!). -/
structure Track (α : Type) where
  start : α
  target : α
  startTime : Rat
  duration : Rat
  easing : EasingFn

def Track.progress {α : Type} (t : Track α) (now : Rat) : Rat :=
  let d := max 0 t.duration
  let el := now - t.startTime
  if d ≤ 0 then (if el < 0 then 0 else 1)
  else if el ≤ 0 then 0
  else if d ≤ el then 1
  else t.easing.eval (el / d)

def Track.isDone {α : Type} (t : Track α) (now : Rat) : Bool :=
  decide (max 0 t.duration ≤ now - t.startTime)

def Track.eval {α : Type} (lerp : α → α → Rat → α) (t : Track α) (now : Rat) : α :=
  lerp t.start t.target (t.progress now)

/-- Pure C0-continuous retargeting in 4 lines! -/
def Track.retarget {α : Type} (lerp : α → α → Rat → α) (t : Track α)
    (newTarget : α) (now : Rat) : Track α :=
  { t with start := t.eval lerp now, target := newTarget, startTime := now }

def rectLerp (a b : Rect) (p : Rat) : Rect :=
  ⟨a.x * (1 - p) + b.x * p, a.y * (1 - p) + b.y * p,
   a.w * (1 - p) + b.w * p, a.h * (1 - p) + b.h * p⟩

theorem rectLerp_zero (a b : Rect) : rectLerp a b 0 = a := by
  cases a; cases b; unfold rectLerp; simp; grind

theorem rectLerp_one (a b : Rect) : rectLerp a b 1 = b := by
  cases a; cases b; unfold rectLerp; simp; grind

/-- **Universal Track $C^0$ Continuity (Fixes D42 for ANY easing curve!)**:
    For ANY `Track`, ANY positive duration, and ANY easing curve, retargeting mid-flight at
    `now` produces ZERO discontinuity at `now`! -/
theorem ideal_track_c0_continuous {α : Type} (lerp : α → α → Rat → α)
    (hZero : ∀ a b, lerp a b 0 = a) (t : Track α) (newTarget : α) (now : Rat)
    (hDur : 0 < t.duration) :
    (t.retarget lerp newTarget now).eval lerp now = t.eval lerp now := by
  have hp0 : (t.retarget lerp newTarget now).progress now = 0 := by
    unfold Track.progress Track.retarget
    have hd : max 0 t.duration = t.duration := by grind
    have hnotle : ¬ (t.duration ≤ 0) := by grind
    have h0 : now - now = 0 := by grind
    simp [hd, hnotle, h0]
  conv => lhs; unfold Track.eval
  rw [hp0, hZero]
  rfl

/-- **Universal Track Elapsed-Time Completion (Fixes D43 for ALL overshoot/elastic curves!)**:
    Even if `t.easing.eval x > 1` mid-flight, `t.isDone now = false` whenever
    `now - startTime < duration`! -/
theorem ideal_track_not_premature {α : Type} (t : Track α) (now : Rat)
    (hlt : now - t.startTime < t.duration) :
    t.isDone now = false := by
  unfold Track.isDone
  have h : ¬ (max 0 t.duration ≤ now - t.startTime) := by grind
  simp [h]

/-- **Universal Track Exact Snap at Completion (Fixes D50!)**:
    Once `now - startTime ≥ max 0 duration`, `t.eval = t.target` and `t.isDone = true`! -/
theorem ideal_track_snaps_to_target {α : Type} (lerp : α → α → Rat → α)
    (hOne : ∀ a b, lerp a b 1 = b) (t : Track α) (now : Rat)
    (hDone : max 0 t.duration ≤ now - t.startTime) :
    t.isDone now = true ∧ t.eval lerp now = t.target := by
  refine ⟨by unfold Track.isDone; simp [hDone], ?_⟩
  unfold Track.eval Track.progress
  by_cases hd : max 0 t.duration ≤ 0
  · have hnn : ¬ (now - t.startTime < 0) := by grind
    simp [hd, hnn, hOne]
  · have hpos : ¬ (now - t.startTime ≤ 0) := by grind
    simp [hd, hpos, hDone, hOne]

/-- Pure orthogonal visibility/opacity track with explicit `(startAlpha, targetAlpha, frozenDelay)`:
    - Gives **$C^0$-continuous opacity reversals** (`0.8 → 0.8`, never `0.8 → 0.0`!).
    - Zero ghost flashes on `INVISIBLE ↔ GONE`.
    - Frozen `delay` makes Bug S2 structurally impossible! -/
inductive PresenceTrack where
  | steady (vis : Visibility)
  | fading (startAlpha targetAlpha startTime delay duration : Rat)
      (easing : EasingFn) (targetVis : Visibility)

def visTargetAlpha : Visibility → Rat
  | .visible => 1
  | .invisible | .gone => 0

def PresenceTrack.alpha (pt : PresenceTrack) (now : Rat) : Rat :=
  match pt with
  | .steady v => visTargetAlpha v
  | .fading sA tA sT delay dur eas _ =>
    let d := max 0 delay
    let el := now - sT
    if el ≤ d then clamp 0 1 sA
    else
      let tr : Track Rat := ⟨sA, tA, sT + d, dur, eas⟩
      clamp 0 1 (tr.eval (fun a b p => a * (1 - p) + b * p) now)

def PresenceTrack.retarget (pt : PresenceTrack) (newVis : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat) : PresenceTrack :=
  let curA := pt.alpha now
  let tgtA := visTargetAlpha newVis
  if curA == tgtA then .steady newVis
  else .fading curA tgtA now (max 0 delay) (max 0 duration) eas newVis

theorem ideal_presence_alpha_in_unit_interval (pt : PresenceTrack) (now : Rat) :
    0 ≤ pt.alpha now ∧ pt.alpha now ≤ 1 := by
  cases pt with
  | steady v => cases v <;> simp [PresenceTrack.alpha, visTargetAlpha] <;> decide
  | fading sA tA sT delay dur eas tv =>
    unfold PresenceTrack.alpha
    dsimp only
    split <;> exact ⟨clamp_ge_lo (by decide), clamp_le_hi 0 1 _⟩

/-- **Universal $C^0$ Opacity Continuity on Mid-Flight Visibility Reversal**:
    Interrupting an exit fade at ANY alpha (e.g., `0.8`) back to `VISIBLE` preserves exact
    `alpha = 0.8` at `now` (zero teleport to `0.0`!). -/
theorem ideal_presence_retarget_c0_continuous (pt : PresenceTrack) (newVis : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat) :
    (pt.retarget newVis delay duration eas now).alpha now = pt.alpha now := by
  have hunit := ideal_presence_alpha_in_unit_interval pt now
  by_cases heq : (pt.alpha now == visTargetAlpha newVis) = true
  · have hret : pt.retarget newVis delay duration eas now = .steady newVis := by
      unfold PresenceTrack.retarget; simp [heq]
    rw [hret]
    unfold PresenceTrack.alpha
    exact (beq_iff_eq.mp heq).symm
  · have hret : pt.retarget newVis delay duration eas now =
        .fading (pt.alpha now) (visTargetAlpha newVis) now (max 0 delay) (max 0 duration) eas newVis := by
      unfold PresenceTrack.retarget; simp [heq]
    rw [hret]
    generalize pt.alpha now = x at hunit ⊢
    unfold PresenceTrack.alpha
    dsimp only
    have hle : now - now ≤ max 0 (max 0 delay) := by grind
    simp only [hle, ↓reduceIte]
    have hlo : 0 ≤ x := hunit.1
    have hhi : x ≤ 1 := hunit.2
    unfold clamp
    have hm1 : max 0 x = x := by grind
    rw [hm1]
    grind

/-- **Hidden-to-Hidden Silence (Fixes D49 by Construction)**:
    Transitioning `GONE ↔ INVISIBLE` ALWAYS returns `.steady` with `alpha = 0`! -/
theorem ideal_presence_hidden_to_hidden_silent (v1 v2 : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat)
    (h1 : v1 ≠ .visible) (h2 : v2 ≠ .visible) :
    let pt := (PresenceTrack.steady v1).retarget v2 delay duration eas now
    pt.alpha now = 0 ∧ (match pt with | .steady v => v = v2 | .fading .. => False) := by
  have ha1 : visTargetAlpha v1 = 0 := by cases v1 <;> simp [visTargetAlpha] at h1 ⊢
  have ha2 : visTargetAlpha v2 = 0 := by cases v2 <;> simp [visTargetAlpha] at h2 ⊢
  dsimp only
  unfold PresenceTrack.retarget PresenceTrack.alpha
  simp [ha1, ha2]

/-- Whether a `PresenceTrack` is currently inside its frozen delay window (`0 < delay ∧ now - sT < delay`). -/
def PresenceTrack.inFrozenDelay (pt : PresenceTrack) (now : Rat) : Bool :=
  match pt with
  | .steady _ => false
  | .fading _ _ sT delay _ _ _ =>
    let d := max 0 delay
    decide (0 < d ∧ now - sT < d)

/-- Raw eased `[0, 1]` progress of a `PresenceTrack` (`0` during frozen delay, `1` when steady/done). -/
def PresenceTrack.progress (pt : PresenceTrack) (now : Rat) : Rat :=
  match pt with
  | .steady _ => 1
  | .fading sA tA sT delay dur eas _ =>
    let d := max 0 delay
    if 0 < d ∧ now - sT < d then 0
    else (Track.mk sA tA (sT + d) dur eas).progress now

/-- Whether a `PresenceTrack` has completed by elapsed time (`max 0 delay + max 0 dur ≤ now - sT`). -/
def PresenceTrack.isDone (pt : PresenceTrack) (now : Rat) : Bool :=
  match pt with
  | .steady _ => true
  | .fading _ _ sT delay dur _ _ =>
    decide (max 0 delay + max 0 dur ≤ now - sT)

/-- **Universal Frozen-Delay Law (`AFTER` Sequencing)**:
    During any positive frozen delay (`0 < delay ∧ now - sT < delay`), `inFrozenDelay = true`,
    `progress = 0`, and `alpha` stays clamped at `startAlpha`. -/
theorem ideal_presence_frozen_delay_holds_start
    (sA tA sT delay dur now : Rat) (eas : EasingFn) (tv : Visibility)
    (hDelay : 0 < delay) (hBefore : now - sT < delay) :
    let pt := PresenceTrack.fading sA tA sT delay dur eas tv
    pt.inFrozenDelay now = true ∧ pt.progress now = 0 ∧ pt.alpha now = clamp 0 1 sA := by
  dsimp only
  have hm : max 0 delay = delay := by grind
  have hle : now - sT ≤ delay := by grind
  refine ⟨?_, ?_, ?_⟩
  · unfold PresenceTrack.inFrozenDelay; simp [hm, hDelay, hBefore]
  · unfold PresenceTrack.progress; simp [hm, hDelay, hBefore]
  · unfold PresenceTrack.alpha; simp [hm, hle]

/-- **Universal Linear-Easing Midpoint Law**:
    At `tMid = sT + delay + dur / 2` (for `0 ≤ delay`, `0 < dur`), the track has left its frozen
    delay, `progress = 1 / 2`, and `alpha = clamp 0 1 ((sA + tA) / 2)`. -/
theorem ideal_presence_linear_midpoint
    (sA tA sT delay dur : Rat) (tv : Visibility)
    (hDelay : 0 ≤ delay) (hDur : 0 < dur) :
    let pt := PresenceTrack.fading sA tA sT delay dur linearEasing tv
    let tMid := sT + delay + dur / 2
    pt.inFrozenDelay tMid = false ∧
    pt.progress tMid = 1 / 2 ∧
    pt.alpha tMid = clamp 0 1 ((sA + tA) / 2) := by
  dsimp only
  have hmd : max 0 delay = delay := by grind
  have hmdur : max 0 dur = dur := by grind
  have hNotLt : ¬ (sT + delay + dur / 2 - sT < delay) := by grind
  have hNotLeD : ¬ (sT + delay + dur / 2 - sT ≤ delay) := by grind
  have hNotLe0 : ¬ (sT + delay + dur / 2 - (sT + delay) ≤ 0) := by grind
  have hNotLeDur : ¬ (dur ≤ 0) := by grind
  have hNotDone : ¬ (dur ≤ sT + delay + dur / 2 - (sT + delay)) := by grind
  have hDiv : (sT + delay + dur / 2 - (sT + delay)) / dur = 1 / 2 := by
    have hne : dur ≠ 0 := by grind
    have hnum : sT + delay + dur / 2 - (sT + delay) = dur / 2 := by grind
    rw [hnum]; grind
  refine ⟨?_, ?_, ?_⟩
  · unfold PresenceTrack.inFrozenDelay; simp [hmd, hNotLt]
  · unfold PresenceTrack.progress Track.progress linearEasing
    simp [hmd, hmdur, hNotLt, hNotLe0, hNotLeDur, hNotDone, hDiv]
  · unfold PresenceTrack.alpha Track.eval Track.progress linearEasing
    simp only [hmd, hmdur, hNotLeD, hNotLe0, hNotLeDur, hNotDone, hDiv, ↓reduceIte]
    have hAvg : sA * (1 - 1 / 2) + tA * (1 / 2) = (sA + tA) / 2 := by grind
    rw [hAvg]

/-- **Universal Presence Completion Snap Law**:
    At `tDone = sT + delay + dur` (for `0 ≤ delay`, `0 < dur`, ANY easing curve), `isDone = true`
    and `alpha = clamp 0 1 tA`. -/
theorem ideal_presence_done_at_end
    (sA tA sT delay dur : Rat) (eas : EasingFn) (tv : Visibility)
    (hDelay : 0 ≤ delay) (hDur : 0 < dur) :
    let pt := PresenceTrack.fading sA tA sT delay dur eas tv
    let tDone := sT + delay + dur
    pt.isDone tDone = true ∧ pt.alpha tDone = clamp 0 1 tA := by
  dsimp only
  have hmd : max 0 delay = delay := by grind
  have hmdur : max 0 dur = dur := by grind
  have hDone : delay + dur ≤ sT + delay + dur - sT := by grind
  have hNotLeD : ¬ (sT + delay + dur - sT ≤ delay) := by grind
  have hNotLe0 : ¬ (sT + delay + dur - (sT + delay) ≤ 0) := by grind
  have hNotLeDur : ¬ (dur ≤ 0) := by grind
  have hLeDur : dur ≤ sT + delay + dur - (sT + delay) := by grind
  refine ⟨by unfold PresenceTrack.isDone; simp [hmd, hmdur, hDone], ?_⟩
  unfold PresenceTrack.alpha Track.eval Track.progress
  simp only [hmd, hmdur, hNotLeD, hNotLe0, hNotLeDur, hLeDur, ↓reduceIte]
  have hOne : sA * (1 - 1) + tA * 1 = tA := by grind
  rw [hOne]

/-- Component state with DUAL-BOX Layout-vs-Presented separation:
    - `layout` is owned exclusively by Measure/Layout (immune to animations!).
    - `geomAnim`, `presence`, and `exitBox?` drive the pre-paint Animation Tick `presented(now)`,
      which publishes live `ComponentValue` (`POS_X/Y`, `POS_ROOT_X/Y`, `WIDTH/HEIGHT`),
      decorator sizes, and hit-testing WITHOUT ever writing back into `layout`!
    - `firstLayout` marks freshly inflated components that have not yet been laid out
      (matches Java `Component.mFirstLayout`). -/
structure IdealComponent where
  layout : LayoutSnapshot
  geomAnim : Option (Track Rect) := none
  presence : PresenceTrack := .steady .visible
  exitBox? : Option Rect := none
  firstLayout : Bool := false

/-- Freshly inflated component before its first layout pass (matches Java `Component`:
    `mFirstLayout = true`, `mLayout = (0, 0, 0, 0)`, `mLayoutVisibility = VISIBLE`). -/
def IdealComponent.uninitialized : IdealComponent :=
  { layout := ⟨some ⟨0, 0, 0, 0⟩, .visible⟩,
    geomAnim := none,
    presence := .steady .visible,
    exitBox? := none,
    firstLayout := true }

/-- Evaluate the live presented rectangle at timestamp `now` during the pre-paint Animation Tick. -/
def IdealComponent.presentedBox (c : IdealComponent) (now : Rat) : Option Rect :=
  match c.geomAnim with
  | some tr => some (tr.eval rectLerp now)
  | none =>
    match c.layout.box? with
    | some b => some b
    | none => if c.presence.alpha now > 0 then c.exitBox? else none

/-- Cross-state transition origin handoff (matches `Component.seedCompositionalTransitionOrigin`
    called by `StateLayout.measure` when switching from an active state component `source` to a
    distinct counterpart `target` in the newly selected state):
    - If `source.firstLayout = true`, `source` has never been laid out, so `target` is NOT seeded
      (prevents flying in from uninitialized `(0, 0, 0, 0)` on initial startup).
    - Otherwise, copies `source`'s live presented bounds at `now` (and `source.layout.vis`) into
      `target.layout`, clears any stale `target.geomAnim`, and clears `target.firstLayout`. -/
def IdealComponent.seedTransitionOrigin (target source : IdealComponent) (now : Rat) :
    IdealComponent :=
  if source.firstLayout then target
  else
    let srcBox? : Option Rect :=
      match source.geomAnim with
      | some tr => some (tr.eval rectLerp now)
      | none => source.layout.box?
    { layout := ⟨srcBox?, source.layout.vis⟩,
      geomAnim := none,
      presence := .steady source.layout.vis,
      exitBox? := none,
      firstLayout := false }

/-- Updating layout on a component NEVER overwrites an active `presence` fade when target
    visibility is unchanged (Bug S1 is structurally impossible!), and NEVER touches `presence`
    when only geometry changes (Bug S2 is structurally impossible!). On the component's first
    layout (`firstLayout = true`), it snaps directly to `next` without animating from `(0, 0)`. -/
def IdealComponent.applyLayout (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) : IdealComponent :=
  if c.firstLayout || !animEnabled then
    { layout := next, geomAnim := none, presence := .steady next.vis,
      exitBox? := none, firstLayout := false }
  else
    let curPresented := c.presentedBox now
    let nextGeom : Option (Track Rect) :=
      match c.layout.box?, next.box? with
      | some oldB, some newB =>
        if oldB == newB then c.geomAnim
        else
          match c.geomAnim with
          | some tr => some (tr.retarget rectLerp newB now)
          | none => some ⟨oldB, newB, now, max 0 dur, eas⟩
      | _, _ => none
    let nextPres : PresenceTrack :=
      if c.layout.vis == next.vis then c.presence
      else c.presence.retarget next.vis 0 visDur eas now
    let nextExitBox : Option Rect :=
      match next.box? with
      | some _ => none
      | none => curPresented
    { layout := next, geomAnim := nextGeom, presence := nextPres,
      exitBox? := nextExitBox, firstLayout := false }

/-- **Structural Immunity Theorem (Fixes D46a, D47c, D50, D53, S1, S2 in One Stroke!)**:
    1. `applyLayout` ALWAYS records exact `next` in `layout` (never corrupted by animation!).
    2. Disabling animation ALWAYS clears `geomAnim` and snaps `presence` to `.steady next.vis`.
    3. Re-running layout mid-exit (`c.firstLayout = false`, `c.layout.vis = next.vis = .gone`)
       ALWAYS preserves `c.presence`! -/
theorem ideal_component_layout_render_separation (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    (c.applyLayout next animEnabled dur visDur eas now).layout = next ∧
    (animEnabled = false →
      (c.applyLayout next false dur visDur eas now).geomAnim = none) ∧
    (c.firstLayout = false → animEnabled = true → c.layout.vis = next.vis →
      (c.applyLayout next true dur visDur eas now).presence = c.presence) := by
  refine ⟨?_, ?_, ?_⟩
  · unfold IdealComponent.applyLayout; split <;> rfl
  · intro _; unfold IdealComponent.applyLayout; simp
  · intro hfl _ hvis; unfold IdealComponent.applyLayout; simp [hfl, hvis]

/-- **First Cross-State Handoff Theorem (Anti-(0,0)-Origin Regression Law)**:
    When `StateLayout` transitions for the first time from a previously laid-out component `prev`
    (with visible box `b0`) to a freshly inflated `IdealComponent.uninitialized` counterpart in
    the target state (whose raw uninitialized `layout` is `(0, 0, 0, 0)`), seeding via
    `seedTransitionOrigin` followed by `applyLayout` to `b1` guarantees:
    1. Authoritative layout is immediately `b1`.
    2. Presented box at `now` is `some b0` — NEVER `(0, 0, 0, 0)`!
    3. Presented box at `now + dur` snaps cleanly to `some b1`. -/
theorem ideal_first_state_handoff_starts_at_previous_box
    (prev : IdealComponent) (b0 b1 : Rect) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : prev.firstLayout = false)
    (hIdle : prev.geomAnim = none)
    (hPrevBox : prev.layout = ⟨some b0, .visible⟩)
    (hDur : 0 < dur) :
    let seeded := IdealComponent.uninitialized.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b1, .visible⟩ true dur visDur eas now
    after.layout = ⟨some b1, .visible⟩ ∧
    after.presentedBox now = some b0 ∧
    after.presentedBox (now + dur) = some b1 := by
  dsimp only
  have hSeed : IdealComponent.uninitialized.seedTransitionOrigin prev now =
      { layout := ⟨some b0, .visible⟩, geomAnim := none, presence := .steady .visible,
        exitBox? := none, firstLayout := false } := by
    unfold IdealComponent.seedTransitionOrigin
    simp [hLaidOut, hIdle, hPrevBox]
  rw [hSeed]
  by_cases hEq : b0 = b1
  · subst hEq
    unfold IdealComponent.applyLayout IdealComponent.presentedBox
    simp
  · have hBeq : (b0 == b1) = false := beq_false_of_ne hEq
    have hAfter :
        ({ layout := ⟨some b0, .visible⟩, geomAnim := none, presence := .steady .visible,
           exitBox? := none, firstLayout := false } : IdealComponent).applyLayout
          ⟨some b1, .visible⟩ true dur visDur eas now =
        { layout := ⟨some b1, .visible⟩,
          geomAnim := some ⟨b0, b1, now, max 0 dur, eas⟩,
          presence := .steady .visible,
          exitBox? := none,
          firstLayout := false } := by
      unfold IdealComponent.applyLayout
      simp [hBeq]
    rw [hAfter]
    refine ⟨rfl, ?_, ?_⟩
    · unfold IdealComponent.presentedBox Track.eval Track.progress
      have hmax : max 0 (max 0 dur) = dur := by grind
      have hnotle : ¬ (dur ≤ 0) := by grind
      have hsub : now - now = 0 := by grind
      simp [hmax, hnotle, hsub, rectLerp_zero]
    · unfold IdealComponent.presentedBox Track.eval Track.progress
      have hmax : max 0 (max 0 dur) = dur := by grind
      have hnotle : ¬ (dur ≤ 0) := by grind
      have hsub : now + dur - now = dur := by grind
      simp [hmax, hnotle, hsub, rectLerp_one]

/-- **Universal Mid-Flight Cross-State $C^0$ Continuity Theorem**:
    When `StateLayout` switches mid-flight from an animating component `prev` (on ANY track `tr`
    and ANY easing curve) to ANY counterpart `target` (whether freshly uninitialized OR carrying
    a stale `geomAnim` from an earlier visit), `seedTransitionOrigin` followed by `applyLayout`
    produces ZERO visual discontinuity at `now` (`presentedBox now = prev.presentedBox now`)! -/
theorem ideal_mid_flight_state_handoff_c0_continuous
    (target prev : IdealComponent) (tr : Track Rect) (b2 : Rect)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : prev.firstLayout = false)
    (hAnim : prev.geomAnim = some tr)
    (hDur : 0 < dur) :
    let seeded := target.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b2, .visible⟩ true dur visDur eas now
    after.presentedBox now = prev.presentedBox now ∧
    after.layout = ⟨some b2, .visible⟩ := by
  dsimp only
  have hPrevPres : prev.presentedBox now = some (tr.eval rectLerp now) := by
    unfold IdealComponent.presentedBox; simp [hAnim]
  rw [hPrevPres]
  have hSeed : target.seedTransitionOrigin prev now =
      { layout := ⟨some (tr.eval rectLerp now), prev.layout.vis⟩,
        geomAnim := none, presence := .steady prev.layout.vis,
        exitBox? := none, firstLayout := false } := by
    unfold IdealComponent.seedTransitionOrigin
    simp [hLaidOut, hAnim]
  rw [hSeed]
  generalize tr.eval rectLerp now = curB
  by_cases hEq : curB = b2
  · subst hEq
    unfold IdealComponent.applyLayout IdealComponent.presentedBox
    simp
  · have hBeq : (curB == b2) = false := beq_false_of_ne hEq
    refine ⟨?_, by unfold IdealComponent.applyLayout; simp⟩
    unfold IdealComponent.applyLayout
    simp only [Bool.false_or, Bool.not_true, Bool.false_eq_true, ↓reduceIte, hBeq]
    unfold IdealComponent.presentedBox Track.eval Track.progress
    have hmax : max 0 (max 0 dur) = dur := by grind
    have hnotle : ¬ (dur ≤ 0) := by grind
    have hsub : now - now = 0 := by grind
    simp [hmax, hnotle, hsub, rectLerp_zero]

/-- **Unlaid-Out Source Guard Theorem**:
    If the previous state's component was never laid out (`prev.firstLayout = true`),
    `seedTransitionOrigin` refuses to seed from its uninitialized `(0, 0, 0, 0)` bounds, so
    `target.applyLayout` snaps directly to `b1` with `geomAnim = none`. -/
theorem ideal_unlaid_out_source_never_flies_from_zero
    (prev : IdealComponent) (b1 : Rect) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hUnlaidOut : prev.firstLayout = true) :
    let seeded := IdealComponent.uninitialized.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b1, .visible⟩ true dur visDur eas now
    after.geomAnim = none ∧ after.presentedBox now = some b1 ∧ after.firstLayout = false := by
  dsimp only
  unfold IdealComponent.seedTransitionOrigin IdealComponent.uninitialized
    IdealComponent.applyLayout IdealComponent.presentedBox
  simp [hUnlaidOut]

/-- Live `ComponentValue` snapshot published during the pre-paint Animation Tick
    (equivalent to `CoreDocument.paint` running `animatingBounds` before `PAINT`). -/
structure PublishedValues where
  posX : Rat
  posY : Rat
  posRootX : Rat
  posRootY : Rat
  width : Rat
  height : Rat
  alpha : Rat
deriving Repr, DecidableEq, Inhabited

/-- Component tree for top-down pre-paint Animation Tick & `ComponentValue` publication. -/
inductive IdealTree where
  | node (id : Nat) (comp : IdealComponent) (children : List IdealTree)

mutual
/-- Top-down pre-paint Animation Tick:
    - Evaluates `presentedBox now` for every component.
    - Accumulates `presentedRootX/Y` top-down so **non-animating descendants of an animating
      ancestor** STILL publish live `POS_ROOT_X` / `POS_ROOT_Y` (fixing v5's stale-descendant bug!).
    - Pure read-only observation of `IdealTree`: NEVER mutates any component's `layout`! -/
def tickTree (parentRootX parentRootY now : Rat) : IdealTree → List (Nat × PublishedValues)
  | .node id comp children =>
    match comp.presentedBox now with
    | none => []
    | some b =>
      let rx := parentRootX + b.x
      let ry := parentRootY + b.y
      let pub : PublishedValues :=
        { posX := b.x, posY := b.y, posRootX := rx, posRootY := ry,
          width := b.w, height := b.h, alpha := comp.presence.alpha now }
      (id, pub) :: tickTreeList rx ry now children

def tickTreeList (parentRootX parentRootY now : Rat) : List IdealTree → List (Nat × PublishedValues)
  | [] => []
  | t :: ts => tickTree parentRootX parentRootY now t ++ tickTreeList parentRootX parentRootY now ts
end

/-- **Live Ancestor-to-Descendant `POS_ROOT` Propagation Law**:
    When parent `P` animates from `x = 0` to `x = 100` (at midpoint `now = 50`, `P.presented.x = 50`),
    a **non-animating** child `C` at local `x = 10` publishes live `posRootX = 60` while `P.layout`
    stays untouched at its authoritative target `x = 100`! -/
theorem ideal_tick_propagates_ancestor_motion_to_descendant_root_pos :
    let pAnim : Track Rect := ⟨⟨0, 0, 200, 100⟩, ⟨100, 0, 200, 100⟩, 0, 100, linearEasing⟩
    let parentComp : IdealComponent :=
      { layout := ⟨some ⟨100, 0, 200, 100⟩, .visible⟩, geomAnim := some pAnim }
    let childComp : IdealComponent :=
      { layout := ⟨some ⟨10, 20, 40, 30⟩, .visible⟩, geomAnim := none }
    let tree := IdealTree.node 1 parentComp [IdealTree.node 2 childComp []]
    let published := tickTree 0 0 50 tree
    published = [
      (1, ⟨50, 0, 50, 0, 200, 100, 1⟩),
      (2, ⟨10, 20, 60, 20, 40, 30, 1⟩)
    ] ∧ parentComp.layout.box? = some ⟨100, 0, 200, 100⟩ := by
  decide +kernel

/-! ### Multi-Frame Tree-Recursive Layout, Unmeasured `GONE` Subtree Preservation,
        & Exit-Fade Child Rendering -/

/-- Sparse per-pass measurement table (mirrors Java `MeasurePass`): unmeasured descendants of
    `GONE` / `OVERRIDE_GONE` containers are absent (`none`). -/
abbrev MeasureMap := Nat → Option LayoutSnapshot

mutual
/-- Structural node measure on `IdealTree` used to prove total termination of tree-recursive
    layout even after `prepareListForAncestorEnter` rewrites descendant components. -/
def IdealTree.nodeWeight : IdealTree → Nat
  | .node _ _ children => 1 + IdealTree.listNodeWeight children

def IdealTree.listNodeWeight : List IdealTree → Nat
  | [] => 0
  | t :: ts => 1 + t.nodeWeight + IdealTree.listNodeWeight ts
end

mutual
/-- Resets `firstLayout := true` and clears stale `geomAnim` across a subtree when an ancestor
    transitions from `GONE` to `VISIBLE` (mirrors `Component.prepareChildrenForAncestorEnterFromGone`),
    so descendants snap cleanly to newly measured coordinates inside the ancestor's enter fade
    instead of sliding from stale coordinates captured at a previous container size. -/
def prepareSubtreeForAncestorEnter : IdealTree → IdealTree
  | .node id comp children =>
    .node id { comp with geomAnim := none, firstLayout := true }
      (prepareListForAncestorEnter children)

def prepareListForAncestorEnter : List IdealTree → List IdealTree
  | [] => []
  | t :: ts => prepareSubtreeForAncestorEnter t :: prepareListForAncestorEnter ts
end

mutual
private theorem prepareSubtreeForAncestorEnter_nodeWeight :
    ∀ t : IdealTree, (prepareSubtreeForAncestorEnter t).nodeWeight = t.nodeWeight
  | .node _ _ children => by
    simp only [prepareSubtreeForAncestorEnter, IdealTree.nodeWeight,
      prepareListForAncestorEnter_nodeWeight]

private theorem prepareListForAncestorEnter_nodeWeight :
    ∀ ts : List IdealTree,
      IdealTree.listNodeWeight (prepareListForAncestorEnter ts) = IdealTree.listNodeWeight ts
  | [] => rfl
  | t :: ts => by
    simp only [prepareListForAncestorEnter, IdealTree.listNodeWeight,
      prepareSubtreeForAncestorEnter_nodeWeight, prepareListForAncestorEnter_nodeWeight]
end

mutual
/-- Tree-recursive compositional layout pass (mirrors `LayoutManager.layout` +
    `Component.applyCompositionalLayout`):
    1. Applies `comp.applyLayout` using `mp id` (falling back to `comp.layout` if absent).
    2. If `snap.vis.isGone`, stops recursion immediately and preserves `children` UNTOUCHED —
       never fabricating `(0, 0, 0, 0, VISIBLE)` on unmeasured `FitBox` / `Collapsible` subtrees!
    3. If the node transitioned from laid-out `GONE` to non-`GONE`, resets descendants via
       `prepareListForAncestorEnter` before recursing so children snap to new bounds cleanly. -/
def applyLayoutTree (mp : MeasureMap) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) : IdealTree → IdealTree
  | .node id comp children =>
    let snap := (mp id).getD comp.layout
    let wasLayoutGone := !comp.firstLayout && comp.layout.vis.isGone
    let comp' := comp.applyLayout snap animEnabled dur visDur eas now
    if snap.vis.isGone then
      .node id comp' children
    else
      let prepped := if wasLayoutGone then prepareListForAncestorEnter children else children
      .node id comp' (applyLayoutTreeList mp animEnabled dur visDur eas now prepped)
termination_by t => t.nodeWeight
decreasing_by
  simp only [IdealTree.nodeWeight]
  split
  · rw [prepareListForAncestorEnter_nodeWeight]; omega
  · omega

def applyLayoutTreeList (mp : MeasureMap) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) : List IdealTree → List IdealTree
  | [] => []
  | t :: ts =>
    applyLayoutTree mp animEnabled dur visDur eas now t ::
      applyLayoutTreeList mp animEnabled dur visDur eas now ts
termination_by ts => IdealTree.listNodeWeight ts
decreasing_by
  · simp only [IdealTree.listNodeWeight]; omega
  · simp only [IdealTree.listNodeWeight]; omega
end

/-- Effective paint-visibility of a component at `now` (mirrors `Component.applyCompositionalLayout`
    keeping `mVisibility` visible while `mComponentAnimation.isExiting()` is active):
    a node paints (and paints its children inside its alpha layer) whenever `presence.alpha now > 0`. -/
def IdealComponent.isPaintedAt (c : IdealComponent) (now : Rat) : Bool :=
  decide (0 < c.presence.alpha now)

mutual
/-- Collects IDs of all nodes painted in `tree` at `now`. While an exiting container has
    `presence.alpha now > 0`, its children remain painted inside the fade layer! -/
def paintVisibleIds (now : Rat) : IdealTree → List Nat
  | .node id comp children =>
    if comp.isPaintedAt now then id :: paintVisibleIdsList now children
    else []

def paintVisibleIdsList (now : Rat) : List IdealTree → List Nat
  | [] => []
  | t :: ts => paintVisibleIds now t ++ paintVisibleIdsList now ts
end

/-- **Universal Unmeasured `GONE` Subtree Preservation Law**:
    For ANY container receiving a `GONE` snapshot (`mp id = some snap`, `snap.vis = .gone`),
    `applyLayoutTree` NEVER touches its `children` list:
    - Never-measured `FitBox` branches retain `firstLayout = true` (zero fly-out from `(0, 0)`).
    - Exiting branches retain their exact pre-exit child coordinates (zero collapse to `(0, 0)`). -/
theorem ideal_tree_layout_gone_preserves_unmeasured_children
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (snap : LayoutSnapshot) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hMp : mp id = some snap) (hGone : snap.vis = .gone) :
    applyLayoutTree mp animEnabled dur visDur eas now (.node id comp children) =
      .node id (comp.applyLayout snap animEnabled dur visDur eas now) children := by
  unfold applyLayoutTree
  simp [hMp, hGone, Visibility.isGone]

mutual
/-- Predicate: every node in an arbitrary-depth tree has `firstLayout = true` and `geomAnim = none`
    (e.g. an unmeasured `FitBox` branch or a subtree prepared for ancestor re-entry). -/
def IdealTree.allFirstLayout : IdealTree → Prop
  | .node _ comp children =>
    comp.firstLayout = true ∧ comp.geomAnim = none ∧ IdealTree.listAllFirstLayout children

def IdealTree.listAllFirstLayout : List IdealTree → Prop
  | [] => True
  | t :: ts => t.allFirstLayout ∧ IdealTree.listAllFirstLayout ts
end

mutual
/-- Predicate: every node in an arbitrary-depth tree has `geomAnim = none` (snapped cleanly with
    zero `(0, 0)` fly-out or stale-coordinate sliding). -/
def IdealTree.allSnapped : IdealTree → Prop
  | .node _ comp children => comp.geomAnim = none ∧ IdealTree.listAllSnapped children

def IdealTree.listAllSnapped : List IdealTree → Prop
  | [] => True
  | t :: ts => t.allSnapped ∧ IdealTree.listAllSnapped ts
end

mutual
private theorem allFirstLayout_imp_allSnapped :
    ∀ t : IdealTree, t.allFirstLayout → t.allSnapped
  | .node _ _ children, ⟨_, hGA, hCh⟩ => ⟨hGA, listAllFirstLayout_imp_listAllSnapped children hCh⟩

private theorem listAllFirstLayout_imp_listAllSnapped :
    ∀ ts : List IdealTree, IdealTree.listAllFirstLayout ts → IdealTree.listAllSnapped ts
  | [], _ => trivial
  | t :: ts, ⟨ht, hts⟩ =>
    ⟨allFirstLayout_imp_allSnapped t ht, listAllFirstLayout_imp_listAllSnapped ts hts⟩
end

mutual
private theorem prepareSubtreeForAncestorEnter_allFirstLayout :
    ∀ t : IdealTree, (prepareSubtreeForAncestorEnter t).allFirstLayout
  | .node _ _ children =>
    ⟨rfl, rfl, prepareListForAncestorEnter_allFirstLayout children⟩

private theorem prepareListForAncestorEnter_allFirstLayout :
    ∀ ts : List IdealTree, IdealTree.listAllFirstLayout (prepareListForAncestorEnter ts)
  | [] => trivial
  | t :: ts =>
    ⟨prepareSubtreeForAncestorEnter_allFirstLayout t,
     prepareListForAncestorEnter_allFirstLayout ts⟩
end

mutual
/-- **Universal Arbitrary-Depth First-Mount Snap Law**:
    For ANY tree `t` of ANY shape/depth whose nodes are uninitialized (`t.allFirstLayout`, e.g.
    a previously unmeasured `FitBox` branch preserved across earlier `GONE` passes), applying
    `applyLayoutTree` snaps EVERY node at every depth (`allSnapped`, zero `(0, 0)` fly-out!)
    under ANY `MeasureMap`, `dur`, `visDur`, and `EasingFn`. -/
theorem ideal_tree_first_layout_all_snapped
    (mp : MeasureMap) (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    ∀ t : IdealTree, t.allFirstLayout →
      (applyLayoutTree mp animEnabled dur visDur eas now t).allSnapped
  | .node id comp children, ⟨hFL, _, hCh⟩ => by
    unfold applyLayoutTree
    have hCompSnap :
        (comp.applyLayout ((mp id).getD comp.layout) animEnabled dur visDur eas now).geomAnim = none := by
      unfold IdealComponent.applyLayout; simp [hFL]
    by_cases hG : ((mp id).getD comp.layout).vis.isGone = true
    · simp only [hG, ↓reduceIte, IdealTree.allSnapped]
      exact ⟨hCompSnap, listAllFirstLayout_imp_listAllSnapped children hCh⟩
    · simp only [hG, Bool.false_eq_true, ↓reduceIte, hFL, Bool.not_true, Bool.false_and,
        IdealTree.allSnapped]
      exact ⟨hCompSnap, ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now
        children hCh⟩
termination_by t => t.nodeWeight
decreasing_by
  simp only [IdealTree.nodeWeight]; omega

theorem ideal_tree_first_layout_list_all_snapped
    (mp : MeasureMap) (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    ∀ ts : List IdealTree, IdealTree.listAllFirstLayout ts →
      IdealTree.listAllSnapped (applyLayoutTreeList mp animEnabled dur visDur eas now ts)
  | [], _ => by unfold applyLayoutTreeList IdealTree.listAllSnapped; trivial
  | t :: ts, ⟨ht, hts⟩ => by
    unfold applyLayoutTreeList IdealTree.listAllSnapped
    exact ⟨ideal_tree_first_layout_all_snapped mp animEnabled dur visDur eas now t ht,
      ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now ts hts⟩
termination_by ts => IdealTree.listNodeWeight ts
decreasing_by
  · simp only [IdealTree.listNodeWeight]; omega
  · simp only [IdealTree.listNodeWeight]; omega
end

/-- **Universal Arbitrary-Depth Ancestor `GONE → VISIBLE` Re-Entry Snap Law**:
    For ANY container `.node id comp children` (with ANY descendant tree of arbitrary depth)
    transitioning from laid-out `GONE` (`comp.firstLayout = false`, `comp.layout.vis = .gone`) to
    non-`GONE` (`mp id = some snap`, `snap.vis.isGone = false`), EVERY descendant at every depth
    snaps cleanly (`listAllSnapped`, zero sliding from stale pre-`GONE` coordinates!). -/
theorem ideal_tree_ancestor_reenter_snaps_all_descendants
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (snap : LayoutSnapshot) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : comp.firstLayout = false)
    (hWasGone : comp.layout.vis = .gone)
    (hMp : mp id = some snap)
    (hNotGone : snap.vis.isGone = false) :
    match applyLayoutTree mp animEnabled dur visDur eas now (.node id comp children) with
    | .node _ _ children' => IdealTree.listAllSnapped children' := by
  unfold applyLayoutTree
  have hWasGoneB : comp.layout.vis.isGone = true := by simp [hWasGone, Visibility.isGone]
  simp only [hMp, Option.getD_some, hNotGone, hLaidOut, hWasGoneB,
    Bool.not_false, Bool.and_self, Bool.false_eq_true, ↓reduceIte]
  exact ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now
    (prepareListForAncestorEnter children) (prepareListForAncestorEnter_allFirstLayout children)

/-- **Universal Arbitrary-Subtree Exit-Fade Lifecycle Law**:
    For ANY laid-out visible container `.node id comp children` (with ANY `children` subtree)
    transitioning to `GONE` (`mp id = some ⟨none, .gone⟩`) with `visDur > 0` and `linearEasing`:
    1. `children` is preserved untouched (zero collapse to `(0, 0)`).
    2. Mid-fade (`now + visDur / 2`): both `id` AND `paintVisibleIdsList (now + visDur / 2) children`
       remain painted inside the exit fade layer.
    3. At completion (`now + visDur`): `paintVisibleIds` returns `[]` (cleanly stops painting). -/
theorem ideal_tree_exit_fade_paints_then_hides
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (dur visDur now : Rat)
    (hLaidOut : comp.firstLayout = false)
    (hWasVis : comp.layout.vis = .visible)
    (hSteady : comp.presence = .steady .visible)
    (hMp : mp id = some ⟨none, .gone⟩)
    (hVisDur : 0 < visDur) :
    let tree' := applyLayoutTree mp true dur visDur linearEasing now (.node id comp children)
    tree' = .node id (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now) children ∧
    paintVisibleIds (now + visDur / 2) tree' = id :: paintVisibleIdsList (now + visDur / 2) children ∧
    paintVisibleIds (now + visDur) tree' = [] := by
  dsimp only
  have hTree :
      applyLayoutTree mp true dur visDur linearEasing now (.node id comp children) =
      .node id (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now) children :=
    ideal_tree_layout_gone_preserves_unmeasured_children id comp children mp ⟨none, .gone⟩
      true dur visDur linearEasing now hMp rfl
  rw [hTree]
  have hPres :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).presence =
      PresenceTrack.fading 1 0 now 0 (max 0 visDur) linearEasing .gone := by
    have h10 : ((1 : Rat) == 0) = false := by decide
    have hMax0 : max (0 : Rat) 0 = 0 := by grind
    unfold IdealComponent.applyLayout
    simp [hLaidOut, hWasVis, hSteady, PresenceTrack.retarget, PresenceTrack.alpha,
      visTargetAlpha, h10, hMax0]
  have hVisMax : max (0 : Rat) visDur = visDur := by grind
  have hNowZero : now + 0 = now := by grind
  have hMid :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).isPaintedAt
        (now + visDur / 2) = true := by
    unfold IdealComponent.isPaintedAt
    rw [hPres, hVisMax]
    have h := (ideal_presence_linear_midpoint 1 0 now 0 visDur .gone (by decide) hVisDur).2.2
    rw [hNowZero] at h
    rw [h]; unfold clamp; simp; grind
  have hDone :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).isPaintedAt
        (now + visDur) = false := by
    unfold IdealComponent.isPaintedAt
    rw [hPres, hVisMax]
    have h := (ideal_presence_done_at_end 1 0 now 0 visDur linearEasing .gone (by decide) hVisDur).2
    rw [hNowZero] at h
    rw [h]; unfold clamp; simp; grind
  refine ⟨rfl, ?_, ?_⟩
  · unfold paintVisibleIds; simp [hMid]
  · unfold paintVisibleIds; simp [hDone]

/-- **Universal Mid-Animation Relayout Stability Law** (formalizes `FlatMeasurePass` seeding
    authoritative `mLayout*` instead of animated `mX/Y/W/H`):
    If a component is animating `b0 → b1` and a redundant relayout fires mid-flight at `t2` with
    the SAME authoritative snapshot `⟨some b1, .visible⟩`, neither `geomAnim` nor `presence` is
    restarted or perturbed — `presentedBox t` is unchanged for ALL `t`! -/
theorem ideal_mid_animation_relayout_same_target_no_restart
    (b0 b1 : Rect) (dur visDur t0 t1 t2 : Rat) (eas : EasingFn) :
    let c0 := IdealComponent.uninitialized.applyLayout ⟨some b0, .visible⟩ true dur visDur eas t0
    let c1 := c0.applyLayout ⟨some b1, .visible⟩ true dur visDur eas t1
    let c2 := c1.applyLayout ⟨some b1, .visible⟩ true dur visDur eas t2
    c2 = c1 ∧ ∀ t : Rat, c2.presentedBox t = c1.presentedBox t := by
  dsimp only
  have hEq :
      ((IdealComponent.uninitialized.applyLayout ⟨some b0, .visible⟩ true dur visDur eas t0).applyLayout
          ⟨some b1, .visible⟩ true dur visDur eas t1).applyLayout
        ⟨some b1, .visible⟩ true dur visDur eas t2 =
      (IdealComponent.uninitialized.applyLayout ⟨some b0, .visible⟩ true dur visDur eas t0).applyLayout
        ⟨some b1, .visible⟩ true dur visDur eas t1 := by
    simp [IdealComponent.uninitialized, IdealComponent.applyLayout]
  exact ⟨hEq, fun t => by rw [hEq]⟩

/-! ============================================================================
    SECTION 6: Compose-Style Dynamic Relayout Boundary Soundness
    ============================================================================ -/

/-- Minimal child summary observed by a parent during layout: outer size + explicit `selfHidden`
    flag (for `Collapsible*`/`FitBox` containers that hide their own pill when 0 children fit). -/
structure ChildSummary where
  size : Vec2
  selfHidden : Bool := false
deriving Repr, DecidableEq, Inhabited

/-- **Universal Dynamic Relayout Soundness (Compose `sizeChanged == false` + `selfHidden` Rule)**:
    For ANY parent layout function `parentLayout : List ChildSummary → α`, if replacing child `i`'s
    summary `oldSum` with `newSum` satisfies `newSum = oldSum` (`newSize = oldSize` AND
    `newSelfHidden = oldSelfHidden`), then the parent's entire layout output is IDENTICAL —
    even when child `i` is a `WRAP`, `Collapsible*`, or `FitBox` container! -/
theorem ideal_dynamic_boundary_sound {α : Type} (parentLayout : List ChildSummary → α)
    (before after : List ChildSummary) (oldSum newSum : ChildSummary)
    (hSame : newSum = oldSum) :
    parentLayout (before ++ newSum :: after) = parentLayout (before ++ oldSum :: after) := by
  rw [hSame]

end RemoteLayout.IdealSpec
