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
  Concrete regression refutations & liveness witnesses separated from the core specifications:
  - b/594293995: `ITree` partial-relayout cache clearing & queue tail escalation.
  - b/594295306: `PTree` producers-first vs children-first (`vibesky` shape).
  - b/596730091: `GTree` pre-fix `setVisBuggy` infinite repaint loops.
  - b/597263636: `GTree` post-layout `CoreText` / `TextMerge` / stably-`GONE` loops & liveness.
  - b/564054337: `CollapsibleNode` `ErrorLayout` autosize 32dp-vs-12dp refutation.
-/
import RemoteLayout.Containers
import RemoteLayout.Incremental
import RemoteLayout.Quiescence

namespace RemoteLayout.IdealSpec

namespace ITree
/-! ## Regression scenario (b/594293995 shape)

`outer` (tight, 200×200) holds a `trigger` leaf, a wrap `middle` column containing a wrap `inner`
box around `leaf`, and a `below` leaf. Two things change in one frame: `trigger` is invalidated
(its parent `outer` is queued first) and `leaf` grows from 20 to 60 (its parent `inner` is queued
second). `outer`'s re-measure serves the clean `middle` from its cache, so `inner`/`leaf` are only
reached when `inner` is dequeued — which only happens if `outer`'s layout left `inner` dirty — and
`inner`'s growth must re-queue the already processed `outer` so that `below` moves to y = 70. -/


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

namespace PTree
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


end PTree

namespace GTree

/-! ## b/596730091: Pre-fix `setVisBuggy` infinite repaint loops (on unified `GTree`) -/

private def mkVNode (id : Nat) (kind : GKind) (visVar : Option Nat) (kids : List GTree) : GTree :=
  .node id kind visVar true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩ none none false kids

private def zeroValStore : ValStore := fun _ => 0

def collapsibleOverflowTree : GTree :=
  mkVNode 10 (.collapsibleRow 100) none [
    mkVNode 11 (.box 60) none [],
    mkVNode 12 (.box 60) (some 100) []
  ]

def collapsibleOverflowStore : VStore := fun _ => .visible

def collapsibleOverflowInit : GFrameState :=
  ⟨collapsibleOverflowTree, true, true, false, 0⟩

/-- **Pre-fix bug 1 (b/596730091):** `setVisBuggy` loops infinitely on an overflowed `VISIBLE`
    child in `CollapsibleRow`. -/
theorem buggySetVis_collapsibleRow_overflow_loops (n : Nat) :
    let s := paintFrameGNWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore (n + 1) collapsibleOverflowInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := layoutG zeroValStore collapsibleOverflowTree
  have h1 : paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore collapsibleOverflowInit =
      ⟨t1, false, false, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore ⟨t1, false, false, true, rc⟩ =
      ⟨t1, false, false, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 false false hStep n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

def selfHiddenTree : GTree :=
  mkVNode 10 (.collapsibleRow 100) (some 100) [mkVNode 11 (.box 150) none []]

def selfHiddenInit : GFrameState := ⟨selfHiddenTree, true, true, false, 0⟩

/-- **Pre-fix bug 2 (b/596730091):** `setVisBuggy` loops infinitely on a `selfHidden`
    `CollapsibleRow` carrying its own `ComponentVisibilityOperation(VISIBLE)`. -/
theorem buggySetVis_collapsibleRow_selfHidden_loops (n : Nat) :
    let s := paintFrameGNWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore (n + 1) selfHiddenInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := layoutG zeroValStore selfHiddenTree
  have h1 : paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore selfHiddenInit =
      ⟨t1, false, false, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore ⟨t1, false, false, true, rc⟩ =
      ⟨t1, false, false, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 false false hStep n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

def fitBoxUnselectedTree : GTree :=
  mkVNode 10 (.fitBox 100) none [
    mkVNode 11 (.box 80) none [],
    mkVNode 12 (.box 80) (some 100) []
  ]

def fitBoxUnselectedInit : GFrameState := ⟨fitBoxUnselectedTree, true, true, false, 0⟩

