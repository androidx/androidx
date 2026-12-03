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
  Unified axis-polymorphic linear layout (`Row` / `Column`), alignment, arrangement,
  `alignBy` baseline cross-axis alignment, and compositional linear intrinsic sizing,
  matching Jetpack Compose `RowColumnMeasurePolicy` / `IntrinsicMeasureBlocks` and Java
  `CompositionalLinearMeasure.java`.
-/
import RemoteLayout.ModChain

namespace RemoteLayout.IdealSpec

open RemoteLayout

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

/-- Mutually exclusive main-axis arrangement (eliminates `spacedBy` vs `SPACE_*` conflict). -/
inductive Arrange where
  | aligned (align : Align) (spacedBy : Rat := 0)
  | spaceBetween
  | spaceEvenly
  | spaceAround
deriving Repr, DecidableEq, Inhabited

/-- Effective inter-item spacing used during measurement (`0` for `space*`, `max 0 sp` for `aligned`). -/
def Arrange.measureSpacing : Arrange → Rat
  | .aligned _ sp => max 0 sp
  | .spaceBetween | .spaceEvenly | .spaceAround => 0

/-- Compose/CSS main-axis arrangement returning `(startOffset, stepGap)`:
    - `spaceBetween` with `n == 1` places at `START (0)`.
    - Overflow (`totalSize > containerSize`) clamps `free := max 0 (containerSize - totalSize)`
      so `stepGap` is never negative. -/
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
    else (0, 0)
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
      exact rat_div_nonneg (by grind) (natCast_rat_nonneg (n - 1))
    · simp [h]
  | spaceEvenly =>
    exact rat_div_nonneg (by grind) (natCast_rat_nonneg (n + 1))
  | spaceAround =>
    by_cases h : n > 0
    · simp only [h, ↓reduceIte]
      exact rat_div_nonneg (by grind) (natCast_rat_nonneg n)
    · simp [h]

/-- **Symmetric Margins for `SPACE_EVENLY`**: start offset equals step gap and total span
    `startOffset + totalSize + (n - 1) * stepGap + startOffset = containerSize` when non-overflowing. -/
theorem ideal_arrange_spaceEvenly_symmetric (cSize totalSize : Rat) (n : Nat)
    (hFit : totalSize ≤ cSize) (hn : 0 < n) :
    let (s, g) := Arrange.spaceEvenly.params cSize totalSize n
    s = g ∧ s + totalSize + ((n - 1 : Nat) : Rat) * g + s = cSize := by
  unfold Arrange.params
  dsimp only
  refine ⟨rfl, ?_⟩
  have hFree : max 0 (cSize - totalSize) = cSize - totalSize := by grind
  rw [hFree]
  have hCast : ((n - 1 : Nat) : Rat) + 2 = ((n + 1 : Nat) : Rat) := by
    have hNat : n - 1 + 2 = n + 1 := by omega
    exact_mod_cast hNat
  have hPos : (0 : Rat) < ((n + 1 : Nat) : Rat) := by
    have h1 : (1 : Nat) ≤ n + 1 := by omega
    have h2 : ((1 : Nat) : Rat) ≤ ((n + 1 : Nat) : Rat) := by exact_mod_cast h1
    grind
  have hNe : ((n + 1 : Nat) : Rat) ≠ 0 := by grind
  have hSum : (cSize - totalSize) / ((n + 1 : Nat) : Rat) + totalSize +
      ((n - 1 : Nat) : Rat) * ((cSize - totalSize) / ((n + 1 : Nat) : Rat)) +
      (cSize - totalSize) / ((n + 1 : Nat) : Rat) =
      totalSize + (((n - 1 : Nat) : Rat) + 2) * ((cSize - totalSize) / ((n + 1 : Nat) : Rat)) := by
    grind
  rw [hSum, hCast]
  grind

/-- Child item specification shared by `Linear`, `Collapsible`, `Flow`, and `FitBox`. -/
structure IdealItem where
  id : Nat
  size : Vec2                          -- intrinsic/fixed `(w, h)`
  minSize : Vec2 := Vec2.zero          -- minimum intrinsic size (for `FitBox`/`Flow`/`Collapsible`)
  weight : Option (Rat × Bool) := none -- `(weight > 0, fill : Bool)`; Java wire uses `fill = true`
  priority : Option Rat := none        -- `Collapsible` priority (`none = +∞`)
  alignBy : Option Rat := none         -- cross-axis alignment line (works in BOTH `Row` and `Column`)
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

