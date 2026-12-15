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
  Incremental (dynamic partial) relayout protocol of `COMPOSITIONAL_MEASURE`.

  `IdealSpec` specifies *what* a layout pass computes (a pure function of the tree). This
  module specifies *how the engine decides what to recompute* between frames:
  `Component.invalidateMeasure`, `LayoutManager.measure`'s constraint cache guarded by
  `mNeedsMeasure`, `LayoutManager.layout`, and `RootLayoutComponent.performDynamicPartialLayoutPass`
  (dirty-boundary queue + size-change escalation to the nearest tight ancestor).

  The model is deliberately small (`Nat` geometry, `Box`/`Column` containers, exact or wrap
  sizing) so that every protocol law is either proven for all trees or refuted by a decidable
  counterexample. The two laws below were violated by the engine before aosp/4505173
  (b/594293995); both violations are reproduced here as theorems about the buggy variants:

  * `layoutInc` never changes `dirty` (`layoutInc_dirtyList`): clearing `mNeedsMeasure` in
    `layout()` makes a nested dirty boundary disappear from the queue before it is measured
    (`buggyLayoutClearing_isUnsound`).
  * Escalation must re-queue a tight ancestor that was *already processed*
    (`enqueueIfNotInTail_mem`); checking the whole queue instead of its unprocessed tail
    silently drops it (`buggyContainsWholeQueue_isUnsound`).

  Plus the dataflow law behind aosp/4503514 (b/594295306): expressions owned by a container must
  be evaluated before its children are measured (`measureWithProducers_eq_resolved`).

  Plus the frame-loop visibility quiescence law behind b/596730091: `Component.setVisibility`
  is invoked on every frame by `ComponentVisibilityOperation.evaluateInLayout` (`CoreDocument.paint`)
  and must compare and normalize only the base scheduled visibility — never the layout-resolved
  `mVisibility` (which carries container `OVERRIDE_GONE` bits or lags behind under a `GONE`
  ancestor). Proven for all trees, all static variable stores, and both MV=5 and MV≤4-poisoned
  layouts (`paintFrame_fixed_quiescent`, `paintFrame_fixed_idempotent`), while the pre-fix
  comparison is refuted by proven infinite repaint loops (`∀ n : Nat`) on `CollapsibleRow`
  overflow, `CollapsibleRow` `selfHidden`, `FitBox` unselected children, and `GONE`-ancestor
  descendants.
-/
import RemoteLayout.Types

namespace RemoteLayout.IdealSpec

/-! ## Geometry (natural numbers keep every statement decidable) -/

structure NSize where
  w : Nat
  h : Nat
  deriving DecidableEq, Repr, Inhabited

structure NRect where
  x : Nat
  y : Nat
  w : Nat
  h : Nat
  deriving DecidableEq, Repr, Inhabited

inductive IKind where
  | box
  | column
  deriving DecidableEq, Repr, Inhabited

/-! A layout node carrying the engine's per-component incremental state
    (`mNeedsMeasure`, cached `ComponentMeasure`, authoritative `mLayout*`). -/
inductive ITree where
  | node (id : Nat) (kind : IKind) (exact : Option NSize) (dirty : Bool)
      (cache : Option NSize) (rect : Option NRect) (kids : List ITree)
  deriving Repr, Inhabited

namespace ITree

def id : ITree → Nat
  | .node i _ _ _ _ _ _ => i

def kind : ITree → IKind
  | .node _ k _ _ _ _ _ => k

def exact : ITree → Option NSize
  | .node _ _ e _ _ _ _ => e

def dirty : ITree → Bool
  | .node _ _ _ d _ _ _ => d

def cache : ITree → Option NSize
  | .node _ _ _ _ c _ _ => c

def rect : ITree → Option NRect
  | .node _ _ _ _ _ r _ => r

def kids : ITree → List ITree
  | .node _ _ _ _ _ _ ks => ks

/-- A leaf is a component that is not a `LayoutManager` (text, canvas, …). -/
def isLeaf (t : ITree) : Bool := t.kids.isEmpty

/-- `RootLayoutComponent.isTightConstraintBoundary`: exact width and height modifiers. -/
def isTight (t : ITree) : Bool := t.exact.isSome

mutual
def nodeWeight : ITree → Nat
  | .node _ _ _ _ _ _ kids => 1 + listNodeWeight kids

def listNodeWeight : List ITree → Nat
  | [] => 0
  | t :: ts => 1 + t.nodeWeight + listNodeWeight ts
end

/-! ## Denotational layout (`IdealSpec`): a pure function of the tree -/

def maxW : List NSize → Nat
  | [] => 0
  | s :: ss => max s.w (maxW ss)

def maxH : List NSize → Nat
  | [] => 0
  | s :: ss => max s.h (maxH ss)

def sumH : List NSize → Nat
  | [] => 0
  | s :: ss => s.h + sumH ss

/-- Wrap-content size of a container from its children's sizes. -/
def combine : IKind → List NSize → NSize
  | .box, ss => ⟨maxW ss, maxH ss⟩
  | .column, ss => ⟨maxW ss, sumH ss⟩

mutual
/-- `fullMeasure`: the size every node must end up with, independent of any cache. -/
def measure : ITree → NSize
  | .node _ k ex _ _ _ kids =>
    match ex with
    | some s => s
    | none => combine k (measureList kids)

def measureList : List ITree → List NSize
  | [] => []
  | t :: ts => t.measure :: measureList ts
end

mutual
/-- `fullLayout`: every node's rectangle in root coordinates, children of a `Box` at the
    parent's origin, children of a `Column` stacked vertically. -/
def layoutFull (ox oy : Nat) : ITree → List (Nat × NRect)
  | .node i k ex d c r kids =>
    let s := measure (.node i k ex d c r kids)
    (i, ⟨ox, oy, s.w, s.h⟩) :: layoutFullList k ox oy kids

def layoutFullList (k : IKind) (ox oy : Nat) : List ITree → List (Nat × NRect)
  | [] => []
  | t :: ts =>
    let s := t.measure
    let oy' := match k with
      | .box => oy
      | .column => oy + s.h
    layoutFull ox oy t ++ layoutFullList k ox oy' ts
end

/-! ## Operational incremental state -/

mutual
/-- Flags as the engine sees them: `(id, mNeedsMeasure)` in pre-order. -/
def dirtyList : ITree → List (Nat × Bool)
  | .node i _ _ d _ _ kids => (i, d) :: dirtyListList kids

def dirtyListList : List ITree → List (Nat × Bool)
  | [] => []
  | t :: ts => dirtyList t ++ dirtyListList ts
end

mutual
/-- The authoritative rectangles (`mLayoutX/Y/Width/Height`) in pre-order. -/
def rectList : ITree → List (Nat × Option NRect)
  | .node i _ _ _ _ r kids => (i, r) :: rectListList kids

def rectListList : List ITree → List (Nat × Option NRect)
  | [] => []
  | t :: ts => rectList t ++ rectListList ts
end

mutual
/-- `CacheOk`: every clean node's cached measure is its denotational measure. This is the
    invariant `LayoutManager.measure`'s cache guard (`!mNeedsMeasure && hasCachedConstraints`)
    relies on. -/
def CacheOk : ITree → Prop
  | .node i k ex d c r kids =>
    (d = false → c = some (measure (.node i k ex d c r kids))) ∧ CacheOkList kids

def CacheOkList : List ITree → Prop
  | [] => True
  | t :: ts => CacheOk t ∧ CacheOkList ts
end

mutual
/-- `LayoutManager.measure` under `COMPOSITIONAL_MEASURE` after aosp/4505173: a clean node
    with a cache is served from the cache (its subtree is not visited); otherwise the subtree is
    measured, the result cached, and — in `measure()`, not in `layout()` — `mNeedsMeasure`
    cleared. -/
def measureInc : ITree → NSize × ITree
  | .node i k ex d c r kids =>
    match d, c with
    | false, some s => (s, .node i k ex false (some s) r kids)
    | _, _ =>
      let res := measureIncList kids
      let s := match ex with
        | some s => s
        | none => combine k res.1
      (s, .node i k ex false (some s) r res.2)

def measureIncList : List ITree → List NSize × List ITree
  | [] => ([], [])
  | t :: ts =>
    let a := measureInc t
    let b := measureIncList ts
    (a.1 :: b.1, a.2 :: b.2)
end

mutual
/-- `LayoutManager.layout` (compositional): places the whole subtree from the cached measures.
    It MUST NOT touch `dirty`: a node that was served from its cache during the enclosing
    boundary's `measureInc` may still be a dirty boundary waiting in the queue. -/
def layoutInc (ox oy : Nat) : ITree → ITree
  | .node i k ex d c _r kids =>
    let s := c.getD ⟨0, 0⟩
    .node i k ex d c (some ⟨ox, oy, s.w, s.h⟩) (layoutIncList k ox oy kids)

def layoutIncList (k : IKind) (ox oy : Nat) : List ITree → List ITree
  | [] => []
  | t :: ts =>
    let s := t.cache.getD ⟨0, 0⟩
    let oy' := match k with
      | .box => oy
      | .column => oy + s.h
    layoutInc ox oy t :: layoutIncList k ox oy' ts
end

mutual
/-- The pre-aosp/4505173 `layout()`: also clears `mNeedsMeasure` on every node it visits. -/
def layoutClearing (ox oy : Nat) : ITree → ITree
  | .node i k ex _ c _r kids =>
    let s := c.getD ⟨0, 0⟩
    .node i k ex false c (some ⟨ox, oy, s.w, s.h⟩) (layoutClearingList k ox oy kids)

