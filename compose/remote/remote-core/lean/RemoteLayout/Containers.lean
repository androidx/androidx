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
  Specialized compositional containers (`Collapsible`, `FitBox`, `Box`, `Flow`, `State`)
  and z-order hit-testing (`zOrderHitTest`), with universal invariants.
-/
import RemoteLayout.Linear

namespace RemoteLayout.IdealSpec

open RemoteLayout

/-! ## Generic Stable Insertion Sort (shared by `Collapsible` priority and `zIndex` paint order) -/

def stableInsertBy {α : Type} (le : α → α → Bool) (x : α) : List α → List α
  | [] => [x]
  | y :: ys => if le x y then x :: y :: ys else y :: stableInsertBy le x ys

def stableSortBy {α : Type} (le : α → α → Bool) : List α → List α
  | [] => []
  | x :: xs => stableInsertBy le x (stableSortBy le xs)

private theorem mem_stableInsertBy {α : Type} (le : α → α → Bool) (x z : α) (ys : List α) :
    z ∈ stableInsertBy le x ys ↔ z = x ∨ z ∈ ys := by
  induction ys with
  | nil => simp [stableInsertBy]
  | cons y ys ih =>
    unfold stableInsertBy
    split
    · simp [List.mem_cons]
    · simp only [List.mem_cons, ih]
      grind

theorem mem_stableSortBy {α : Type} (le : α → α → Bool) (z : α) (xs : List α) :
    z ∈ stableSortBy le xs ↔ z ∈ xs := by
  induction xs with
  | nil => simp [stableSortBy]
  | cons x xs ih =>
    simp only [stableSortBy, mem_stableInsertBy, List.mem_cons, ih]

/-! ## Arbitrary-Depth Axis-Polymorphic `Collapsible` Container -/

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

def collapsibleSort (xs : List CollapsibleNode) : List CollapsibleNode :=
  stableSortBy collapsiblePrioGe xs

private theorem collapsibleInsert_listSize (x : CollapsibleNode) (ys : List CollapsibleNode) :
    CollapsibleNode.listSize (stableInsertBy collapsiblePrioGe x ys) =
      1 + x.size + CollapsibleNode.listSize ys := by
  induction ys with
  | nil => rfl
  | cons y ys ih =>
    unfold stableInsertBy
    split
    · rfl
    · simp only [CollapsibleNode.listSize, ih]; omega

