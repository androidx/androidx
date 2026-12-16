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

/-! ## Adaptive / Autosize Subtrees (`CoreText` `mAutosize = true`, b/564054337)

  Models budget-adaptive vertical subtrees wrapped inside arbitrary `Column` / `Box` trees with
  padding, `spacedBy`, fixed siblings, and optional explicit `exactH` constraints:
  - `AdaptiveNode.unboundedCost`: natural height under `Float.MAX_VALUE` (autosize picks `maxH`).
  - `AdaptiveNode.minCost`: minimum height via `CompositionalMeasurePolicy.computeIntrinsic`
    (every active autosize leaf measures at `minFontSize`, while fixed siblings and explicit
    `exactH` modifiers retain their full size).
  - `AdaptiveNode.measureAdaptive`: sequential Jetpack Compose `Column`/`Box` budget pass
    matching `CompositionalLinearMeasure.measureLinear`. -/

/-- Recursive vertical subtree inside a `Collapsible` container with fixed and autosize leaves. -/
inductive AdaptiveNode where
  | fixed (id : Nat) (h : Rat) (vis : Visibility := .visible)
  | autosize (id : Nat) (minH maxH : Rat) (vis : Visibility := .visible)
  | col (id : Nat) (padMain sp : Rat) (exactH : Option Rat := none)
      (vis : Visibility := .visible) (children : List AdaptiveNode)
  | box (id : Nat) (padMain : Rat) (exactH : Option Rat := none)
      (vis : Visibility := .visible) (children : List AdaptiveNode)
deriving Repr, Inhabited

def AdaptiveNode.id : AdaptiveNode → Nat
  | .fixed id _ _ => id
  | .autosize id _ _ _ => id
  | .col id _ _ _ _ _ => id
  | .box id _ _ _ _ => id

def AdaptiveNode.vis : AdaptiveNode → Visibility
  | .fixed _ _ vis => vis
  | .autosize _ _ _ vis => vis
  | .col _ _ _ _ vis _ => vis
  | .box _ _ _ vis _ => vis

/-- Outer main-axis modifier wrapper (`exactH` overrides inner size; otherwise `max 0 pad + inner`). -/
def wrapAdaptiveOuter (padMain : Rat) (exactH : Option Rat) (innerH : Rat) : Rat :=
  match exactH with
  | some eh => max 0 eh
  | none => max 0 padMain + max 0 innerH

/-- Number of non-`GONE` nodes in a sibling list. -/
def AdaptiveNode.activeCount : List AdaptiveNode → Nat
  | [] => 0
  | n :: ns => (if n.vis.isGone then 0 else 1) + AdaptiveNode.activeCount ns

mutual
/-- Returns `true` iff `n` is or contains an active (non-`GONE`) autosize leaf. -/
def AdaptiveNode.hasAdaptive : AdaptiveNode → Bool
  | .fixed _ _ _ => false
  | .autosize _ _ _ vis => !vis.isGone
  | .col _ _ _ _ vis chs => if vis.isGone then false else AdaptiveNode.listHasAdaptive chs
  | .box _ _ _ vis chs => if vis.isGone then false else AdaptiveNode.listHasAdaptive chs

def AdaptiveNode.listHasAdaptive : List AdaptiveNode → Bool
  | [] => false
  | n :: ns => n.hasAdaptive || AdaptiveNode.listHasAdaptive ns
end

mutual
/-- Natural height under unbounded (`Float.MAX_VALUE`) main-axis probe: autosize picks `maxH`. -/
def AdaptiveNode.unboundedCost : AdaptiveNode → Rat
  | .fixed _ h vis => if vis.isGone then 0 else max 0 h
  | .autosize _ minH maxH vis =>
    if vis.isGone then 0 else max (max 0 minH) (max 0 maxH)
  | .col _ padMain sp exactH vis chs =>
    if vis.isGone then 0
    else wrapAdaptiveOuter padMain exactH (AdaptiveNode.colUnboundedInner (max 0 sp) chs)
  | .box _ padMain exactH vis chs =>
    if vis.isGone then 0
    else wrapAdaptiveOuter padMain exactH (AdaptiveNode.boxUnboundedInner chs)

def AdaptiveNode.colUnboundedInner (effSp : Rat) : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs =>
    if c.vis.isGone then AdaptiveNode.colUnboundedInner effSp cs
    else
      let rest := AdaptiveNode.colUnboundedInner effSp cs
      if AdaptiveNode.activeCount cs > 0 then c.unboundedCost + effSp + rest
      else c.unboundedCost

def AdaptiveNode.boxUnboundedInner : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs => max c.unboundedCost (AdaptiveNode.boxUnboundedInner cs)
end

mutual
/-- Minimum main-axis height when every active autosize leaf shrinks to `minFontSize` (`minH`)
    while fixed siblings and explicit `exactH` constraints retain their full size. -/
def AdaptiveNode.minCost : AdaptiveNode → Rat
  | .fixed _ h vis => if vis.isGone then 0 else max 0 h
  | .autosize _ minH _ vis => if vis.isGone then 0 else max 0 minH
  | .col _ padMain sp exactH vis chs =>
    if vis.isGone then 0
    else wrapAdaptiveOuter padMain exactH (AdaptiveNode.colMinInner (max 0 sp) chs)
  | .box _ padMain exactH vis chs =>
    if vis.isGone then 0
    else wrapAdaptiveOuter padMain exactH (AdaptiveNode.boxMinInner chs)

def AdaptiveNode.colMinInner (effSp : Rat) : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs =>
    if c.vis.isGone then AdaptiveNode.colMinInner effSp cs
    else
      let rest := AdaptiveNode.colMinInner effSp cs
      if AdaptiveNode.activeCount cs > 0 then c.minCost + effSp + rest
      else c.minCost

def AdaptiveNode.boxMinInner : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs => max c.minCost (AdaptiveNode.boxMinInner cs)
end

mutual
/-- Sequential budget-aware measure matching Jetpack Compose `RowColumnMeasurePolicy` and
    `CompositionalLinearMeasure.measureLinear` (no lookahead sibling reserve; children consume
    remaining budget sequentially and outer sizes clamp to `[0, max 0 budget]`). -/
def AdaptiveNode.measureAdaptive (budget : Rat) : AdaptiveNode → Rat
  | .fixed _ h vis => if vis.isGone then 0 else min (max 0 budget) (max 0 h)
  | .autosize _ minH maxH vis =>
    if vis.isGone then 0
    else min (max 0 budget) (max (max 0 minH) (max 0 maxH))
  | .col _ padMain sp exactH vis chs =>
    if vis.isGone then 0
    else match exactH with
      | some eh => min (max 0 budget) (max 0 eh)
      | none =>
        let effPad := max 0 padMain
        let inner := AdaptiveNode.colMeasureAdaptive (max 0 sp) (max 0 (budget - effPad)) chs
        min (max 0 budget) (effPad + inner)
  | .box _ padMain exactH vis chs =>
    if vis.isGone then 0
    else match exactH with
      | some eh => min (max 0 budget) (max 0 eh)
      | none =>
        let effPad := max 0 padMain
        let inner := AdaptiveNode.boxMeasureAdaptive (max 0 (budget - effPad)) chs
        min (max 0 budget) (effPad + inner)