/-- Tight cross-axis span `(before, after)` over aligned active items. -/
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
def measureLinearFixedPass (crossMax : Option Rat) (sp : Rat) :
    Option Rat → List LinearInput → Rat × List (LinearInput × Option (Rat × Rat))
  | _, [] => (0, [])
  | rem, it :: rest =>
    if it.vis.isGone then
      let (fRest, outRest) := measureLinearFixedPass crossMax sp rem rest
      (fRest, (it, some (0, 0)) :: outRest)
    else if it.weight.isSome then
      let (fRest, outRest) := measureLinearFixedPass crossMax sp rem rest
      (fRest, (it, none) :: outRest)
    else
      let m := match rem with
        | none => max 0 it.mainSz
        | some r => min (max 0 r) (max 0 it.mainSz)
      let cr := (AxisBounds.mk 0 crossMax).clampVal (max 0 it.crossSz)
      let rem' := rem.map fun r => max 0 (r - m - sp)
      let (fRest, outRest) := measureLinearFixedPass crossMax sp rem' rest
      (m + fRest, (it, some (m, cr)) :: outRest)

/-- Places measured linear children sequentially along main axis with `alignBy` / `crossAlign`. -/
def placeLinearMeasured (alignedBefore finalCross stepGap : Rat) (crossAlign : Align) :
    Rat → List (LinearInput × Rat × Rat) → List (LinearInput × Rat × Rat × Rat × Rat)
  | _, [] => []
  | curM, (it, m, cr) :: rest =>
    if it.vis.isGone then
      placeLinearMeasured alignedBefore finalCross stepGap crossAlign curM rest
    else
      let posC := match it.alignBy with
        | some b => alignedBefore - b
        | none => crossAlign.offset finalCross cr
      (it, curM, posC, m, cr) ::
        placeLinearMeasured alignedBefore finalCross stepGap crossAlign (curM + m + stepGap) rest

/-- Pure axis-agnostic linear layout core returning `(finalMain, finalCross, placedMainCross)`. -/
def measureLinearCore (mainB crossB : AxisBounds) (arr : Arrange) (crossAlign : Align)
    (inputs : List LinearInput) : Rat × Rat × List (LinearInput × Rat × Rat × Rat × Rat) :=
  let sp := arr.measureSpacing
  let active := inputs.filter fun it => !it.vis.isGone
  let totalWt := active.foldl (fun acc it =>
    match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) 0
  let (fixedMain, pass1) := measureLinearFixedPass crossB.hi sp mainB.hi inputs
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
  (finalMain, finalCross, placeLinearMeasured alignedBefore finalCross stepGap crossAlign startM measured)

/-- Unified axis-polymorphic `Linear` layout (`Row` when `axis = .horizontal`, `Column` when
    `axis = .vertical`), matching Jetpack Compose `RowColumnMeasurePolicy`. -/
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

/-- Compositional intrinsic sizing for a linear container (`CompositionalLinearMeasure.computeLinearIntrinsic`,
    matching Jetpack Compose `IntrinsicMeasureBlocks.kt`):
    - Along container's main axis: sums fixed children + gaps + `totalWeight * max(childMain / wt)`
      for weighted children.
    - Along container's cross axis: takes max cross-axis intrinsic size over active children. -/
def computeLinearIntrinsic (containerAxis queryAxis : Axis) (arr : Arrange)
    (items : List IdealItem) (crossAvail : Option Rat) : Rat :=
  let sp := arr.measureSpacing
  let active := items.filter fun it => !it.vis.isGone
  let gaps := if active.length ≤ 1 then 0 else ((active.length - 1 : Nat) : Rat) * sp
  if containerAxis == queryAxis then
    let fixedMain := active.foldl (fun acc it =>
      match it.weight with
      | some _ => acc
      | none => acc + max 0 (it.size.main containerAxis)) (0 : Rat)
    let totalWt := active.foldl (fun acc it =>
      match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) (0 : Rat)
    let weightUnitSpace := active.foldl (fun acc it =>
      match it.weight with
      | some (wt, _) =>
        if wt > 0 then max acc (max 0 (it.size.main containerAxis) / wt) else acc
      | none => acc) (0 : Rat)
    fixedMain + totalWt * weightUnitSpace + gaps
  else
    let _ := crossAvail
    active.foldl (fun acc it => max acc (max 0 (it.size.cross containerAxis))) (0 : Rat)

