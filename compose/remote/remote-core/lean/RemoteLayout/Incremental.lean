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

end RemoteLayout.IdealSpec