def AdaptiveNode.colMeasureAdaptive (effSp : Rat) (rem : Rat) : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs =>
    if c.vis.isGone then AdaptiveNode.colMeasureAdaptive effSp rem cs
    else
      let cActual := c.measureAdaptive rem
      if AdaptiveNode.activeCount cs > 0 then
        cActual + effSp + AdaptiveNode.colMeasureAdaptive effSp (max 0 (rem - cActual - effSp)) cs
      else cActual

def AdaptiveNode.boxMeasureAdaptive (rem : Rat) : List AdaptiveNode → Rat
  | [] => 0
  | c :: cs => max (c.measureAdaptive rem) (AdaptiveNode.boxMeasureAdaptive rem cs)
end

mutual
theorem adaptiveNode_minCost_nonneg (n : AdaptiveNode) : 0 ≤ n.minCost := by
  cases n with
  | fixed _ h vis => unfold AdaptiveNode.minCost; split <;> grind
  | autosize _ minH _ vis => unfold AdaptiveNode.minCost; split <;> grind
  | col _ padMain sp exactH vis chs =>
    unfold AdaptiveNode.minCost
    split
    · decide
    · unfold wrapAdaptiveOuter; cases exactH <;> grind
  | box _ padMain exactH vis chs =>
    unfold AdaptiveNode.minCost
    split
    · decide
    · unfold wrapAdaptiveOuter; cases exactH <;> grind

private theorem adaptiveNode_colMinInner_nonneg (effSp : Rat) (hSp : 0 ≤ effSp)
    (chs : List AdaptiveNode) :
    0 ≤ AdaptiveNode.colMinInner effSp chs := by
  cases chs with
  | nil => unfold AdaptiveNode.colMinInner; decide
  | cons c cs =>
    unfold AdaptiveNode.colMinInner
    have hc := adaptiveNode_minCost_nonneg c
    have hcs := adaptiveNode_colMinInner_nonneg effSp hSp cs
    split
    · exact hcs
    · split <;> grind

private theorem adaptiveNode_boxMinInner_nonneg (chs : List AdaptiveNode) :
    0 ≤ AdaptiveNode.boxMinInner chs := by
  cases chs with
  | nil => unfold AdaptiveNode.boxMinInner; decide
  | cons c cs =>
    unfold AdaptiveNode.boxMinInner
    have hc := adaptiveNode_minCost_nonneg c
    have hcs := adaptiveNode_boxMinInner_nonneg cs
    grind
end

mutual
/-- **Universal Min-vs-Unbounded Ordering**: for every `AdaptiveNode` tree,
    `n.minCost ≤ n.unboundedCost`. -/
theorem adaptiveNode_minCost_le_unboundedCost (n : AdaptiveNode) :
    n.minCost ≤ n.unboundedCost := by
  cases n with
  | fixed _ h vis => unfold AdaptiveNode.minCost AdaptiveNode.unboundedCost; grind
  | autosize _ minH maxH vis =>
    unfold AdaptiveNode.minCost AdaptiveNode.unboundedCost
    split <;> grind
  | col _ padMain sp exactH vis chs =>
    unfold AdaptiveNode.minCost AdaptiveNode.unboundedCost
    split
    · decide
    · have hInner := adaptiveNode_colMinInner_le_unbounded (max 0 sp) (by grind) chs
      unfold wrapAdaptiveOuter; cases exactH <;> grind
  | box _ padMain exactH vis chs =>
    unfold AdaptiveNode.minCost AdaptiveNode.unboundedCost
    split
    · decide
    · have hInner := adaptiveNode_boxMinInner_le_unbounded chs
      unfold wrapAdaptiveOuter; cases exactH <;> grind

private theorem adaptiveNode_colMinInner_le_unbounded (effSp : Rat) (hSp : 0 ≤ effSp)
    (chs : List AdaptiveNode) :
    AdaptiveNode.colMinInner effSp chs ≤ AdaptiveNode.colUnboundedInner effSp chs := by
  cases chs with
  | nil => unfold AdaptiveNode.colMinInner AdaptiveNode.colUnboundedInner; decide
  | cons c cs =>
    unfold AdaptiveNode.colMinInner AdaptiveNode.colUnboundedInner
    have hc := adaptiveNode_minCost_le_unboundedCost c
    have hcs := adaptiveNode_colMinInner_le_unbounded effSp hSp cs
    split
    · exact hcs
    · split <;> grind

private theorem adaptiveNode_boxMinInner_le_unbounded (chs : List AdaptiveNode) :
    AdaptiveNode.boxMinInner chs ≤ AdaptiveNode.boxUnboundedInner chs := by
  cases chs with
  | nil => unfold AdaptiveNode.boxMinInner AdaptiveNode.boxUnboundedInner; decide
  | cons c cs =>
    unfold AdaptiveNode.boxMinInner AdaptiveNode.boxUnboundedInner
    have hc := adaptiveNode_minCost_le_unboundedCost c
    have hcs := adaptiveNode_boxMinInner_le_unbounded cs
    grind
end

theorem adaptiveNode_unboundedCost_nonneg (n : AdaptiveNode) : 0 ≤ n.unboundedCost := by
  have h1 := adaptiveNode_minCost_nonneg n
  have h2 := adaptiveNode_minCost_le_unboundedCost n
  grind

mutual
/-- **Universal Adaptive Measure Soundness**:
    for any arbitrary-depth `AdaptiveNode` tree `n` and any `budget`,
    `0 ≤ n.measureAdaptive budget ≤ max 0 budget` (never negative, never overflows `budget`). -/
theorem adaptiveNode_measureAdaptive_bounds (n : AdaptiveNode) (budget : Rat) :
    0 ≤ n.measureAdaptive budget ∧ n.measureAdaptive budget ≤ max 0 budget := by
  cases n with
  | fixed _ h vis =>
    unfold AdaptiveNode.measureAdaptive
    by_cases hG : vis.isGone = true
    · simp only [hG, ↓reduceIte]; grind
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]; grind
  | autosize _ minH maxH vis =>
    unfold AdaptiveNode.measureAdaptive
    by_cases hG : vis.isGone = true
    · simp only [hG, ↓reduceIte]; grind
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]; grind
  | col _ padMain sp exactH vis chs =>
    unfold AdaptiveNode.measureAdaptive
    by_cases hG : vis.isGone = true
    · simp only [hG, ↓reduceIte]; grind
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      cases exactH with
      | some eh => grind
      | none =>
        have hInner := adaptiveNode_colMeasureAdaptive_nonneg (max 0 sp) (by grind)
          (max 0 (budget - max 0 padMain)) chs
        grind
  | box _ padMain exactH vis chs =>
    unfold AdaptiveNode.measureAdaptive
    by_cases hG : vis.isGone = true
    · simp only [hG, ↓reduceIte]; grind
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      cases exactH with
      | some eh => grind
      | none =>
        have hInner := adaptiveNode_boxMeasureAdaptive_nonneg (max 0 (budget - max 0 padMain)) chs
        grind