def layoutClearingList (k : IKind) (ox oy : Nat) : List ITree → List ITree
  | [] => []
  | t :: ts =>
    let s := t.cache.getD ⟨0, 0⟩
    let oy' := match k with
      | .box => oy
      | .column => oy + s.h
    layoutClearing ox oy t :: layoutClearingList k ox oy' ts
end

/-! ### Tree surgery by id (the engine walks `mParent` links; we walk root paths) -/

mutual
/-- Root-to-node path of ids, node included. -/
def pathTo (target : Nat) : ITree → Option (List Nat)
  | .node i _ _ _ _ _ kids =>
    if i = target then some [i]
    else match pathToList target kids with
      | some p => some (i :: p)
      | none => none

def pathToList (target : Nat) : List ITree → Option (List Nat)
  | [] => none
  | t :: ts =>
    match pathTo target t with
    | some p => some p
    | none => pathToList target ts
end

mutual
def find (target : Nat) : ITree → Option ITree
  | .node i k ex d c r kids =>
    if i = target then some (.node i k ex d c r kids) else findList target kids

def findList (target : Nat) : List ITree → Option ITree
  | [] => none
  | t :: ts =>
    match find target t with
    | some u => some u
    | none => findList target ts
end

mutual
/-- Replace the subtree rooted at `target`. -/
def replace (target : Nat) (u : ITree) : ITree → ITree
  | .node i k ex d c r kids =>
    if i = target then u else .node i k ex d c r (replaceList target u kids)

def replaceList (target : Nat) (u : ITree) : List ITree → List ITree
  | [] => []
  | t :: ts => replace target u t :: replaceList target u ts
end

mutual
def setDirty (target : Nat) : ITree → ITree
  | .node i k ex d c r kids =>
    .node i k ex (if i = target then true else d) c r (setDirtyList target kids)

def setDirtyList (target : Nat) : List ITree → List ITree
  | [] => []
  | t :: ts => setDirty target t :: setDirtyList target ts
end

mutual
/-- Edit the declared exact size of a node (a `WidthModifier`/`HeightModifier` value change,
    a text re-measure, …). The caller must `invalidate` the node, as the engine does. -/
def setExact (target : Nat) (e : Option NSize) : ITree → ITree
  | .node i k ex d c r kids =>
    .node i k (if i = target then e else ex) d c r (setExactList target e kids)

def setExactList (target : Nat) (e : Option NSize) : List ITree → List ITree
  | [] => []
  | t :: ts => setExact target e t :: setExactList target e ts
end

/-! ## The protocol -/

/-! Engine state: the tree plus `RootLayoutComponent.mDirtyBoundaries`. -/
structure IncState where
  tree : ITree
  queue : List Nat
  deriving Repr, Inhabited

/-- `Component.invalidateMeasure` under `COMPOSITIONAL_MEASURE`: the node and its ancestors are
    marked dirty up to (and including) the nearest `LayoutManager` ancestor, which is registered
    as a dirty boundary (`CompositionalMeasurePolicy.isRelayoutBoundary`). -/
def invalidate (target : Nat) (st : IncState) : IncState :=
  match pathTo target st.tree with
  | none => st
  | some path =>
    -- path = root :: ... :: parent :: target; ancestors from the parent upwards
    let ancestors := (path.dropLast).reverse
    let t1 := setDirty target st.tree
    match ancestors with
    | [] => { st with tree := t1 }
    | parent :: _ =>
      -- every non-leaf parent is a LayoutManager, so the walk stops at the direct parent
      let t2 := setDirty parent t1
      let q := if st.queue.contains parent then st.queue else st.queue ++ [parent]
      { tree := t2, queue := q }

/-- Add `b` unless it is still in the *unprocessed tail* `q.drop i` of the queue
    (`RootLayoutComponent.containsFrom`). -/
def enqueueIfNotInTail (q : List Nat) (i : Nat) (b : Nat) : List Nat :=
  if (q.drop i).contains b then q else q ++ [b]

/-- The pre-aosp/4505173 check against the whole queue. -/
def enqueueIfNotInQueue (q : List Nat) (_i : Nat) (b : Nat) : List Nat :=
  if q.contains b then q else q ++ [b]

/-- Size-change escalation: mark ancestors dirty up to the nearest tight ancestor and queue it;
    `none` when the root is reached (full relayout). -/