/-- **Row ↔ Column Full Transpose Duality by Construction (Container + Every Child Box!)**. -/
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
  have hB2 : c.transpose.axis axis.other.other = c.axis axis.other := by
    rw [axis_other_involutive]; cases axis <;> rfl
  dsimp only
  unfold measureLinear
  rw [hMap, hB1, hB2]
  have hOf : ∀ m cr, (Vec2.ofAxis axis m cr).transpose = Vec2.ofAxis axis.other m cr :=
    vec2_transpose_ofAxis axis
  cases axis <;>
    simp [Axis.other, Vec2.ofAxis, Rect.transpose, List.map_map, Function.comp_def]

/-- **Universal Linear Constraint Adherence**: `measureLinear` output `(w, h)` always lies within
    valid parent constraints `c` on both axes. -/
theorem ideal_linear_respects_constraints (axis : Axis) (arr : Arrange) (crossAlign : Align)
    (items : List IdealItem) (c : IdealConstraints) (hc : c.valid) :
    let res := measureLinear axis arr crossAlign items c
    (c.horiz.lo ≤ res.w ∧ match c.horiz.hi with | none => True | some mx => res.w ≤ mx) ∧
    (c.vert.lo ≤ res.h ∧ match c.vert.hi with | none => True | some my => res.h ≤ my) := by
  unfold measureLinear measureLinearCore
  cases axis with
  | horizontal =>
    dsimp only [IdealConstraints.axis, Axis.other, Vec2.ofAxis]
    exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1,
           axisBounds_clampVal_in_bounds c.vert _ hc.2⟩
  | vertical =>
    dsimp only [IdealConstraints.axis, Axis.other, Vec2.ofAxis]
    exact ⟨axisBounds_clampVal_in_bounds c.horiz _ hc.1,
           axisBounds_clampVal_in_bounds c.vert _ hc.2⟩

private theorem measureLinearFixedPass_gone_transparent (crossMax : Option Rat) (sp : Rat)
    (rem : Option Rat) (inputs : List LinearInput) :
    (measureLinearFixedPass crossMax sp rem (inputs.filter fun it => !it.vis.isGone)).1 =
      (measureLinearFixedPass crossMax sp rem inputs).1 ∧
    (measureLinearFixedPass crossMax sp rem (inputs.filter fun it => !it.vis.isGone)).2 =
      (measureLinearFixedPass crossMax sp rem inputs).2.filter fun (it, _) => !it.vis.isGone := by
  induction inputs generalizing rem with
  | nil => simp [measureLinearFixedPass]
  | cons x xs ih =>
    by_cases hg : x.vis.isGone = true
    · simp only [List.filter_cons, hg, Bool.not_true, Bool.false_eq_true, ↓reduceIte,
        measureLinearFixedPass]
      exact ih rem
    · have hgf : x.vis.isGone = false := by cases h : x.vis.isGone <;> simp_all
      simp only [List.filter_cons, hgf, Bool.not_false, ↓reduceIte, measureLinearFixedPass]
      by_cases hw : x.weight.isSome = true
      · simp only [hw, ↓reduceIte]
        have h := ih rem
        exact ⟨h.1, by simp [hgf, h.2]⟩
      · simp only [hw, Bool.false_eq_true, ↓reduceIte]
        have h := ih (rem.map fun r => max 0 (r - (match rem with
          | none => max 0 x.mainSz | some r => min (max 0 r) (max 0 x.mainSz)) - sp))
        exact ⟨congrArg (fun a => _ + a) h.1, by simp [hgf, h.2]⟩

private theorem foldl_skip_gone {α β : Type} (getVis : α → Visibility) (f : β → α → β)
    (init : β) (xs : List α) :
    (xs.filter fun x => !(getVis x).isGone).foldl
        (fun acc x => if (getVis x).isGone then acc else f acc x) init =
      xs.foldl (fun acc x => if (getVis x).isGone then acc else f acc x) init := by
  induction xs generalizing init with
  | nil => rfl
  | cons x xs ih =>
    by_cases hg : (getVis x).isGone = true
    · simp [hg, ih]
    · have hgf : (getVis x).isGone = false := by cases h : (getVis x).isGone <;> simp_all
      simp [hgf, ih]