private theorem adaptiveNode_colMeasureAdaptive_nonneg (effSp : Rat) (hSp : 0 ≤ effSp)
    (rem : Rat) (chs : List AdaptiveNode) :
    0 ≤ AdaptiveNode.colMeasureAdaptive effSp rem chs := by
  cases chs with
  | nil => unfold AdaptiveNode.colMeasureAdaptive; decide
  | cons c cs =>
    unfold AdaptiveNode.colMeasureAdaptive
    by_cases hG : c.vis.isGone = true
    · simp only [hG, ↓reduceIte]
      exact adaptiveNode_colMeasureAdaptive_nonneg effSp hSp rem cs
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      have hc := (adaptiveNode_measureAdaptive_bounds c rem).1
      have hcs := adaptiveNode_colMeasureAdaptive_nonneg effSp hSp
        (max 0 (rem - c.measureAdaptive rem - effSp)) cs
      split <;> grind

private theorem adaptiveNode_boxMeasureAdaptive_nonneg (rem : Rat) (chs : List AdaptiveNode) :
    0 ≤ AdaptiveNode.boxMeasureAdaptive rem chs := by
  cases chs with
  | nil => unfold AdaptiveNode.boxMeasureAdaptive; decide
  | cons c cs =>
    unfold AdaptiveNode.boxMeasureAdaptive
    have hc := (adaptiveNode_measureAdaptive_bounds c rem).1
    have hcs := adaptiveNode_boxMeasureAdaptive_nonneg rem cs
    grind
end

/-- **Sequential `[fixed, autosize]` Column Non-Squish Law**:
    inside a `Column(padMain, sp) { fixed(fixedH); autosize(minH, maxH) }` wrapper (the
    `ErrorLayout` shape), for any budget `budget ≥ minCost`, `measureAdaptive` preserves
    `minCost ≤ actual ≤ budget`. -/
theorem adaptiveNode_col_fixedThenAutosize_bounds (id1 id2 cid : Nat)
    (padMain sp fixedH minH maxH budget : Rat)
    (hFit : max 0 padMain + max 0 fixedH + max 0 sp + max 0 minH ≤ budget) :
    let n := AdaptiveNode.col cid padMain sp none .visible
      [.fixed id1 fixedH .visible, .autosize id2 minH maxH .visible]
    n.minCost ≤ n.measureAdaptive budget ∧ n.measureAdaptive budget ≤ budget := by
  dsimp only
  simp only [AdaptiveNode.minCost, AdaptiveNode.measureAdaptive, AdaptiveNode.colMinInner,
    AdaptiveNode.colMeasureAdaptive, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone,
    wrapAdaptiveOuter, Bool.false_eq_true, ↓reduceIte, Nat.add_zero]
  have h1 : (1 : Nat) > 0 := by omega
  have h0 : ¬ ((0 : Nat) > 0) := by omega
  simp only [h1, h0, ↓reduceIte]
  grind

/-- **Padded `Box { autosize }` Non-Squish Law**:
    wrapping an autosize leaf in a padded `Box(padMain)` preserves `minCost ≤ actual ≤ budget`
    for any fitting `budget ≥ minCost`. -/
theorem adaptiveNode_box_autosize_bounds (id1 bid : Nat)
    (padMain minH maxH budget : Rat)
    (hFit : max 0 padMain + max 0 minH ≤ budget) :
    let n := AdaptiveNode.box bid padMain none .visible [.autosize id1 minH maxH .visible]
    n.minCost ≤ n.measureAdaptive budget ∧ n.measureAdaptive budget ≤ budget := by
  dsimp only
  simp only [AdaptiveNode.minCost, AdaptiveNode.measureAdaptive, AdaptiveNode.boxMinInner,
    AdaptiveNode.boxMeasureAdaptive, Visibility.isGone, wrapAdaptiveOuter,
    Bool.false_eq_true, ↓reduceIte]
  grind

/-! ## Arbitrary-Depth Axis-Polymorphic `Collapsible` Container -/

/-- Arbitrary-depth node in a same-axis `Collapsible` tree: a flat leaf `IdealItem`, an adaptive
    vertical subtree (`AdaptiveNode`, b/564054337), or a nested same-axis collapsible group with
    main-axis inset `padMain` and inner spacing `sp`. -/
inductive CollapsibleNode where
  | leaf (item : IdealItem)
  | adaptive (node : AdaptiveNode) (priority : Option Rat := none)
  | group (id : Nat) (padMain : Rat) (sp : Rat) (priority : Option Rat)
      (vis : Visibility) (children : List CollapsibleNode)
deriving Repr, Inhabited

def CollapsibleNode.id : CollapsibleNode → Nat
  | .leaf it => it.id
  | .adaptive n _ => n.id
  | .group id .. => id

def CollapsibleNode.priority : CollapsibleNode → Option Rat
  | .leaf it => it.priority
  | .adaptive _ p => p
  | .group _ _ _ p .. => p

def CollapsibleNode.vis : CollapsibleNode → Visibility
  | .leaf it => it.vis
  | .adaptive n _ => n.vis
  | .group _ _ _ _ v _ => v

mutual
def CollapsibleNode.size : CollapsibleNode → Nat
  | .leaf _ => 1
  | .adaptive _ _ => 1
  | .group _ _ _ _ _ chs => 1 + CollapsibleNode.listSize chs

def CollapsibleNode.listSize : List CollapsibleNode → Nat
  | [] => 0
  | n :: ns => 1 + n.size + CollapsibleNode.listSize ns
end

mutual
/-- Returns `true` iff this `CollapsibleNode` contains any active autosize descendant. -/
def CollapsibleNode.hasAdaptive : CollapsibleNode → Bool
  | .leaf _ => false
  | .adaptive n _ => n.hasAdaptive
  | .group _ _ _ _ vis chs => if vis.isGone then false else CollapsibleNode.listHasAdaptive chs

def CollapsibleNode.listHasAdaptive : List CollapsibleNode → Bool
  | [] => false
  | n :: ns => n.hasAdaptive || CollapsibleNode.listHasAdaptive ns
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
/-- Unified arbitrary-depth axis-polymorphic `Collapsible` selector (`allowAdapt = true` is the
    fixed `CompositionalLinearMeasure.measureCollapsible`; `allowAdapt = false` is the pre-fix
    unbounded-only probe):
    - Sorts children in descending priority (`none` first), preserving declaration order on ties.
    - Accounts for `max 0 sp` spacing and uses `minSize` for weighted leaves.
    - Adapts overflowing vertical `.adaptive` subtrees whose `minCost` fits `remainingMain`.
    - Probes nested same-axis `.group` containers against remaining main-axis budget.
    - Exposes `selfHidden = (cnt == 0)` explicitly without mutating visibility state. -/
