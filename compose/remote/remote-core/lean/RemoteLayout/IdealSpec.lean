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

/-- Clean axis-polymorphic `Collapsible` result carrying explicit `selfHidden : Bool`
    (honors the `CollapsibleUI` product contract that an empty/all-collapsed container hides
    its own background pill, WITHOUT mutating any 8-bit visibility bitmask!). -/
structure CollapsibleResult where
  items : List IdealItem
  selfHidden : Bool
deriving Repr, DecidableEq, Inhabited

/-- Clean axis-polymorphic `Collapsible` selector:
    - Preserves `INVISIBLE` on survivors (never overwrites `.invisible → .visible`!).
    - Accounts for `arr.measureSpacing` in fit test.
    - Uses `minSize` for weighted items (not free 0px ghosts).
    - Exposes `selfHidden = keepIds.isEmpty` explicitly for render & dynamic relayout checks. -/
def collapsibleSelect (axis : Axis) (limit sp : Rat) (items : List IdealItem) : CollapsibleResult :=
  let prioGe (a b : IdealItem) : Bool :=
    match a.priority, b.priority with
    | none, _ => true
    | some _, none => false
    | some pa, some pb => decide (pb ≤ pa)
  let rec insertBy (x : IdealItem) : List IdealItem → List IdealItem
    | [] => [x]
    | y :: ys => if prioGe x y then x :: y :: ys else y :: insertBy x ys
  let rec sortBy : List IdealItem → List IdealItem
    | [] => []
    | x :: xs => insertBy x (sortBy xs)
  let rec select (used : Rat) (cnt : Nat) (overflow : Bool) : List IdealItem → List Nat
    | [] => []
    | it :: rest =>
      if overflow || it.vis.isGone then select used cnt overflow rest
      else
        let gap := if cnt > 0 then sp else 0
        -- Use `minSize` for weighted items so weighted items are NOT free 0px ghosts!
        let cost := match it.weight with
          | some _ => max 0 (it.minSize.main axis)
          | none => max 0 (it.size.main axis)
        if used + gap + cost > limit then select used cnt true rest
        else it.id :: select (used + gap + cost) (cnt + 1) false rest
  let keepIds := select 0 0 false (sortBy items)
  { items := items.map fun it =>
      if keepIds.contains it.id then it else { it with vis := .gone }
    selfHidden := keepIds.isEmpty }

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

/-- Component state with DUAL-BOX Layout-vs-Presented separation:
    - `layout` is owned exclusively by Measure/Layout (immune to animations!).
    - `geomAnim`, `presence`, and `exitBox?` drive the pre-paint Animation Tick `presented(now)`,
      which publishes live `ComponentValue` (`POS_X/Y`, `POS_ROOT_X/Y`, `WIDTH/HEIGHT`),
      decorator sizes, and hit-testing WITHOUT ever writing back into `layout`! -/
structure IdealComponent where
  layout : LayoutSnapshot
  geomAnim : Option (Track Rect) := none
  presence : PresenceTrack := .steady .visible
  exitBox? : Option Rect := none

/-- Evaluate the live presented rectangle at timestamp `now` during the pre-paint Animation Tick. -/
def IdealComponent.presentedBox (c : IdealComponent) (now : Rat) : Option Rect :=
  match c.geomAnim with
  | some tr => some (tr.eval rectLerp now)
  | none =>
    match c.layout.box? with
    | some b => some b
    | none => if c.presence.alpha now > 0 then c.exitBox? else none

/-- Updating layout on a component NEVER overwrites an active `presence` fade when target
    visibility is unchanged (Bug S1 is structurally impossible!), and NEVER touches `presence`
    when only geometry changes (Bug S2 is structurally impossible!). -/
def IdealComponent.applyLayout (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) : IdealComponent :=
  if !animEnabled then
    { layout := next, geomAnim := none, presence := .steady next.vis, exitBox? := none }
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
    { layout := next, geomAnim := nextGeom, presence := nextPres, exitBox? := nextExitBox }

/-- **Structural Immunity Theorem (Fixes D46a, D47c, D50, D53, S1, S2 in One Stroke!)**:
    1. `applyLayout` ALWAYS records exact `next` in `layout` (never corrupted by animation!).
    2. Disabling animation ALWAYS clears `geomAnim` and snaps `presence` to `.steady next.vis`.
    3. Re-running layout mid-exit (`c.layout.vis = next.vis = .gone`) ALWAYS preserves `c.presence`! -/
theorem ideal_component_layout_render_separation (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    (c.applyLayout next animEnabled dur visDur eas now).layout = next ∧
    (animEnabled = false →
      (c.applyLayout next false dur visDur eas now).geomAnim = none) ∧
    (animEnabled = true → c.layout.vis = next.vis →
      (c.applyLayout next true dur visDur eas now).presence = c.presence) := by
  refine ⟨?_, ?_, ?_⟩
  · unfold IdealComponent.applyLayout; split <;> rfl
  · intro _; unfold IdealComponent.applyLayout; simp
  · intro _ hvis; unfold IdealComponent.applyLayout; simp [hvis]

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

def linearEasing : EasingFn :=
  { eval := fun x => x, atZero := rfl, atOne := rfl }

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