private theorem placeLinearMeasured_skip_gone (alignedBefore finalCross stepGap : Rat)
    (crossAlign : Align) (curM : Rat) (xs : List (LinearInput × Rat × Rat)) :
    placeLinearMeasured alignedBefore finalCross stepGap crossAlign curM
        (xs.filter fun (it, _, _) => !it.vis.isGone) =
      placeLinearMeasured alignedBefore finalCross stepGap crossAlign curM xs := by
  induction xs generalizing curM with
  | nil => rfl
  | cons p ps ih =>
    rcases p with ⟨it, m, cr⟩
    by_cases hg : it.vis.isGone = true
    · simp only [List.filter_cons, hg, Bool.not_true, Bool.false_eq_true, ↓reduceIte,
        placeLinearMeasured]
      exact ih curM
    · have hgf : it.vis.isGone = false := by cases h : it.vis.isGone <;> simp_all
      simp only [List.filter_cons, hgf, Bool.not_false, ↓reduceIte, placeLinearMeasured]
      exact congrArg (List.cons _) (ih _)

private theorem map_filter_fst_eq {α β : Type} (p : α → Bool) (g : α → β) (q : β → Bool)
    (hg : ∀ x, q (g x) = p x) (xs : List α) :
    (xs.filter p).map g = (xs.map g).filter q := by
  induction xs with
  | nil => rfl
  | cons x xs ih =>
    by_cases hp : p x = true
    · simp [List.map_cons, hp, hg x, ih]
    · have hpf : p x = false := by cases h : p x <;> simp_all
      simp [List.map_cons, hpf, hg x, ih]

/-- **Universal Linear `GONE` Transparency**: stripping `GONE` items leaves `measureLinear`
    completely identical (container size AND every placed child box!). -/