/-- **Pre-fix bug 3 (b/596730091):** `setVisBuggy` loops infinitely on an unselected `VISIBLE`
    child in `FitBox`. -/
theorem buggySetVis_fitBox_unselected_loops (n : Nat) :
    let s := paintFrameGNWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore (n + 1) fitBoxUnselectedInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := layoutG zeroValStore fitBoxUnselectedTree
  have h1 : paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore fitBoxUnselectedInit =
      ⟨t1, false, false, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisBuggy layoutG storeWriteFixed invFixed
      collapsibleOverflowStore zeroValStore ⟨t1, false, false, true, rc⟩ =
      ⟨t1, false, false, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 false false hStep n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩

def goneAncestorTree : GTree :=
  mkVNode 5 (.column 200) none [
    mkVNode 10 (.box 200) (some 1) [
      mkVNode 11 (.collapsibleRow 200) none [
        mkVNode 12 (.box 40) (some 2) []
      ]
    ]
  ]

def goneAncestorStore : VStore := fun _ => .gone

def goneAncestorInit : GFrameState := ⟨goneAncestorTree, true, true, false, 0⟩

/-- **Pre-fix bug 4 (b/596730091, `stocks.rc` `470x284`):** under `setVisBuggy` + `invBuggy`,
    a descendant with `ComponentVisibilityOperation(GONE)` beneath a `GONE` ancestor whose subtree
    is never laid out loops infinitely. -/
theorem buggySetVis_goneAncestor_descendant_loops (n : Nat) :
    let s := paintFrameGNWith setVisBuggy layoutG storeWriteFixed invBuggy
      goneAncestorStore zeroValStore (n + 1) goneAncestorInit
    s.repaintNext = true ∧ s.relayoutCount = n + 1 := by
  let t1 := layoutG zeroValStore (evalVisWith setVisBuggy invBuggy goneAncestorStore false goneAncestorTree).1
  have h1 : paintFrameGWith setVisBuggy layoutG storeWriteFixed invBuggy
      goneAncestorStore zeroValStore goneAncestorInit =
      ⟨t1, false, false, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisBuggy layoutG storeWriteFixed invBuggy
      goneAncestorStore zeroValStore ⟨t1, false, false, true, rc⟩ =
      ⟨t1, false, false, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 false false hStep n 1]
  exact ⟨rfl, by simp [Nat.add_comm]⟩


/-! ## b/597263636: Post-layout paint-phase loops, stably-`GONE` isolation & liveness -/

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
  have h1 : paintFrameGWith setVisFixed layoutG storeWriteBuggy invBuggy carControlsVisGone carControlsValEmpty
      carControlsInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisFixed layoutG storeWriteBuggy invBuggy carControlsVisGone carControlsValEmpty
      ⟨t1, true, true, true, rc⟩ = ⟨t1, true, true, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGN, paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 true true hStep n 1]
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
  have h1 : paintFrameGWith setVisFixed layoutG storeWriteBuggy invFixed allVisStore text40Store
      fitBoxOverrideGoneInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisFixed layoutG storeWriteBuggy invFixed allVisStore text40Store
      ⟨t1, true, true, true, rc⟩ = ⟨t1, true, true, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGN, paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 true true hStep n 1]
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
  have h1 : paintFrameGWith setVisFixed layoutG storeWriteBuggy invFixed allVisStore text40Store
      collapsibleOverrideGoneInit = ⟨t1, true, true, true, 1⟩ := rfl
  have hStep : ∀ rc, paintFrameGWith setVisFixed layoutG storeWriteBuggy invFixed allVisStore text40Store
      ⟨t1, true, true, true, rc⟩ = ⟨t1, true, true, true, rc + 1⟩ := fun _ => rfl
  dsimp only
  rw [paintFrameGN, paintFrameGNWith, h1,
    paintFrameGNWith_infinite_loop _ _ _ _ _ _ t1 true true hStep n 1]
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

/-! ## b/564054337: `ErrorLayout` autosize in `CollapsibleColumn` -/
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