private theorem collapsibleSort_listSize (xs : List CollapsibleNode) :
    CollapsibleNode.listSize (collapsibleSort xs) = CollapsibleNode.listSize xs := by
  unfold collapsibleSort
  induction xs with
  | nil => rfl
  | cons x xs ih =>
    simp only [stableSortBy, collapsibleInsert_listSize, CollapsibleNode.listSize, ih]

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
    - Probes nested same-axis groups against remaining main-axis budget `max 0 (limit - used - gap)`.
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
    total consumed main-axis span always lies in `[0, limit]`. -/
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
          generalize (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hCost : 0 ≤ (match it.weight with
            | some _ => max 0 (it.minSize.main axis)
            | none => max 0 (it.size.main axis)) := by cases it.weight <;> grind
          generalize (match it.weight with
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
          generalize (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hEffPad : 0 ≤ max 0 padMain := by grind
          generalize max 0 padMain = effPad at hEffPad ⊢
          have hInner :=
            ideal_collapsible_tree_budget_sound axis
              (max 0 (max 0 (limit - used - gap) - effPad)) innerSp innerChildren (by grind)
          generalize collapsibleSelectTree axis (max 0 (max 0 (limit - used - gap) - effPad))
              innerSp innerChildren = innerRes at hInner ⊢
          by_cases hHid : innerRes.selfHidden = true
          · simp only [hHid, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hHid, Bool.false_eq_true, ↓reduceIte]
            have hCost : 0 ≤ effPad + innerRes.usedMain := by grind
            generalize effPad + innerRes.usedMain = cost at hCost ⊢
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

/-- **Universal `Collapsible` Preserves `INVISIBLE`**: any surviving `INVISIBLE` item (fitting
    within `limit`) retains `vis = .invisible` and keeps `selfHidden = false`! -/
theorem ideal_collapsible_preserves_invisible (axis : Axis) (limit sp : Rat) (it : IdealItem)
    (hVis : it.vis = .invisible)
    (hFit : (match it.weight with
      | some _ => max 0 (it.minSize.main axis)
      | none => max 0 (it.size.main axis)) ≤ limit) :
    let r := collapsibleSelect axis limit sp [it]
    r.items.map IdealItem.vis = [.invisible] ∧ r.selfHidden = false := by
  have hNotOver : ¬ ((0 : Rat) + 0 + (match it.weight with
      | some _ => max 0 (it.minSize.main axis)
      | none => max 0 (it.size.main axis)) > limit) := by grind
  unfold collapsibleSelect collapsibleSelectTree collapsibleSort
  simp [stableSortBy, stableInsertBy, collapsibleSelectTreeGo, CollapsibleNode.vis,
    hVis, Visibility.isGone, hNotOver, CollapsibleNode.id]

/-- **Universal `Collapsible` Overflow Self-Hide**: when a single active item exceeds `limit`,
    `selfHidden = true` and its output visibility becomes `.gone`. -/
theorem ideal_collapsible_overflow_selfHides (axis : Axis) (limit sp : Rat) (it : IdealItem)
    (hNotGone : it.vis.isGone = false)
    (hOver : limit < (match it.weight with
      | some _ => max 0 (it.minSize.main axis)
      | none => max 0 (it.size.main axis))) :
    let r := collapsibleSelect axis limit sp [it]
    r.selfHidden = true ∧ r.items.map IdealItem.vis = [.gone] := by
  have hGt : (0 : Rat) + 0 + (match it.weight with
      | some _ => max 0 (it.minSize.main axis)
      | none => max 0 (it.size.main axis)) > limit := by grind
  unfold collapsibleSelect collapsibleSelectTree collapsibleSort
  simp [stableSortBy, stableInsertBy, collapsibleSelectTreeGo, CollapsibleNode.vis,
    hNotGone, hGt, CollapsibleNode.id]

/-! ## `FitBox` Container -/

/-- Clean `FitBox` selector: picks first non-GONE candidate fitting `(maxW, maxH)`. -/
structure FitBoxResult where
  selectedId : Option Nat
  selfHidden : Bool
deriving Repr, DecidableEq, Inhabited

def fitBoxSelect (maxW maxH : Rat) (candidates : List IdealItem) : FitBoxResult :=
  let picked := candidates.find? fun it =>
    !it.vis.isGone && decide (it.size.x ≤ maxW) && decide (it.size.y ≤ maxH)
  { selectedId := picked.map IdealItem.id, selfHidden := picked.isNone }

/-- **Universal `FitBox` Empty/No-Fit Self-Hide Law**:
    `selfHidden = true` if and only if no candidate is non-`GONE` and fits within `maxW × maxH`. -/
theorem ideal_fitBox_none_fits_selfHides (maxW maxH : Rat) (candidates : List IdealItem) :
    (fitBoxSelect maxW maxH candidates).selfHidden = true ↔
      ∀ it ∈ candidates, it.vis.isGone = true ∨ maxW < it.size.x ∨ maxH < it.size.y := by
  unfold fitBoxSelect
  simp only [Option.isNone_iff_eq_none, List.find?_eq_none, Bool.and_eq_true, Bool.not_eq_true',
    decide_eq_true_eq, not_and]
  constructor
  · intro h it hMem
    by_cases hg : it.vis.isGone = true
    · exact Or.inl hg
    · have hgf : it.vis.isGone = false := by cases hv : it.vis.isGone <;> simp_all
      by_cases hx : it.size.x ≤ maxW
      · have hNotY := h it hMem ⟨hgf, hx⟩
        exact Or.inr (Or.inr (by grind))
      · exact Or.inr (Or.inl (by grind))
  · intro h it hMem ⟨hgf, hx⟩ hy
    rcases h it hMem with hg | hgx | hgy
    · simp [hg] at hgf
    · grind
    · grind

/-- **Universal `FitBox` Selection Soundness**: whenever `selectedId = some id`, there is a
    non-`GONE` candidate in `candidates` with that `id` whose size fits `maxW × maxH`. -/
theorem ideal_fitBox_selected_fits_and_active (maxW maxH : Rat) (candidates : List IdealItem)
    (id : Nat) (hSel : (fitBoxSelect maxW maxH candidates).selectedId = some id) :
    ∃ it ∈ candidates, it.id = id ∧ it.vis.isGone = false ∧
      it.size.x ≤ maxW ∧ it.size.y ≤ maxH := by
  unfold fitBoxSelect at hSel
  cases hf : candidates.find? (fun it =>
      !it.vis.isGone && decide (it.size.x ≤ maxW) && decide (it.size.y ≤ maxH)) with
  | none => simp [hf] at hSel
  | some it =>
    simp only [hf, Option.map_some, Option.some.injEq] at hSel
    have hMem := List.mem_of_find?_eq_some hf
    have hPred := List.find?_some hf
    simp only [Bool.and_eq_true, Bool.not_eq_true', decide_eq_true_eq] at hPred
    exact ⟨it, hMem, hSel, hPred.1.1, hPred.1.2, hPred.2⟩

/-! ## `BoxLayout` Container -/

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

/-- Unified `BoxLayout` measurement & 9-way alignment placement. -/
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

/-! ## `FlowLayout` Container -/

private def flowExceeds (maxOpt : Option Rat) (cand : Rat) : Bool :=
  match maxOpt with | none => false | some m => decide (cand > m)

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

/-- Line segmentation for `FlowLayout` matching `FlowLayout.segmentComponentsCompositional`. -/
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
      if !curRow.isEmpty && (flowExceeds maxW candW || decide (curRow.length ≥ maxItems)) then
        if decide (rows.length + 1 ≥ maxLines) || flowExceeds maxH (curTotalH + curRowMaxH + compH) then
          segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH true rest
        else
          segmentFlowLoop maxW maxH gap maxItems maxLines (rows ++ [curRow]) [it] compW compH
            (curTotalH + curRowMaxH) false rest
      else if curRow.isEmpty && (maxLines == 0 || maxItems == 0 || flowExceeds maxH (curTotalH + compH)) then
        segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH true rest
      else
        segmentFlowLoop maxW maxH gap maxItems maxLines rows (curRow ++ [it]) candW
          (max curRowMaxH compH) curTotalH false rest

/-- Segment non-`GONE` flow items into non-empty rows. -/
def segmentFlow (maxW maxH : Option Rat) (hArr : Arrange) (maxItems maxLines : Nat)
    (items : List IdealItem) : List (List IdealItem) :=
  (segmentFlowLoop maxW maxH hArr.measureSpacing maxItems maxLines [] [] 0 0 0 false items).filter
    fun row => !row.isEmpty

private def placeFlowRowGo (posY stepGap curX : Rat) : List PlacedChild → List PlacedChild
  | [] => []
  | ch :: rest =>
    { ch with rect := ⟨curX, posY + ch.rect.y, ch.rect.w, ch.rect.h⟩ } ::
      placeFlowRowGo posY stepGap (curX + ch.rect.w + stepGap) rest

/-- Place one already-measured row of `FlowLayout` children across `selfW` at vertical offset
    `posY`, preserving each child's within-row cross-axis `y` offset computed by `measureLinear`
    (so both standard `vAlign` and `alignBy` baseline offsets survive row placement). -/
def placeFlowRow (hArr : Arrange) (selfW posY : Rat)
    (chs : List PlacedChild) : List PlacedChild :=
  let sumW := chs.foldl (fun acc ch => acc + ch.rect.w) (0 : Rat)
  let (startX, stepGap) := hArr.params selfW sumW chs.length
  placeFlowRowGo posY stepGap startX chs

/-- Unified `FlowLayout` measurement & multi-row placement. -/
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
    | r :: rs => placeFlowRow hArr selfW curY r.children ++ placeAll (curY + r.h) rs
  { w := selfW, h := selfH, contentW := selfW, contentH := selfH,
    children := placeAll startY rowMeasures }

/-- **`FlowLayout` Constraint Adherence**. -/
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
    · have hgf : x.vis.isGone = false := by cases h : x.vis.isGone <;> simp_all
      simp only [List.filter_cons, hgf, Bool.not_false, ↓reduceIte]
      simp only [segmentFlowLoop, hgf, Bool.false_eq_true, ↓reduceIte, ih]

/-- **`FlowLayout` `GONE` Transparency**. -/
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
      simp [List.filter]; omega
    | cons _ _ =>
      simp only [List.isEmpty_cons, Bool.false_eq_true, ↓reduceIte] at hle
      simp [List.filter]; omega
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
              simp only [Bool.or_eq_true, decide_eq_true_eq, not_or] at hNotOver; omega
            apply ih
            · intro h; exact Bool.noConfusion h
            · simp only [List.length_append, List.length_singleton, List.isEmpty_cons,
                Bool.false_eq_true, ↓reduceIte]; omega
        · split
          · exact ih _ _ _ _ _ _ hemp hle
          · rename_i hEmptyOver
            apply ih
            · intro h; cases curRow <;> exact Bool.noConfusion h
            · cases curRow with
              | nil =>
                have hrowsNil : rows = [] := hemp rfl
                subst hrowsNil
                simp only [List.isEmpty_nil, Bool.true_and, Bool.or_eq_true, beq_iff_eq,
                  not_or] at hEmptyOver
                simp only [List.length_nil, List.nil_append, List.isEmpty_cons,
                  Bool.false_eq_true, ↓reduceIte]; omega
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

private theorem segmentFlowLoop_row_len_le (maxW maxH : Option Rat) (gap : Rat)
    (maxItems maxLines : Nat) (items : List IdealItem) :
    ∀ rows curRow curW curRowMaxH curTotalH overflow,
      (∀ r ∈ rows, r.length ≤ maxItems) →
      curRow.length ≤ maxItems →
      ∀ r ∈ segmentFlowLoop maxW maxH gap maxItems maxLines rows curRow curW curRowMaxH curTotalH
          overflow items,
        r.length ≤ maxItems := by
  induction items with
  | nil =>
    intro rows curRow _ _ _ _ hRows hCur r hMem
    simp only [segmentFlowLoop, List.mem_append, List.mem_singleton] at hMem
    rcases hMem with hIn | rfl
    · exact hRows r hIn
    · exact hCur
  | cons x xs ih =>
    intro rows curRow curW curRowMaxH curTotalH overflow hRows hCur
    simp only [segmentFlowLoop]
    by_cases hg : x.vis.isGone = true
    · simp only [hg, ↓reduceIte]; exact ih _ _ _ _ _ _ hRows hCur
    · simp only [hg, Bool.false_eq_true, ↓reduceIte]
      by_cases hov : overflow = true
      · simp only [hov, ↓reduceIte]; exact ih _ _ _ _ _ _ hRows hCur
      · simp only [hov, Bool.false_eq_true, ↓reduceIte]
        split
        · rename_i hWrap
          split
          · exact ih _ _ _ _ _ _ hRows hCur
          · apply ih
            · intro r hMem
              simp only [List.mem_append, List.mem_singleton] at hMem
              rcases hMem with hIn | rfl
              · exact hRows r hIn
              · exact hCur
            · cases curRow with
              | nil => simp at hWrap
              | cons _ _ => simp only [List.length_cons] at hCur; simp; omega
        · rename_i hNoWrap
          split
          · exact ih _ _ _ _ _ _ hRows hCur
          · rename_i hNoEmptyOver
            apply ih _ _ _ _ _ _ hRows
            cases curRow with
            | nil =>
              simp only [List.isEmpty_nil, Bool.true_and, Bool.or_eq_true, beq_iff_eq,
                not_or] at hNoEmptyOver
              simp only [List.nil_append, List.length_singleton]
              omega
            | cons y ys =>
              simp only [List.isEmpty_cons, Bool.not_false, Bool.true_and, Bool.or_eq_true,
                decide_eq_true_eq, not_or] at hNoWrap
              simp only [List.length_append, List.length_singleton]
              omega

/-- **Universal `FlowLayout` `maxItems` Bound**: every row emitted by `segmentFlow` contains at
    most `maxItems` items. -/
theorem ideal_flow_respects_maxItems (maxW maxH : Option Rat) (hArr : Arrange)
    (maxItems maxLines : Nat) (items : List IdealItem) :
    ∀ row ∈ segmentFlow maxW maxH hArr maxItems maxLines items, row.length ≤ maxItems := by
  intro row hMem
  unfold segmentFlow at hMem
  have hIn := (List.mem_filter.mp hMem).1
  exact segmentFlowLoop_row_len_le maxW maxH hArr.measureSpacing maxItems maxLines items
    [] [] 0 0 0 false (fun _ h => by cases h) (by simp) row hIn

private theorem placeFlowRowGo_mem (posY stepGap curX : Rat) (chs : List PlacedChild)
    (p : PlacedChild) (hMem : p ∈ placeFlowRowGo posY stepGap curX chs) :
    ∃ ch ∈ chs, p.id = ch.id ∧ p.rect.y = posY + ch.rect.y ∧
      p.rect.w = ch.rect.w ∧ p.rect.h = ch.rect.h ∧ p.vis = ch.vis := by
  induction chs generalizing curX with
  | nil => simp [placeFlowRowGo] at hMem
  | cons ch rest ih =>
    simp only [placeFlowRowGo, List.mem_cons] at hMem
    rcases hMem with rfl | hTail
    · exact ⟨ch, List.mem_cons_self, rfl, rfl, rfl, rfl, rfl⟩
    · rcases ih (curX + ch.rect.w + stepGap) hTail with ⟨c', hIn, hid, hy, hw, hh, hvis⟩
      exact ⟨c', List.mem_cons_of_mem _ hIn, hid, hy, hw, hh, hvis⟩

/-- **Universal `FlowLayout` Row Y-Shift Preservation**: `placeFlowRow` shifts each child's
    within-row cross-axis `y` offset by `posY` without altering its `id`, size, or visibility. -/
theorem ideal_flow_row_preserves_y_shift (hArr : Arrange) (selfW posY : Rat)
    (chs : List PlacedChild) (p : PlacedChild)
    (hMem : p ∈ placeFlowRow hArr selfW posY chs) :
    ∃ ch ∈ chs, p.id = ch.id ∧ p.rect.y = posY + ch.rect.y ∧
      p.rect.w = ch.rect.w ∧ p.rect.h = ch.rect.h ∧ p.vis = ch.vis := by
  unfold placeFlowRow at hMem
  exact placeFlowRowGo_mem posY _ _ chs p hMem

private theorem placeLinearMeasured_input_mem (alignedBefore finalCross stepGap : Rat)
    (crossAlign : Align) (curM : Rat) (ms : List (LinearInput × Rat × Rat))
    (it : LinearInput) (pM pC m cr : Rat)
    (hMem : (it, pM, pC, m, cr) ∈
      placeLinearMeasured alignedBefore finalCross stepGap crossAlign curM ms) :
    ∃ m' cr', (it, m', cr') ∈ ms := by
  induction ms generalizing curM with
  | nil => simp [placeLinearMeasured] at hMem
  | cons x xs ih =>
    rcases x with ⟨it', m', cr'⟩
    unfold placeLinearMeasured at hMem
    by_cases hg : it'.vis.isGone = true
    · simp only [hg, ↓reduceIte] at hMem
      rcases ih curM hMem with ⟨a, b, hIn⟩
      exact ⟨a, b, List.mem_cons_of_mem _ hIn⟩
    · simp only [hg, Bool.false_eq_true, ↓reduceIte, List.mem_cons] at hMem
      rcases hMem with hEq | hTail
      · rcases hEq with ⟨rfl, rfl, rfl, rfl, rfl⟩
        exact ⟨m, cr, List.mem_cons_self⟩
      · rcases ih (curM + m' + stepGap) hTail with ⟨a, b, hIn⟩
        exact ⟨a, b, List.mem_cons_of_mem _ hIn⟩

private theorem measureLinearFixedPass_input_mem (crossMax : Option Rat) (sp : Rat)
    (rem : Option Rat) (inputs : List LinearInput) (x : LinearInput × Option (Rat × Rat))
    (hMem : x ∈ (measureLinearFixedPass crossMax sp rem inputs).2) :
    x.1 ∈ inputs := by
  induction inputs generalizing rem with
  | nil => simp [measureLinearFixedPass] at hMem
  | cons it rest ih =>
    unfold measureLinearFixedPass at hMem
    by_cases hg : it.vis.isGone = true
    · simp only [hg, ↓reduceIte, List.mem_cons] at hMem
      rcases hMem with rfl | hTail
      · exact List.mem_cons_self
      · exact List.mem_cons_of_mem _ (ih rem hTail)
    · simp only [hg, Bool.false_eq_true, ↓reduceIte] at hMem
      by_cases hw : it.weight.isSome = true
      · simp only [hw, ↓reduceIte, List.mem_cons] at hMem
        rcases hMem with rfl | hTail
        · exact List.mem_cons_self
        · exact List.mem_cons_of_mem _ (ih rem hTail)
      · simp only [hw, Bool.false_eq_true, ↓reduceIte, List.mem_cons] at hMem
        rcases hMem with rfl | hTail
        · exact List.mem_cons_self
        · exact List.mem_cons_of_mem _ (ih _ hTail)

private theorem measureLinearCore_input_mem (mainB crossB : AxisBounds) (arr : Arrange)
    (crossAlign : Align) (inputs : List LinearInput)
    (it : LinearInput) (pM pC m cr : Rat)
    (hMem : (it, pM, pC, m, cr) ∈ (measureLinearCore mainB crossB arr crossAlign inputs).2.2) :
    it ∈ inputs := by
  unfold measureLinearCore at hMem
  dsimp only at hMem
  rcases placeLinearMeasured_input_mem _ _ _ _ _ _ _ _ _ _ _ hMem with ⟨m', cr', hIn⟩
  rw [List.mem_map] at hIn
  rcases hIn with ⟨⟨itx, opt⟩, hx, hEq⟩
  have hIt : itx = it := by
    cases opt with
    | some p =>
      rcases p with ⟨pm, pcr⟩
      have hFst := congrArg Prod.fst hEq
      exact hFst
    | none =>
      cases hw : itx.weight with
      | none =>
        simp only [hw] at hEq
        exact congrArg Prod.fst hEq
      | some w =>
        rcases w with ⟨wt, fill⟩
        simp only [hw] at hEq
        exact congrArg Prod.fst hEq
  subst hIt
  exact measureLinearFixedPass_input_mem _ _ _ _ _ hx

/-- **Universal `FlowLayout` Row `alignBy` Baseline Equality Law**:
    for any flow row `row` measured by `measureLinear .horizontal` and placed at vertical offset
    `posY` via `placeFlowRow`, any two placed children `p1, p2` whose `row` entries specify
    `alignBy = some b1` and `alignBy = some b2` align to the exact same y-coordinate
    (`p1.rect.y + b1 = p2.rect.y + b2`). -/
theorem ideal_flow_alignBy_row_baselines_equal (hArr : Arrange) (vAlign : Align)
    (selfW posY : Rat) (row : List IdealItem) (rowC : IdealConstraints)
    (p1 p2 : PlacedChild) (b1 b2 : Rat)
    (hMem1 : p1 ∈ placeFlowRow hArr selfW posY
      (measureLinear .horizontal hArr vAlign row rowC).children)
    (hMem2 : p2 ∈ placeFlowRow hArr selfW posY
      (measureLinear .horizontal hArr vAlign row rowC).children)
    (hb1 : ∀ it ∈ row, it.id = p1.id → it.alignBy = some b1)
    (hb2 : ∀ it ∈ row, it.id = p2.id → it.alignBy = some b2) :
    p1.rect.y + b1 = p2.rect.y + b2 := by
  rcases ideal_flow_row_preserves_y_shift hArr selfW posY _ p1 hMem1 with
    ⟨ch1, hCh1, hid1, hy1, _, _, _⟩
  rcases ideal_flow_row_preserves_y_shift hArr selfW posY _ p2 hMem2 with
    ⟨ch2, hCh2, hid2, hy2, _, _, _⟩
  unfold measureLinear at hCh1 hCh2
  dsimp only at hCh1 hCh2
  rw [List.mem_map] at hCh1 hCh2
  rcases hCh1 with ⟨⟨it1, pM1, pC1, m1, c1⟩, hCore1, hEq1⟩
  rcases hCh2 with ⟨⟨it2, pM2, pC2, m2, c2⟩, hCore2, hEq2⟩
  have hIn1 := measureLinearCore_input_mem _ _ _ _ _ _ _ _ _ _ hCore1
  have hIn2 := measureLinearCore_input_mem _ _ _ _ _ _ _ _ _ _ hCore2
  rw [List.mem_map] at hIn1 hIn2
  rcases hIn1 with ⟨orig1, hOrig1, rfl⟩
  rcases hIn2 with ⟨orig2, hOrig2, rfl⟩
  have hId1 : orig1.id = p1.id := by
    rw [hid1, ← hEq1]; rfl
  have hId2 : orig2.id = p2.id := by
    rw [hid2, ← hEq2]; rfl
  have hA1 : (LinearInput.ofItem .horizontal orig1).alignBy = some b1 := by
    simp [LinearInput.ofItem, hb1 orig1 hOrig1 hId1]
  have hA2 : (LinearInput.ofItem .horizontal orig2).alignBy = some b2 := by
    simp [LinearInput.ofItem, hb2 orig2 hOrig2 hId2]
  have hEqBase := ideal_alignBy_baselines_equal _ _ _ _ _ _ _ _ _ _ _ _ _ _ _ _ _
    hCore1 hCore2 hA1 hA2
  have hY1 : ch1.rect.y = pC1 := by
    rw [← hEq1]; rfl
  have hY2 : ch2.rect.y = pC2 := by
    rw [← hEq2]; rfl
  grind

/-! ## `StateLayout` Index Normalization & Z-Order Hit-Testing -/

/-- Safe normalized state index for `StateLayout` (falls back to `0` on out-of-bounds index). -/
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
    · simp only [Option.some.injEq] at hk; subst hk; omega
    · rename_i hIn
      simp only [Option.some.injEq] at hk; subst hk
      simp only [Bool.or_eq_true, decide_eq_true_eq, not_or] at hIn; omega

/-- Ascending `zIndex` paint order over visible children (stable on ties). -/
def zOrderPaintOrder (children : List PlacedChild) : List PlacedChild :=
  stableSortBy (fun a b => decide (a.zIndex ≤ b.zIndex))
    (children.filter fun c => c.vis == .visible)

/-- Topmost-visible-interactive z-order hit-test. -/
def zOrderHitTest (children : List PlacedChild) (px py : Rat) : Option Nat :=
  ((zOrderPaintOrder children).reverse.find? fun c => c.interactive && c.rect.contains px py).map
    PlacedChild.id

/-- **Universal Z-Order Hit Soundness**: whenever `zOrderHitTest children px py = some id`,
    there exists a child in `children` with that `id` that is `.visible`, `interactive = true`,
    and whose `rect` contains `(px, py)`. -/
theorem ideal_zOrderHitTest_sound (children : List PlacedChild) (px py : Rat) (id : Nat)
    (hHit : zOrderHitTest children px py = some id) :
    ∃ c ∈ children, c.id = id ∧ c.vis = .visible ∧ c.interactive = true ∧
      c.rect.contains px py = true := by
  unfold zOrderHitTest at hHit
  cases hf : (zOrderPaintOrder children).reverse.find?
      (fun c => c.interactive && c.rect.contains px py) with
  | none => simp [hf] at hHit
  | some c =>
    simp only [hf, Option.map_some, Option.some.injEq] at hHit
    have hMemRev := List.mem_of_find?_eq_some hf
    have hMemPaint := List.mem_reverse.mp hMemRev
    unfold zOrderPaintOrder at hMemPaint
    rw [mem_stableSortBy] at hMemPaint
    have hFilt := List.mem_filter.mp hMemPaint
    have hPred := List.find?_some hf
    simp only [Bool.and_eq_true] at hPred
    exact ⟨c, hFilt.1, hHit, beq_iff_eq.mp hFilt.2, hPred.1, hPred.2⟩

/-- **Universal Z-Order Last-Painted-Is-First-Hit**: if the topmost (last) child in
    `zOrderPaintOrder children` is interactive and contains `(px, py)`, `zOrderHitTest`
    deterministically returns that topmost child's `id`. -/
theorem ideal_zOrderHitTest_last_painted_is_first_hit (children : List PlacedChild)
    (below : List PlacedChild) (top : PlacedChild) (px py : Rat)
    (hPaint : zOrderPaintOrder children = below ++ [top])
    (hInt : top.interactive = true)
    (hCont : top.rect.contains px py = true) :
    zOrderHitTest children px py = some top.id := by
  unfold zOrderHitTest
  rw [hPaint, List.reverse_append]
  simp [hInt, hCont]

end RemoteLayout.IdealSpec