theorem ideal_linear_gone_transparent (axis : Axis) (arr : Arrange) (crossAlign : Align)
    (items : List IdealItem) (c : IdealConstraints) :
    measureLinear axis arr crossAlign (items.filter fun it => !it.vis.isGone) c =
      measureLinear axis arr crossAlign items c := by
  have hMapFilter :
      (items.filter fun it => !it.vis.isGone).map (LinearInput.ofItem axis) =
        (items.map (LinearInput.ofItem axis)).filter fun it => !it.vis.isGone :=
    map_filter_fst_eq (fun it => !it.vis.isGone) (LinearInput.ofItem axis)
      (fun it => !it.vis.isGone) (fun _ => rfl) items
  unfold measureLinear
  rw [hMapFilter]
  generalize items.map (LinearInput.ofItem axis) = inputs
  have hIdem :
      (inputs.filter fun it => !it.vis.isGone).filter (fun it => !it.vis.isGone) =
        inputs.filter fun it => !it.vis.isGone := by
    induction inputs with
    | nil => rfl
    | cons x xs ih =>
      by_cases h : (!x.vis.isGone) = true <;> simp [h, ih]
  have hP1 := measureLinearFixedPass_gone_transparent
    (c.axis axis.other).hi arr.measureSpacing (c.axis axis).hi inputs
  have hCore :
      measureLinearCore (c.axis axis) (c.axis axis.other) arr crossAlign
        (inputs.filter fun it => !it.vis.isGone) =
      measureLinearCore (c.axis axis) (c.axis axis.other) arr crossAlign inputs := by
    unfold measureLinearCore
    dsimp only
    rw [hIdem, hP1.1, hP1.2]
    have hMeasEq := map_filter_fst_eq
      (fun (x : LinearInput × Option (Rat × Rat)) => !x.1.vis.isGone)
      (fun (x : LinearInput × Option (Rat × Rat)) =>
        match x.2 with
        | some (m, cr) => (x.1, m, cr)
        | none =>
          let cr := (AxisBounds.mk 0 (c.axis axis.other).hi).clampVal (max 0 x.1.crossSz)
          match x.1.weight with
          | none => (x.1, 0, cr)
          | some (wt, fill) =>
            let active := inputs.filter fun it => !it.vis.isGone
            let totalWt := active.foldl (fun acc it =>
              match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) 0
            let gaps := if active.length ≤ 1 then 0
              else ((active.length - 1 : Nat) : Rat) * arr.measureSpacing
            let targetSpace := match (c.axis axis).hi with | some mx => mx | none => (c.axis axis).lo
            let remForWeights := max 0 (targetSpace -
              (measureLinearFixedPass (c.axis axis.other).hi arr.measureSpacing (c.axis axis).hi inputs).1 - gaps)
            let alloc := if totalWt > 0 then (max 0 wt * remForWeights) / totalWt else 0
            let m := if fill then alloc else min alloc (max 0 x.1.mainSz)
            (x.1, m, cr))
      (fun (x : LinearInput × Rat × Rat) => !x.1.vis.isGone)
      (fun ⟨it, res?⟩ => by cases res? with | some p => rfl | none => cases it.weight <;> rfl)
      (measureLinearFixedPass (c.axis axis.other).hi arr.measureSpacing (c.axis axis).hi inputs).2
    rw [hMeasEq]
    generalize List.map _ _ = meas
    have hSum : (meas.filter fun (it, _, _) => !it.vis.isGone).foldl
        (fun acc (it, m, _) => if it.vis.isGone then acc else acc + m) 0 =
        meas.foldl (fun acc (it, m, _) => if it.vis.isGone then acc else acc + m) 0 :=
      foldl_skip_gone (fun x => x.1.vis) (fun acc x => acc + x.2.1) 0 meas
    have hCross : (meas.filter fun (it, _, _) => !it.vis.isGone).foldl
        (fun acc (it, _, cr) => if it.vis.isGone || it.alignBy.isSome then acc else max acc cr) 0 =
        meas.foldl
          (fun acc (it, _, cr) => if it.vis.isGone || it.alignBy.isSome then acc else max acc cr) 0 := by
      have hRewrite : ∀ l : List (LinearInput × Rat × Rat),
          l.foldl (fun acc (it, _, cr) => if it.vis.isGone || it.alignBy.isSome then acc else max acc cr) 0 =
          l.foldl (fun acc x => if x.1.vis.isGone then acc else if x.1.alignBy.isSome then acc else max acc x.2.2) 0 := by
        intro l; congr 1; funext acc ⟨it, m, cr⟩
        by_cases hg : it.vis.isGone = true <;> simp [hg]
      rw [hRewrite, hRewrite]
      exact foldl_skip_gone (fun x => x.1.vis)
        (fun acc x => if x.1.alignBy.isSome then acc else max acc x.2.2) 0 meas
    have hAlign : alignedCrossSpan (meas.filter fun (it, _, _) => !it.vis.isGone) =
        alignedCrossSpan meas := by
      unfold alignedCrossSpan
      exact foldl_skip_gone (fun x => x.1.vis) (fun acc (it, _, cr) =>
        match it.alignBy with
        | none => acc
        | some b =>
          match acc with
          | none => some (b, cr - b)
          | some (bef, aft) => some (max bef b, max aft (cr - b))) none meas
    rw [hSum, hCross, hAlign, placeLinearMeasured_skip_gone]
  rw [hCore]

/-- **Universal Unbounded-Scroll Weighted-Child Guard Law**:
    inside an unbounded axis (`AxisBounds.unbounded 0`, e.g., inside `Scroll`), any single
    active weighted item with `fill = true` receives `0` main-axis size (never `∞`!). -/
theorem ideal_linear_unbounded_weight_zero (axis : Axis) (crossAlign : Align)
    (it : IdealItem) (wt : Rat) (crossB : AxisBounds)
    (hVis : it.vis.isGone = false)
    (hWt : it.weight = some (wt, true)) :
    let c : IdealConstraints := match axis with
      | .horizontal => ⟨AxisBounds.unbounded 0, crossB, (none, none)⟩
      | .vertical => ⟨crossB, AxisBounds.unbounded 0, (none, none)⟩
    let res := measureLinear axis (.aligned .start 0) crossAlign [it] c
    (match axis with | .horizontal => res.w | .vertical => res.h) = 0 ∧
    res.children.length = 1 ∧
    ∀ ch ∈ res.children,
      (match axis with | .horizontal => ch.rect.w | .vertical => ch.rect.h) = 0 := by
  have hUnb : AxisBounds.unbounded 0 = ⟨0, none⟩ := by decide
  have hAlloc0 :
      (if (0 + max 0 wt) > 0 then (max 0 wt * max 0 (0 - 0 - 0)) / (0 + max 0 wt) else 0) = 0 := by
    split <;> grind
  have hClamp0 : (AxisBounds.mk 0 none).clampVal (0 + 0 + 0) = 0 := by
    unfold AxisBounds.clampVal; grind
  cases axis <;>
  · dsimp only
    unfold measureLinear measureLinearCore
    simp [IdealConstraints.axis, Axis.other, hUnb, LinearInput.ofItem,
      hVis, Arrange.measureSpacing, measureLinearFixedPass, hWt, hAlloc0, hClamp0,
      placeLinearMeasured, Vec2.ofAxis]

