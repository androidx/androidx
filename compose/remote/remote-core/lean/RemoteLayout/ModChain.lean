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
  Compositional modifier chain (`evalModChain`) and compositional intrinsic sizing
  (`evalIntrinsicChain`), aligned with Jetpack Compose `NodeChain` / `NodeCoordinator`
  and Java `CompositionalMeasurePolicy.java`.
-/
import RemoteLayout.Types

namespace RemoteLayout.IdealSpec

open RemoteLayout

/-- Unified ordered modifier language matching `CompositionalMeasurePolicy.evalChain`
    and `evalIntrinsicChain`. -/
inductive IdealMod where
  | padding (l t r b : Rat)
  | sizeIn (axis : Axis) (minVal maxVal : Option Rat) (required : Bool)
  | fill (axis : Axis) (fraction : Rat)
  | fillParentMax (axis : Axis) (fraction : Rat)
  | intrinsic (axis : Axis) (isMax : Bool)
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
    - `(w, h)`: parent-visible coerced size (always inside incoming constraints).
    - `(contentW, contentH)`: real measured content size (differs from `(w, h)` on `required*`
      overflow, centered by `apparentToRealOffset`).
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

/-- Compose `Placeable` coercion + `apparentToRealOffset` centering (`Placeable.kt:76-89`,
    matching `CompositionalMeasurePolicy.clampAndCenterFrame`). -/
def PlaceResult.clampAndCenter (c : IdealConstraints) (r : PlaceResult) : PlaceResult :=
  let visW := c.horiz.clampVal r.w
  let visH := c.vert.clampVal r.h
  let ox := (visW - r.w) / 2
  let oy := (visH - r.h) / 2
  let shifted := r.shiftLocal ox oy
  { shifted with w := visW, h := visH }

/-- Compositional intrinsic query across a modifier chain, matching
    `CompositionalMeasurePolicy.evalIntrinsicChain`:
    - `padding` adds main-axis insets and shrinks `crossAvail` on the cross axis.
    - `sizeIn` applies min/max bounds along the queried axis and clamps `crossAvail` on the cross axis.
    - `scroll` relaxes `crossAvail` to unbounded (`none`) when scrolling along the cross axis.
    - `intrinsic` recurses using the requested `(axis, isMax)` query. -/
def evalIntrinsicChain (innerIntrinsic : Axis → Bool → Option Rat → Rat) :
    List IdealMod → Axis → Bool → Option Rat → Rat
  | [], queryAxis, isMax, crossAvail =>
    max 0 (innerIntrinsic queryAxis isMax crossAvail)
  | .padding l t r b :: rest, queryAxis, isMax, crossAvail =>
    let pl := max 0 l; let pt := max 0 t; let pr := max 0 r; let pb := max 0 b
    let (mainPad, crossPad) := match queryAxis with
      | .horizontal => (pl + pr, pt + pb)
      | .vertical => (pt + pb, pl + pr)
    let nextCross := crossAvail.map fun ca => max 0 (ca - crossPad)
    mainPad + evalIntrinsicChain innerIntrinsic rest queryAxis isMax nextCross
  | .sizeIn ax mn mx _ :: rest, queryAxis, isMax, crossAvail =>
    if ax == queryAxis then
      let inner := evalIntrinsicChain innerIntrinsic rest queryAxis isMax crossAvail
      let v1 := match mn with | none => inner | some lo => max (max 0 lo) inner
      match mx with | none => v1 | some hi => min (max 0 hi) v1
    else
      let nextCross := match mn, mx, crossAvail with
        | _, some hi, some ca => some (min (max 0 hi) ca)
        | _, some hi, none => some (max 0 hi)
        | _, none, ca => ca
      evalIntrinsicChain innerIntrinsic rest queryAxis isMax nextCross
  | .intrinsic ax innerIsMax :: rest, queryAxis, isMax, crossAvail =>
    if ax == queryAxis then
      evalIntrinsicChain innerIntrinsic rest queryAxis innerIsMax crossAvail
    else
      evalIntrinsicChain innerIntrinsic rest queryAxis isMax crossAvail
  | .scroll ax :: rest, queryAxis, isMax, crossAvail =>
    let nextCross := if ax == queryAxis.other then none else crossAvail
    evalIntrinsicChain innerIntrinsic rest queryAxis isMax nextCross
  | _ :: rest, queryAxis, isMax, crossAvail =>
    evalIntrinsicChain innerIntrinsic rest queryAxis isMax crossAvail

