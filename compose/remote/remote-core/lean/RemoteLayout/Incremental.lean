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

  Plus the post-layout paint-phase `VariableSupport` & stably-`GONE` invalidation quiescence
  laws behind b/597263636 (`GTree`, `paintPassG`, `paintFrameG`):
  * **Stably-`GONE` Isolation (`Component.isStablyGoneForMeasure`):** under `COMPOSITIONAL_MEASURE`,
    `GONE` leaves (`CoreText`) and subtrees are skipped during measure, so their measurement caches
    (`mCachedString`/`mMeasureFontSize`) remain unmeasured or stale. `Component.invalidateMeasure`
    must stop at stably-`GONE` components/ancestors without dirtying visible ancestors or requesting
    repaints (`paintPassG_fixed_stablyGone_no_inv`, `fixedInv_carControls_quiescent_evenUnderBuggyStoreWrite`),
    while leaving `GONE → VISIBLE` transitions and `OVERRIDE_GONE` children unaffected
    (`fixed_goneCoreText_recovers_whenVisible`, `fixed_fitBox_overrideGone_coreText_promotes_whenShrunk`,
    `fixed_collapsibleRow_overrideGone_coreText_promotes_whenShrunk`).
  * **Store Write Idempotency (`RemoteComposeState.updateData` / `updateColor`):** writing an equal
    `String` or color value must not mark listeners dirty, or unmeasured `OVERRIDE_GONE` `CoreText`s
    in `FitBox`/`CollapsibleRow` still loop infinitely even with `isStablyGoneForMeasure`
    (`buggyStoreWrite_fitBox_overrideGone_coreText_loops`,
    `buggyStoreWrite_collapsibleRow_overrideGone_coreText_loops`).
  * Together, `storeWriteFixed` + `invFixed` establish universal idle-frame quiescence and exact
    fixed-point idempotence across all trees, variable stores, and initial states
    (`paintFrameG_fixed_quiescent`, `paintFrameG_fixed_idempotent`).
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

/-! ## Post-layout paint-phase `VariableSupport` & stably-`GONE` invalidation quiescence (b/597263636)

Models the full 5-phase `CoreDocument.paint` loop (`CoreDocument.java:2481-2558`) including:
1. Pre-layout `ComponentVisibilityOperation.evaluateInLayout` (`evalVis`),
2. MV=5 `COMPOSITIONAL_MEASURE` measure + layout (`layoutG`), which skips measuring `GONE` children,
   unselected `FitBox` children after the first match, and `CollapsibleRow` children after overflow,
   leaving their stateful leaf measurement caches (`CoreText.mCachedString` = `measuredVal`) `none`
   or stale,
3. Pre-paint `mNeedsRepaint` latch & `RootLayoutComponent.paint` flag clear,
4. Post-layout paint (`paintPassG`, `LayoutComponent.internalPaintingComponent:817-879`): painted
   containers execute `ComponentData` ops (`TextMerge.apply()` / `ColorExpression.apply()`) via
   `RemoteComposeState.updateData` / `updateColor` (`StoreWriteFn`), then invoke
   `CoreText.updateVariables` on dirty direct children (even if `GONE` or `OVERRIDE_GONE`), which
   calls `Component.invalidateMeasure` (`InvPolicy`) whenever `measuredVal ≠ some (valσ vid)`,
5. Post-paint `mRepaintNext` latch (`CoreDocument.java:2553-2558`). -/

/-- Dynamic variable store for `CoreText` text/color expressions (`TextMerge` / `ColorExpression`).
    For `coreText vid`, `valσ vid` models both the string/color content token and its measured
    main-axis width (`computeWrapSize`). -/
abbrev ValStore := Nat → Nat

/-- Node kinds for the paint-phase variable quiescence model. -/
inductive GKind where
  | box (mainSize : Nat)
  | column (mainSize : Nat)
  | collapsibleRow (limit : Nat)
  | fitBox (limit : Nat)
  | coreText (valVar : Nat)
  deriving DecidableEq, Repr, Inhabited

/-- Component node carrying visibility, `mFirstLayout`, `CoreText.mCachedString` (`measuredVal`),
    `RemoteComposeState` cached store value (`storeVal`), and `Operation.mDirty` (`dirtyVar`). -/
inductive GTree where
  | node
      (id : Nat)
      (kind : GKind)
      (visVar : Option Nat)
      (firstLayout : Bool)
      (scheduled : EffectiveVis)
      (resolved : EffectiveVis)
      (layoutVis : EffectiveVis)
      (measuredVal : Option Nat)
      (storeVal : Option Nat)
      (dirtyVar : Bool)
      (kids : List GTree)
  deriving Repr, Inhabited

namespace GTree

def id : GTree → Nat
  | .node i _ _ _ _ _ _ _ _ _ _ => i

def kind : GTree → GKind
  | .node _ k _ _ _ _ _ _ _ _ _ => k

def scheduled : GTree → EffectiveVis
  | .node _ _ _ _ s _ _ _ _ _ _ => s

def resolved : GTree → EffectiveVis
  | .node _ _ _ _ _ r _ _ _ _ _ => r

def measuredVal : GTree → Option Nat
  | .node _ _ _ _ _ _ _ mv _ _ _ => mv

/-- Main-axis size of a node under `valσ` (static size for containers/boxes, dynamic `valσ vid`
    for `coreText vid`). -/
def mainSize (valσ : ValStore) : GTree → Nat
  | .node _ (.box w) _ _ _ _ _ _ _ _ _ => w
  | .node _ (.column w) _ _ _ _ _ _ _ _ _ => w
  | .node _ (.collapsibleRow lim) _ _ _ _ _ _ _ _ _ => lim
  | .node _ (.fitBox lim) _ _ _ _ _ _ _ _ _ => lim
  | .node _ (.coreText vid) _ _ _ _ _ _ _ _ _ => valσ vid

/-- Exact mirror of `Component.isStablyGoneForMeasure()` (`Component.java`):
    already laid out (`!firstLayout`) with `GONE` `mVisibility`, `mScheduledVisibility`, and
    `mLayoutVisibility`. Crucially, an `OVERRIDE_GONE` child in `CollapsibleRow`/`FitBox` keeps
    `scheduled.base = .visible`, so `isStablyGone` is `false`. -/
def isStablyGone : GTree → Bool
  | .node _ _ _ fl sched res lay _ _ _ _ =>
    !fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone

/-- Mark a direct child as laid out `GONE` without measuring it (`measuredVal` and `kids`
    preserved untouched, matching `LayoutManager.layout` under MV=5). -/
def markGoneSkipped : GTree → GTree
  | .node i k vv _ sched _ _ mv sv dv kids =>
    .node i k vv false sched ⟨.gone, none⟩ ⟨.gone, none⟩ mv sv dv kids

/-- Mark a child `OVERRIDE_GONE` without measuring it (`measuredVal` and `kids` preserved,
    `scheduled` left unpoisoned, matching `FitBoxLayout` post-match and `CollapsibleRow`
    post-overflow skips). -/
def markOverrideGoneSkipped : GTree → GTree
  | .node i k vv _ sched _ _ mv sv dv kids =>
    let ovr : EffectiveVis := ⟨sched.base, some .gone⟩
    .node i k vv false sched ovr ovr mv sv dv kids

/-- Probe-measure a child that overflows `CollapsibleRow` or fails to fit `FitBox`, then mark it
    `OVERRIDE_GONE` (syncs `measuredVal` for `coreText` since `c.measure(...)` ran before deciding
    it overflowed). -/
def measureAndMarkOverrideGone (valσ : ValStore) : GTree → GTree
  | .node i (.coreText vid) vv _ sched _ _ _ sv dv kids =>
    let ovr : EffectiveVis := ⟨sched.base, some .gone⟩
    .node i (.coreText vid) vv false sched ovr ovr (some (valσ vid)) sv dv kids
  | .node i k vv _ sched _ _ mv sv dv kids =>
    let ovr : EffectiveVis := ⟨sched.base, some .gone⟩
    .node i k vv false sched ovr ovr mv sv dv kids

mutual
/-- Update a `CollapsibleRow`/`FitBox` main-axis `limit` (modeling a viewport resize). -/
def setLimit (target : Nat) (newLimit : Nat) : GTree → GTree
  | .node i k vv fl sched res lay mv sv dv kids =>
    let k' := if i = target then
      match k with
      | .collapsibleRow _ => .collapsibleRow newLimit
      | .fitBox _ => .fitBox newLimit
      | other => other
    else k
    .node i k' vv fl sched res lay mv sv dv (setLimitList target newLimit kids)

def setLimitList (target : Nat) (newLimit : Nat) : List GTree → List GTree
  | [] => []
  | t :: ts => setLimit target newLimit t :: setLimitList target newLimit ts
end

mutual
/-- Pre-order effective visibility list (`visCombine ancVis resolved.effective`). -/
def effectiveVisList (ancVis : Visibility) : GTree → List (Nat × Visibility)
  | .node i _ _ _ _ res _ _ _ _ kids =>
    let eff := visCombine ancVis res.effective
    (i, eff) :: effectiveVisListKids eff kids

def effectiveVisListKids (ancVis : Visibility) : List GTree → List (Nat × Visibility)
  | [] => []
  | t :: ts => effectiveVisList ancVis t ++ effectiveVisListKids ancVis ts
end

mutual
/-- Pre-order list of `(id, measuredVal)` for all `coreText` leaves in the tree. -/
def coreTextMeasuredList : GTree → List (Nat × Option Nat)
  | .node i (.coreText _) _ _ _ _ _ mv _ _ kids =>
    (i, mv) :: coreTextMeasuredListKids kids
  | .node _ _ _ _ _ _ _ _ _ _ kids =>
    coreTextMeasuredListKids kids

def coreTextMeasuredListKids : List GTree → List (Nat × Option Nat)
  | [] => []
  | t :: ts => coreTextMeasuredList t ++ coreTextMeasuredListKids ts
end

/-- Policy for `Component.invalidateMeasure` given `stablyGoneAncOrSelf`:
    returns whether the invalidation propagates to visible ancestors and sets `mNeedsRepaint`. -/
abbrev InvPolicy := Bool → Bool

/-- **Fixed `Component.invalidateMeasure`:** suppresses ancestor/root invalidation and repaint
    when the component or an ancestor satisfies `isStablyGoneForMeasure()`. -/
def invFixed : InvPolicy := fun stablyGone => !stablyGone

/-- **Pre-fix `Component.invalidateMeasure`:** unconditionally marks visible ancestors dirty and
    requests a root repaint even when stably `GONE`. -/
def invBuggy : InvPolicy := fun _ => true

/-- Semantics of `RemoteComposeState.updateData` / `updateColor` when `TextMerge.apply()` or
    `ColorExpression.apply()` writes `v` over `oldStoreVal`:
    returns `(newStoreVal, notifiedListeners)`. -/
abbrev StoreWriteFn := Option Nat → Nat → Option Nat × Bool

/-- **Fixed `RemoteComposeState.updateData` / `updateColor`:** value-equality deduplication
    (equal `String` or equal `int` color does not notify listeners). -/
def storeWriteFixed : StoreWriteFn := fun old v =>
  (some v, old != some v)

/-- **Pre-fix `RemoteComposeState.updateData` / `updateColor`:** reference inequality (`!=` on
    newly concatenated `String`) or unconditional `updateListeners(id)` in `updateColor` always
    marks listeners dirty on every paint. -/
def storeWriteBuggy : StoreWriteFn := fun _ v =>
  (some v, true)