private theorem placeLinearMeasured_alignBy_eq (alignedBefore finalCross stepGap : Rat)
    (crossAlign : Align) (curM : Rat) (ms : List (LinearInput × Rat × Rat))
    (it : LinearInput) (pM pC m cr b : Rat)
    (hMem : (it, pM, pC, m, cr) ∈
      placeLinearMeasured alignedBefore finalCross stepGap crossAlign curM ms)
    (hb : it.alignBy = some b) :
    pC + b = alignedBefore := by
  induction ms generalizing curM with
  | nil => simp [placeLinearMeasured] at hMem
  | cons x xs ih =>
    rcases x with ⟨it', m', cr'⟩
    unfold placeLinearMeasured at hMem
    by_cases hg : it'.vis.isGone = true
    · simp only [hg, ↓reduceIte] at hMem
      exact ih curM hMem
    · simp only [hg, Bool.false_eq_true, ↓reduceIte, List.mem_cons] at hMem
      rcases hMem with hEq | hTail
      · rcases hEq with ⟨rfl, rfl, rfl, rfl, rfl⟩
        simp only [hb]
        grind
      · exact ih (curM + m' + stepGap) hTail

/-- **Universal `alignBy` Baseline Equality Law**:
    for ANY two placed children in `measureLinearCore` that specify `alignBy = some b1` and
    `alignBy = some b2`, their cross-axis alignment lines coincide (`posC1 + b1 = posC2 + b2`)! -/
theorem ideal_alignBy_baselines_equal (mainB crossB : AxisBounds) (arr : Arrange)
    (crossAlign : Align) (inputs : List LinearInput)
    (it1 it2 : LinearInput) (pM1 pC1 m1 c1 pM2 pC2 m2 c2 b1 b2 : Rat)
    (h1 : (it1, pM1, pC1, m1, c1) ∈ (measureLinearCore mainB crossB arr crossAlign inputs).2.2)
    (h2 : (it2, pM2, pC2, m2, c2) ∈ (measureLinearCore mainB crossB arr crossAlign inputs).2.2)
    (hb1 : it1.alignBy = some b1) (hb2 : it2.alignBy = some b2) :
    pC1 + b1 = pC2 + b2 := by
  unfold measureLinearCore at h1 h2
  dsimp only at h1 h2
  have eq1 := placeLinearMeasured_alignBy_eq _ _ _ crossAlign _ _ it1 pM1 pC1 m1 c1 b1 h1 hb1
  have eq2 := placeLinearMeasured_alignBy_eq _ _ _ crossAlign _ _ it2 pM2 pC2 m2 c2 b2 h2 hb2
  grind

/-- **Universal Linear Intrinsic Non-Negativity**: `computeLinearIntrinsic` is always `≥ 0`. -/
theorem ideal_linear_intrinsic_nonneg (containerAxis queryAxis : Axis) (arr : Arrange)
    (items : List IdealItem) (crossAvail : Option Rat) :
    0 ≤ computeLinearIntrinsic containerAxis queryAxis arr items crossAvail := by
  have hFoldAdd : ∀ (f : IdealItem → Rat) (_ : ∀ x, 0 ≤ f x) (init : Rat) (_ : 0 ≤ init)
      (xs : List IdealItem), 0 ≤ xs.foldl (fun acc x => acc + f x) init := by
    intro f hf init hi xs
    induction xs generalizing init with
    | nil => exact hi
    | cons x xs ih =>
      simp only [List.foldl_cons]
      exact ih (init + f x) (by have := hf x; grind)
  have hFoldMax : ∀ (f : IdealItem → Rat) (init : Rat) (_ : 0 ≤ init)
      (xs : List IdealItem), 0 ≤ xs.foldl (fun acc x => max acc (f x)) init := by
    intro f init hi xs
    induction xs generalizing init with
    | nil => exact hi
    | cons x xs ih =>
      simp only [List.foldl_cons]
      exact ih (max init (f x)) (by grind)
  have hSp : 0 ≤ arr.measureSpacing := by
    cases arr <;> simp [Arrange.measureSpacing] <;> grind
  unfold computeLinearIntrinsic
  dsimp only
  split
  · have hFix : (0 : Rat) ≤ (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
        match it.weight with
        | some _ => acc
        | none => acc + max 0 (it.size.main containerAxis)) (0 : Rat) := by
      have hEq : (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
          match it.weight with
          | some _ => acc
          | none => acc + max 0 (it.size.main containerAxis)) (0 : Rat) =
        (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
          acc + match it.weight with
          | some _ => (0 : Rat)
          | none => max 0 (it.size.main containerAxis)) (0 : Rat) := by
        congr 1; funext acc it; cases it.weight <;> grind
      rw [hEq]
      exact hFoldAdd _ (fun it => by cases it.weight <;> grind) 0 (by decide) _
    have hWt : (0 : Rat) ≤ (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
        match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) (0 : Rat) := by
      have hEq : (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
          match it.weight with | some (wt, _) => acc + max 0 wt | none => acc) (0 : Rat) =
        (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
          acc + match it.weight with | some (wt, _) => max 0 wt | none => (0 : Rat)) (0 : Rat) := by
        congr 1; funext acc it; cases it.weight <;> grind
      rw [hEq]
      exact hFoldAdd _ (fun it => by cases it.weight <;> grind) 0 (by decide) _
    have hUnit : (0 : Rat) ≤ (items.filter fun it => !it.vis.isGone).foldl (fun acc it =>
        match it.weight with
        | some (wt, _) => if wt > 0 then max acc (max 0 (it.size.main containerAxis) / wt) else acc
        | none => acc) (0 : Rat) := by
      have hStep : ∀ (init : Rat) (_ : 0 ≤ init) (xs : List IdealItem),
          0 ≤ xs.foldl (fun acc it =>
            match it.weight with
            | some (wt, _) => if wt > 0 then max acc (max 0 (it.size.main containerAxis) / wt) else acc
            | none => acc) init := by
        intro init hi xs
        induction xs generalizing init with
        | nil => exact hi
        | cons x xs ih =>
          simp only [List.foldl_cons]
          apply ih
          cases x.weight with
          | none => exact hi
          | some p =>
            split
            · grind
            · exact hi
      exact hStep 0 (by decide) _
    have hProd : (0 : Rat) ≤ _ * _ := Rat.mul_nonneg hWt hUnit
    have hGaps : (0 : Rat) ≤ (if (items.filter fun it => !it.vis.isGone).length ≤ 1 then (0 : Rat)
        else (((items.filter fun it => !it.vis.isGone).length - 1 : Nat) : Rat) * arr.measureSpacing) := by
      split
      · decide
      · exact Rat.mul_nonneg (natCast_rat_nonneg _) hSp
    grind
  · exact hFoldMax _ 0 (by decide) _

/-- **Genuine Dynamic Relayout Boundary Soundness for `Linear` Containers**:
    if child `i`'s externally observed layout summary (`size`, `weight`, `alignBy`, `vis`) is
    unchanged by an internal subtree change, then `measureLinear` produces IDENTICAL container
    dimensions and IDENTICAL sibling placement rects! (Note `alignBy` is part of the summary.) -/
theorem ideal_linear_boundary_sound (axis : Axis) (arr : Arrange) (crossAlign : Align)
    (before after : List IdealItem) (oldChild newChild : IdealItem) (c : IdealConstraints)
    (hSize : newChild.size = oldChild.size)
    (hWeight : newChild.weight = oldChild.weight)
    (hAlign : newChild.alignBy = oldChild.alignBy)
    (hVis : newChild.vis = oldChild.vis)
    (hId : newChild.id = oldChild.id)
    (hZ : newChild.zIndex = oldChild.zIndex)
    (hInt : newChild.interactive = oldChild.interactive) :
    measureLinear axis arr crossAlign (before ++ newChild :: after) c =
      measureLinear axis arr crossAlign (before ++ oldChild :: after) c := by
  have hInp : LinearInput.ofItem axis newChild = LinearInput.ofItem axis oldChild := by
    unfold LinearInput.ofItem
    rw [hId, hSize, hWeight, hAlign, hVis, hZ, hInt]
  unfold measureLinear
  simp only [List.map_append, List.map_cons, hInp]

end RemoteLayout.IdealSpec