/-- Full compositional modifier-chain evaluator supporting both layout measurement and
    intrinsic queries (`CompositionalMeasurePolicy.evalChain`). -/
def evalModChainWithIntrinsic
    (inner : IdealConstraints → PlaceResult)
    (innerIntrinsic : Axis → Bool → Option Rat → Rat) :
    List IdealMod → IdealConstraints → PlaceResult
  | [], c =>
    (inner c).clampAndCenter c
  | .padding l t r b :: rest, c =>
    let pl := max 0 l; let pt := max 0 t; let pr := max 0 r; let pb := max 0 b
    let cInner : IdealConstraints :=
      { horiz := c.horiz.shrink (pl + pr)
        vert := c.vert.shrink (pt + pb)
        viewport := (c.viewport.1.map (fun v => max 0 (v - (pl + pr))),
                     c.viewport.2.map (fun v => max 0 (v - (pt + pb)))) }
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest cInner
    let outerW := c.horiz.clampVal (res.w + pl + pr)
    let outerH := c.vert.clampVal (res.h + pt + pb)
    let shifted := res.shiftLocal pl pt
    { shifted with w := outerW, h := outerH }
  | .sizeIn axis mn mx req :: rest, c =>
    let b' := (c.axis axis).applyConstraint mn mx req
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest (c.withAxis axis b')
    res.clampAndCenter c
  | .fill axis frac :: rest, c =>
    let f := clamp 0 1 frac
    let b := c.axis axis
    let b' := match b.hi with
      | none => b
      | some mx => AxisBounds.fixed (b.clampVal (mx * f))
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest (c.withAxis axis b')
    res.clampAndCenter c
  | .fillParentMax axis frac :: rest, c =>
    let f := clamp 0 1 frac
    let b := c.axis axis
    let basis : Option Rat := match c.viewportAxis axis with
      | some vp => some vp
      | none => b.hi
    let b' := match basis with
      | none => b
      | some base => AxisBounds.fixed (b.clampVal (base * f))
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest (c.withAxis axis b')
    res.clampAndCenter c
  | .intrinsic axis isMax :: rest, c =>
    let b := c.axis axis
    let crossMax := (c.axis axis.other).hi
    let intr := evalIntrinsicChain innerIntrinsic rest axis isMax crossMax
    let target := b.clampVal intr
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest
      (c.withAxis axis ⟨target, some target⟩)
    res.clampAndCenter c
  | .offset dx dy :: rest, c =>
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest c
    res.shiftLocal dx dy
  | .draw tag :: rest, c =>
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest c
    { res with drawRects := (tag, ⟨0, 0, res.w, res.h⟩) :: res.drawRects }
  | .clickable tag :: rest, c =>
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest c
    { res with hitRects := (tag, ⟨0, 0, res.w, res.h⟩) :: res.hitRects }
  | .scroll axis :: rest, c =>
    let b := c.axis axis
    -- Preserve an outer finite viewport if the incoming scroll axis is already unbounded.
    let vp : Option Rat := match b.hi with
      | some mx => some mx
      | none => c.viewportAxis axis
    let cInner := (c.withAxis axis ⟨b.lo, none⟩).withViewport axis vp
    let res := evalModChainWithIntrinsic inner innerIntrinsic rest cInner
    let hostW := c.horiz.clampVal res.w
    let hostH := c.vert.clampVal res.h
    let sMax := match axis with
      | .horizontal => ⟨max 0 (res.w - hostW), res.scrollMax.y⟩
      | .vertical => ⟨res.scrollMax.x, max 0 (res.h - hostH)⟩
    { res with w := hostW, h := hostH, scrollMax := sMax }

/-- Standard modifier-chain evaluator when no custom intrinsic oracle is supplied
    (derives intrinsic size by measuring `inner` under loose cross-axis bounds). -/
def evalModChain (inner : IdealConstraints → PlaceResult) :
    List IdealMod → IdealConstraints → PlaceResult :=
  evalModChainWithIntrinsic inner fun ax _ crossAvail =>
    let c : IdealConstraints := match ax with
      | .horizontal => ⟨⟨0, none⟩, ⟨0, crossAvail⟩, (none, none)⟩
      | .vertical => ⟨⟨0, crossAvail⟩, ⟨0, none⟩, (none, none)⟩
    let r := inner c
    match ax with | .horizontal => r.w | .vertical => r.h

private theorem clampAndCenter_in_bounds (c : IdealConstraints) (r : PlaceResult) (hc : c.valid) :
    let res := r.clampAndCenter c
    (c.horiz.lo ≤ res.w ∧ match c.horiz.hi with | none => True | some mx => res.w ≤ mx) ∧
    (c.vert.lo ≤ res.h ∧ match c.vert.hi with | none => True | some my => res.h ≤ my) := by
  unfold PlaceResult.clampAndCenter
  exact ⟨axisBounds_clampVal_in_bounds c.horiz r.w hc.1,
         axisBounds_clampVal_in_bounds c.vert r.h hc.2⟩

/-- **Universal Compositional Law (Parent Constraints Always Respected — Even With `required*`!)**:
    For ANY modifier chain `ms` (including `padding`, `sizeIn`, `fill`, `fillParentMax`,
    `intrinsic`, `offset`, `draw`, `clickable`, `scroll`) and ANY inner layout `inner`, the
    parent-visible size `(w, h)` always lies inside valid incoming constraints `c`. -/
theorem ideal_modChain_respects_constraints
    (inner : IdealConstraints → PlaceResult)
    (innerIntrinsic : Axis → Bool → Option Rat → Rat)
    (ms : List IdealMod) (c : IdealConstraints) (hc : c.valid) :
    let res := evalModChainWithIntrinsic inner innerIntrinsic ms c
    (c.horiz.lo ≤ res.w ∧ match c.horiz.hi with | none => True | some mx => res.w ≤ mx) ∧
    (c.vert.lo ≤ res.h ∧ match c.vert.hi with | none => True | some my => res.h ≤ my) := by
  induction ms generalizing c with
  | nil =>
    simp only [evalModChainWithIntrinsic]
    exact clampAndCenter_in_bounds c _ hc
  | cons m rest ih =>
    cases m with
    | padding l t r b =>
      simp only [evalModChainWithIntrinsic]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1,
             axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
    | sizeIn axis mn mx req =>
      simp only [evalModChainWithIntrinsic]
      exact clampAndCenter_in_bounds c _ hc
    | fill axis frac =>
      simp only [evalModChainWithIntrinsic]
      exact clampAndCenter_in_bounds c _ hc
    | fillParentMax axis frac =>
      simp only [evalModChainWithIntrinsic]
      exact clampAndCenter_in_bounds c _ hc
    | intrinsic axis isMax =>
      simp only [evalModChainWithIntrinsic]
      exact clampAndCenter_in_bounds c _ hc
    | offset dx dy =>
      simp only [evalModChainWithIntrinsic, PlaceResult.shiftLocal]
      exact ih c hc
    | draw tag =>
      simp only [evalModChainWithIntrinsic]
      exact ih c hc
    | clickable tag =>
      simp only [evalModChainWithIntrinsic]
      exact ih c hc
    | scroll axis =>
      simp only [evalModChainWithIntrinsic]
      exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1,
             axisBounds_clampVal_in_bounds c.vert _ hc.2⟩

/-- **Universal `evalIntrinsicChain` Non-Negativity**: intrinsic size is always `≥ 0`. -/
theorem ideal_evalIntrinsicChain_nonneg
    (innerIntrinsic : Axis → Bool → Option Rat → Rat)
    (ms : List IdealMod) (queryAxis : Axis) (isMax : Bool) (crossAvail : Option Rat) :
    0 ≤ evalIntrinsicChain innerIntrinsic ms queryAxis isMax crossAvail := by
  induction ms generalizing queryAxis isMax crossAvail with
  | nil =>
    unfold evalIntrinsicChain; grind
  | cons m rest ih =>
    cases m with
    | padding l t r b =>
      unfold evalIntrinsicChain
      have hRest := ih queryAxis isMax
        (crossAvail.map fun ca => max 0 (ca - (match queryAxis with
          | .horizontal => max 0 t + max 0 b
          | .vertical => max 0 l + max 0 r)))
      cases queryAxis <;> dsimp only at hRest ⊢ <;> grind
    | sizeIn ax mn mx req =>
      unfold evalIntrinsicChain
      split
      · have hRest := ih queryAxis isMax crossAvail
        cases mn <;> cases mx <;> dsimp only <;> grind
      · exact ih queryAxis isMax _
    | intrinsic ax innerIsMax =>
      unfold evalIntrinsicChain
      split
      · exact ih queryAxis innerIsMax crossAvail
      · exact ih queryAxis isMax crossAvail
    | scroll ax =>
      unfold evalIntrinsicChain
      exact ih queryAxis isMax _
    | fill _ _ | fillParentMax _ _ | offset _ _ | draw _ | clickable _ =>
      unfold evalIntrinsicChain
      exact ih queryAxis isMax crossAvail

/-- **Universal Intrinsic Padding Addition Law** (formalizes the v5 fix for v4's
    `ColumnLayout.minIntrinsicHeight` bug that took `max(padding, childH)` instead of adding):
    padding along any queried `ax : Axis` adds `max 0 l + max 0 r` (horizontal) or
    `max 0 t + max 0 b` (vertical) to the inner intrinsic size while shrinking `crossAvail`. -/
theorem ideal_evalIntrinsicChain_padding_adds
    (innerIntrinsic : Axis → Bool → Option Rat → Rat)
    (l t r b : Rat) (rest : List IdealMod) (ax : Axis) (isMax : Bool) (crossAvail : Option Rat) :
    evalIntrinsicChain innerIntrinsic (.padding l t r b :: rest) ax isMax crossAvail =
      (match ax with | .horizontal => max 0 l + max 0 r | .vertical => max 0 t + max 0 b) +
        evalIntrinsicChain innerIntrinsic rest ax isMax
          (crossAvail.map fun ca => max 0 (ca - (match ax with
            | .horizontal => max 0 t + max 0 b
            | .vertical => max 0 l + max 0 r))) := by
  cases ax <;> rfl

/-- Standard unit leaf `inner` that reports its clamped minimum size. -/
def tightLeafInner : IdealConstraints → PlaceResult := fun c =>
  let w := c.horiz.clampVal 0
  let h := c.vert.clampVal 0
  { w := w, h := h, contentW := w, contentH := h }

/-- **Universal `padding.width` Expansion Law**: for ANY `pl, pr, w ≥ 0` fitting in `[0, maxW]`,
    `padding(pl, 0, pr, 0).width(w)` yields outer width `w + pl + pr` and content width `w`. -/
theorem ideal_padding_before_exact_expands
    (pl pr w maxW maxH : Rat)
    (hpl : 0 ≤ pl) (hpr : 0 ≤ pr) (hw : 0 ≤ w)
    (hFit : w + pl + pr ≤ maxW) :
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain tightLeafInner
      [.padding pl 0 pr 0, .sizeIn .horizontal (some w) (some w) false] c
    res.w = w + pl + pr ∧ res.contentW = w := by
  simp only [evalModChain, evalModChainWithIntrinsic, tightLeafInner,
    PlaceResult.clampAndCenter, PlaceResult.shiftLocal,
    IdealConstraints.axis, IdealConstraints.withAxis,
    AxisBounds.shrink, AxisBounds.applyConstraint, AxisBounds.clampVal,
    Bool.false_eq_true, ↓reduceIte]
  constructor <;> grind

/-- **Universal `width.padding` Inset Law**: for ANY `pl, pr ≥ 0` and `pl + pr ≤ w ≤ maxW`,
    `width(w).padding(pl, 0, pr, 0)` yields outer width `w` and content width `w - pl - pr`. -/
theorem ideal_exact_before_padding_insets
    (pl pr w maxW maxH : Rat)
    (hpl : 0 ≤ pl) (hpr : 0 ≤ pr) (hPadFit : pl + pr ≤ w)
    (hFit : w ≤ maxW) :
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain tightLeafInner
      [.sizeIn .horizontal (some w) (some w) false, .padding pl 0 pr 0] c
    res.w = w ∧ res.contentW = w - (pl + pr) := by
  simp only [evalModChain, evalModChainWithIntrinsic, tightLeafInner,
    PlaceResult.clampAndCenter, PlaceResult.shiftLocal,
    IdealConstraints.axis, IdealConstraints.withAxis,
    AxisBounds.shrink, AxisBounds.applyConstraint, AxisBounds.clampVal,
    Bool.false_eq_true, ↓reduceIte]
  constructor <;> grind

/-- **Universal `requiredWidth` Overflow Centering Law (`apparentToRealOffset`)**:
    for ANY `0 ≤ maxW < reqW`, `requiredWidth(reqW)` inside `[0, maxW]` reports parent-visible
    `w = maxW`, real `contentW = reqW`, and centered `contentOrigin.x = (maxW - reqW) / 2`. -/
theorem ideal_required_overflow_centers_content
    (reqW maxW maxH : Rat)
    (hMaxW : 0 ≤ maxW) (hOver : maxW < reqW) :
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain tightLeafInner
      [.sizeIn .horizontal (some reqW) (some reqW) true] c
    res.w = maxW ∧ res.contentW = reqW ∧ res.contentOrigin.x = (maxW - reqW) / 2 := by
  simp only [evalModChain, evalModChainWithIntrinsic, tightLeafInner,
    PlaceResult.clampAndCenter, PlaceResult.shiftLocal,
    IdealConstraints.withAxis,
    AxisBounds.applyConstraint, AxisBounds.clampVal, Vec2.zero, ↓reduceIte]
  refine ⟨by grind, by grind, by grind⟩

/-- **Universal `offset` / `clickable` Order-Sensitivity Law**:
    for ANY `dx, dy`, `tag`, inner `rest`, and constraints `c`:
    - `offset(dx, dy).clickable(tag)` translates `tag`'s hit rect by `(dx, dy)`.
    - `clickable(tag).offset(dx, dy)` keeps `tag`'s hit rect at `(0, 0)`. -/
theorem ideal_offset_clickable_order_sensitivity
    (inner : IdealConstraints → PlaceResult)
    (innerIntrinsic : Axis → Bool → Option Rat → Rat)
    (dx dy : Rat) (tag : Nat) (rest : List IdealMod) (c : IdealConstraints) :
    let rBase := evalModChainWithIntrinsic inner innerIntrinsic rest c
    let offBefore := evalModChainWithIntrinsic inner innerIntrinsic
      (.offset dx dy :: .clickable tag :: rest) c
    let clickBefore := evalModChainWithIntrinsic inner innerIntrinsic
      (.clickable tag :: .offset dx dy :: rest) c
    offBefore.hitRects.head? = some (tag, ⟨dx, dy, rBase.w, rBase.h⟩) ∧
    clickBefore.hitRects.head? = some (tag, ⟨0, 0, rBase.w, rBase.h⟩) := by
  simp only [evalModChainWithIntrinsic, PlaceResult.shiftLocal, List.map_cons,
    Rect.translate, List.head?_cons, and_true]
  congr 2; congr 1 <;> grind

/-- **Universal `scroll.fillParentMax` Viewport Law**:
    inside a scrollable axis with finite viewport `0 ≤ vp` and fraction `0 ≤ frac ≤ 1`,
    `scroll(ax).fillParentMax(ax, frac)` measures inner content to exact `vp * frac`. -/
theorem ideal_scroll_fillParentMax_uses_viewport
    (vp frac maxH : Rat)
    (hVp : 0 ≤ vp) (hF0 : 0 ≤ frac) (hF1 : frac ≤ 1) :
    let c : IdealConstraints := ⟨⟨0, some vp⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain tightLeafInner
      [.scroll .horizontal, .fillParentMax .horizontal frac] c
    res.contentW = vp * frac ∧ res.w = vp * frac := by
  have hClampF : clamp 0 1 frac = frac := clamp_of_bounds hF0 hF1
  have hProd0 : 0 ≤ vp * frac := Rat.mul_nonneg hVp hF0
  have hProdLe : vp * frac ≤ vp := by
    have h1 : 0 ≤ vp * (1 - frac) := Rat.mul_nonneg hVp (by grind)
    grind
  simp only [evalModChain, evalModChainWithIntrinsic, tightLeafInner,
    PlaceResult.clampAndCenter, PlaceResult.shiftLocal,
    IdealConstraints.axis, IdealConstraints.withAxis,
    IdealConstraints.viewportAxis, IdealConstraints.withViewport,
    AxisBounds.fixed, AxisBounds.clampVal, hClampF]
  constructor <;> grind

end RemoteLayout.IdealSpec