def collapsibleSelectTreeWith (allowAdapt : Bool) (axis : Axis) (limit sp : Rat)
    (nodes : List CollapsibleNode) : CollapsibleTreeResult :=
  let effSp := max 0 sp
  let (used, cnt, sortedSels) :=
    collapsibleSelectTreeGo allowAdapt axis limit effSp 0 0 false (collapsibleSort nodes)
  let lookup (nid : Nat) : CollapsibleTreeSelection :=
    (sortedSels.find? fun s => s.id == nid).getD ⟨nid, false, 0, []⟩
  { selections := nodes.map fun n => lookup n.id,
    usedMain := used,
    selfHidden := cnt == 0 }
termination_by 2 * CollapsibleNode.listSize nodes + 1
decreasing_by
  rw [collapsibleSort_listSize]; omega

def collapsibleSelectTreeGo (allowAdapt : Bool) (axis : Axis) (limit effSp : Rat)
    (used : Rat) (cnt : Nat) (overflow : Bool) :
    (nodes : List CollapsibleNode) → Rat × Nat × List CollapsibleTreeSelection
  | [] => (used, cnt, [])
  | ch :: rest =>
    if ch.vis.isGone then
      let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt overflow rest
      (u, k, ⟨ch.id, false, 0, []⟩ :: sel)
    else if overflow then
      let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt true rest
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
          let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt true rest
          (u, k, ⟨it.id, false, 0, []⟩ :: sel)
        else
          let (u, k, sel) :=
            collapsibleSelectTreeGo allowAdapt axis limit effSp (used + gap + cost) (cnt + 1) false rest
          (u, k, ⟨it.id, true, cost, []⟩ :: sel)
      | .adaptive node _ =>
        let unb := node.unboundedCost
        let cost :=
          if allowAdapt && axis == .vertical && decide (used + gap + unb > limit) &&
              node.hasAdaptive && decide (used + gap + node.minCost ≤ limit) then
            node.measureAdaptive rem
          else
            unb
        if used + gap + cost > limit then
          let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt true rest
          (u, k, ⟨node.id, false, 0, []⟩ :: sel)
        else
          let (u, k, sel) :=
            collapsibleSelectTreeGo allowAdapt axis limit effSp (used + gap + cost) (cnt + 1) false rest
          (u, k, ⟨node.id, true, cost, []⟩ :: sel)
      | .group id padMain innerSp _ _ innerChildren =>
        let effPad := max 0 padMain
        let innerBudget := max 0 (rem - effPad)
        let innerRes := collapsibleSelectTreeWith allowAdapt axis innerBudget innerSp innerChildren
        if innerRes.selfHidden then
          let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt true rest
          (u, k, ⟨id, false, 0, innerRes.selections⟩ :: sel)
        else
          let cost := effPad + innerRes.usedMain
          if used + gap + cost > limit then
            let (u, k, sel) := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt true rest
            (u, k, ⟨id, false, 0, innerRes.selections⟩ :: sel)
          else
            let (u, k, sel) :=
              collapsibleSelectTreeGo allowAdapt axis limit effSp (used + gap + cost) (cnt + 1) false rest
            (u, k, ⟨id, true, cost, innerRes.selections⟩ :: sel)
termination_by nodes => 2 * CollapsibleNode.listSize nodes
decreasing_by
  all_goals simp only [CollapsibleNode.listSize, CollapsibleNode.size]; omega
end

abbrev collapsibleSelectTree := collapsibleSelectTreeWith true
abbrev collapsibleSelectTreeBuggy := collapsibleSelectTreeWith false

mutual
/-- **Universal Arbitrary-Depth Collapsible Budget Soundness** (covering fixed/weighted leaves,
    adaptive autosize subtrees, and arbitrarily nested same-axis collapsible groups):
    total consumed main-axis span always lies in `[0, limit]`. -/
theorem ideal_collapsible_tree_budget_sound (allowAdapt : Bool) (axis : Axis) (limit sp : Rat)
    (nodes : List CollapsibleNode) (hLimit : 0 ≤ limit) :
    let r := collapsibleSelectTreeWith allowAdapt axis limit sp nodes
    0 ≤ r.usedMain ∧ r.usedMain ≤ limit := by
  unfold collapsibleSelectTreeWith
  exact collapsibleSelectTreeGo_bounds allowAdapt axis limit (max 0 sp) (by grind)
    0 0 false (collapsibleSort nodes) (by decide) hLimit
termination_by 2 * CollapsibleNode.listSize nodes + 1
decreasing_by
  rw [collapsibleSort_listSize]; omega