mutual
/-- Phase 1 (`CoreDocument.paint:2481-2494`): evaluate `ComponentVisibilityOperation`s with
    `setVisFixed` (normalizing override bits and comparing only base scheduled visibility) and
    gating `invalidateMeasure` via `invPol`. -/
def evalVis (invPol : InvPolicy) (vσ : VStore) (ancStablyGone : Bool) : GTree → GTree × Bool
  | .node i k vv fl sched res lay mv sv dv kids =>
    let (sched', changed) := match vv with
      | none => (sched, false)
      | some vid => VTree.setVisFixed (vσ vid) sched res
    let selfUpdated : GTree := .node i k vv fl sched' res lay mv sv dv kids
    let selfStablyGone := selfUpdated.isStablyGone
    let invSelf := changed && invPol (ancStablyGone || selfStablyGone)
    let (kids', invKids) := evalVisList invPol vσ (ancStablyGone || selfStablyGone) kids
    (.node i k vv fl sched' res lay mv sv dv kids', invSelf || invKids)

def evalVisList (invPol : InvPolicy) (vσ : VStore) (ancStablyGone : Bool) :
    List GTree → List GTree × Bool
  | [] => ([], false)
  | t :: ts =>
    let (t', i1) := evalVis invPol vσ ancStablyGone t
    let (ts', i2) := evalVisList invPol vσ ancStablyGone ts
    (t' :: ts', i1 || i2)
end

mutual
/-- Phase 2 (`RootLayoutComponent.layout` under MV=5 `COMPOSITIONAL_MEASURE`):
    - `GONE` nodes are NOT measured (`measuredVal` unchanged) and their `kids` are untouched.
    - Non-`GONE` `coreText vid` is measured (`measuredVal := some (valσ vid)`).
    - `collapsibleRow limit` probes non-`GONE` children until overflow; the first overflowing child
      is probe-measured then marked `OVERRIDE_GONE`, while subsequent children are skipped
      unmeasured (`markOverrideGoneSkipped`).
    - `fitBox limit` probes non-`GONE` children until the first fit; non-fitting candidates before
      the match are probe-measured then marked `OVERRIDE_GONE`, while unselected children after the
      match are skipped unmeasured (`markOverrideGoneSkipped`). -/
def layoutG (valσ : ValStore) : GTree → GTree
  | .node i k vv _ sched _ _ mv sv dv kids =>
    if sched.base.isGone then
      .node i k vv false sched ⟨.gone, none⟩ ⟨.gone, none⟩ mv sv dv kids
    else
      match k with
      | .coreText vid =>
        .node i (.coreText vid) vv false sched ⟨sched.base, none⟩ ⟨sched.base, none⟩
          (some (valσ vid)) sv dv kids
      | .box _ | .column _ =>
        .node i k vv false sched ⟨sched.base, none⟩ ⟨sched.base, none⟩
          mv sv dv (layoutGList valσ kids)
      | .collapsibleRow limit =>
        let (kids', keptCount) := layoutGCollapsibleKids valσ limit 0 false kids
        let selfRes : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        .node i (.collapsibleRow limit) vv false sched selfRes selfRes mv sv dv kids'
      | .fitBox limit =>
        let (kids', found) := layoutGFitBoxKids valσ limit false kids
        let selfRes : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        .node i (.fitBox limit) vv false sched selfRes selfRes mv sv dv kids'

def layoutGList (valσ : ValStore) : List GTree → List GTree
  | [] => []
  | t :: ts => layoutG valσ t :: layoutGList valσ ts

def layoutGCollapsibleKids (valσ : ValStore) (limit used : Nat) (overflow : Bool) :
    List GTree → List GTree × Nat
  | [] => ([], 0)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', cnt) := layoutGCollapsibleKids valσ limit used overflow ts
      (t.markGoneSkipped :: ts', cnt)
    else if overflow then
      let (ts', cnt) := layoutGCollapsibleKids valσ limit used true ts
      (t.markOverrideGoneSkipped :: ts', cnt)
    else if used + t.mainSize valσ ≤ limit then
      let (ts', cnt) := layoutGCollapsibleKids valσ limit (used + t.mainSize valσ) false ts
      (layoutG valσ t :: ts', cnt + 1)
    else
      let (ts', cnt) := layoutGCollapsibleKids valσ limit used true ts
      (t.measureAndMarkOverrideGone valσ :: ts', cnt)

def layoutGFitBoxKids (valσ : ValStore) (limit : Nat) (found : Bool) :
    List GTree → List GTree × Bool
  | [] => ([], found)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', f) := layoutGFitBoxKids valσ limit found ts
      (t.markGoneSkipped :: ts', f)
    else if found then
      let (ts', f) := layoutGFitBoxKids valσ limit true ts
      (t.markOverrideGoneSkipped :: ts', f)
    else if t.mainSize valσ ≤ limit then
      let (ts', f) := layoutGFitBoxKids valσ limit true ts
      (layoutG valσ t :: ts', f)
    else
      let (ts', f) := layoutGFitBoxKids valσ limit false ts
      (t.measureAndMarkOverrideGone valσ :: ts', f)
end

mutual
/-- Phase 4 (`LayoutComponent.internalPaintingComponent:817-879` + `CoreText.updateVariables:264-339`):
    When a container is painted (`!resolved.effective.isGone`), it applies its `ComponentData` ops
    (`TextMerge`/`ColorExpression` via `sw`) and then invokes `updateVariables` + `markNotDirty` on
    every dirty `coreText` direct child (`asChild = true`, even if that child is `GONE` or
    `OVERRIDE_GONE`), calling `invalidateMeasure` (`invPol`) whenever `some (valσ vid) != mv`.
    It then paints non-`GONE` children recursively. -/
def paintPassG (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
    (ancStablyGone : Bool) (asChild : Bool) : GTree → GTree × Bool
  | .node i (.coreText vid) vv fl sched res lay mv sv dv kids =>
    if asChild then
      let (sv', notified) := sw sv (valσ vid)
      let dirty1 := dv || notified
      let selfGone :=
        !fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone
      let invSelf := dirty1 && (some (valσ vid) != mv) && invPol (ancStablyGone || selfGone)
      (.node i (.coreText vid) vv fl sched res lay mv sv' false kids, invSelf)
    else
      (.node i (.coreText vid) vv fl sched res lay mv sv dv kids, false)
  | .node i k vv fl sched res lay mv sv dv kids =>
    if res.effective.isGone then
      (.node i k vv fl sched res lay mv sv dv kids, false)
    else
      let (kids', invKids) := paintChildrenG sw invPol valσ ancStablyGone kids
      (.node i k vv fl sched res lay mv sv dv kids', invKids)

def paintChildrenG (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
    (ancStablyGone : Bool) : List GTree → List GTree × Bool
  | [] => ([], false)
  | t :: ts =>
    let (t1, inv1) := paintPassG sw invPol valσ ancStablyGone true t
    let (ts1, inv2) := paintChildrenG sw invPol valσ ancStablyGone ts
    (t1 :: ts1, inv1 || inv2)
end

mutual
/-- Direct variable update / invalidation targeting a specific component id anywhere in the tree
    (modeling `LayoutCompute` / `DimensionModifierOperation.evaluateInLayout` or `updateVariables`
    firing on a descendant beneath a `GONE` ancestor). -/
def directInvalidate (invPol : InvPolicy) (targetId : Nat) (ancStablyGone : Bool) :
    GTree → Bool
  | .node i _ _ fl sched res lay _ _ _ kids =>
    let selfGone := (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone)
    let goneHere := ancStablyGone || selfGone
    let invSelf := (i == targetId) && invPol goneHere
    invSelf || directInvalidateList invPol targetId goneHere kids

def directInvalidateList (invPol : InvPolicy) (targetId : Nat) (ancStablyGone : Bool) :
    List GTree → Bool
  | [] => false
  | t :: ts =>
    directInvalidate invPol targetId ancStablyGone t ||
      directInvalidateList invPol targetId ancStablyGone ts
end

/-- Frame-level engine state across `CoreDocument.paint` calls for `GTree`. -/
structure GFrameState where
  tree : GTree
  rootNeedsMeasure : Bool
  needsRepaintFlag : Bool
  repaintNext : Bool
  relayoutCount : Nat
  deriving Repr, Inhabited

/-- One full `CoreDocument.paint` frame (`CoreDocument.java:2481-2558`):
    1. Pre-layout visibility ops (`evalVis`),
    2. Conditional MV=5 layout (`layoutG`),
    3. Pre-paint latch (`flag1`) & `RootLayoutComponent.paint` flag reset,
    4. Post-layout paint-phase `ComponentData` + `CoreText.updateVariables` (`paintPassG`),
    5. Post-paint latch: `rootNeedsMeasure := invPaint`, `needsRepaintFlag := invPaint`,
       `repaintNext := flag1 || invPaint`. -/
def paintFrameG (sw : StoreWriteFn) (invPol : InvPolicy) (vσ : VStore) (valσ : ValStore)
    (st : GFrameState) : GFrameState :=
  let (t1, invVis) := evalVis invPol vσ false st.tree
  let nm1 := st.rootNeedsMeasure || invVis
  let flag1 := st.needsRepaintFlag || invVis
  let t2 := if nm1 then layoutG valσ t1 else t1
  let rc2 := if nm1 then st.relayoutCount + 1 else st.relayoutCount
  let (t3, invPaint) := paintPassG sw invPol valσ false false t2
  { tree := t3
    rootNeedsMeasure := invPaint
    needsRepaintFlag := invPaint
    repaintNext := flag1 || invPaint
    relayoutCount := rc2 }

def paintFrameGN (sw : StoreWriteFn) (invPol : InvPolicy) (vσ : VStore) (valσ : ValStore) :
    Nat → GFrameState → GFrameState
  | 0, st => st
  | n + 1, st => paintFrameGN sw invPol vσ valσ n (paintFrameG sw invPol vσ valσ st)

/-! ### Structural invariants & universal quiescence laws -/

mutual
def GVisSynced (vσ : VStore) : GTree → Prop
  | .node _ _ vv _ sched _ _ _ _ _ kids =>
    (∀ vid, vv = some vid → sched.base = vσ vid) ∧ GVisSyncedList vσ kids

def GVisSyncedList (vσ : VStore) : List GTree → Prop
  | [] => True
  | t :: ts => GVisSynced vσ t ∧ GVisSyncedList vσ ts
end

mutual
def GOverridesClean : GTree → Prop
  | .node _ _ vv _ sched _ _ _ _ _ kids =>
    (∀ vid, vv = some vid → sched.override = none) ∧ GOverridesCleanList kids

def GOverridesCleanList : List GTree → Prop
  | [] => True
  | t :: ts => GOverridesClean t ∧ GOverridesCleanList ts
end

mutual
/-- `GPaintedStoreSynced valσ asChild t`: every direct `coreText vid` child of every painted
    container (`!res.effective.isGone`) already has `storeVal = some (valσ vid)` and
    `dirtyVar = false`. -/
def GPaintedStoreSynced (valσ : ValStore) (asChild : Bool) : GTree → Prop
  | .node _ (.coreText vid) _ _ _ _ _ _ sv dv _ =>
    if asChild then sv = some (valσ vid) ∧ dv = false else True
  | .node _ _ _ _ _ res _ _ _ _ kids =>
    if res.effective.isGone then True else GPaintedChildrenSynced valσ kids

def GPaintedChildrenSynced (valσ : ValStore) : List GTree → Prop
  | [] => True
  | t :: ts => GPaintedStoreSynced valσ true t ∧ GPaintedChildrenSynced valσ ts
end

mutual
/-- Two trees have identical layout-relevant fields (differing at most in `storeVal`/`dirtyVar`). -/
def SameLayoutState : GTree → GTree → Prop
  | .node i1 k1 vv1 fl1 s1 r1 l1 mv1 _ _ ks1, .node i2 k2 vv2 fl2 s2 r2 l2 mv2 _ _ ks2 =>
    i1 = i2 ∧ k1 = k2 ∧ vv1 = vv2 ∧ fl1 = fl2 ∧ s1 = s2 ∧ r1 = r2 ∧ l1 = l2 ∧ mv1 = mv2 ∧
      SameLayoutStateList ks1 ks2

def SameLayoutStateList : List GTree → List GTree → Prop
  | [], [] => True
  | t1 :: ts1, t2 :: ts2 => SameLayoutState t1 t2 ∧ SameLayoutStateList ts1 ts2
  | _, _ => False
end

mutual
theorem sameLayoutState_refl (t : GTree) : SameLayoutState t t := by
  cases t with
  | node _ _ _ _ _ _ _ _ _ _ kids =>
    exact ⟨rfl, rfl, rfl, rfl, rfl, rfl, rfl, rfl, sameLayoutStateList_refl kids⟩

theorem sameLayoutStateList_refl (ts : List GTree) : SameLayoutStateList ts ts := by
  cases ts with
  | nil => trivial
  | cons c cs => exact ⟨sameLayoutState_refl c, sameLayoutStateList_refl cs⟩
end

theorem sameLayoutState_scheduled {t1 t2 : GTree} (h : SameLayoutState t1 t2) :
    t1.scheduled = t2.scheduled := by
  cases t1; cases t2; exact h.2.2.2.2.1

theorem sameLayoutState_mainSize {t1 t2 : GTree} (valσ : ValStore) (h : SameLayoutState t1 t2) :
    t1.mainSize valσ = t2.mainSize valσ := by
  cases t1 with
  | node _ k1 _ _ _ _ _ _ _ _ _ =>
    cases t2 with
    | node _ k2 _ _ _ _ _ _ _ _ _ =>
      have hk : k1 = k2 := h.2.1
      subst hk
      cases k1 <;> rfl

mutual
theorem sameLayoutState_visSynced {vσ : VStore} {t1 t2 : GTree}
    (hEq : SameLayoutState t1 t2) (h : GVisSynced vσ t1) : GVisSynced vσ t2 := by
  cases t1 with
  | node _ _ vv1 _ s1 _ _ _ _ _ ks1 =>
    cases t2 with
    | node _ _ vv2 _ s2 _ _ _ _ _ ks2 =>
      rcases hEq with ⟨_, _, hvv, _, hs, _, _, _, hks⟩
      subst hvv; subst hs
      exact ⟨h.1, sameLayoutStateList_visSynced hks h.2⟩

theorem sameLayoutStateList_visSynced {vσ : VStore} {ks1 ks2 : List GTree}
    (hEq : SameLayoutStateList ks1 ks2) (h : GVisSyncedList vσ ks1) : GVisSyncedList vσ ks2 := by
  cases ks1 with
  | nil => cases ks2 <;> simp [SameLayoutStateList, GVisSyncedList] at hEq ⊢
  | cons c1 cs1 =>
    cases ks2 with
    | nil => simp [SameLayoutStateList] at hEq
    | cons c2 cs2 =>
      exact ⟨sameLayoutState_visSynced hEq.1 h.1, sameLayoutStateList_visSynced hEq.2 h.2⟩
end

mutual
theorem sameLayoutState_overridesClean {t1 t2 : GTree}
    (hEq : SameLayoutState t1 t2) (h : GOverridesClean t1) : GOverridesClean t2 := by
  cases t1 with
  | node _ _ vv1 _ s1 _ _ _ _ _ ks1 =>
    cases t2 with
    | node _ _ vv2 _ s2 _ _ _ _ _ ks2 =>
      rcases hEq with ⟨_, _, hvv, _, hs, _, _, _, hks⟩
      subst hvv; subst hs
      exact ⟨h.1, sameLayoutStateList_overridesClean hks h.2⟩

theorem sameLayoutStateList_overridesClean {ks1 ks2 : List GTree}
    (hEq : SameLayoutStateList ks1 ks2) (h : GOverridesCleanList ks1) :
    GOverridesCleanList ks2 := by
  cases ks1 with
  | nil => cases ks2 <;> simp [SameLayoutStateList, GOverridesCleanList] at hEq ⊢
  | cons c1 cs1 =>
    cases ks2 with
    | nil => simp [SameLayoutStateList] at hEq
    | cons c2 cs2 =>
      exact ⟨sameLayoutState_overridesClean hEq.1 h.1, sameLayoutStateList_overridesClean hEq.2 h.2⟩
end

theorem gVisSynced_markGoneSkipped (vσ : VStore) (t : GTree) (h : GVisSynced vσ t) :
    GVisSynced vσ t.markGoneSkipped := by
  cases t; exact h

theorem gVisSynced_markOverrideGoneSkipped (vσ : VStore) (t : GTree) (h : GVisSynced vσ t) :
    GVisSynced vσ t.markOverrideGoneSkipped := by
  cases t; exact h

theorem gVisSynced_measureAndMarkOverrideGone (vσ : VStore) (valσ : ValStore) (t : GTree)
    (h : GVisSynced vσ t) : GVisSynced vσ (t.measureAndMarkOverrideGone valσ) := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> exact h

theorem gOverridesClean_markGoneSkipped (t : GTree) (h : GOverridesClean t) :
    GOverridesClean t.markGoneSkipped := by
  cases t; exact h

theorem gOverridesClean_markOverrideGoneSkipped (t : GTree) (h : GOverridesClean t) :
    GOverridesClean t.markOverrideGoneSkipped := by
  cases t; exact h

theorem gOverridesClean_measureAndMarkOverrideGone (valσ : ValStore) (t : GTree)
    (h : GOverridesClean t) : GOverridesClean (t.measureAndMarkOverrideGone valσ) := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> exact h

mutual
/-- `evalVis` always establishes `GVisSynced vσ` and `GOverridesClean` in one pass. -/
theorem evalVis_establishes (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (t : GTree) :
    GVisSynced vσ (evalVis invPol vσ anc t).1 ∧ GOverridesClean (evalVis invPol vσ anc t).1 := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases vv with
    | none =>
      have hk := evalVisList_establishes invPol vσ
        (anc || (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone)) kids
      simp only [evalVis, isStablyGone, GVisSynced, GOverridesClean, reduceCtorEq, false_implies,
        implies_true, true_and]
      exact hk
    | some vid =>
      have hk := evalVisList_establishes invPol vσ
        (anc || (!fl && res.effective.isGone && (⟨vσ vid, none⟩ : EffectiveVis).effective.isGone &&
          lay.effective.isGone)) kids
      simp only [evalVis, VTree.setVisFixed, isStablyGone, GVisSynced, GOverridesClean,
        Option.some.injEq]
      exact ⟨⟨fun _ hv => by subst hv; rfl, hk.1⟩, ⟨fun _ _ => trivial, hk.2⟩⟩

theorem evalVisList_establishes (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (ts : List GTree) :
    GVisSyncedList vσ (evalVisList invPol vσ anc ts).1 ∧
      GOverridesCleanList (evalVisList invPol vσ anc ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    have ht := evalVis_establishes invPol vσ anc t
    have hts := evalVisList_establishes invPol vσ anc ts
    simp only [evalVisList, GVisSyncedList, GOverridesCleanList]
    exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩
end

mutual
/-- When `GVisSynced vσ` and `GOverridesClean` hold, `evalVis` is an exact identity with zero
    invalidations. -/
theorem evalVis_id (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (t : GTree)
    (hs : GVisSynced vσ t) (hc : GOverridesClean t) :
    evalVis invPol vσ anc t = (t, false) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases vv with
    | none =>
      have hk := evalVisList_id invPol vσ
        (anc || (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone))
        kids hs.2 hc.2
      simp only [evalVis, isStablyGone, hk, Bool.false_and, Bool.false_or]
    | some vid =>
      have hBase : sched.base = vσ vid := hs.1 vid rfl
      have hOvr : sched.override = none := hc.1 vid rfl
      have hSched : (⟨vσ vid, none⟩ : EffectiveVis) = sched := by
        cases sched with
        | mk b o =>
          simp only at hBase hOvr
          subst hBase; subst hOvr; rfl
      have hk := evalVisList_id invPol vσ
        (anc || (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone))
        kids hs.2 hc.2
      simp only [evalVis, VTree.setVisFixed, isStablyGone, hBase, bne_self_eq_false, hSched,
        Bool.false_and, hk, Bool.false_or]

theorem evalVisList_id (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    evalVisList invPol vσ anc ts = (ts, false) := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := evalVis_id invPol vσ anc t hs.1 hc.1
    have hts := evalVisList_id invPol vσ anc ts hs.2 hc.2
    simp only [evalVisList, ht, hts, Bool.false_or]
end

mutual
/-- `layoutG` never modifies `scheduled`, so it preserves `GVisSynced vσ` and `GOverridesClean`. -/
theorem layoutG_preserves_vis (vσ : VStore) (valσ : ValStore) (t : GTree)
    (hs : GVisSynced vσ t) (hc : GOverridesClean t) :
    GVisSynced vσ (layoutG valσ t) ∧ GOverridesClean (layoutG valσ t) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    simp only [layoutG]
    split
    · exact ⟨hs, hc⟩
    · cases k with
      | coreText _ => exact ⟨hs, hc⟩
      | box _ | column _ =>
        have hk := layoutGList_preserves_vis vσ valσ kids hs.2 hc.2
        exact ⟨⟨hs.1, hk.1⟩, ⟨hc.1, hk.2⟩⟩
      | collapsibleRow limit =>
        have hk := layoutGCollapsibleKids_preserves_vis vσ valσ limit 0 false kids hs.2 hc.2
        exact ⟨⟨hs.1, hk.1⟩, ⟨hc.1, hk.2⟩⟩
      | fitBox limit =>
        have hk := layoutGFitBoxKids_preserves_vis vσ valσ limit false kids hs.2 hc.2
        exact ⟨⟨hs.1, hk.1⟩, ⟨hc.1, hk.2⟩⟩

theorem layoutGList_preserves_vis (vσ : VStore) (valσ : ValStore) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    GVisSyncedList vσ (layoutGList valσ ts) ∧ GOverridesCleanList (layoutGList valσ ts) := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    have ht := layoutG_preserves_vis vσ valσ t hs.1 hc.1
    have hts := layoutGList_preserves_vis vσ valσ ts hs.2 hc.2
    exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩

theorem layoutGCollapsibleKids_preserves_vis (vσ : VStore) (valσ : ValStore)
    (limit used : Nat) (overflow : Bool) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    GVisSyncedList vσ (layoutGCollapsibleKids valσ limit used overflow ts).1 ∧
      GOverridesCleanList (layoutGCollapsibleKids valσ limit used overflow ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    simp only [layoutGCollapsibleKids]
    split
    · have hts := layoutGCollapsibleKids_preserves_vis vσ valσ limit used overflow ts hs.2 hc.2
      exact ⟨⟨gVisSynced_markGoneSkipped vσ t hs.1, hts.1⟩,
             ⟨gOverridesClean_markGoneSkipped t hc.1, hts.2⟩⟩
    · split
      · have hts := layoutGCollapsibleKids_preserves_vis vσ valσ limit used true ts hs.2 hc.2
        exact ⟨⟨gVisSynced_markOverrideGoneSkipped vσ t hs.1, hts.1⟩,
               ⟨gOverridesClean_markOverrideGoneSkipped t hc.1, hts.2⟩⟩
      · split
        · have ht := layoutG_preserves_vis vσ valσ t hs.1 hc.1
          have hts := layoutGCollapsibleKids_preserves_vis vσ valσ limit
            (used + t.mainSize valσ) false ts hs.2 hc.2
          exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩
        · have hts := layoutGCollapsibleKids_preserves_vis vσ valσ limit used true ts hs.2 hc.2
          exact ⟨⟨gVisSynced_measureAndMarkOverrideGone vσ valσ t hs.1, hts.1⟩,
                 ⟨gOverridesClean_measureAndMarkOverrideGone valσ t hc.1, hts.2⟩⟩

theorem layoutGFitBoxKids_preserves_vis (vσ : VStore) (valσ : ValStore)
    (limit : Nat) (found : Bool) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    GVisSyncedList vσ (layoutGFitBoxKids valσ limit found ts).1 ∧
      GOverridesCleanList (layoutGFitBoxKids valσ limit found ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    simp only [layoutGFitBoxKids]
    split
    · have hts := layoutGFitBoxKids_preserves_vis vσ valσ limit found ts hs.2 hc.2
      exact ⟨⟨gVisSynced_markGoneSkipped vσ t hs.1, hts.1⟩,
             ⟨gOverridesClean_markGoneSkipped t hc.1, hts.2⟩⟩
    · split
      · have hts := layoutGFitBoxKids_preserves_vis vσ valσ limit true ts hs.2 hc.2
        exact ⟨⟨gVisSynced_markOverrideGoneSkipped vσ t hs.1, hts.1⟩,
               ⟨gOverridesClean_markOverrideGoneSkipped t hc.1, hts.2⟩⟩
      · split
        · have ht := layoutG_preserves_vis vσ valσ t hs.1 hc.1
          have hts := layoutGFitBoxKids_preserves_vis vσ valσ limit true ts hs.2 hc.2
          exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩
        · have hts := layoutGFitBoxKids_preserves_vis vσ valσ limit false ts hs.2 hc.2
          exact ⟨⟨gVisSynced_measureAndMarkOverrideGone vσ valσ t hs.1, hts.1⟩,
                 ⟨gOverridesClean_measureAndMarkOverrideGone valσ t hc.1, hts.2⟩⟩
end

theorem layoutG_scheduled (valσ : ValStore) (t : GTree) :
    (layoutG valσ t).scheduled = t.scheduled := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ =>
    simp only [layoutG]
    split
    · rfl
    · cases k <;> rfl

theorem layoutG_mainSize (valσ : ValStore) (t : GTree) :
    (layoutG valσ t).mainSize valσ = t.mainSize valσ := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ =>
    simp only [layoutG]
    split
    · cases k <;> rfl
    · cases k <;> rfl

theorem markGoneSkipped_scheduled (t : GTree) : t.markGoneSkipped.scheduled = t.scheduled := by
  cases t; rfl

theorem markOverrideGoneSkipped_scheduled (t : GTree) :
    t.markOverrideGoneSkipped.scheduled = t.scheduled := by
  cases t; rfl

theorem measureAndMarkOverrideGone_scheduled (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).scheduled = t.scheduled := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

theorem markOverrideGoneSkipped_mainSize (valσ : ValStore) (t : GTree) :
    t.markOverrideGoneSkipped.mainSize valσ = t.mainSize valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

theorem measureAndMarkOverrideGone_mainSize (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).mainSize valσ = t.mainSize valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

theorem markGoneSkipped_idem (t : GTree) : t.markGoneSkipped.markGoneSkipped = t.markGoneSkipped := by
  cases t; rfl

theorem markOverrideGoneSkipped_idem (t : GTree) :
    t.markOverrideGoneSkipped.markOverrideGoneSkipped = t.markOverrideGoneSkipped := by
  cases t; rfl

theorem measureAndMarkOverrideGone_idem (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).measureAndMarkOverrideGone valσ =
      t.measureAndMarkOverrideGone valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

mutual
/-- **Layout Idempotence:** under a static `valσ`, running `layoutG valσ` a second time is an
    exact no-op on every tree. -/
theorem layoutG_idem (valσ : ValStore) (t : GTree) :
    layoutG valσ (layoutG valσ t) = layoutG valσ t := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    simp only [layoutG]
    split
    · rename_i hG
      simp [layoutG, hG]
    · rename_i hNG
      cases k with
      | coreText vid => simp [layoutG, hNG]
      | box w =>
        simp [layoutG, hNG, layoutGList_idem valσ kids]
      | column w =>
        simp [layoutG, hNG, layoutGList_idem valσ kids]
      | collapsibleRow limit =>
        have hk := layoutGCollapsibleKids_idem valσ limit 0 false kids
        simp only [layoutG, hNG, Bool.false_eq_true, ↓reduceIte, hk]
      | fitBox limit =>
        have hk := layoutGFitBoxKids_idem valσ limit false kids
        simp only [layoutG, hNG, Bool.false_eq_true, ↓reduceIte, hk]

theorem layoutGList_idem (valσ : ValStore) (ts : List GTree) :
    layoutGList valσ (layoutGList valσ ts) = layoutGList valσ ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [layoutGList, layoutG_idem valσ t, layoutGList_idem valσ ts]

theorem layoutGCollapsibleKids_idem (valσ : ValStore) (limit used : Nat) (overflow : Bool)
    (ts : List GTree) :
    layoutGCollapsibleKids valσ limit used overflow
      (layoutGCollapsibleKids valσ limit used overflow ts).1 =
    layoutGCollapsibleKids valσ limit used overflow ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [layoutGCollapsibleKids]
    split
    · rename_i hG
      simp only [layoutGCollapsibleKids, markGoneSkipped_scheduled, hG, ↓reduceIte,
        markGoneSkipped_idem, layoutGCollapsibleKids_idem valσ limit used overflow ts]
    · rename_i hNG
      split
      · rename_i hOv
        simp only [layoutGCollapsibleKids, markOverrideGoneSkipped_scheduled, hNG, hOv,
          Bool.false_eq_true, ↓reduceIte, markOverrideGoneSkipped_idem,
          layoutGCollapsibleKids_idem valσ limit used true ts]
      · rename_i hNOv
        split
        · rename_i hFit
          simp only [layoutGCollapsibleKids, layoutG_scheduled, layoutG_mainSize, hNG, hNOv,
            hFit, Bool.false_eq_true, ↓reduceIte, layoutG_idem valσ t,
            layoutGCollapsibleKids_idem valσ limit (used + t.mainSize valσ) false ts]
        · rename_i hNFit
          simp only [layoutGCollapsibleKids, measureAndMarkOverrideGone_scheduled,
            measureAndMarkOverrideGone_mainSize, hNG, hNOv, hNFit, Bool.false_eq_true,
            ↓reduceIte, measureAndMarkOverrideGone_idem,
            layoutGCollapsibleKids_idem valσ limit used true ts]

theorem layoutGFitBoxKids_idem (valσ : ValStore) (limit : Nat) (found : Bool) (ts : List GTree) :
    layoutGFitBoxKids valσ limit found (layoutGFitBoxKids valσ limit found ts).1 =
    layoutGFitBoxKids valσ limit found ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [layoutGFitBoxKids]
    split
    · rename_i hG
      simp only [layoutGFitBoxKids, markGoneSkipped_scheduled, hG, ↓reduceIte,
        markGoneSkipped_idem, layoutGFitBoxKids_idem valσ limit found ts]
    · rename_i hNG
      split
      · rename_i hF
        simp only [layoutGFitBoxKids, markOverrideGoneSkipped_scheduled, hNG, hF,
          Bool.false_eq_true, ↓reduceIte, markOverrideGoneSkipped_idem,
          layoutGFitBoxKids_idem valσ limit true ts]
      · rename_i hNF
        split
        · rename_i hFit
          simp only [layoutGFitBoxKids, layoutG_scheduled, layoutG_mainSize, hNG, hNF, hFit,
            Bool.false_eq_true, ↓reduceIte, layoutG_idem valσ t,
            layoutGFitBoxKids_idem valσ limit true ts]
        · rename_i hNFit
          simp only [layoutGFitBoxKids, measureAndMarkOverrideGone_scheduled,
            measureAndMarkOverrideGone_mainSize, hNG, hNF, hNFit, Bool.false_eq_true,
            ↓reduceIte, measureAndMarkOverrideGone_idem,
            layoutGFitBoxKids_idem valσ limit false ts]
end

mutual
/-- `layoutG` ignores `storeVal`/`dirtyVar` and passes them through verbatim, so any `t2` with
    the same layout state as a `layoutG`-fixed `t1` is itself `layoutG`-fixed. -/
theorem sameLayoutState_layoutG_fixed (valσ : ValStore) (t1 t2 : GTree)
    (hEq : SameLayoutState t1 t2) (hFix : layoutG valσ t1 = t1) :
    layoutG valσ t2 = t2 := by
  cases t1 with
  | node i1 k1 vv1 fl1 s1 r1 l1 mv1 sv1 dv1 ks1 =>
    cases t2 with
    | node i2 k2 vv2 fl2 s2 r2 l2 mv2 sv2 dv2 ks2 =>
      rcases hEq with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, hks⟩
      subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
      simp only [layoutG] at hFix ⊢
      split at hFix
      · rename_i hG
        simp only [hG, ↓reduceIte, GTree.node.injEq, true_and, and_true] at hFix ⊢
        exact hFix
      · rename_i hNG
        simp only [hNG, Bool.false_eq_true, ↓reduceIte]
        cases k1 with
        | coreText vid =>
          simp only [GTree.node.injEq, true_and, and_true] at hFix ⊢
          exact hFix
        | box w | column w =>
          simp only [GTree.node.injEq, true_and] at hFix ⊢
          rcases hFix with ⟨hfl0, hr0, hl0, hksFix⟩
          exact ⟨hfl0, hr0, hl0, sameLayoutState_layoutGList_fixed valσ ks1 ks2 hks hksFix⟩
        | collapsibleRow limit =>
          simp only [GTree.node.injEq, true_and] at hFix ⊢
          rcases hFix with ⟨hfl0, hr0, hl0, hksFix⟩
          have hPair := sameLayoutState_layoutGCollapsibleKids_fixed valσ limit 0 false ks1 ks2 hks
            hksFix
          rw [hPair.2]
          exact ⟨hfl0, hr0, hl0, hPair.1⟩
        | fitBox limit =>
          simp only [GTree.node.injEq, true_and] at hFix ⊢
          rcases hFix with ⟨hfl0, hr0, hl0, hksFix⟩
          have hPair := sameLayoutState_layoutGFitBoxKids_fixed valσ limit false ks1 ks2 hks hksFix
          rw [hPair.2]
          exact ⟨hfl0, hr0, hl0, hPair.1⟩

theorem sameLayoutState_layoutGList_fixed (valσ : ValStore) (ks1 ks2 : List GTree)
    (hEq : SameLayoutStateList ks1 ks2) (hFix : layoutGList valσ ks1 = ks1) :
    layoutGList valσ ks2 = ks2 := by
  cases ks1 with
  | nil => cases ks2 <;> simp [SameLayoutStateList, layoutGList] at hEq ⊢
  | cons c1 cs1 =>
    cases ks2 with
    | nil => simp [SameLayoutStateList] at hEq
    | cons c2 cs2 =>
      simp only [layoutGList] at hFix ⊢
      injection hFix with hc hcs
      rw [sameLayoutState_layoutG_fixed valσ c1 c2 hEq.1 hc,
          sameLayoutState_layoutGList_fixed valσ cs1 cs2 hEq.2 hcs]

theorem sameLayoutState_layoutGCollapsibleKids_fixed (valσ : ValStore)
    (limit used : Nat) (overflow : Bool) (ks1 ks2 : List GTree)
    (hEq : SameLayoutStateList ks1 ks2)
    (hFix : (layoutGCollapsibleKids valσ limit used overflow ks1).1 = ks1) :
    (layoutGCollapsibleKids valσ limit used overflow ks2).1 = ks2 ∧
      (layoutGCollapsibleKids valσ limit used overflow ks2).2 =
        (layoutGCollapsibleKids valσ limit used overflow ks1).2 := by
  cases ks1 with
  | nil =>
    cases ks2 with
    | nil => exact ⟨rfl, rfl⟩
    | cons _ _ => simp [SameLayoutStateList] at hEq
  | cons c1 cs1 =>
    cases ks2 with
    | nil => simp [SameLayoutStateList] at hEq
    | cons c2 cs2 =>
      have hSch := sameLayoutState_scheduled hEq.1
      have hSz := sameLayoutState_mainSize valσ hEq.1
      simp only [layoutGCollapsibleKids] at hFix ⊢
      rw [← hSch, ← hSz]
      split at hFix
      · rename_i hG
        simp only [hG, ↓reduceIte]
        injection hFix with hc hcs
        have hTail := sameLayoutState_layoutGCollapsibleKids_fixed valσ limit used overflow cs1 cs2
          hEq.2 hcs
        have hc2 : c2.markGoneSkipped = c2 := by
          cases c1; cases c2
          rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
          subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
          simp only [markGoneSkipped, GTree.node.injEq, true_and, and_true] at hc ⊢
          exact hc
        exact ⟨by simp [hc2, hTail.1], hTail.2⟩
      · rename_i hNG
        simp only [hNG, Bool.false_eq_true, ↓reduceIte]
        split at hFix
        · rename_i hOv
          simp only [hOv, ↓reduceIte]
          injection hFix with hc hcs
          have hTail := sameLayoutState_layoutGCollapsibleKids_fixed valσ limit used true cs1 cs2
            hEq.2 hcs
          have hc2 : c2.markOverrideGoneSkipped = c2 := by
            cases c1; cases c2
            rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
            subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
            simp only [markOverrideGoneSkipped, GTree.node.injEq, true_and, and_true] at hc ⊢
            exact hc
          exact ⟨by simp [hc2, hTail.1], hTail.2⟩
        · rename_i hNOv
          simp only [hNOv, Bool.false_eq_true, ↓reduceIte]
          split at hFix
          · rename_i hFit
            simp only [hFit, ↓reduceIte]
            injection hFix with hc hcs
            have hTail := sameLayoutState_layoutGCollapsibleKids_fixed valσ limit
              (used + c1.mainSize valσ) false cs1 cs2 hEq.2 hcs
            have hc2 := sameLayoutState_layoutG_fixed valσ c1 c2 hEq.1 hc
            exact ⟨by simp [hc2, hTail.1], by simp [hTail.2]⟩
          · rename_i hNFit
            simp only [hNFit, ↓reduceIte]
            injection hFix with hc hcs
            have hTail := sameLayoutState_layoutGCollapsibleKids_fixed valσ limit used true cs1 cs2
              hEq.2 hcs
            have hc2 : c2.measureAndMarkOverrideGone valσ = c2 := by
              cases c1 with
              | node _ k1 _ _ _ _ _ _ _ _ _ =>
                cases c2 with
                | node _ k2 _ _ _ _ _ _ _ _ _ =>
                  rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
                  subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
                  cases k1 <;>
                    (simp only [measureAndMarkOverrideGone, GTree.node.injEq, true_and,
                      and_true] at hc ⊢; exact hc)
            exact ⟨by simp [hc2, hTail.1], hTail.2⟩

theorem sameLayoutState_layoutGFitBoxKids_fixed (valσ : ValStore) (limit : Nat) (found : Bool)
    (ks1 ks2 : List GTree) (hEq : SameLayoutStateList ks1 ks2)
    (hFix : (layoutGFitBoxKids valσ limit found ks1).1 = ks1) :
    (layoutGFitBoxKids valσ limit found ks2).1 = ks2 ∧
      (layoutGFitBoxKids valσ limit found ks2).2 = (layoutGFitBoxKids valσ limit found ks1).2 := by
  cases ks1 with
  | nil =>
    cases ks2 with
    | nil => exact ⟨rfl, rfl⟩
    | cons _ _ => simp [SameLayoutStateList] at hEq
  | cons c1 cs1 =>
    cases ks2 with
    | nil => simp [SameLayoutStateList] at hEq
    | cons c2 cs2 =>
      have hSch := sameLayoutState_scheduled hEq.1
      have hSz := sameLayoutState_mainSize valσ hEq.1
      simp only [layoutGFitBoxKids] at hFix ⊢
      rw [← hSch, ← hSz]
      split at hFix
      · rename_i hG
        simp only [hG, ↓reduceIte]
        injection hFix with hc hcs
        have hTail := sameLayoutState_layoutGFitBoxKids_fixed valσ limit found cs1 cs2 hEq.2 hcs
        have hc2 : c2.markGoneSkipped = c2 := by
          cases c1; cases c2
          rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
          subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
          simp only [markGoneSkipped, GTree.node.injEq, true_and, and_true] at hc ⊢
          exact hc
        exact ⟨by simp [hc2, hTail.1], hTail.2⟩
      · rename_i hNG
        simp only [hNG, Bool.false_eq_true, ↓reduceIte]
        split at hFix
        · rename_i hF
          simp only [hF, ↓reduceIte]
          injection hFix with hc hcs
          have hTail := sameLayoutState_layoutGFitBoxKids_fixed valσ limit true cs1 cs2 hEq.2 hcs
          have hc2 : c2.markOverrideGoneSkipped = c2 := by
            cases c1; cases c2
            rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
            subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
            simp only [markOverrideGoneSkipped, GTree.node.injEq, true_and, and_true] at hc ⊢
            exact hc
          exact ⟨by simp [hc2, hTail.1], hTail.2⟩
        · rename_i hNF
          simp only [hNF, Bool.false_eq_true, ↓reduceIte]
          split at hFix
          · rename_i hFit
            simp only [hFit, ↓reduceIte]
            injection hFix with hc hcs
            have hTail := sameLayoutState_layoutGFitBoxKids_fixed valσ limit true cs1 cs2 hEq.2 hcs
            have hc2 := sameLayoutState_layoutG_fixed valσ c1 c2 hEq.1 hc
            exact ⟨by simp [hc2, hTail.1], hTail.2⟩
          · rename_i hNFit
            simp only [hNFit, ↓reduceIte]
            injection hFix with hc hcs
            have hTail := sameLayoutState_layoutGFitBoxKids_fixed valσ limit false cs1 cs2
              hEq.2 hcs
            have hc2 : c2.measureAndMarkOverrideGone valσ = c2 := by
              cases c1 with
              | node _ k1 _ _ _ _ _ _ _ _ _ =>
                cases c2 with
                | node _ k2 _ _ _ _ _ _ _ _ _ =>
                  rcases hEq.1 with ⟨hi, hk, hvv, hfl, hs, hr, hl, hmv, _⟩
                  subst hi; subst hk; subst hvv; subst hfl; subst hs; subst hr; subst hl; subst hmv
                  cases k1 <;>
                    (simp only [measureAndMarkOverrideGone, GTree.node.injEq, true_and,
                      and_true] at hc ⊢; exact hc)
            exact ⟨by simp [hc2, hTail.1], hTail.2⟩
end

mutual
/-- `paintPassG` only updates `storeVal` and `dirtyVar`, preserving `SameLayoutState`. -/
theorem paintPassG_sameLayoutState (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
    (anc : Bool) (asChild : Bool) (t : GTree) :
    SameLayoutState t (paintPassG sw invPol valσ anc asChild t).1 := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases k with
    | coreText vid =>
      simp only [paintPassG]
      split
      · exact ⟨rfl, rfl, rfl, rfl, rfl, rfl, rfl, rfl, sameLayoutStateList_refl kids⟩
      · exact sameLayoutState_refl _
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      simp only [paintPassG]
      split
      · exact sameLayoutState_refl _
      · exact ⟨rfl, rfl, rfl, rfl, rfl, rfl, rfl, rfl,
               paintChildrenG_sameLayoutState sw invPol valσ anc kids⟩

theorem paintChildrenG_sameLayoutState (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
    (anc : Bool) (ts : List GTree) :
    SameLayoutStateList ts (paintChildrenG sw invPol valσ anc ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    exact ⟨paintPassG_sameLayoutState sw invPol valσ anc true t,
           paintChildrenG_sameLayoutState sw invPol valσ anc ts⟩
end

mutual
/-- One `paintPassG storeWriteFixed` pass syncs every painted `coreText`'s `storeVal` and clears
    its `dirtyVar`. -/
theorem paintPassG_fixed_establishes (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
    (asChild : Bool) (t : GTree) :
    GPaintedStoreSynced valσ asChild (paintPassG storeWriteFixed invPol valσ anc asChild t).1 := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases k with
    | coreText vid =>
      simp only [paintPassG]
      split
      · rename_i hC
        simp [GPaintedStoreSynced, storeWriteFixed, hC]
      · rename_i hNC
        simp [GPaintedStoreSynced, hNC]
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      simp only [paintPassG]
      split
      · rename_i hG
        simp [GPaintedStoreSynced, hG]
      · rename_i hNG
        simp only [GPaintedStoreSynced, hNG, Bool.false_eq_true, ↓reduceIte]
        exact paintChildrenG_fixed_establishes invPol valσ anc kids

theorem paintChildrenG_fixed_establishes (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
    (ts : List GTree) :
    GPaintedChildrenSynced valσ (paintChildrenG storeWriteFixed invPol valσ anc ts).1 := by
  cases ts with
  | nil => trivial
  | cons t ts =>
    exact ⟨paintPassG_fixed_establishes invPol valσ anc true t,
           paintChildrenG_fixed_establishes invPol valσ anc ts⟩
end

mutual
/-- **Store Write Idempotency on Idle Frames:** once `GPaintedStoreSynced valσ asChild t` holds,
    `paintPassG storeWriteFixed` is an exact identity with zero invalidations — even for
    unmeasured `GONE` and `OVERRIDE_GONE` `CoreText`s in `FitBox` and `CollapsibleRow`! -/
theorem paintPassG_fixed_id (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
    (asChild : Bool) (t : GTree) (hSync : GPaintedStoreSynced valσ asChild t) :
    paintPassG storeWriteFixed invPol valσ anc asChild t = (t, false) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases k with
    | coreText vid =>
      simp only [paintPassG]
      simp only [GPaintedStoreSynced] at hSync
      split
      · rename_i hC
        simp only [hC, ↓reduceIte] at hSync
        rcases hSync with ⟨hsv, hdv⟩
        subst hsv; subst hdv
        simp [storeWriteFixed]
      · rfl
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      simp only [paintPassG]
      simp only [GPaintedStoreSynced] at hSync
      split
      · rfl
      · rename_i hNG
        simp only [hNG, Bool.false_eq_true, ↓reduceIte] at hSync
        have hk := paintChildrenG_fixed_id invPol valσ anc kids hSync
        simp only [hk]

theorem paintChildrenG_fixed_id (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
    (ts : List GTree) (hSync : GPaintedChildrenSynced valσ ts) :
    paintChildrenG storeWriteFixed invPol valσ anc ts = (ts, false) := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := paintPassG_fixed_id invPol valσ anc true t hSync.1
    have hts := paintChildrenG_fixed_id invPol valσ anc ts hSync.2
    simp only [paintChildrenG, ht, hts, Bool.false_or]
end

mutual
/-- `GAllPaintedCoreTextsStablyGone anc asChild t`: every `coreText` visited by `paintPassG` is
    either stably `GONE` itself or beneath a stably-`GONE` ancestor. -/
def GAllPaintedCoreTextsStablyGone (anc : Bool) (asChild : Bool) : GTree → Prop
  | .node i (.coreText vid) vv fl sched res lay mv sv dv kids =>
    if asChild then
      anc = true ∨
        GTree.isStablyGone (.node i (.coreText vid) vv fl sched res lay mv sv dv kids) = true
    else True
  | .node _ _ _ _ _ res _ _ _ _ kids =>
    if res.effective.isGone then True else GAllPaintedChildrenStablyGone anc kids

def GAllPaintedChildrenStablyGone (anc : Bool) : List GTree → Prop
  | [] => True
  | t :: ts => GAllPaintedCoreTextsStablyGone anc true t ∧ GAllPaintedChildrenStablyGone anc ts
end

mutual
/-- **Stably-`GONE` Isolation Law (`Component.isStablyGoneForMeasure`, b/597263636):**
    Under `invFixed`, for **any** `StoreWriteFn` (even `storeWriteBuggy` or a continuously changing
    variable!), `paintPassG` produces zero root invalidations whenever every visited `coreText` is
    stably `GONE` (or beneath a stably-`GONE` ancestor). -/
theorem paintPassG_fixed_stablyGone_no_inv (sw : StoreWriteFn) (valσ : ValStore) (anc : Bool)
    (asChild : Bool) (t : GTree) (hGone : GAllPaintedCoreTextsStablyGone anc asChild t) :
    (paintPassG sw invFixed valσ anc asChild t).2 = false := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases k with
    | coreText vid =>
      simp only [paintPassG]
      simp only [GAllPaintedCoreTextsStablyGone] at hGone
      split
      · rename_i hC
        simp only [hC, ↓reduceIte, isStablyGone] at hGone
        have hOr : (anc || (!fl && res.effective.isGone && sched.effective.isGone &&
            lay.effective.isGone)) = true := by
          cases hGone with
          | inl h => simp [h]
          | inr h => simp [h]
        simp [invFixed, hOr]
      · rfl
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      simp only [paintPassG]
      simp only [GAllPaintedCoreTextsStablyGone] at hGone
      split
      · rfl
      · rename_i hNG
        simp only [hNG, Bool.false_eq_true, ↓reduceIte] at hGone
        exact paintChildrenG_fixed_stablyGone_no_inv sw valσ anc kids hGone

theorem paintChildrenG_fixed_stablyGone_no_inv (sw : StoreWriteFn) (valσ : ValStore) (anc : Bool)
    (ts : List GTree) (hGone : GAllPaintedChildrenStablyGone anc ts) :
    (paintChildrenG sw invFixed valσ anc ts).2 = false := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := paintPassG_fixed_stablyGone_no_inv sw valσ anc true t hGone.1
    have hts := paintChildrenG_fixed_stablyGone_no_inv sw valσ anc ts hGone.2
    simp only [paintChildrenG, ht, hts, Bool.false_or]
end

/-- Helper: once a `GFrameState` is `GVisSynced`, `GOverridesClean`, `GPaintedStoreSynced`, and
    has `rootNeedsMeasure = false`, `needsRepaintFlag = false`, every subsequent frame is strictly
    quiescent and an exact fixed point. -/
private theorem paintFrameG_quiescent_step (vσ : VStore) (valσ : ValStore) (s : GFrameState)
    (hVis : GVisSynced vσ s.tree) (hOvr : GOverridesClean s.tree)
    (hStore : GPaintedStoreSynced valσ false s.tree)
    (hNm : s.rootNeedsMeasure = false) (hNf : s.needsRepaintFlag = false) :
    paintFrameG storeWriteFixed invFixed vσ valσ s =
      { s with repaintNext := false } := by
  have hEv := evalVis_id invFixed vσ false s.tree hVis hOvr
  have hPt := paintPassG_fixed_id invFixed valσ false false s.tree hStore
  cases s with
  | mk tree nm nf rn rc =>
    simp only at hNm hNf hEv hPt
    subst hNm; subst hNf
    simp only [paintFrameG, hEv, hPt, Bool.false_or, Bool.false_eq_true, ↓reduceIte]

/-- **Universal Paint-Phase & Variable Quiescence Law (b/597263636):**
    With `storeWriteFixed` (`RemoteComposeState.updateData`/`updateColor` deduplication) and
    `invFixed` (`Component.isStablyGoneForMeasure`), for *any* tree `t`, *any* static `(vσ, valσ)`,
    and *any* initial state `st` (zero preconditions), after settling to `st3`, every subsequent
    idle frame (`n + 1` frames after `st3`) has `repaintNext = false` (`doc.needsRepaint() == -1`),
    `rootNeedsMeasure = false`, `needsRepaintFlag = false`, zero extra relayouts, and reaches an
    exact fixed point. -/
theorem paintFrameG_fixed_quiescent (vσ : VStore) (valσ : ValStore) (st : GFrameState) :
    let st3 := paintFrameGN storeWriteFixed invFixed vσ valσ 3 st
    ∀ n : Nat,
      let stN := paintFrameGN storeWriteFixed invFixed vσ valσ (n + 1) st3
      stN.repaintNext = false ∧
        stN.rootNeedsMeasure = false ∧
        stN.needsRepaintFlag = false ∧
        stN.relayoutCount = st3.relayoutCount ∧
        paintFrameG storeWriteFixed invFixed vσ valσ stN = stN := by
  intro st3
  -- Frame 1 establishes GVisSynced, GOverridesClean, and GPaintedStoreSynced.
  let st1 := paintFrameG storeWriteFixed invFixed vσ valσ st
  have h1State : GVisSynced vσ st1.tree ∧ GOverridesClean st1.tree ∧
      GPaintedStoreSynced valσ false st1.tree := by
    have hEv := evalVis_establishes invFixed vσ false st.tree
    have hT2 : GVisSynced vσ (if st.rootNeedsMeasure || (evalVis invFixed vσ false st.tree).2
        then layoutG valσ (evalVis invFixed vσ false st.tree).1
        else (evalVis invFixed vσ false st.tree).1) ∧
        GOverridesClean (if st.rootNeedsMeasure || (evalVis invFixed vσ false st.tree).2
        then layoutG valσ (evalVis invFixed vσ false st.tree).1
        else (evalVis invFixed vσ false st.tree).1) := by
      split
      · exact layoutG_preserves_vis vσ valσ _ hEv.1 hEv.2
      · exact hEv
    have hSame := paintPassG_sameLayoutState storeWriteFixed invFixed valσ false false
      (if st.rootNeedsMeasure || (evalVis invFixed vσ false st.tree).2
        then layoutG valσ (evalVis invFixed vσ false st.tree).1
        else (evalVis invFixed vσ false st.tree).1)
    have hPt := paintPassG_fixed_establishes invFixed valσ false false
      (if st.rootNeedsMeasure || (evalVis invFixed vσ false st.tree).2
        then layoutG valσ (evalVis invFixed vσ false st.tree).1
        else (evalVis invFixed vσ false st.tree).1)
    exact ⟨sameLayoutState_visSynced hSame hT2.1,
           sameLayoutState_overridesClean hSame hT2.2, hPt⟩
  -- After Frame 3, st3 is guaranteed clean (rootNeedsMeasure = false, needsRepaintFlag = false)
  -- and synced (GVisSynced, GOverridesClean, GPaintedStoreSynced).
  have hSt3Ready : GVisSynced vσ st3.tree ∧ GOverridesClean st3.tree ∧
      GPaintedStoreSynced valσ false st3.tree ∧
      st3.rootNeedsMeasure = false ∧ st3.needsRepaintFlag = false := by
    have hSt3Eq : st3 = paintFrameG storeWriteFixed invFixed vσ valσ
        (paintFrameG storeWriteFixed invFixed vσ valσ st1) := rfl
    rw [hSt3Eq]
    cases h1Nm : st1.rootNeedsMeasure with
    | false =>
      have h1Nf : st1.needsRepaintFlag = false := h1Nm
      have hSt2 := paintFrameG_quiescent_step vσ valσ st1 h1State.1 h1State.2.1 h1State.2.2
        h1Nm h1Nf
      rw [hSt2]
      have hSt3 := paintFrameG_quiescent_step vσ valσ { st1 with repaintNext := false }
        h1State.1 h1State.2.1 h1State.2.2 h1Nm h1Nf
      rw [hSt3]
      exact ⟨h1State.1, h1State.2.1, h1State.2.2, h1Nm, h1Nf⟩
    | true =>
      -- Frame 2 runs layoutG (making the tree layoutG-fixed) and syncs painted stores.
      let st2 := paintFrameG storeWriteFixed invFixed vσ valσ st1
      have hEv1 := evalVis_id invFixed vσ false st1.tree h1State.1 h1State.2.1
      have hT2Vis := layoutG_preserves_vis vσ valσ st1.tree h1State.1 h1State.2.1
      have hT2Fix : layoutG valσ (layoutG valσ st1.tree) = layoutG valσ st1.tree :=
        layoutG_idem valσ st1.tree
      have hSame2 := paintPassG_sameLayoutState storeWriteFixed invFixed valσ false false
        (layoutG valσ st1.tree)
      have hSt2Tree : st2.tree =
          (paintPassG storeWriteFixed invFixed valσ false false (layoutG valσ st1.tree)).1 := by
        simp [st2, paintFrameG, hEv1, h1Nm]
      have hSt2Vis : GVisSynced vσ st2.tree := by
        rw [hSt2Tree]; exact sameLayoutState_visSynced hSame2 hT2Vis.1
      have hSt2Ovr : GOverridesClean st2.tree := by
        rw [hSt2Tree]; exact sameLayoutState_overridesClean hSame2 hT2Vis.2
      have hSt2Store : GPaintedStoreSynced valσ false st2.tree := by
        rw [hSt2Tree]; exact paintPassG_fixed_establishes invFixed valσ false false _
      have hSt2Fix : layoutG valσ st2.tree = st2.tree := by
        rw [hSt2Tree]; exact sameLayoutState_layoutG_fixed valσ _ _ hSame2 hT2Fix
      -- Frame 3 sees evalVis = id, layoutG (if run) = id, and paintPassG = id -> invPaint = false!
      have hEv2 := evalVis_id invFixed vσ false st2.tree hSt2Vis hSt2Ovr
      have hPt2 := paintPassG_fixed_id invFixed valσ false false st2.tree hSt2Store
      have hT3Eq : (if st2.rootNeedsMeasure then layoutG valσ st2.tree else st2.tree) =
          st2.tree := by
        split
        · exact hSt2Fix
        · rfl
      have hSt3Clean : paintFrameG storeWriteFixed invFixed vσ valσ st2 =
          { tree := st2.tree
            rootNeedsMeasure := false
            needsRepaintFlag := false
            repaintNext := st2.needsRepaintFlag
            relayoutCount :=
              if st2.rootNeedsMeasure then st2.relayoutCount + 1 else st2.relayoutCount } := by
        simp only [paintFrameG, hEv2, Bool.or_false, hT3Eq, hPt2]
      change GVisSynced vσ (paintFrameG storeWriteFixed invFixed vσ valσ st2).tree ∧
        GOverridesClean (paintFrameG storeWriteFixed invFixed vσ valσ st2).tree ∧
        GPaintedStoreSynced valσ false (paintFrameG storeWriteFixed invFixed vσ valσ st2).tree ∧
        (paintFrameG storeWriteFixed invFixed vσ valσ st2).rootNeedsMeasure = false ∧
        (paintFrameG storeWriteFixed invFixed vσ valσ st2).needsRepaintFlag = false
      rw [hSt3Clean]
      exact ⟨hSt2Vis, hSt2Ovr, hSt2Store, rfl, rfl⟩
  -- Induction for all n + 1 idle frames after st3.
  have hBase : paintFrameG storeWriteFixed invFixed vσ valσ st3 =
      { st3 with repaintNext := false } :=
    paintFrameG_quiescent_step vσ valσ st3 hSt3Ready.1 hSt3Ready.2.1 hSt3Ready.2.2.1
      hSt3Ready.2.2.2.1 hSt3Ready.2.2.2.2
  have hFixPt : paintFrameG storeWriteFixed invFixed vσ valσ { st3 with repaintNext := false } =
      { st3 with repaintNext := false } :=
    paintFrameG_quiescent_step vσ valσ { st3 with repaintNext := false }
      hSt3Ready.1 hSt3Ready.2.1 hSt3Ready.2.2.1 hSt3Ready.2.2.2.1 hSt3Ready.2.2.2.2
  intro n
  have hCollapse : paintFrameGN storeWriteFixed invFixed vσ valσ (n + 1) st3 =
      { st3 with repaintNext := false } := by
    induction n with
    | zero => simpa [paintFrameGN] using hBase
    | succ k ih =>
      have hStep : paintFrameGN storeWriteFixed invFixed vσ valσ (k + 2) st3 =
          paintFrameG storeWriteFixed invFixed vσ valσ
            (paintFrameGN storeWriteFixed invFixed vσ valσ (k + 1) st3) := by
        suffices ∀ m s, paintFrameGN storeWriteFixed invFixed vσ valσ (m + 1) s =
            paintFrameG storeWriteFixed invFixed vσ valσ
              (paintFrameGN storeWriteFixed invFixed vσ valσ m s) from this (k + 1) st3
        intro m
        induction m with
        | zero => intro s; rfl
        | succ j ihj => intro s; exact ihj (paintFrameG storeWriteFixed invFixed vσ valσ s)
      rw [hStep, ih, hFixPt]
  dsimp only
  rw [hCollapse]
  exact ⟨rfl, hSt3Ready.2.2.2.1, hSt3Ready.2.2.2.2, rfl, hFixPt⟩

/-- **Universal Exact Fixed-Point Law (b/597263636):**
    After settling (`st4`), every subsequent idle frame is an exact fixed point of `paintFrameG`. -/
theorem paintFrameG_fixed_idempotent (vσ : VStore) (valσ : ValStore) (st : GFrameState) :
    let st4 := paintFrameGN storeWriteFixed invFixed vσ valσ 4 st
    paintFrameG storeWriteFixed invFixed vσ valσ st4 = st4 :=
  (paintFrameG_fixed_quiescent vσ valσ st 0).2.2.2.2

/-- **Sharper 2-Frame Settling Bound from Layout-Dirty State:**
    When `st.rootNeedsMeasure = true` (initial mount, viewport resize, or variable invalidation),
    `st2` is already clean so every frame from `st3` onward has `repaintNext = false` and exact
    fixed-point idempotence. -/
theorem paintFrameG_fromLayout_quiescent (vσ : VStore) (valσ : ValStore) (st : GFrameState)
    (hDirty : st.rootNeedsMeasure = true) :
    let st2 := paintFrameGN storeWriteFixed invFixed vσ valσ 2 st
    let st3 := paintFrameG storeWriteFixed invFixed vσ valσ st2
    st3.repaintNext = false ∧
      st3.relayoutCount = st2.relayoutCount ∧
      paintFrameG storeWriteFixed invFixed vσ valσ st3 = st3 := by
  let st1 := paintFrameG storeWriteFixed invFixed vσ valσ st
  have hEv := evalVis_establishes invFixed vσ false st.tree
  have hT1Vis := layoutG_preserves_vis vσ valσ _ hEv.1 hEv.2
  have hT1Fix : layoutG valσ (layoutG valσ (evalVis invFixed vσ false st.tree).1) =
      layoutG valσ (evalVis invFixed vσ false st.tree).1 := layoutG_idem valσ _
  have hSame1 := paintPassG_sameLayoutState storeWriteFixed invFixed valσ false false
    (layoutG valσ (evalVis invFixed vσ false st.tree).1)
  have hSt1Tree : st1.tree =
      (paintPassG storeWriteFixed invFixed valσ false false
        (layoutG valσ (evalVis invFixed vσ false st.tree).1)).1 := by
    simp [st1, paintFrameG, hDirty]
  have hSt1Vis : GVisSynced vσ st1.tree := by
    rw [hSt1Tree]; exact sameLayoutState_visSynced hSame1 hT1Vis.1
  have hSt1Ovr : GOverridesClean st1.tree := by
    rw [hSt1Tree]; exact sameLayoutState_overridesClean hSame1 hT1Vis.2
  have hSt1Store : GPaintedStoreSynced valσ false st1.tree := by
    rw [hSt1Tree]; exact paintPassG_fixed_establishes invFixed valσ false false _
  have hSt1Fix : layoutG valσ st1.tree = st1.tree := by
    rw [hSt1Tree]; exact sameLayoutState_layoutG_fixed valσ _ _ hSame1 hT1Fix
  have hEv1 := evalVis_id invFixed vσ false st1.tree hSt1Vis hSt1Ovr
  have hPt1 := paintPassG_fixed_id invFixed valσ false false st1.tree hSt1Store
  have hT2Eq : (if st1.rootNeedsMeasure then layoutG valσ st1.tree else st1.tree) =
      st1.tree := by
    split
    · exact hSt1Fix
    · rfl
  have hSt2Eq : paintFrameGN storeWriteFixed invFixed vσ valσ 2 st =
      { tree := st1.tree
        rootNeedsMeasure := false
        needsRepaintFlag := false
        repaintNext := st1.needsRepaintFlag
        relayoutCount :=
          if st1.rootNeedsMeasure then st1.relayoutCount + 1 else st1.relayoutCount } := by
    change paintFrameG storeWriteFixed invFixed vσ valσ st1 = _
    simp only [paintFrameG, hEv1, Bool.or_false, hT2Eq, hPt1]
  have hStep := paintFrameG_quiescent_step vσ valσ
    (paintFrameGN storeWriteFixed invFixed vσ valσ 2 st)
    (by rw [hSt2Eq]; exact hSt1Vis)
    (by rw [hSt2Eq]; exact hSt1Ovr)
    (by rw [hSt2Eq]; exact hSt1Store)
    (by rw [hSt2Eq])
    (by rw [hSt2Eq])
  have hFixPt := paintFrameG_quiescent_step vσ valσ
    { (paintFrameGN storeWriteFixed invFixed vσ valσ 2 st) with repaintNext := false }
    (by rw [hSt2Eq]; exact hSt1Vis)
    (by rw [hSt2Eq]; exact hSt1Ovr)
    (by rw [hSt2Eq]; exact hSt1Store)
    (by rw [hSt2Eq])
    (by rw [hSt2Eq])
  dsimp only
  rw [hStep]
  exact ⟨rfl, rfl, hFixPt⟩

/-! ### Pre-fix infinite-loop refutations & stably-`GONE` isolation (b/597263636) -/

/-- Helper lifting a 1-frame post-paint loop witness to `∀ n : Nat`. -/
theorem paintFrameGN_infinite_loop (sw : StoreWriteFn) (invPol : InvPolicy)
    (vσ : VStore) (valσ : ValStore) (t : GTree)
    (hEv : evalVis invPol vσ false t = (t, false))
    (hPt : paintPassG sw invPol valσ false false (layoutG valσ t) = (t, true))
    (n rc : Nat) :
    paintFrameGN sw invPol vσ valσ n ⟨t, true, true, true, rc⟩ =
      ⟨t, true, true, true, rc + n⟩ := by
  induction n generalizing rc with
  | zero => rfl
  | succ k ih =>
    have hStep : paintFrameG sw invPol vσ valσ ⟨t, true, true, true, rc⟩ =
        ⟨t, true, true, true, rc + 1⟩ := by
      simp only [paintFrameG, hEv, Bool.true_or, ↓reduceIte, hPt]
    simp only [paintFrameGN, hStep]
    rw [ih (rc + 1)]
    congr 1
    omega

/-- **Scenario 1 (`CarControlsWidgetTest`, b/597263636 exact shape):**
    `Column(1)` → `CoreText(2, visVar=10, valVar=20)` where `visVar 10 = GONE` and `TextMerge`
    updates `valVar 20` on every paint. -/
def carControlsTree : GTree :=
  .node 1 (.column 200) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
    none none false [
    .node 2 (.coreText 20) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false []
  ]

def carControlsVisGone : VStore := fun _ => .gone
def carControlsValEmpty : ValStore := fun _ => 0

def carControlsInit : GFrameState :=
  { tree := carControlsTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 1 (b/597263636):** under `storeWriteBuggy` + `invBuggy`, a `GONE` `CoreText`
    driven by `TextMerge` inside a visible `Column` loops infinitely (`repaintNext = true` and
    `relayoutCount = n + 1` on every frame `n + 1`). -/
theorem buggyInv_carControls_goneCoreText_loops (n : Nat) :
    let s := paintFrameGN storeWriteBuggy invBuggy carControlsVisGone carControlsValEmpty
      (n + 1) carControlsInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := (paintFrameG storeWriteBuggy invBuggy carControlsVisGone carControlsValEmpty
    carControlsInit).tree
  have h1 : paintFrameG storeWriteBuggy invBuggy carControlsVisGone carControlsValEmpty
      carControlsInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hEv : evalVis invBuggy carControlsVisGone false t1 = (t1, false) := rfl
  have hPt : paintPassG storeWriteBuggy invBuggy carControlsValEmpty false false
      (layoutG carControlsValEmpty t1) = (t1, true) := rfl
  dsimp only
  rw [paintFrameGN, h1, paintFrameGN_infinite_loop _ _ _ _ _ hEv hPt n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-- **Stably-`GONE` Isolation on `CarControlsWidget`:** even if `storeWriteBuggy` fires on every
    single frame (modeling continuous variable updates or pre-dedup `TextMerge`/`ColorExpression`),
    `invFixed` (`Component.isStablyGoneForMeasure`) guarantees 1-frame quiescence for all `n`. -/
theorem fixedInv_carControls_quiescent_evenUnderBuggyStoreWrite (n : Nat) :
    let st1 := paintFrameG storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
      carControlsInit
    let s := paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
      (n + 1) st1
    s.repaintNext = false ∧ s.relayoutCount = 1 := by
  let st1 := paintFrameG storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
    carControlsInit
  have hStep : ∀ rn, paintFrameG storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
      ⟨st1.tree, false, false, rn, 1⟩ = ⟨st1.tree, false, false, false, 1⟩ := by
    intro rn; rfl
  have hSt1 : st1 = ⟨st1.tree, false, false, true, 1⟩ := rfl
  have hLoop : ∀ k, paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
      (k + 1) ⟨st1.tree, false, false, true, 1⟩ = ⟨st1.tree, false, false, false, 1⟩ := by
    intro k
    induction k with
    | zero => exact hStep true
    | succ j ih =>
      have hUnfold : paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
          (j + 2) ⟨st1.tree, false, false, true, 1⟩ =
          paintFrameG storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
            (paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
              (j + 1) ⟨st1.tree, false, false, true, 1⟩) := by
        suffices ∀ m s, paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
            (m + 1) s =
            paintFrameG storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
              (paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty m s)
          from this (j + 1) _
        intro m
        induction m with
        | zero => intro s; rfl
        | succ r ihr => intro s; exact ihr _
      rw [hUnfold, ih, hStep false]
  dsimp only
  change (paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
    (n + 1) st1).repaintNext = false ∧
    (paintFrameGN storeWriteBuggy invFixed carControlsVisGone carControlsValEmpty
    (n + 1) st1).relayoutCount = 1
  rw [hSt1, hLoop n]
  exact ⟨rfl, rfl⟩

/-- **Scenario 2 (`GONE` ancestor + hidden `VISIBLE` descendant):**
    `Column(1)` → `Box(2, visVar=10=GONE)` → `CoreText(3, VISIBLE, valVar=20)`. -/
def goneAncestorTextTree : GTree :=
  .node 1 (.column 200) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
    none none false [
    .node 2 (.box 200) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false [
      .node 3 (.coreText 20) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
        none none false []
    ]
  ]

/-- **Pre-fix bug 2 vs Fixed Isolation for hidden descendants:** after layout marks `Box(2)` stably
    `GONE`, invalidating its `VISIBLE` child `CoreText(3)` triggers a root repaint under `invBuggy`
    (`true`), whereas `invFixed` stops at `Box(2)` and returns `false`. -/
theorem goneAncestor_directInvalidate_buggy_vs_fixed :
    let laidOut := layoutG carControlsValEmpty
      (evalVis invFixed carControlsVisGone false goneAncestorTextTree).1
    directInvalidate invBuggy 3 false laidOut = true ∧
      directInvalidate invFixed 3 false laidOut = false := ⟨rfl, rfl⟩

/-- **Scenario 3 (`FitBox` unselected `OVERRIDE_GONE` `CoreText`):**
    `FitBox(1, limit=100)` → `[Box(2, 60), CoreText(3, VISIBLE, valVar=20)]`.
    `Box(2)` fits so `CoreText(3)` is skipped unmeasured (`OVERRIDE_GONE`, `scheduled = VISIBLE`). -/
def fitBoxOverrideGoneTextTree : GTree :=
  .node 1 (.fitBox 100) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
    none none false [
    .node 2 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false [],
    .node 3 (.coreText 20) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false []
  ]

def allVisStore : VStore := fun _ => .visible
def text40Store : ValStore := fun _ => 40

def fitBoxOverrideGoneInit : GFrameState :=
  { tree := fitBoxOverrideGoneTextTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 3 (why `RemoteComposeState` dedup is ALSO required!):**
    Even WITH `invFixed` (`Component.isStablyGoneForMeasure`), `storeWriteBuggy` causes an
    unselected `OVERRIDE_GONE` `CoreText` in `FitBox` to loop infinitely (`∀ n : Nat`), because
    `scheduled = VISIBLE` makes `isStablyGone = false`! -/
theorem buggyStoreWrite_fitBox_overrideGone_coreText_loops (n : Nat) :
    let s := paintFrameGN storeWriteBuggy invFixed allVisStore text40Store
      (n + 1) fitBoxOverrideGoneInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := (paintFrameG storeWriteBuggy invFixed allVisStore text40Store
    fitBoxOverrideGoneInit).tree
  have h1 : paintFrameG storeWriteBuggy invFixed allVisStore text40Store
      fitBoxOverrideGoneInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hEv : evalVis invFixed allVisStore false t1 = (t1, false) := rfl
  have hPt : paintPassG storeWriteBuggy invFixed text40Store false false
      (layoutG text40Store t1) = (t1, true) := rfl
  dsimp only
  rw [paintFrameGN, h1, paintFrameGN_infinite_loop _ _ _ _ _ hEv hPt n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-- **Scenario 4 (`CollapsibleRow` overflowed-past `OVERRIDE_GONE` `CoreText`):**
    `CollapsibleRow(1, limit=100)` → `[Box(2, 60), Box(3, 60), CoreText(4, VISIBLE, valVar=20)]`.
    `Box(3)` triggers overflow, so `CoreText(4)` is skipped unmeasured (`OVERRIDE_GONE`). -/
def collapsibleOverrideGoneTextTree : GTree :=
  .node 1 (.collapsibleRow 100) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
    none none false [
    .node 2 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false [],
    .node 3 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false [],
    .node 4 (.coreText 20) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
      none none false []
  ]

def collapsibleOverrideGoneInit : GFrameState :=
  { tree := collapsibleOverrideGoneTextTree
    rootNeedsMeasure := true
    needsRepaintFlag := true
    repaintNext := false
    relayoutCount := 0 }

/-- **Pre-fix bug 4:** even WITH `invFixed`, `storeWriteBuggy` causes an overflowed-past
    `OVERRIDE_GONE` `CoreText` in `CollapsibleRow` to loop infinitely (`∀ n : Nat`). -/
theorem buggyStoreWrite_collapsibleRow_overrideGone_coreText_loops (n : Nat) :
    let s := paintFrameGN storeWriteBuggy invFixed allVisStore text40Store
      (n + 1) collapsibleOverrideGoneInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := (paintFrameG storeWriteBuggy invFixed allVisStore text40Store
    collapsibleOverrideGoneInit).tree
  have h1 : paintFrameG storeWriteBuggy invFixed allVisStore text40Store
      collapsibleOverrideGoneInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hEv : evalVis invFixed allVisStore false t1 = (t1, false) := rfl
  have hPt : paintPassG storeWriteBuggy invFixed text40Store false false
      (layoutG text40Store t1) = (t1, true) := rfl
  dsimp only
  rw [paintFrameGN, h1, paintFrameGN_infinite_loop _ _ _ _ _ hEv hPt n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

/-! ### Liveness & recovery theorems (proving the fix never suppresses real updates) -/

/-- **Liveness 1 (`GONE → VISIBLE` recovery):** in `CarControlsWidget`, changing text to `32` while
    `GONE` causes zero repaints (`stWhileGone.repaintNext = false`), and flipping `visVar` back to
    `VISIBLE` immediately measures `measuredVal = some 32`, makes `CoreText` `VISIBLE`, and then
    quiesces cleanly. -/
theorem fixed_goneCoreText_recovers_whenVisible :
    let val32 : ValStore := fun _ => 32
    let stGone1 := paintFrameG storeWriteFixed invFixed carControlsVisGone carControlsValEmpty
      carControlsInit
    let stGone2 := paintFrameG storeWriteFixed invFixed carControlsVisGone carControlsValEmpty
      stGone1
    let stChangedWhileGone := paintFrameG storeWriteFixed invFixed carControlsVisGone val32 stGone2
    let stShown := paintFrameG storeWriteFixed invFixed allVisStore val32 stChangedWhileGone
    let stShownIdle := paintFrameG storeWriteFixed invFixed allVisStore val32 stShown
    stGone2.repaintNext = false ∧
      stChangedWhileGone.repaintNext = false ∧
      stChangedWhileGone.relayoutCount = stGone2.relayoutCount ∧
      effectiveVisList .visible stShown.tree = [(1, .visible), (2, .visible)] ∧
      coreTextMeasuredList stShown.tree = [(2, some 32)] ∧
      stShownIdle.repaintNext = false := ⟨rfl, rfl, rfl, rfl, rfl, rfl⟩

/-- **Liveness 2 (`FitBox` `OVERRIDE_GONE` shrink-to-fit promotion):**
    `FitBox(1, limit=100)` → `[CoreText(2, valVar=20), Box(3, 60)]`.
    Initially `val 20 = 120` (> 100), so `CoreText(2)` is `OVERRIDE_GONE` and `Box(3)` is selected.
    When `val 20` shrinks to `40` (≤ 100), `CoreText(2)` has `scheduled = VISIBLE` (so `isStablyGone`
    is `false`), wakes `FitBox`, gets promoted to `VISIBLE` (`measuredVal = some 40`) while `Box(3)`
    becomes `OVERRIDE_GONE`, and then quiesces cleanly! -/
theorem fixed_fitBox_overrideGone_coreText_promotes_whenShrunk :
    let tree : GTree :=
      .node 1 (.fitBox 100) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
        none none false [
        .node 2 (.coreText 20) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [],
        .node 3 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      ]
    let init : GFrameState := ⟨tree, true, true, false, 0⟩
    let val120 : ValStore := fun _ => 120
    let val40 : ValStore := fun _ => 40
    let stLarge := paintFrameGN storeWriteFixed invFixed allVisStore val120 2 init
    let stShrink1 := paintFrameG storeWriteFixed invFixed allVisStore val40 stLarge
    let stShrink2 := paintFrameG storeWriteFixed invFixed allVisStore val40 stShrink1
    let stShrinkIdle := paintFrameG storeWriteFixed invFixed allVisStore val40 stShrink2
    effectiveVisList .visible stLarge.tree = [(1, .visible), (2, .gone), (3, .visible)] ∧
      stLarge.repaintNext = false ∧
      effectiveVisList .visible stShrink2.tree = [(1, .visible), (2, .visible), (3, .gone)] ∧
      coreTextMeasuredList stShrink2.tree = [(2, some 40)] ∧
      stShrinkIdle.repaintNext = false := ⟨rfl, rfl, rfl, rfl, rfl⟩

/-- **Liveness 3 (`CollapsibleRow` `OVERRIDE_GONE` shrink-to-fit promotion):**
    `CollapsibleRow(1, limit=100)` → `[Box(2, 60), CoreText(3, valVar=20)]`.
    Initially `val 20 = 80` (`60 + 80 > 100` → `OVERRIDE_GONE`); when `val 20` shrinks to `30`
    (`60 + 30 ≤ 100`), `CoreText(3)` wakes `CollapsibleRow`, promotes to `VISIBLE`
    (`measuredVal = some 30`), and quiesces cleanly! -/
theorem fixed_collapsibleRow_overrideGone_coreText_promotes_whenShrunk :
    let tree : GTree :=
      .node 1 (.collapsibleRow 100) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
        none none false [
        .node 2 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [],
        .node 3 (.coreText 20) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      ]
    let init : GFrameState := ⟨tree, true, true, false, 0⟩
    let val80 : ValStore := fun _ => 80
    let val30 : ValStore := fun _ => 30
    let stLarge := paintFrameGN storeWriteFixed invFixed allVisStore val80 2 init
    let stShrink1 := paintFrameG storeWriteFixed invFixed allVisStore val30 stLarge
    let stShrink2 := paintFrameG storeWriteFixed invFixed allVisStore val30 stShrink1
    let stShrinkIdle := paintFrameG storeWriteFixed invFixed allVisStore val30 stShrink2
    effectiveVisList .visible stLarge.tree = [(1, .visible), (2, .visible), (3, .gone)] ∧
      stLarge.repaintNext = false ∧
      effectiveVisList .visible stShrink2.tree = [(1, .visible), (2, .visible), (3, .visible)] ∧
      coreTextMeasuredList stShrink2.tree = [(3, some 30)] ∧
      stShrinkIdle.repaintNext = false := ⟨rfl, rfl, rfl, rfl, rfl⟩

end GTree

end RemoteLayout.IdealSpec