def escalate (enq : List Nat → Nat → Nat → List Nat) (root : ITree) (q : List Nat) (i : Nat)
    (ancestorsBottomUp : List Nat) (t : ITree) : Option (ITree × List Nat) :=
  match ancestorsBottomUp with
  | [] => none
  | a :: rest =>
    let t' := setDirty a t
    match find a root with
    | some an =>
      if an.isTight && rest ≠ [] then some (t', enq q i a)
      else if rest = [] then none -- the root itself: full relayout
      else escalate enq root q i rest t'
    | none => none

/-- Full pass from the root (`RootLayoutComponent.layout` when `mNeedsMeasure`). -/
def fullPass (t : ITree) : ITree :=
  let (_, t1) := measureInc (setAllDirty t)
  layoutInc 0 0 t1
where
  setAllDirty : ITree → ITree
    | .node i k ex _ c r kids => .node i k ex true c r (setAllDirtyList kids)
  setAllDirtyList : List ITree → List ITree
    | [] => []
    | t :: ts => setAllDirty t :: setAllDirtyList ts

/-- One queue entry of `performDynamicPartialLayoutPass`. Returns the new state and whether a
    full root relayout became necessary. `lay` is the subtree layout function (`layoutInc`, or
    `layoutClearing` for the buggy variant) and `enq` the re-queue policy. -/
def processBoundary (lay : Nat → Nat → ITree → ITree)
    (enq : List Nat → Nat → Nat → List Nat) (st : IncState) (i : Nat) : IncState × Bool :=
  match st.queue[i]? with
  | none => (st, false)
  | some b =>
    match find b st.tree, pathTo b st.tree with
    | some sub, some path =>
      if !sub.dirty then (st, false)
      else if path.length ≤ 1 then (st, true) -- the root: full relayout
      else
        let old := sub.cache
        let origin := (sub.rect.getD ⟨0, 0, 0, 0⟩)
        let (s, sub1) := measureInc sub
        let sub2 := lay origin.x origin.y sub1
        let t1 := replace b sub2 st.tree
        if some s = old then ({ tree := t1, queue := st.queue }, false)
        else
          match escalate enq t1 st.queue i (path.dropLast.reverse) t1 with
          | some (t2, q2) => ({ tree := t2, queue := q2 }, false)
          | none => ({ tree := t1, queue := st.queue }, true)
    | _, _ => (st, true)

/-- Drain the queue (index-based, the queue may grow), then run a full pass if required.
    `fuel` bounds the loop; the engine's bound is the number of components. -/
def drain (lay : Nat → Nat → ITree → ITree) (enq : List Nat → Nat → Nat → List Nat) :
    Nat → IncState → Nat → IncState × Bool
  | 0, st, _ => (st, true)
  | fuel + 1, st, i =>
    if i < st.queue.length then
      let (st', full) := processBoundary lay enq st i
      if full then (st', true) else drain lay enq fuel st' (i + 1)
    else (st, false)

def partialPassWith (lay : Nat → Nat → ITree → ITree)
    (enq : List Nat → Nat → Nat → List Nat) (st : IncState) : IncState :=
  let fuel := (st.queue.length + 1) * (st.tree.nodeWeight + 1)
  let (st', full) := drain lay enq fuel st 0
  if full then { tree := fullPass st'.tree, queue := [] } else { st' with queue := [] }

/-- `RootLayoutComponent.performDynamicPartialLayoutPass` (aosp/4505173 semantics). -/
def partialPass : IncState → IncState := partialPassWith layoutInc enqueueIfNotInTail

/-- The engine before aosp/4505173: `layout()` cleared `mNeedsMeasure` … -/
def partialPassBuggyLayout : IncState → IncState := partialPassWith layoutClearing enqueueIfNotInTail

/-- … and escalation checked the whole queue instead of its unprocessed tail. -/
def partialPassBuggyQueue : IncState → IncState := partialPassWith layoutInc enqueueIfNotInQueue

/-- What the frame presents, as `(id, rect)` pairs. -/
def presented (st : IncState) : List (Nat × Option NRect) := rectList st.tree

/-- The specification the incremental pass must meet. -/
def Sound (st : IncState) : Prop :=
  presented (partialPass st) = (layoutFull 0 0 st.tree).map fun p => (p.1, some p.2)

/-! ## Laws -/

mutual
/-- **Law 1 — layout never clears `mNeedsMeasure`.** -/
theorem layoutInc_dirtyList (ox oy : Nat) (t : ITree) :
    dirtyList (layoutInc ox oy t) = dirtyList t := by
  cases t with
  | node i k ex d c r kids =>
    simp only [layoutInc, dirtyList]
    rw [layoutIncList_dirtyList]

theorem layoutIncList_dirtyList (k : IKind) (ox oy : Nat) (ts : List ITree) :
    dirtyListList (layoutIncList k ox oy ts) = dirtyListList ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [layoutIncList, dirtyListList]
    rw [layoutInc_dirtyList, layoutIncList_dirtyList]
end

mutual
/-- `measureInc` only touches flags: the denotational measure of the tree is unchanged. -/
theorem measure_measureInc (t : ITree) : measure (measureInc t).2 = measure t := by
  cases t with
  | node i k ex d c r kids =>
    cases d with
    | false =>
      cases c with
      | some s => rfl
      | none =>
        simp only [measureInc, measure]
        cases ex with
        | some s => rfl
        | none => rw [measureList_measureIncList]
    | true =>
      simp only [measureInc, measure]
      cases ex with
      | some s => rfl
      | none => rw [measureList_measureIncList]

theorem measureList_measureIncList (ts : List ITree) :
    measureList (measureIncList ts).2 = measureList ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [measureIncList, measureList]
    rw [measure_measureInc, measureList_measureIncList]
end

mutual
/-- `measureInc` returns the denotational measure whenever every clean node's cache is valid. -/
theorem measureInc_fst (t : ITree) (h : CacheOk t) : (measureInc t).1 = measure t := by
  cases t with
  | node i k ex d c r kids =>
    cases d with
    | false =>
      cases c with
      | some s =>
        have hs : some s = some (measure (.node i k ex false (some s) r kids)) :=
          h.1 (by decide)
        simp only [measureInc]
        exact Option.some.inj hs
      | none =>
        have hl := measureIncList_fst kids h.2
        simp only [measureInc, measure]
        cases ex with
        | some s => rfl
        | none => rw [hl]
    | true =>
      have hl := measureIncList_fst kids h.2
      simp only [measureInc, measure]
      cases ex with
      | some s => rfl
      | none => rw [hl]

theorem measureIncList_fst (ts : List ITree) (h : CacheOkList ts) :
    (measureIncList ts).1 = measureList ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [measureIncList, measureList]
    rw [measureInc_fst t h.1, measureIncList_fst ts h.2]
end

mutual
/-- After `measureInc`, every node of the subtree is clean with a valid cache. -/
theorem cacheOk_measureInc (t : ITree) (h : CacheOk t) : CacheOk (measureInc t).2 := by
  cases t with
  | node i k ex d c r kids =>
    cases d with
    | false =>
      cases c with
      | some s =>
        simp only [measureInc]
        exact h
      | none =>
        have hl := cacheOk_measureIncList kids h.2
        have hf := measureIncList_fst kids h.2
        simp only [measureInc, CacheOk, measure]
        refine ⟨fun _ => ?_, hl⟩
        cases ex with
        | some s => rfl
        | none => rw [hf, measureList_measureIncList]
    | true =>
      have hl := cacheOk_measureIncList kids h.2
      have hf := measureIncList_fst kids h.2
      simp only [measureInc, CacheOk, measure]
      refine ⟨fun _ => ?_, hl⟩
      cases ex with
      | some s => rfl
      | none => rw [hf, measureList_measureIncList]

theorem cacheOk_measureIncList (ts : List ITree) (h : CacheOkList ts) :
    CacheOkList (measureIncList ts).2 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    simp only [measureIncList, CacheOkList]
    exact ⟨cacheOk_measureInc t h.1, cacheOk_measureIncList ts h.2⟩
end

/-- **Law 2 — `measureInc` is sound and leaves the subtree clean with valid caches**, whenever
    every clean node's cache was valid (`CacheOk`). -/
theorem measureInc_sound (t : ITree) (h : CacheOk t) :
    (measureInc t).1 = measure t ∧ CacheOk (measureInc t).2 ∧
      measure (measureInc t).2 = measure t :=
  ⟨measureInc_fst t h, cacheOk_measureInc t h, measure_measureInc t⟩


/-- **Law 3 — escalation re-queues an already processed tight ancestor.** With the tail check,
    the boundary is guaranteed to be processed after position `i`. -/
theorem enqueueIfNotInTail_mem (q : List Nat) (i b : Nat) (hi : i ≤ q.length) :
    b ∈ (enqueueIfNotInTail q i b).drop i := by
  unfold enqueueIfNotInTail
  split
  · rename_i h
    simpa using h
  · rw [List.drop_append_of_le_length hi]
    exact List.mem_append_right _ (List.mem_singleton.mpr rfl)


/-! ## Regression scenario (b/594293995 shape)

`outer` (tight, 200×200) holds a `trigger` leaf, a wrap `middle` column containing a wrap `inner`
box around `leaf`, and a `below` leaf. Two things change in one frame: `trigger` is invalidated
(its parent `outer` is queued first) and `leaf` grows from 20 to 60 (its parent `inner` is queued
second). `outer`'s re-measure serves the clean `middle` from its cache, so `inner`/`leaf` are only
reached when `inner` is dequeued — which only happens if `outer`'s layout left `inner` dirty — and
`inner`'s growth must re-queue the already processed `outer` so that `below` moves to y = 70. -/

def leafNode (i w h : Nat) : ITree := .node i .box (some ⟨w, h⟩) true none none []

def regressionTree : ITree :=
  .node 0 .column (some ⟨200, 200⟩) true none none [
    .node 10 .column (some ⟨200, 200⟩) true none none [
      leafNode 20 20 10,
      .node 30 .column none true none none [
        .node 35 .box none true none none [leafNode 40 40 20]],
      leafNode 50 20 10]]

/-- Laid out once, then `trigger` invalidated and `leaf` grown to 40×60 and invalidated. -/
def regressionState : IncState :=
  let st0 : IncState := { tree := fullPass regressionTree, queue := [] }
  let st1 := invalidate 20 st0
  let st2 : IncState := { st1 with tree := setExact 40 (some ⟨40, 60⟩) st1.tree }
  invalidate 40 st2

/-- The correct protocol presents exactly the denotational layout (`below` at y = 70). -/
theorem partialPass_sound_regression : Sound regressionState := by
  unfold Sound
  decide

/-- **Pre-aosp/4505173 bug 1:** clearing `mNeedsMeasure` in `layout()` makes the nested boundary
    `inner` be skipped; `leaf` keeps its stale 20 px height and `below` stays at y = 30. -/
theorem buggyLayoutClearing_isUnsound :
    presented (partialPassBuggyLayout regressionState) ≠
      (layoutFull 0 0 regressionState.tree).map (fun p => (p.1, some p.2)) := by decide

/-- **Pre-aosp/4505173 bug 2:** checking the whole queue instead of its unprocessed tail does not
    re-queue the already processed `outer`; `inner` grows but `below` is never moved. -/
theorem buggyContainsWholeQueue_isUnsound :
    presented (partialPassBuggyQueue regressionState) ≠
      (layoutFull 0 0 regressionState.tree).map (fun p => (p.1, some p.2)) := by decide

end ITree

/-! ## Producer ordering (b/594295306 shape)

A container may own `FloatExpression`s (producers) whose results feed its descendants' modifiers
through the variable store. `CompositionalMeasurePolicy` must apply a container's dirty producers
*before* measuring its children (aosp/4503514); applying them afterwards measures the children
against stale variables on the first pass. -/

/-- A variable store. -/
abbrev Store := Nat → Nat

/-- `(target, src, percent)`: `σ target := σ src * percent / 100` (a `FloatExpression`). -/
abbrev Producer := Nat × Nat × Nat

def applyProducers (ps : List Producer) (σ : Store) : Store :=
  match ps with
  | [] => σ
  | (tgt, src, pct) :: rest =>
    let v := σ src * pct / 100
    applyProducers rest (fun i => if i = tgt then v else σ i)

/-- Layout node with producers and a variable-driven width (`WidthModifier` bound to a variable). -/
inductive PTree where
  | node (exactW : Option Nat) (widthVar : Option Nat) (exactH : Option Nat)
      (producers : List Producer) (kind : IKind) (kids : List PTree)

namespace PTree

def width (exactW : Option Nat) (widthVar : Option Nat) (σ : Store) (wrap : Nat) : Nat :=
  match exactW, widthVar with
  | some w, _ => w
  | none, some v => σ v
  | none, none => wrap

mutual
/-- aosp/4503514 order: producers, then children, then own size. -/
def measureOrdered (σ : Store) : PTree → NSize × Store
  | .node exactW widthVar exactH ps k kids =>
    let σ1 := applyProducers ps σ
    let res := measureOrderedList σ1 kids
    let wrap := ITree.combine k res.1
    (⟨width exactW widthVar σ1 wrap.w, exactH.getD wrap.h⟩, res.2)

def measureOrderedList (σ : Store) : List PTree → List NSize × Store
  | [] => ([], σ)
  | t :: ts =>
    let a := measureOrdered σ t
    let b := measureOrderedList a.2 ts
    (a.1 :: b.1, b.2)
end

mutual
/-- Pre-aosp/4503514 order for containers without `ComponentValue`s: children first, producers
    after (`layout.updateComponentValues` at the end of `measure`). -/
def measureLate (σ : Store) : PTree → NSize × Store
  | .node exactW widthVar exactH ps k kids =>
    let res := measureLateList σ kids
    let σ1 := applyProducers ps res.2
    let wrap := ITree.combine k res.1
    (⟨width exactW widthVar σ1 wrap.w, exactH.getD wrap.h⟩, σ1)

def measureLateList (σ : Store) : List PTree → List NSize × Store
  | [] => ([], σ)
  | t :: ts =>
    let a := measureLate σ t
    let b := measureLateList a.2 ts
    (a.1 :: b.1, b.2)
end

/-- The vibesky shape: a track box owning `fill := track * 69 / 100` and a fill child bound to it. -/
def vibesky : PTree :=
  .node (some 755) none (some 20) [(66, 51, 69)] .box
    [.node none (some 66) (some 20) [] .box []]

def vibeskyStore : Store := fun v => if v = 51 then 755 else 0

/-- Producers-first publishes `fill = 755 * 69 / 100 = 520` during the track's measure … -/
theorem ordered_firstPass : (measureOrderedList vibeskyStore [vibesky]).1 = [⟨755, 20⟩] ∧
    (measureOrdered vibeskyStore vibesky).2 66 = 520 := by decide

/-- … and the fill child's own measure sees the produced value. -/
theorem ordered_child_sees_producer :
    (measureOrderedList (applyProducers [(66, 51, 69)] vibeskyStore)
      [.node none (some 66) (some 20) [] .box []]).1 = [⟨520, 20⟩] := by decide

/-- **Pre-aosp/4503514 bug:** children-first measures the fill child at 0 px on the first pass,
    although the producer has run by the end of the pass (the second frame would be right). -/
theorem late_firstPass_stale :
    (measureLateList vibeskyStore [.node none (some 66) (some 20) [] .box []]).1 = [⟨0, 20⟩] ∧
      (measureLate vibeskyStore vibesky).2 66 = 520 := by decide

/-! ### Determinism of producers-first evaluation

`WellScoped A t`: every producer of `t` reads only variables in `A` (initial inputs or values
produced by ancestors) and writes variables outside `A`; a variable-bound width reads `A` or the
node's own products; children are well-scoped w.r.t. `A` extended by the node's products. Under
that discipline the first pass is a function of the inputs `A` alone — the engine never needs a
second frame to converge. -/

def targets (ps : List Producer) : List Nat := ps.map fun p => p.1

def ProducersScoped (A : List Nat) : List Producer → Prop
  | [] => True
  | (tgt, src, _) :: rest => src ∈ A ∧ tgt ∉ A ∧ ProducersScoped (A ++ [tgt]) rest

mutual
def WellScoped (A : List Nat) : PTree → Prop
  | .node _ widthVar _ ps _ kids =>
    ProducersScoped A ps ∧
      (∀ v, widthVar = some v → v ∈ A ++ targets ps) ∧
      WellScopedList (A ++ targets ps) kids

def WellScopedList (A : List Nat) : List PTree → Prop
  | [] => True
  | t :: ts => WellScoped A t ∧ WellScopedList A ts
end

/-- Stores agreeing on a set of variables. -/
def AgreeOn (A : List Nat) (σ σ' : Store) : Prop := ∀ v, v ∈ A → σ v = σ' v

theorem agreeOn_append_left {A B : List Nat} {σ σ' : Store} (h : AgreeOn (A ++ B) σ σ') :
    AgreeOn A σ σ' := fun v hv => h v (List.mem_append_left _ hv)

/-- Applying well-scoped producers to agreeing stores yields stores agreeing on the inputs and
    on the products. -/
theorem applyProducers_agree (ps : List Producer) (A : List Nat) (σ σ' : Store)
    (hs : ProducersScoped A ps) (h : AgreeOn A σ σ') :
    AgreeOn (A ++ targets ps) (applyProducers ps σ) (applyProducers ps σ') := by
  induction ps generalizing A σ σ' with
  | nil => simpa [applyProducers, targets] using h
  | cons p rest ih =>
    obtain ⟨tgt, src, pct⟩ := p
    obtain ⟨hsrc, -, hrest⟩ := hs
    simp only [applyProducers]
    have hv : σ src * pct / 100 = σ' src * pct / 100 := by rw [h src hsrc]
    have h' : AgreeOn (A ++ [tgt]) (fun i => if i = tgt then σ src * pct / 100 else σ i)
        (fun i => if i = tgt then σ' src * pct / 100 else σ' i) := by
      intro v hv'
      by_cases hvt : v = tgt
      · simp [hvt, hv]
      · have : v ∈ A := by
          rcases List.mem_append.mp hv' with h1 | h1
          · exact h1
          · exact absurd (List.mem_singleton.mp h1) hvt
        simp [hvt, h v this]
    have := ih (A ++ [tgt]) _ _ hrest h'
    simp only [targets, List.map_cons] at this ⊢
    intro v hv'
    apply this
    simp only [List.mem_append, List.mem_cons, List.not_mem_nil, or_false] at hv' ⊢
    rcases hv' with h1 | h1 | h1
    · exact Or.inl (Or.inl h1)
    · exact Or.inl (Or.inr h1)
    · exact Or.inr h1

/-- Producers only write their targets: variables outside the products keep their values. -/
theorem applyProducers_frame (ps : List Producer) (σ : Store) (v : Nat)
    (hv : v ∉ targets ps) : applyProducers ps σ v = σ v := by
  induction ps generalizing σ with
  | nil => rfl
  | cons p rest ih =>
    obtain ⟨tgt, src, pct⟩ := p
    simp only [targets, List.map_cons, List.mem_cons, not_or] at hv
    simp only [applyProducers]
    rw [ih _ (by simpa [targets] using hv.2)]
    simp [hv.1]


mutual
/-- **Producers-first evaluation is a function of its inputs.** For a well-scoped tree, two
    stores that agree on the inputs `A` yield identical sizes on the first pass, and output stores
    that still agree on `A`. (Children-first evaluation has no such property: `late_firstPass_stale`
    shows a first pass that depends on a variable the same pass produces.) -/
theorem measureOrdered_congr (A : List Nat) (σ σ' : Store) (t : PTree)
    (hw : WellScoped A t) (h : AgreeOn A σ σ') :
    (measureOrdered σ t).1 = (measureOrdered σ' t).1 ∧
      AgreeOn A (measureOrdered σ t).2 (measureOrdered σ' t).2 := by
  cases t with
  | node exactW widthVar exactH ps k kids =>
    obtain ⟨hps, hwv, hkids⟩ := hw
    have h1 := applyProducers_agree ps A σ σ' hps h
    have hk := measureOrderedList_congr (A ++ targets ps) _ _ kids hkids h1
    simp only [measureOrdered]
    refine ⟨?_, agreeOn_append_left hk.2⟩
    rw [hk.1]
    cases exactW with
    | some w => rfl
    | none =>
      cases widthVar with
      | none => rfl
      | some v =>
        simp only [width]
        rw [h1 v (hwv v rfl)]

theorem measureOrderedList_congr (A : List Nat) (σ σ' : Store) (ts : List PTree)
    (hw : WellScopedList A ts) (h : AgreeOn A σ σ') :
    (measureOrderedList σ ts).1 = (measureOrderedList σ' ts).1 ∧
      AgreeOn A (measureOrderedList σ ts).2 (measureOrderedList σ' ts).2 := by
  cases ts with
  | nil => exact ⟨rfl, h⟩
  | cons t ts =>
    obtain ⟨hwt, hwts⟩ := hw
    have ht := measureOrdered_congr A σ σ' t hwt h
    have hts := measureOrderedList_congr A _ _ ts hwts ht.2
    simp only [measureOrderedList]
    exact ⟨by rw [ht.1, hts.1], hts.2⟩
end

end PTree

/-! ## Frame-loop visibility evaluation & idle-frame quiescence (b/596730091 shape)

On every frame, `CoreDocument.paint` (`CoreDocument.java:2463-2508`) evaluates every
`LayoutCompute` (`ComponentVisibilityOperation.evaluateInLayout`), unconditionally calling
`Component.setVisibility(v)` with the base visibility read from the variable store. Meanwhile,
a component's resolved `mVisibility` legitimately diverges from its base `mScheduledVisibility`
whenever:
1. `CollapsibleRowLayout`, `CollapsibleColumnLayout`, `FitBoxLayout`, or `FlowLayout` applies
   `OVERRIDE_GONE` to overflowed/unselected children (or to a `selfHidden` container itself),
2. `LayoutManager.layout` leaves descendants of a `GONE` ancestor untouched (matching
   `ideal_tree_layout_gone_preserves_unmeasured_children`), or
3. Legacy MV≤4 (`ENFORCE_CONSTRAINTS`) copies override bits into `mScheduledVisibility`.

Comparing and normalizing only base scheduled visibility (`setVisFixed`) guarantees 1-frame
fixed-point quiescence for every tree and static store; comparing against resolved `mVisibility`
(`setVisBuggy`, pre-fix) produces proven infinite repaint loops (`∀ n : Nat`). -/

/-- Integer visibility variable store (`ComponentVisibilityOperation`). -/
abbrev VStore := Nat → Visibility

/-- Container visibility selection policy for the frame-loop quiescence model. -/
inductive VKind where
  | box
  | column
  | collapsibleRow (limit : Nat)
  | fitBox (limit : Nat)
  deriving DecidableEq, Repr, Inhabited

/-- Component node carrying separate scheduled (`mScheduledVisibility`) and resolved
    (`mVisibility`) visibility bitmasks (`EffectiveVis`), an optional attached
    `ComponentVisibilityOperation` variable ID (`visVar`), and main-axis size (`mainSize`) for
    `Collapsible*`/`FitBox` selection. -/
inductive VTree where
  | node
      (id : Nat)
      (kind : VKind)
      (mainSize : Nat)
      (visVar : Option Nat)
      (scheduled : EffectiveVis)
      (resolved : EffectiveVis)
      (kids : List VTree)
  deriving Repr, Inhabited

namespace VTree

def id : VTree → Nat
  | .node i _ _ _ _ _ _ => i

def mainSize : VTree → Nat
  | .node _ _ w _ _ _ _ => w

def scheduled : VTree → EffectiveVis
  | .node _ _ _ _ s _ _ => s

def resolved : VTree → EffectiveVis
  | .node _ _ _ _ _ r _ => r

def setResolved (r : EffectiveVis) : VTree → VTree
  | .node i k w vv sched _ kids => .node i k w vv sched r kids

def setScheduledAndResolved (s r : EffectiveVis) : VTree → VTree
  | .node i k w vv _ _ kids => .node i k w vv s r kids

mutual
/-- Update a container's main-axis `limit` (modeling a host viewport resize). -/
def setLimit (target : Nat) (newLimit : Nat) : VTree → VTree
  | .node i k w vv sched res kids =>
    let k' := if i = target then
      match k with
      | .collapsibleRow _ => .collapsibleRow newLimit
      | .fitBox _ => .fitBox newLimit
      | other => other
    else k
    .node i k' w vv sched res (setLimitList target newLimit kids)

def setLimitList (target : Nat) (newLimit : Nat) : List VTree → List VTree
  | [] => []
  | t :: ts => setLimit target newLimit t :: setLimitList target newLimit ts
end

mutual
/-- Effective visibility per node in pre-order (`visCombine ancestorVis resolved.effective`),
    matching `Component.isVisible` / `isInvisible` / `isGone` (`Component.java:963-1018`). -/
def effectiveVisList (ancVis : Visibility) : VTree → List (Nat × Visibility)
  | .node i _ _ _ _ res kids =>
    let eff := visCombine ancVis res.effective
    (i, eff) :: effectiveVisListKids eff kids

def effectiveVisListKids (ancVis : Visibility) : List VTree → List (Nat × Visibility)
  | [] => []
  | t :: ts => effectiveVisList ancVis t ++ effectiveVisListKids ancVis ts
end

/-- Semantics of `Component.setVisibility(v)` given `(incoming, mScheduledVisibility, mVisibility)`:
    returns `(newScheduled, didInvalidateMeasure)`. -/
abbrev SetVisFn := Visibility → EffectiveVis → EffectiveVis → EffectiveVis × Bool

/-- **Fixed `Component.setVisibility`:** strips any override bits from `mScheduledVisibility` and
    invalidates if and only if `v ≠ scheduled.base` (never comparing against `resolved`). -/
def setVisFixed : SetVisFn := fun v scheduled _resolved =>
  (⟨v, none⟩, v != scheduled.base)

/-- **Pre-fix `Component.setVisibility`:** invalidates whenever raw `⟨v, none⟩` differs from
    either `resolved` (`mVisibility`) or `scheduled` (`mScheduledVisibility`). -/
def setVisBuggy : SetVisFn := fun v scheduled resolved =>
  let incoming : EffectiveVis := ⟨v, none⟩
  if incoming != resolved || incoming != scheduled then
    (incoming, true)
  else
    (scheduled, false)

mutual
/-- Evaluate all `ComponentVisibilityOperation`s in the tree (`CoreDocument.paint:2469-2475`).
    Returns the updated tree and whether any node triggered `invalidateMeasure()`. -/
def evalLayoutCompute (sv : SetVisFn) (σ : VStore) : VTree → VTree × Bool
  | .node i k w vv sched res kids =>
    let (sched', invSelf) := match vv with
      | none => (sched, false)
      | some vid => sv (σ vid) sched res
    let (kids', invKids) := evalLayoutComputeList sv σ kids
    (.node i k w vv sched' res kids', invSelf || invKids)

def evalLayoutComputeList (sv : SetVisFn) (σ : VStore) : List VTree → List VTree × Bool
  | [] => ([], false)
  | t :: ts =>
    let (t', i1) := evalLayoutCompute sv σ t
    let (ts', i2) := evalLayoutComputeList sv σ ts
    (t' :: ts', i1 || i2)
end

mutual
/-- Layout visibility pass under MV=5 (`COMPOSITIONAL_MEASURE`):
    - A `GONE` node (`scheduled.base = .gone`) sets `resolved := ⟨.gone, none⟩` and preserves its
      descendants untouched (matching `ideal_tree_layout_gone_preserves_unmeasured_children`).
    - `box`/`column` resolve self to `⟨scheduled.base, none⟩` and recurse on children.
    - `collapsibleRow limit` greedily fits non-`GONE` children; overflowed children get
      `resolved := ⟨base, some .gone⟩` (leaving `scheduled` unpoisoned and subtrees untouched);
      if zero children fit, the container gets `selfHidden` (`resolved := ⟨base, some .gone⟩`).
    - `fitBox limit` selects the first non-`GONE` child with `mainSize ≤ limit`; unselected
      children get `resolved := ⟨base, some .gone⟩`; if none fit, the container self-hides. -/
def layoutVis : VTree → VTree
  | .node i k w vv sched _res kids =>
    if sched.base.isGone then
      .node i k w vv sched ⟨.gone, none⟩ kids
    else
      match k with
      | .box | .column =>
        .node i k w vv sched ⟨sched.base, none⟩ (layoutVisList kids)
      | .collapsibleRow limit =>
        let (kids', keptCount) := layoutCollapsibleKids limit 0 false kids
        let selfRes : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        .node i k w vv sched selfRes kids'
      | .fitBox limit =>
        let (kids', found) := layoutFitBoxKids limit false kids
        let selfRes : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        .node i k w vv sched selfRes kids'

def layoutVisList : List VTree → List VTree
  | [] => []
  | t :: ts => layoutVis t :: layoutVisList ts

def layoutCollapsibleKids (limit used : Nat) (overflow : Bool) : List VTree → List VTree × Nat
  | [] => ([], 0)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', cnt) := layoutCollapsibleKids limit used overflow ts
      (t.setResolved ⟨.gone, none⟩ :: ts', cnt)
    else if !overflow && used + t.mainSize ≤ limit then
      let (ts', cnt) := layoutCollapsibleKids limit (used + t.mainSize) false ts
      (layoutVis t :: ts', cnt + 1)
    else
      let (ts', cnt) := layoutCollapsibleKids limit used true ts
      (t.setResolved ⟨t.scheduled.base, some .gone⟩ :: ts', cnt)

def layoutFitBoxKids (limit : Nat) (found : Bool) : List VTree → List VTree × Bool
  | [] => ([], found)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', f) := layoutFitBoxKids limit found ts
      (t.setResolved ⟨.gone, none⟩ :: ts', f)
    else if !found && t.mainSize ≤ limit then
      let (ts', f) := layoutFitBoxKids limit true ts
      (layoutVis t :: ts', f)
    else
      let (ts', f) := layoutFitBoxKids limit found ts
      (t.setResolved ⟨t.scheduled.base, some .gone⟩ :: ts', f)
end

mutual
/-- Legacy MV≤4 (`ENFORCE_CONSTRAINTS`) layout variant where `BaseModernMeasurePolicy` /
    `LegacyMeasurePolicy` also copy `OVERRIDE_GONE` bits into `mScheduledVisibility`. -/
def layoutVisLegacyPoisoned : VTree → VTree
  | .node i k w vv sched _res kids =>
    if sched.base.isGone then
      .node i k w vv sched ⟨.gone, none⟩ kids
    else
      match k with
      | .box | .column =>
        .node i k w vv sched ⟨sched.base, none⟩ (layoutVisLegacyPoisonedList kids)
      | .collapsibleRow limit =>
        let (kids', keptCount) := layoutCollapsibleKidsPoisoned limit 0 false kids
        let selfRes : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        let selfSched : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else sched
        .node i k w vv selfSched selfRes kids'
      | .fitBox limit =>
        let (kids', found) := layoutFitBoxKidsPoisoned limit false kids
        let selfRes : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        let selfSched : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else sched
        .node i k w vv selfSched selfRes kids'

def layoutVisLegacyPoisonedList : List VTree → List VTree
  | [] => []
  | t :: ts => layoutVisLegacyPoisoned t :: layoutVisLegacyPoisonedList ts

def layoutCollapsibleKidsPoisoned (limit used : Nat) (overflow : Bool) :
    List VTree → List VTree × Nat
  | [] => ([], 0)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', cnt) := layoutCollapsibleKidsPoisoned limit used overflow ts
      let poisoned : EffectiveVis := ⟨.gone, some .gone⟩
      (t.setScheduledAndResolved poisoned poisoned :: ts', cnt)
    else if !overflow && used + t.mainSize ≤ limit then
      let (ts', cnt) := layoutCollapsibleKidsPoisoned limit (used + t.mainSize) false ts
      (layoutVisLegacyPoisoned t :: ts', cnt + 1)
    else
      let (ts', cnt) := layoutCollapsibleKidsPoisoned limit used true ts
      let poisoned : EffectiveVis := ⟨t.scheduled.base, some .gone⟩
      (t.setScheduledAndResolved poisoned poisoned :: ts', cnt)

def layoutFitBoxKidsPoisoned (limit : Nat) (found : Bool) : List VTree → List VTree × Bool
  | [] => ([], found)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', f) := layoutFitBoxKidsPoisoned limit found ts
      (t.setResolved ⟨.gone, none⟩ :: ts', f)
    else if !found && t.mainSize ≤ limit then
      let (ts', f) := layoutFitBoxKidsPoisoned limit true ts
      (layoutVisLegacyPoisoned t :: ts', f)
    else
      let (ts', f) := layoutFitBoxKidsPoisoned limit found ts
      let poisoned : EffectiveVis := ⟨t.scheduled.base, some .gone⟩
      (t.setScheduledAndResolved poisoned poisoned :: ts', f)
end

/-- Frame-level engine state across `CoreDocument.paint` calls. -/
structure FrameState where
  tree : VTree
  rootNeedsMeasure : Bool
  needsRepaintFlag : Bool
  repaintNext : Bool
  relayoutCount : Nat
  deriving Repr, Inhabited

/-- One frame of `CoreDocument.paint` (`CoreDocument.java:2463-2508` +
    `RootLayoutComponent.paint:619`):
    1. Evaluate every `LayoutCompute` (`ComponentVisibilityOperation`). Any invalidation sets
       `rootNeedsMeasure := true` and `needsRepaintFlag := true`.
    2. If `rootNeedsMeasure`, run `lay` (clears `rootNeedsMeasure`, increments `relayoutCount`).
    3. Latch `repaintNext := needsRepaintFlag` (line 2505, before `RootLayoutComponent.paint`).
    4. Clear `needsRepaintFlag := false` during `RootLayoutComponent.paint` (line 619). -/
def paintFrame (sv : SetVisFn) (lay : VTree → VTree) (σ : VStore) (st : FrameState) : FrameState :=
  let (t1, inv) := evalLayoutCompute sv σ st.tree
  let nm1 := st.rootNeedsMeasure || inv
  let flag1 := st.needsRepaintFlag || inv
  let (t2, rc2) := if nm1 then (lay t1, st.relayoutCount + 1) else (t1, st.relayoutCount)
  { tree := t2
    rootNeedsMeasure := false
    needsRepaintFlag := false
    repaintNext := flag1
    relayoutCount := rc2 }

def paintFrameN (sv : SetVisFn) (lay : VTree → VTree) (σ : VStore) :
    Nat → FrameState → FrameState
  | 0, st => st
  | n + 1, st => paintFrameN sv lay σ n (paintFrame sv lay σ st)

/-! ### Frame-loop quiescence laws -/

mutual
/-- `VisSynced σ t`: every node attached to a visibility variable has `scheduled.base = σ vid`. -/
def VisSynced (σ : VStore) : VTree → Prop
  | .node _ _ _ vv sched _ kids =>
    (∀ vid, vv = some vid → sched.base = σ vid) ∧ VisSyncedList σ kids

def VisSyncedList (σ : VStore) : List VTree → Prop
  | [] => True
  | t :: ts => VisSynced σ t ∧ VisSyncedList σ ts
end

mutual
/-- `OverridesClean t`: every node attached to a visibility variable has `scheduled.override = none`. -/
def OverridesClean : VTree → Prop
  | .node _ _ _ vv sched _ kids =>
    (∀ vid, vv = some vid → sched.override = none) ∧ OverridesCleanList kids

def OverridesCleanList : List VTree → Prop
  | [] => True
  | t :: ts => OverridesClean t ∧ OverridesCleanList ts
end

theorem visSynced_setResolved (σ : VStore) (r : EffectiveVis) (t : VTree)
    (h : VisSynced σ t) : VisSynced σ (t.setResolved r) := by
  cases t with
  | node i k w vv sched res kids => exact h

theorem visSynced_setScheduledAndResolved_sameBase (σ : VStore) (o : Option Visibility)
    (r : EffectiveVis) (t : VTree) (h : VisSynced σ t) :
    VisSynced σ (t.setScheduledAndResolved ⟨t.scheduled.base, o⟩ r) := by
  cases t with
  | node i k w vv sched res kids => exact h

theorem overridesClean_setResolved (r : EffectiveVis) (t : VTree)
    (h : OverridesClean t) : OverridesClean (t.setResolved r) := by
  cases t with
  | node i k w vv sched res kids => exact h

mutual
/-- One `evalLayoutCompute setVisFixed` pass always establishes `VisSynced σ` and cleans
    override bits on every variable-driven node's `mScheduledVisibility`. -/
theorem evalLayoutCompute_fixed_establishes (σ : VStore) (t : VTree) :
    VisSynced σ (evalLayoutCompute setVisFixed σ t).1 ∧
      OverridesClean (evalLayoutCompute setVisFixed σ t).1 := by
  cases t with
  | node i k w vv sched res kids =>
    have hk := evalLayoutComputeList_fixed_establishes σ kids
    cases vv with
    | none =>
      simp only [evalLayoutCompute, VisSynced, OverridesClean, reduceCtorEq, false_implies,
        implies_true, true_and]
      exact hk
    | some vid =>
      simp only [evalLayoutCompute, setVisFixed, VisSynced, OverridesClean, Option.some.injEq]
      exact ⟨⟨fun _ hv => by subst hv; rfl, hk.1⟩, ⟨fun _ _ => trivial, hk.2⟩⟩

theorem evalLayoutComputeList_fixed_establishes (σ : VStore) (ts : List VTree) :
    VisSyncedList σ (evalLayoutComputeList setVisFixed σ ts).1 ∧
      OverridesCleanList (evalLayoutComputeList setVisFixed σ ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    have ht := evalLayoutCompute_fixed_establishes σ t
    have hts := evalLayoutComputeList_fixed_establishes σ ts
    simp only [evalLayoutComputeList, VisSyncedList, OverridesCleanList]
    exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩
end

mutual
/-- **No spurious invalidation:** once `VisSynced σ t` holds, `evalLayoutCompute setVisFixed`
    never triggers `invalidateMeasure()`, regardless of `resolved` overrides or stale subtrees
    or MV≤4-poisoned `scheduled.override` bits. -/
theorem evalLayoutCompute_fixed_synced_no_inv (σ : VStore) (t : VTree) (h : VisSynced σ t) :
    (evalLayoutCompute setVisFixed σ t).2 = false := by
  cases t with
  | node i k w vv sched res kids =>
    have hk := evalLayoutComputeList_fixed_synced_no_inv σ kids h.2
    cases vv with
    | none =>
      simp only [evalLayoutCompute]
      simpa using hk
    | some vid =>
      have hEq : sched.base = σ vid := h.1 vid rfl
      simp only [evalLayoutCompute, setVisFixed, hEq, bne_self_eq_false]
      simpa using hk

theorem evalLayoutComputeList_fixed_synced_no_inv (σ : VStore) (ts : List VTree)
    (h : VisSyncedList σ ts) : (evalLayoutComputeList setVisFixed σ ts).2 = false := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := evalLayoutCompute_fixed_synced_no_inv σ t h.1
    have hts := evalLayoutComputeList_fixed_synced_no_inv σ ts h.2
    simp only [evalLayoutComputeList, ht, hts, Bool.false_or]
end

mutual
/-- When `VisSynced σ t` and `OverridesClean t` both hold, `evalLayoutCompute setVisFixed` is an
    exact identity on the tree with zero invalidations. -/
theorem evalLayoutCompute_fixed_id (σ : VStore) (t : VTree)
    (hs : VisSynced σ t) (hc : OverridesClean t) :
    evalLayoutCompute setVisFixed σ t = (t, false) := by
  cases t with
  | node i k w vv sched res kids =>
    have hk := evalLayoutComputeList_fixed_id σ kids hs.2 hc.2
    cases vv with
    | none =>
      simp only [evalLayoutCompute, hk, Bool.false_or]
    | some vid =>
      have hBase : sched.base = σ vid := hs.1 vid rfl
      have hOvr : sched.override = none := hc.1 vid rfl
      have hSched : (⟨σ vid, none⟩ : EffectiveVis) = sched := by
        cases sched with
        | mk b o =>
          simp only at hBase hOvr
          subst hBase; subst hOvr; rfl
      simp only [evalLayoutCompute, setVisFixed, hBase, bne_self_eq_false, hSched, hk, Bool.false_or]

theorem evalLayoutComputeList_fixed_id (σ : VStore) (ts : List VTree)
    (hs : VisSyncedList σ ts) (hc : OverridesCleanList ts) :
    evalLayoutComputeList setVisFixed σ ts = (ts, false) := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := evalLayoutCompute_fixed_id σ t hs.1 hc.1
    have hts := evalLayoutComputeList_fixed_id σ ts hs.2 hc.2
    simp only [evalLayoutComputeList, ht, hts, Bool.false_or]
end

mutual
/-- MV=5 `layoutVis` preserves `VisSynced σ` on every tree (it never mutates `scheduled.base`). -/
theorem layoutVis_preserves_synced (σ : VStore) (t : VTree)
    (hs : VisSynced σ t) : VisSynced σ (layoutVis t) := by
  cases t with
  | node i k w vv sched res kids =>
    simp only [layoutVis]
    split
    · exact hs
    · cases k with
      | box | column =>
        exact ⟨hs.1, layoutVisList_preserves_synced σ kids hs.2⟩
      | collapsibleRow limit =>
        exact ⟨hs.1, layoutCollapsibleKids_preserves_synced σ limit 0 false kids hs.2⟩
      | fitBox limit =>
        exact ⟨hs.1, layoutFitBoxKids_preserves_synced σ limit false kids hs.2⟩

theorem layoutVisList_preserves_synced (σ : VStore) (ts : List VTree)
    (hs : VisSyncedList σ ts) : VisSyncedList σ (layoutVisList ts) := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    exact ⟨layoutVis_preserves_synced σ t hs.1, layoutVisList_preserves_synced σ ts hs.2⟩

theorem layoutCollapsibleKids_preserves_synced (σ : VStore) (limit used : Nat) (overflow : Bool)
    (ts : List VTree) (hs : VisSyncedList σ ts) :
    VisSyncedList σ (layoutCollapsibleKids limit used overflow ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    simp only [layoutCollapsibleKids]
    split
    · exact ⟨visSynced_setResolved σ _ t hs.1,
             layoutCollapsibleKids_preserves_synced σ limit used overflow ts hs.2⟩
    · split
      · exact ⟨layoutVis_preserves_synced σ t hs.1,
               layoutCollapsibleKids_preserves_synced σ limit (used + t.mainSize) false ts hs.2⟩
      · exact ⟨visSynced_setResolved σ _ t hs.1,
               layoutCollapsibleKids_preserves_synced σ limit used true ts hs.2⟩

theorem layoutFitBoxKids_preserves_synced (σ : VStore) (limit : Nat) (found : Bool)
    (ts : List VTree) (hs : VisSyncedList σ ts) :
    VisSyncedList σ (layoutFitBoxKids limit found ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    simp only [layoutFitBoxKids]
    split
    · exact ⟨visSynced_setResolved σ _ t hs.1,
             layoutFitBoxKids_preserves_synced σ limit found ts hs.2⟩
    · split
      · exact ⟨layoutVis_preserves_synced σ t hs.1,
               layoutFitBoxKids_preserves_synced σ limit true ts hs.2⟩
      · exact ⟨visSynced_setResolved σ _ t hs.1,
               layoutFitBoxKids_preserves_synced σ limit found ts hs.2⟩
end

mutual
/-- Even legacy MV≤4 `layoutVisLegacyPoisoned` preserves `VisSynced σ` (it only mutates
    `scheduled.override`, never `scheduled.base`). -/
theorem layoutVisLegacyPoisoned_preserves_synced (σ : VStore) (t : VTree)
    (hs : VisSynced σ t) : VisSynced σ (layoutVisLegacyPoisoned t) := by
  cases t with
  | node i k w vv sched res kids =>
    simp only [layoutVisLegacyPoisoned]
    split
    · exact hs
    · cases k with
      | box | column =>
        exact ⟨hs.1, layoutVisLegacyPoisonedList_preserves_synced σ kids hs.2⟩
      | collapsibleRow limit =>
        have hk := layoutCollapsibleKidsPoisoned_preserves_synced σ limit 0 false kids hs.2
        simp only [VisSynced]
        exact ⟨fun vid hv => by split <;> exact hs.1 vid hv, hk⟩
      | fitBox limit =>
        have hk := layoutFitBoxKidsPoisoned_preserves_synced σ limit false kids hs.2
        simp only [VisSynced]
        exact ⟨fun vid hv => by split <;> exact hs.1 vid hv, hk⟩

theorem layoutVisLegacyPoisonedList_preserves_synced (σ : VStore) (ts : List VTree)
    (hs : VisSyncedList σ ts) : VisSyncedList σ (layoutVisLegacyPoisonedList ts) := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    exact ⟨layoutVisLegacyPoisoned_preserves_synced σ t hs.1,
           layoutVisLegacyPoisonedList_preserves_synced σ ts hs.2⟩

theorem layoutCollapsibleKidsPoisoned_preserves_synced (σ : VStore) (limit used : Nat)
    (overflow : Bool) (ts : List VTree) (hs : VisSyncedList σ ts) :
    VisSyncedList σ (layoutCollapsibleKidsPoisoned limit used overflow ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    simp only [layoutCollapsibleKidsPoisoned]
    split
    · rename_i hGone
      have hBaseGone : t.scheduled.base = .gone := by
        cases hb : t.scheduled.base <;> simp [hb, Visibility.isGone] at hGone ⊢
      have hts := layoutCollapsibleKidsPoisoned_preserves_synced σ limit used overflow ts hs.2
      have ht : VisSynced σ (t.setScheduledAndResolved ⟨.gone, some .gone⟩ ⟨.gone, some .gone⟩) := by
        cases t with
        | node i k w vv sched res kids =>
          simp only [setScheduledAndResolved, VisSynced]
          exact ⟨fun vid hv => by rw [← hBaseGone]; exact hs.1.1 vid hv, hs.1.2⟩
      exact ⟨ht, hts⟩
    · split
      · exact ⟨layoutVisLegacyPoisoned_preserves_synced σ t hs.1,
               layoutCollapsibleKidsPoisoned_preserves_synced σ limit (used + t.mainSize) false ts hs.2⟩
      · exact ⟨visSynced_setScheduledAndResolved_sameBase σ (some .gone) _ t hs.1,
               layoutCollapsibleKidsPoisoned_preserves_synced σ limit used true ts hs.2⟩

theorem layoutFitBoxKidsPoisoned_preserves_synced (σ : VStore) (limit : Nat) (found : Bool)
    (ts : List VTree) (hs : VisSyncedList σ ts) :
    VisSyncedList σ (layoutFitBoxKidsPoisoned limit found ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    simp only [layoutFitBoxKidsPoisoned]
    split
    · exact ⟨visSynced_setResolved σ _ t hs.1,
             layoutFitBoxKidsPoisoned_preserves_synced σ limit found ts hs.2⟩
    · split
      · exact ⟨layoutVisLegacyPoisoned_preserves_synced σ t hs.1,
               layoutFitBoxKidsPoisoned_preserves_synced σ limit true ts hs.2⟩
      · exact ⟨visSynced_setScheduledAndResolved_sameBase σ (some .gone) _ t hs.1,
               layoutFitBoxKidsPoisoned_preserves_synced σ limit found ts hs.2⟩
end

/-- **Universal Idle-Frame Quiescence Law (b/596730091):**
    For *any* layout policy `lay` that preserves base scheduled visibilities (covering both MV=5
    `layoutVis` and legacy MV≤4 `layoutVisLegacyPoisoned`), *any* tree `t`, *any* initial state
    `st`, and *any* static visibility store `σ`, after at most one settling frame (`st1`), every
    subsequent idle frame (`n + 1` steps after `st1`) has `repaintNext = false`
    (`doc.needsRepaint() == -1`), `rootNeedsMeasure = false`, `needsRepaintFlag = false`, zero
    extra relayouts, and clean override-free scheduled visibilities. -/
theorem paintFrame_fixed_quiescent (lay : VTree → VTree)
    (hLay : ∀ σ t, VisSynced σ t → VisSynced σ (lay t))
    (σ : VStore) (st : FrameState) :
    let st1 := paintFrame setVisFixed lay σ st
    ∀ n : Nat,
      let stN := paintFrameN setVisFixed lay σ (n + 1) st1
      stN.repaintNext = false ∧
        stN.rootNeedsMeasure = false ∧
        stN.needsRepaintFlag = false ∧
        stN.relayoutCount = st1.relayoutCount ∧
        VisSynced σ stN.tree ∧
        OverridesClean stN.tree := by
  intro st1
  have hSt1Sync : VisSynced σ st1.tree := by
    have hE := (evalLayoutCompute_fixed_establishes σ st.tree).1
    dsimp only [st1, paintFrame]
    split
    · exact hLay σ _ hE
    · exact hE
  have hSt1Flags : st1.rootNeedsMeasure = false ∧ st1.needsRepaintFlag = false := ⟨rfl, rfl⟩
  have hStep : ∀ s : FrameState,
      VisSynced σ s.tree → s.rootNeedsMeasure = false → s.needsRepaintFlag = false →
      let s' := paintFrame setVisFixed lay σ s
      s'.repaintNext = false ∧ s'.rootNeedsMeasure = false ∧ s'.needsRepaintFlag = false ∧
        s'.relayoutCount = s.relayoutCount ∧ VisSynced σ s'.tree ∧ OverridesClean s'.tree := by
    intro s hSync hNm hNf
    have hNoInv := evalLayoutCompute_fixed_synced_no_inv σ s.tree hSync
    have hEst := evalLayoutCompute_fixed_establishes σ s.tree
    dsimp only [paintFrame]
    rw [hNm, hNf, hNoInv]
    exact ⟨rfl, rfl, rfl, rfl, hEst.1, hEst.2⟩
  intro n
  induction n with
  | zero =>
    simpa [paintFrameN] using hStep st1 hSt1Sync hSt1Flags.1 hSt1Flags.2
  | succ k ih =>
    have hPrev := ih
    have hPrevStep := hStep (paintFrameN setVisFixed lay σ (k + 1) st1)
      hPrev.2.2.2.2.1 hPrev.2.1 hPrev.2.2.1
    have hUnfold : paintFrameN setVisFixed lay σ (k + 2) st1 =
        paintFrame setVisFixed lay σ (paintFrameN setVisFixed lay σ (k + 1) st1) := by
      clear hPrev hPrevStep ih
      suffices ∀ m s, paintFrameN setVisFixed lay σ (m + 1) s =
          paintFrame setVisFixed lay σ (paintFrameN setVisFixed lay σ m s) from this (k + 1) st1
      intro m
      induction m with
      | zero => intro s; rfl
      | succ j ihj => intro s; exact ihj (paintFrame setVisFixed lay σ s)
    rw [hUnfold]
    exact ⟨hPrevStep.1, hPrevStep.2.1, hPrevStep.2.2.1,
           hPrevStep.2.2.2.1.trans hPrev.2.2.2.1,
           hPrevStep.2.2.2.2.1, hPrevStep.2.2.2.2.2⟩

/-- **Universal Strict Fixed-Point Law:** for any layout policy `lay` preserving base scheduled
    visibilities (both MV=5 `layoutVis` and legacy MV≤4 `layoutVisLegacyPoisoned`), after one
    settling frame `st1`, the next idle frame `st2` is an exact fixed point
    (`paintFrame setVisFixed lay σ st2 = st2`). -/
theorem paintFrame_fixed_idempotent (lay : VTree → VTree)
    (hLay : ∀ σ t, VisSynced σ t → VisSynced σ (lay t))
    (σ : VStore) (st : FrameState) :
    let st1 := paintFrame setVisFixed lay σ st
    let st2 := paintFrame setVisFixed lay σ st1
    paintFrame setVisFixed lay σ st2 = st2 := by
  intro st1 st2
  have hQ : st2.repaintNext = false ∧ st2.rootNeedsMeasure = false ∧
      st2.needsRepaintFlag = false ∧ st2.relayoutCount = st1.relayoutCount ∧
      VisSynced σ st2.tree ∧ OverridesClean st2.tree :=
    paintFrame_fixed_quiescent lay hLay σ st 0
  obtain ⟨hRn, hNm, hNf, -, hSync, hClean⟩ := hQ
  have hId := evalLayoutCompute_fixed_id σ st2.tree hSync hClean
  cases hSt2 : st2 with
  | mk tree nm nf rn rc =>
    simp only [hSt2] at hRn hNm hNf hId
    subst hRn; subst hNm; subst hNf
    simp only [paintFrame, hId, Bool.false_or]
    rfl

/-- **MV=5 (`COMPOSITIONAL_MEASURE`) Idle-Frame Quiescence Law.** -/
theorem paintFrame_mv5_quiescent (σ : VStore) (st : FrameState) :
    let st1 := paintFrame setVisFixed layoutVis σ st
    let st2 := paintFrame setVisFixed layoutVis σ st1
    st2.repaintNext = false ∧ st2.relayoutCount = st1.relayoutCount ∧
      paintFrame setVisFixed layoutVis σ st2 = st2 := by
  have hQ := paintFrame_fixed_quiescent layoutVis layoutVis_preserves_synced σ st 0
  have hId := paintFrame_fixed_idempotent layoutVis layoutVis_preserves_synced σ st
  exact ⟨hQ.1, hQ.2.2.2.1, hId⟩

/-- **Legacy MV≤4 (`ENFORCE_CONSTRAINTS` with override-poisoned `mScheduledVisibility`) Quiescence
    and Self-Healing Law:** `setVisFixed` heals poisoned override bits on the first idle frame and
    reaches an exact fixed point with zero extra relayouts. -/
theorem paintFrame_mv4_poisoned_quiescent (σ : VStore) (st : FrameState) :
    let st1 := paintFrame setVisFixed layoutVisLegacyPoisoned σ st
    let st2 := paintFrame setVisFixed layoutVisLegacyPoisoned σ st1
    st2.repaintNext = false ∧ st2.relayoutCount = st1.relayoutCount ∧
      OverridesClean st2.tree ∧
      paintFrame setVisFixed layoutVisLegacyPoisoned σ st2 = st2 := by
  have hQ := paintFrame_fixed_quiescent layoutVisLegacyPoisoned
    layoutVisLegacyPoisoned_preserves_synced σ st 0
  have hId := paintFrame_fixed_idempotent layoutVisLegacyPoisoned
    layoutVisLegacyPoisoned_preserves_synced σ st
  exact ⟨hQ.1, hQ.2.2.2.1, hQ.2.2.2.2.2, hId⟩

/-! ### Pre-fix infinite-loop refutations (b/596730091) -/

/-- Helper lifting a 1-frame self-reproducing loop witness to `∀ n : Nat`. -/
theorem paintFrameN_infinite_loop (sv : SetVisFn) (lay : VTree → VTree) (σ : VStore)
    (t : VTree)
    (hInv : (evalLayoutCompute sv σ t).2 = true)
    (hFix : lay (evalLayoutCompute sv σ t).1 = t)
    (n rc : Nat) :
    paintFrameN sv lay σ n ⟨t, false, false, true, rc⟩ = ⟨t, false, false, true, rc + n⟩ := by
  induction n generalizing rc with
  | zero => rfl
  | succ k ih =>
    have hStep : paintFrame sv lay σ ⟨t, false, false, true, rc⟩ = ⟨t, false, false, true, rc + 1⟩ := by
      simp only [paintFrame, hInv, Bool.false_or, ite_true, hFix]
    simp only [paintFrameN, hStep]
    rw [ih (rc + 1)]
    congr 1
    omega

/-- Scenario 1: `CollapsibleRow(limit=100)` with a 60px child and an overflowed 60px `VISIBLE`
    child carrying `ComponentVisibilityOperation(VISIBLE)`. -/
def collapsibleOverflowTree : VTree :=
  .node 10 (.collapsibleRow 100) 100 none ⟨.visible, none⟩ ⟨.visible, none⟩ [
    .node 11 .box 60 none ⟨.visible, none⟩ ⟨.visible, none⟩ [],
    .node 12 .box 60 (some 100) ⟨.visible, none⟩ ⟨.visible, none⟩ []
  ]

def collapsibleOverflowStore : VStore := fun _ => .visible

def collapsibleOverflowInit : FrameState :=
  { tree := collapsibleOverflowTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 1:** `setVisBuggy` loops infinitely on an overflowed `VISIBLE` child in
    `CollapsibleRow` (`repaintNext = true` and `relayoutCount = n + 1` on every frame `n + 1`). -/
theorem buggySetVis_collapsibleRow_overflow_loops (n : Nat) :
    let s := paintFrameN setVisBuggy layoutVis collapsibleOverflowStore (n + 1) collapsibleOverflowInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  have h1 : paintFrame setVisBuggy layoutVis collapsibleOverflowStore collapsibleOverflowInit =
      ⟨layoutVis collapsibleOverflowTree, false, false, true, 1⟩ := rfl
  have hInv : (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis collapsibleOverflowTree)).2 = true := rfl
  have hFix : layoutVis (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis collapsibleOverflowTree)).1 = layoutVis collapsibleOverflowTree := rfl
  dsimp only
  rw [paintFrameN, h1, paintFrameN_infinite_loop _ _ _ _ hInv hFix n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-- Scenario 2: `CollapsibleRow(limit=100)` with its own `ComponentVisibilityOperation(VISIBLE)`
    and a single 150px child (`selfHidden` -> `OVERRIDE_GONE`). -/
def selfHiddenTree : VTree :=
  .node 10 (.collapsibleRow 100) 100 (some 100) ⟨.visible, none⟩ ⟨.visible, none⟩ [
    .node 11 .box 150 none ⟨.visible, none⟩ ⟨.visible, none⟩ []
  ]

def selfHiddenInit : FrameState :=
  { tree := selfHiddenTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 2:** `setVisBuggy` loops infinitely on a `selfHidden` `CollapsibleRow` carrying
    its own `ComponentVisibilityOperation(VISIBLE)`. -/
theorem buggySetVis_collapsibleRow_selfHidden_loops (n : Nat) :
    let s := paintFrameN setVisBuggy layoutVis collapsibleOverflowStore (n + 1) selfHiddenInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  have h1 : paintFrame setVisBuggy layoutVis collapsibleOverflowStore selfHiddenInit =
      ⟨layoutVis selfHiddenTree, false, false, true, 1⟩ := rfl
  have hInv : (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis selfHiddenTree)).2 = true := rfl
  have hFix : layoutVis (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis selfHiddenTree)).1 = layoutVis selfHiddenTree := rfl
  dsimp only
  rw [paintFrameN, h1, paintFrameN_infinite_loop _ _ _ _ hInv hFix n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-- Scenario 3: `FitBox(limit=100)` with two 80px children where the unselected second child
    carries `ComponentVisibilityOperation(VISIBLE)`. -/
def fitBoxUnselectedTree : VTree :=
  .node 10 (.fitBox 100) 100 none ⟨.visible, none⟩ ⟨.visible, none⟩ [
    .node 11 .box 80 none ⟨.visible, none⟩ ⟨.visible, none⟩ [],
    .node 12 .box 80 (some 100) ⟨.visible, none⟩ ⟨.visible, none⟩ []
  ]

def fitBoxUnselectedInit : FrameState :=
  { tree := fitBoxUnselectedTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 3:** `setVisBuggy` loops infinitely on an unselected `VISIBLE` child in
    `FitBox`. -/
theorem buggySetVis_fitBox_unselected_loops (n : Nat) :
    let s := paintFrameN setVisBuggy layoutVis collapsibleOverflowStore (n + 1) fitBoxUnselectedInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  have h1 : paintFrame setVisBuggy layoutVis collapsibleOverflowStore fitBoxUnselectedInit =
      ⟨layoutVis fitBoxUnselectedTree, false, false, true, 1⟩ := rfl
  have hInv : (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis fitBoxUnselectedTree)).2 = true := rfl
  have hFix : layoutVis (evalLayoutCompute setVisBuggy collapsibleOverflowStore
      (layoutVis fitBoxUnselectedTree)).1 = layoutVis fitBoxUnselectedTree := rfl
  dsimp only
  rw [paintFrameN, h1, paintFrameN_infinite_loop _ _ _ _ hInv hFix n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-- Scenario 4 (`stocks.rc` `470x284` shape): a `Column` containing a `GONE` `Box` (`var 1 = GONE`)
    whose descendant `Box` (`var 2 = GONE`) still has initial `mVisibility = VISIBLE` because the
    `GONE` ancestor skips laying out its subtree. -/
def goneAncestorTree : VTree :=
  .node 5 .column 200 none ⟨.visible, none⟩ ⟨.visible, none⟩ [
    .node 10 .box 200 (some 1) ⟨.visible, none⟩ ⟨.visible, none⟩ [
      .node 11 (.collapsibleRow 200) 200 none ⟨.visible, none⟩ ⟨.visible, none⟩ [
        .node 12 .box 40 (some 2) ⟨.visible, none⟩ ⟨.visible, none⟩ []
      ]
    ]
  ]

def goneAncestorStore : VStore := fun _ => .gone

def goneAncestorInit : FrameState :=
  { tree := goneAncestorTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 4 (`stocks.rc` `470x284`):** `setVisBuggy` loops infinitely on a descendant with
    `ComponentVisibilityOperation(GONE)` beneath a `GONE` ancestor whose subtree is never laid out. -/
theorem buggySetVis_goneAncestor_descendant_loops (n : Nat) :
    let s := paintFrameN setVisBuggy layoutVis goneAncestorStore (n + 1) goneAncestorInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let tAfter1 := layoutVis (evalLayoutCompute setVisBuggy goneAncestorStore goneAncestorTree).1
  have h1 : paintFrame setVisBuggy layoutVis goneAncestorStore goneAncestorInit =
      ⟨tAfter1, false, false, true, 1⟩ := rfl
  have hInv : (evalLayoutCompute setVisBuggy goneAncestorStore tAfter1).2 = true := rfl
  have hFix : layoutVis (evalLayoutCompute setVisBuggy goneAncestorStore tAfter1).1 = tAfter1 := rfl
  dsimp only
  rw [paintFrameN, h1, paintFrameN_infinite_loop _ _ _ _ hInv hFix n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

end VTree

end RemoteLayout.IdealSpec