private theorem collapsibleSelectTreeGo_bounds (allowAdapt : Bool) (axis : Axis) (limit effSp : Rat)
    (hSp : 0 ≤ effSp) (used : Rat) (cnt : Nat) (overflow : Bool)
    (nodes : List CollapsibleNode) (h0 : 0 ≤ used) (hle : used ≤ limit) :
    let r := collapsibleSelectTreeGo allowAdapt axis limit effSp used cnt overflow nodes
    0 ≤ r.1 ∧ r.1 ≤ limit := by
  cases nodes with
  | nil => unfold collapsibleSelectTreeGo; exact ⟨h0, hle⟩
  | cons ch rest =>
    unfold collapsibleSelectTreeGo
    by_cases hG : ch.vis.isGone = true
    · simp only [hG, ↓reduceIte]
      exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt overflow rest h0 hle
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      by_cases hOv : overflow = true
      · simp only [hOv, ↓reduceIte]
        exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt true rest h0 hle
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
            exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hFit, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp
              (used + gap + cost) (cnt + 1) false rest (by grind) (by grind)
        | adaptive node prio =>
          dsimp only
          generalize (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hCost : 0 ≤ (if allowAdapt && axis == .vertical &&
              decide (used + gap + node.unboundedCost > limit) &&
              node.hasAdaptive && decide (used + gap + node.minCost ≤ limit) then
              node.measureAdaptive (max 0 (limit - used - gap)) else node.unboundedCost) := by
            split
            · exact (adaptiveNode_measureAdaptive_bounds node (max 0 (limit - used - gap))).1
            · exact adaptiveNode_unboundedCost_nonneg node
          generalize (if allowAdapt && axis == .vertical &&
              decide (used + gap + node.unboundedCost > limit) &&
              node.hasAdaptive && decide (used + gap + node.minCost ≤ limit) then
              node.measureAdaptive (max 0 (limit - used - gap)) else node.unboundedCost) = cost at hCost ⊢
          by_cases hFit : used + gap + cost > limit
          · simp only [hFit, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hFit, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp
              (used + gap + cost) (cnt + 1) false rest (by grind) (by grind)
        | group id padMain innerSp prio vis innerChildren =>
          dsimp only
          generalize (if cnt > 0 then effSp else 0) = gap at hGap ⊢
          have hEffPad : 0 ≤ max 0 padMain := by grind
          generalize max 0 padMain = effPad at hEffPad ⊢
          have hInner :=
            ideal_collapsible_tree_budget_sound allowAdapt axis
              (max 0 (max 0 (limit - used - gap) - effPad)) innerSp innerChildren (by grind)
          generalize collapsibleSelectTreeWith allowAdapt axis
              (max 0 (max 0 (limit - used - gap) - effPad))
              innerSp innerChildren = innerRes at hInner ⊢
          by_cases hHid : innerRes.selfHidden = true
          · simp only [hHid, ↓reduceIte]
            exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt true rest h0 hle
          · simp only [hHid, Bool.false_eq_true, ↓reduceIte]
            have hCost : 0 ≤ effPad + innerRes.usedMain := by grind
            generalize effPad + innerRes.usedMain = cost at hCost ⊢
            by_cases hFit : used + gap + cost > limit
            · simp only [hFit, ↓reduceIte]
              exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp used cnt true rest h0 hle
            · simp only [hFit, ↓reduceIte]
              exact collapsibleSelectTreeGo_bounds allowAdapt axis limit effSp hSp
                (used + gap + cost) (cnt + 1) false rest (by grind) (by grind)
termination_by 2 * CollapsibleNode.listSize nodes
decreasing_by
  all_goals (try simp only [CollapsibleNode.listSize, CollapsibleNode.size]); omega
end

private theorem collapsibleNode_listHasAdaptive_false_iff (xs : List CollapsibleNode) :
    CollapsibleNode.listHasAdaptive xs = false ↔ ∀ x ∈ xs, x.hasAdaptive = false := by
  induction xs with
  | nil => simp [CollapsibleNode.listHasAdaptive]
  | cons x xs ih =>
    simp only [CollapsibleNode.listHasAdaptive, Bool.or_eq_false_iff, List.mem_cons, forall_eq_or_imp, ih]

mutual
/-- **Universal Zero-Regression Law**: on arbitrary-depth `CollapsibleNode` trees (including nested
    same-axis collapsible groups) with no active autosize descendants, `collapsibleSelectTree` is
    identical to `collapsibleSelectTreeBuggy`. -/
theorem ideal_collapsible_nonAdaptive_unchanged (axis : Axis) (limit sp : Rat)
    (nodes : List CollapsibleNode) (hNoAd : ∀ n ∈ nodes, n.hasAdaptive = false) :
    collapsibleSelectTree axis limit sp nodes = collapsibleSelectTreeBuggy axis limit sp nodes := by
  unfold collapsibleSelectTree collapsibleSelectTreeBuggy collapsibleSelectTreeWith
  dsimp only
  have hSortNoAd : ∀ n ∈ collapsibleSort nodes, n.hasAdaptive = false := by
    intro n hm
    unfold collapsibleSort at hm
    rw [mem_stableSortBy] at hm
    exact hNoAd n hm
  rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit (max 0 sp) 0 0 false
    (collapsibleSort nodes) hSortNoAd]
termination_by 2 * CollapsibleNode.listSize nodes + 1
decreasing_by
  rw [collapsibleSort_listSize]; omega

private theorem collapsibleSelectTreeGo_nonAdaptive_eq (axis : Axis) (limit effSp : Rat)
    (used : Rat) (cnt : Nat) (overflow : Bool) (nodes : List CollapsibleNode) :
    (∀ n ∈ nodes, n.hasAdaptive = false) →
    collapsibleSelectTreeGo true axis limit effSp used cnt overflow nodes =
      collapsibleSelectTreeGo false axis limit effSp used cnt overflow nodes := by
  cases nodes with
  | nil => intro _; unfold collapsibleSelectTreeGo; rfl
  | cons ch rest =>
    intro hNoAd
    have hCh : ch.hasAdaptive = false := hNoAd ch (List.mem_cons_self ..)
    have hRest : ∀ n ∈ rest, n.hasAdaptive = false :=
      fun n hm => hNoAd n (List.mem_cons_of_mem _ hm)
    unfold collapsibleSelectTreeGo
    by_cases hG : ch.vis.isGone = true
    · simp only [hG, ↓reduceIte]
      rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt overflow rest hRest]
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      by_cases hOv : overflow = true
      · simp only [hOv, ↓reduceIte]
        rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt true rest hRest]
      · simp only [hOv, Bool.false_eq_true, ↓reduceIte]
        cases ch with
        | leaf it =>
          dsimp only
          by_cases hFit : used + (if cnt > 0 then effSp else 0) +
              (match it.weight with
                | some _ => max 0 (it.minSize.main axis)
                | none => max 0 (it.size.main axis)) > limit
          · simp only [hFit, ↓reduceIte]
            rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt true rest hRest]
          · simp only [hFit, ↓reduceIte]
            rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp _ (cnt + 1) false rest hRest]
        | adaptive node prio =>
          have hNodeAd : node.hasAdaptive = false := hCh
          simp only [hNodeAd, Bool.and_false, Bool.false_and, Bool.false_eq_true, ↓reduceIte]
          by_cases hFit : used + (if cnt > 0 then effSp else 0) + node.unboundedCost > limit
          · simp only [hFit, ↓reduceIte]
            rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt true rest hRest]
          · simp only [hFit, ↓reduceIte]
            rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp _ (cnt + 1) false rest hRest]
        | group id padMain innerSp prio vis innerChildren =>
          have hVisF : vis.isGone = false := by
            cases hv : vis.isGone
            · rfl
            · exact absurd hv hG
          simp only [CollapsibleNode.hasAdaptive, hVisF, Bool.false_eq_true, ↓reduceIte] at hCh
          have hInnerNoAd : ∀ n ∈ innerChildren, n.hasAdaptive = false :=
            (collapsibleNode_listHasAdaptive_false_iff innerChildren).mp hCh
          have hInnerEq :=
            ideal_collapsible_nonAdaptive_unchanged axis
              (max 0 (max 0 (limit - used - if cnt > 0 then effSp else 0) - max 0 padMain))
              innerSp innerChildren hInnerNoAd
          dsimp only
          rw [show collapsibleSelectTreeWith true axis
              (max 0 (max 0 (limit - used - if cnt > 0 then effSp else 0) - max 0 padMain))
              innerSp innerChildren =
              collapsibleSelectTreeWith false axis
              (max 0 (max 0 (limit - used - if cnt > 0 then effSp else 0) - max 0 padMain))
              innerSp innerChildren from hInnerEq]
          generalize collapsibleSelectTreeWith false axis
              (max 0 (max 0 (limit - used - if cnt > 0 then effSp else 0) - max 0 padMain))
              innerSp innerChildren = innerRes
          by_cases hHid : innerRes.selfHidden = true
          · simp only [hHid, ↓reduceIte]
            rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt true rest hRest]
          · simp only [hHid, Bool.false_eq_true, ↓reduceIte]
            by_cases hFit : used + (if cnt > 0 then effSp else 0) +
                (max 0 padMain + innerRes.usedMain) > limit
            · simp only [hFit, ↓reduceIte]
              rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp used cnt true rest hRest]
            · simp only [hFit, ↓reduceIte]
              rw [collapsibleSelectTreeGo_nonAdaptive_eq axis limit effSp _ (cnt + 1) false rest hRest]
termination_by 2 * CollapsibleNode.listSize nodes
decreasing_by
  all_goals (try simp only [CollapsibleNode.listSize, CollapsibleNode.size]); omega
end

/-- **Multi-Item Adapt-Before-Collapse Liveness**: at any step of `collapsibleSelectTreeGo` on a
    vertical `CollapsibleColumn` (after arbitrary higher-priority items consuming `used` and before
    arbitrary lower-priority items `rest`), an active adaptive child whose `minCost` fits
    (`used + gap + node.minCost ≤ limit`) is ALWAYS kept (`head.kept = true`). -/
theorem ideal_collapsible_adaptive_step_kept (limit effSp used : Rat) (cnt : Nat)
    (node : AdaptiveNode) (prio : Option Rat) (rest : List CollapsibleNode)
    (hNotGone : node.vis.isGone = false)
    (hAd : node.hasAdaptive = true)
    (hMinFits : used + (if cnt > 0 then effSp else 0) + node.minCost ≤ limit) :
    let r := collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive node prio :: rest)
    (r.2.2.head?.map (·.kept)) = some true := by
  have hMinNN := adaptiveNode_minCost_nonneg node
  unfold collapsibleSelectTreeGo
  simp only [CollapsibleNode.vis, hNotGone, hAd, Bool.false_eq_true, ↓reduceIte, beq_self_eq_true,
    Bool.true_and]
  generalize (if cnt > 0 then effSp else 0) = gap at hMinFits ⊢
  by_cases hUnb : used + gap + node.unboundedCost > limit
  · have hUnbDec : decide (used + gap + node.unboundedCost > limit) = true := decide_eq_true hUnb
    have hMinDec : decide (used + gap + node.minCost ≤ limit) = true := decide_eq_true hMinFits
    have hB := adaptiveNode_measureAdaptive_bounds node (max 0 (limit - used - gap))
    have hNotOver : ¬ (used + gap + node.measureAdaptive (max 0 (limit - used - gap)) > limit) := by
      grind
    simp only [hUnbDec, hMinDec, Bool.true_and, ↓reduceIte, hNotOver, List.head?_cons,
      Option.map_some]
  · simp only [hUnb, decide_false, Bool.false_and, Bool.false_eq_true, ↓reduceIte,
      List.head?_cons, Option.map_some]

/-- **Multi-Item True-Overflow Collapse Law**: at any step of `collapsibleSelectTreeGo`, whenever
    `used + gap + node.minCost > limit`, even an adaptive child STILL collapses (`head.kept = false`)
    — never falsely kept by clamping. -/
theorem ideal_collapsible_adaptive_step_overflow_collapses (limit effSp used : Rat) (cnt : Nat)
    (node : AdaptiveNode) (prio : Option Rat) (rest : List CollapsibleNode)
    (hNotGone : node.vis.isGone = false)
    (hOver : limit < used + (if cnt > 0 then effSp else 0) + node.minCost) :
    let r := collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive node prio :: rest)
    (r.2.2.head?.map (·.kept)) = some false := by
  have hMinLeUnb := adaptiveNode_minCost_le_unboundedCost node
  unfold collapsibleSelectTreeGo
  simp only [CollapsibleNode.vis, hNotGone, Bool.false_eq_true, ↓reduceIte, beq_self_eq_true,
    Bool.true_and]
  generalize (if cnt > 0 then effSp else 0) = gap at hOver ⊢
  have hUnbGt : used + gap + node.unboundedCost > limit := by grind
  have hNotMinFits : ¬ (used + gap + node.minCost ≤ limit) := by grind
  rw [decide_eq_false hNotMinFits]
  simp only [Bool.and_false, Bool.false_eq_true, ↓reduceIte, hUnbGt, List.head?_cons,
    Option.map_some]

/-- **Multi-Item Continuity Law (`autosize(h, h) ≡ fixed(h)`)**:
    an autosize leaf with `minH = maxH = h` produces the exact same selection trace as a fixed leaf
    of height `h` at any step of `collapsibleSelectTreeGo`. -/
theorem ideal_collapsible_adaptive_autosize_eq_fixed (limit effSp used h : Rat) (cnt id : Nat)
    (vis : Visibility) (prio : Option Rat) (rest : List CollapsibleNode) :
    collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive (.autosize id h h vis) prio :: rest) =
    collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive (.fixed id h vis) prio :: rest) := by
  unfold collapsibleSelectTreeGo
  simp only [CollapsibleNode.vis, CollapsibleNode.id, AdaptiveNode.vis, AdaptiveNode.id,
    AdaptiveNode.unboundedCost, AdaptiveNode.minCost, AdaptiveNode.hasAdaptive,
    AdaptiveNode.measureAdaptive, beq_self_eq_true, Bool.true_and]
  by_cases hG : vis.isGone = true
  · simp [hG]
  · have hGf : vis.isGone = false := by cases hv : vis.isGone <;> simp_all
    simp only [hGf, Bool.false_eq_true, ↓reduceIte, Bool.not_false, Bool.and_false, Bool.false_and]
    have hMax : max (max 0 h) (max 0 h) = max 0 h := by grind
    rw [hMax]
    generalize (if cnt > 0 then effSp else 0) = gap
    by_cases hGt : used + gap + max 0 h > limit
    · have hNotLe : ¬ (used + gap + max 0 h ≤ limit) := by grind
      simp [decide_eq_false hNotLe, hGt]
    · simp [hGt]

/-- **Multi-Item Range-Widening Monotonicity Law** (characterizes b/564054337):
    at any step of `collapsibleSelectTreeGo` (regardless of higher-priority items consuming `used`),
    widening an autosize leaf's font range from `[min₂, max₂]` to `[min₁, max₁]` (`min₁ ≤ min₂`)
    inside `Column { spacer; autosize }` can NEVER cause a previously-kept item to collapse. -/
theorem ideal_collapsible_adaptive_step_range_widening_monotone
    (limit effSp used padMain colSp spacerH min₁ max₁ min₂ max₂ : Rat)
    (cnt cid sid tid : Nat) (prio : Option Rat) (rest : List CollapsibleNode)
    (hMin : min₁ ≤ min₂)
    (hKeptNarrow :
      ((collapsibleSelectTreeGo true .vertical limit effSp used cnt false
        (.adaptive (.col cid padMain colSp none .visible
          [.fixed sid spacerH .visible, .autosize tid min₂ max₂ .visible]) prio :: rest)).2.2.head?.map
        (·.kept)) = some true) :
    ((collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive (.col cid padMain colSp none .visible
        [.fixed sid spacerH .visible, .autosize tid min₁ max₁ .visible]) prio :: rest)).2.2.head?.map
      (·.kept)) = some true := by
  let nNarrow := AdaptiveNode.col cid padMain colSp none .visible
    [.fixed sid spacerH .visible, .autosize tid min₂ max₂ .visible]
  let nWide := AdaptiveNode.col cid padMain colSp none .visible
    [.fixed sid spacerH .visible, .autosize tid min₁ max₁ .visible]
  have hNarrowMin : used + (if cnt > 0 then effSp else 0) + nNarrow.minCost ≤ limit := by
    by_cases hle : used + (if cnt > 0 then effSp else 0) + nNarrow.minCost ≤ limit
    · exact hle
    · exfalso
      have hGt : limit < used + (if cnt > 0 then effSp else 0) + nNarrow.minCost := by grind
      have hCol := ideal_collapsible_adaptive_step_overflow_collapses limit effSp used cnt
        nNarrow prio rest rfl hGt
      rw [hCol] at hKeptNarrow
      cases hKeptNarrow
  have hWideLeNarrow : nWide.minCost ≤ nNarrow.minCost := by
    dsimp only [nWide, nNarrow]
    simp only [AdaptiveNode.minCost, AdaptiveNode.colMinInner, AdaptiveNode.activeCount,
      AdaptiveNode.vis, Visibility.isGone, wrapAdaptiveOuter, Bool.false_eq_true, ↓reduceIte,
      Nat.add_zero]
    have h1 : (1 : Nat) > 0 := by omega
    have h0 : ¬ ((0 : Nat) > 0) := by omega
    simp only [h1, h0, ↓reduceIte]
    grind
  have hWideMin : used + (if cnt > 0 then effSp else 0) + nWide.minCost ≤ limit := by grind
  exact ideal_collapsible_adaptive_step_kept limit effSp used cnt nWide prio rest rfl rfl hWideMin

/-- **Multi-Item Explicit `exactH` Non-Squish Law**: wrapping an autosize leaf in `Column(exactH)`
    STILL collapses at any step whenever `used + gap + max 0 eh > limit`, regardless of `minH`. -/
theorem ideal_collapsible_adaptive_step_exactH_not_squished
    (limit effSp used padMain colSp eh minH maxH : Rat)
    (cnt cid tid : Nat) (prio : Option Rat) (rest : List CollapsibleNode)
    (hOver : limit < used + (if cnt > 0 then effSp else 0) + max 0 eh) :
    ((collapsibleSelectTreeGo true .vertical limit effSp used cnt false
      (.adaptive (.col cid padMain colSp (some eh) .visible
        [.autosize tid minH maxH .visible]) prio :: rest)).2.2.head?.map (·.kept)) = some false := by
  have hMin : (AdaptiveNode.col cid padMain colSp (some eh) .visible
      [.autosize tid minH maxH .visible]).minCost = max 0 eh := by
    simp [AdaptiveNode.minCost, Visibility.isGone, wrapAdaptiveOuter]
  exact ideal_collapsible_adaptive_step_overflow_collapses limit effSp used cnt _ prio rest rfl
    (by rw [hMin]; exact hOver)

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

/-- **Single-Item `Collapsible` Preserves `INVISIBLE`**: a surviving `INVISIBLE` item fitting
    within `limit` retains `vis = .invisible` and keeps `selfHidden = false`. -/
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
  unfold collapsibleSelect collapsibleSelectTree collapsibleSelectTreeWith collapsibleSort
  simp [stableSortBy, stableInsertBy, collapsibleSelectTreeGo, CollapsibleNode.vis,
    hVis, Visibility.isGone, hNotOver, CollapsibleNode.id]

/-- **Single-Item `Collapsible` Overflow Self-Hide**: when a single active item exceeds `limit`,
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
  unfold collapsibleSelect collapsibleSelectTree collapsibleSelectTreeWith collapsibleSort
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

/-- **Formal Refutation of b/564054337 (`ErrorLayout` in `CollapsibleColumn`)**:
    On the `ErrorLayout` hierarchy (`title(140)` + `button(prio=2, 196)` +
    `detailsCol(prio=1) = col [spacer(28), autosize(min=140, max=262 vs 1008)]`) at `limit = 640`:
    1. Pre-fix `collapsibleSelectTreeBuggy` keeps `detailsCol` for `12dp` (`max=262`)
       but **collapses `detailsCol`** when widening `maxFontSize` to `32dp` (`max=1008`).
    2. Fixed `collapsibleSelectTree` keeps `detailsCol` for **both `12dp` and `32dp`**,
       adapting `detailsCol` cleanly to `304`, and still collapses at `limit = 490 < 504`. -/
theorem buggyCollapsible_errorLayout_32f_collapses_while_12f_fits :
    let title : CollapsibleNode := .adaptive (.fixed 9 140 .visible) none
    let btn : CollapsibleNode := .adaptive (.fixed 19 196 .visible) (some 2)
    let details12 : CollapsibleNode :=
      .adaptive (.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 262 .visible]) (some 1)
    let details32 : CollapsibleNode :=
      .adaptive (.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 1008 .visible]) (some 1)
    let kept13 (r : CollapsibleTreeResult) : Bool :=
      (r.selections.find? fun s => s.id == 13).map (·.kept) == some true
    kept13 (collapsibleSelectTreeBuggy .vertical 640 0 [title, details12, btn]) = true ∧
    kept13 (collapsibleSelectTreeBuggy .vertical 640 0 [title, details32, btn]) = false ∧
    kept13 (collapsibleSelectTree .vertical 640 0 [title, details12, btn]) = true ∧
    kept13 (collapsibleSelectTree .vertical 640 0 [title, details32, btn]) = true ∧
    (collapsibleSelectTree .vertical 640 0 [title, details32, btn]).usedMain = 640 ∧
    kept13 (collapsibleSelectTree .vertical 490 0 [title, details32, btn]) = false := by
  have hStep :
      ∀ (allowAdapt : Bool) (lim : Rat) (d : AdaptiveNode) (dUnb dMin : Rat),
        d.id = 13 → d.vis = .visible → d.unboundedCost = dUnb → d.minCost = dMin →
        d.hasAdaptive = true → (140 : Rat) ≤ lim → (336 : Rat) ≤ lim →
        collapsibleSelectTreeWith allowAdapt .vertical lim 0
          [.adaptive (.fixed 9 140 .visible) none, .adaptive d (some 1),
           .adaptive (.fixed 19 196 .visible) (some 2)] =
        let cost :=
          if allowAdapt && decide (336 + dUnb > lim) && decide (336 + dMin ≤ lim) then
            d.measureAdaptive (max 0 (lim - 336))
          else dUnb
        let keptD := decide (336 + cost ≤ lim)
        { selections := [⟨9, true, 140, []⟩, ⟨13, keptD, if keptD then cost else 0, []⟩,
                         ⟨19, true, 196, []⟩],
          usedMain := if keptD then 336 + cost else 336,
          selfHidden := false } := by
    intro allowAdapt lim d dUnb dMin hId hVis hUnb hMin hHas h140 h336
    have hVisG : d.vis.isGone = false := by rw [hVis]; rfl
    have hSort : collapsibleSort
        [.adaptive (.fixed 9 140 .visible) none, .adaptive d (some 1),
         .adaptive (.fixed 19 196 .visible) (some 2)] =
        [.adaptive (.fixed 9 140 .visible) none, .adaptive (.fixed 19 196 .visible) (some 2),
         .adaptive d (some 1)] := by
      have h21 : ¬ ((2 : Rat) ≤ 1) := by decide
      simp [collapsibleSort, stableSortBy, stableInsertBy, collapsiblePrioGe,
        CollapsibleNode.priority, h21]
    have hS3 : collapsibleSelectTreeGo allowAdapt .vertical lim 0 336 2 false [.adaptive d (some 1)] =
        let cost :=
          if allowAdapt && decide (336 + dUnb > lim) && decide (336 + dMin ≤ lim) then
            d.measureAdaptive (max 0 (lim - 336))
          else dUnb
        if 336 + cost > lim then (336, 2, [⟨13, false, 0, []⟩])
        else (336 + cost, 3, [⟨13, true, cost, []⟩]) := by
      unfold collapsibleSelectTreeGo
      have h2 : (2 : Nat) > 0 := by omega
      have hAdd : (336 : Rat) + 0 = 336 := by grind
      have hSub : (lim - 336 - 0 : Rat) = lim - 336 := by grind
      simp only [CollapsibleNode.vis, hVisG, Bool.false_eq_true, ↓reduceIte, h2, hAdd, hSub,
        hUnb, hMin, hHas, beq_self_eq_true, Bool.and_true, hId]
      split <;> unfold collapsibleSelectTreeGo <;> rfl
    have hS2 : collapsibleSelectTreeGo allowAdapt .vertical lim 0 140 1 false
        [.adaptive (.fixed 19 196 .visible) (some 2), .adaptive d (some 1)] =
        let r := collapsibleSelectTreeGo allowAdapt .vertical lim 0 336 2 false [.adaptive d (some 1)]
        (r.1, r.2.1, ⟨19, true, 196, []⟩ :: r.2.2) := by
      conv => lhs; unfold collapsibleSelectTreeGo
      have h1 : (1 : Nat) > 0 := by omega
      have hMax196 : max (0 : Rat) 196 = 196 := by grind
      have hAdd : (140 : Rat) + 0 + 196 = 336 := by grind
      have hNotOver : ¬ ((336 : Rat) > lim) := by grind
      simp only [CollapsibleNode.vis, AdaptiveNode.vis, AdaptiveNode.id, AdaptiveNode.hasAdaptive,
        AdaptiveNode.unboundedCost, Visibility.isGone, Bool.false_eq_true, ↓reduceIte,
        Bool.and_false, Bool.false_and, h1, hMax196, hAdd, hNotOver]
    have hS1 : collapsibleSelectTreeGo allowAdapt .vertical lim 0 0 0 false
        [.adaptive (.fixed 9 140 .visible) none, .adaptive (.fixed 19 196 .visible) (some 2),
         .adaptive d (some 1)] =
        let r := collapsibleSelectTreeGo allowAdapt .vertical lim 0 140 1 false
          [.adaptive (.fixed 19 196 .visible) (some 2), .adaptive d (some 1)]
        (r.1, r.2.1, ⟨9, true, 140, []⟩ :: r.2.2) := by
      conv => lhs; unfold collapsibleSelectTreeGo
      have h0 : ¬ ((0 : Nat) > 0) := by omega
      have hMax140 : max (0 : Rat) 140 = 140 := by grind
      have hAdd : (0 : Rat) + 0 + 140 = 140 := by grind
      have hNotOver : ¬ ((140 : Rat) > lim) := by grind
      simp only [CollapsibleNode.vis, AdaptiveNode.vis, AdaptiveNode.id, AdaptiveNode.hasAdaptive,
        AdaptiveNode.unboundedCost, Visibility.isGone, Bool.false_eq_true, ↓reduceIte,
        Bool.and_false, Bool.false_and, h0, hMax140, hAdd, hNotOver]
    unfold collapsibleSelectTreeWith
    dsimp only
    rw [show max (0 : Rat) 0 = 0 by grind, hSort, hS1, hS2, hS3]
    dsimp only
    generalize (if (allowAdapt && decide (336 + dUnb > lim) && decide (336 + dMin ≤ lim)) = true then
      d.measureAdaptive (max 0 (lim - 336)) else dUnb) = cost
    by_cases hOver : 336 + cost > lim
    · simp only [hOver, ↓reduceIte, show decide (336 + cost ≤ lim) = false from decide_eq_false (by grind),
        List.map, CollapsibleNode.id, hId]; simp [AdaptiveNode.id]
    · simp only [hOver, ↓reduceIte, show decide (336 + cost ≤ lim) = true from decide_eq_true (by grind),
        List.map, CollapsibleNode.id, hId]; simp [AdaptiveNode.id]
  dsimp only
  have hd12U : (AdaptiveNode.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 262 .visible]).unboundedCost = 290 := by
    simp [AdaptiveNode.unboundedCost, AdaptiveNode.colUnboundedInner, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone, wrapAdaptiveOuter]; grind
  have hd32U : (AdaptiveNode.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 1008 .visible]).unboundedCost = 1036 := by
    simp [AdaptiveNode.unboundedCost, AdaptiveNode.colUnboundedInner, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone, wrapAdaptiveOuter]; grind
  have hd12M : (AdaptiveNode.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 262 .visible]).minCost = 168 := by
    simp [AdaptiveNode.minCost, AdaptiveNode.colMinInner, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone, wrapAdaptiveOuter]; grind
  have hd32M : (AdaptiveNode.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 1008 .visible]).minCost = 168 := by
    simp [AdaptiveNode.minCost, AdaptiveNode.colMinInner, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone, wrapAdaptiveOuter]; grind
  have hd32A : (AdaptiveNode.col 13 0 0 none .visible [.fixed 15 28 .visible, .autosize 17 140 1008 .visible]).measureAdaptive 304 = 304 := by
    simp [AdaptiveNode.measureAdaptive, AdaptiveNode.colMeasureAdaptive, AdaptiveNode.activeCount, AdaptiveNode.vis, Visibility.isGone]; grind
  have h1 := hStep false 640 _ 290 168 rfl rfl hd12U hd12M rfl (by grind) (by grind)
  have h2 := hStep false 640 _ 1036 168 rfl rfl hd32U hd32M rfl (by grind) (by grind)
  have h3 := hStep true 640 _ 290 168 rfl rfl hd12U hd12M rfl (by grind) (by grind)
  have h4 := hStep true 640 _ 1036 168 rfl rfl hd32U hd32M rfl (by grind) (by grind)
  have h5 := hStep true 490 _ 1036 168 rfl rfl hd32U hd32M rfl (by grind) (by grind)
  rw [show max (0 : Rat) (640 - 336) = 304 by grind, hd32A] at h4
  unfold collapsibleSelectTree collapsibleSelectTreeBuggy
  rw [h1, h2, h3, h4, h5]
  refine ⟨?_, ?_, ?_, ?_, ?_, ?_⟩ <;> dsimp only <;> simp [List.find?] <;> grind


end RemoteLayout.IdealSpec
