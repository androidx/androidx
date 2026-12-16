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
  Unified frame-loop visibility & paint-phase variable quiescence specification for
  `LayoutManager.COMPOSITIONAL_MEASURE` (b/596730091 and b/597263636):
  - `GTree`: single unified tree carrying `ComponentVisibilityOperation` (`visVar`),
    `mFirstLayout`, separate `mScheduledVisibility` / `mVisibility` / `mLayoutVisibility`,
    `CoreText` measurement & store caches, and `mDirty`.
  - Universal MV=5 quiescence & exact fixed-point idempotence (`paintFrameG_fixed_quiescent`,
    `paintFrameG_fixed_idempotent`, `paintFrameG_fromLayout_quiescent`).
  - Universal MV≤4 legacy-poisoned 1-frame quiescence (`paintFrameG_mv4_poisoned_quiescent`).
  - Stably-`GONE` invalidation isolation (`paintPassG_fixed_stablyGone_no_inv`).
  - Unified infinite-loop lifting lemma (`paintFrameGNWith_infinite_loop`).

  Concrete bug refutations & liveness witnesses live in `RemoteLayout.Regressions`.
-/
import RemoteLayout.Types

namespace RemoteLayout.IdealSpec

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

/-- Integer visibility variable store (`ComponentVisibilityOperation`). -/
abbrev VStore := Nat → Visibility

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
def evalVisWith (sv : SetVisFn) (invPol : InvPolicy) (vσ : VStore) (ancStablyGone : Bool) :
    GTree → GTree × Bool
  | .node i k vv fl sched res lay mv sv' dv kids =>
    let (sched', changed) := match vv with
      | none => (sched, false)
      | some vid => sv (vσ vid) sched res
    let selfUpdated : GTree := .node i k vv fl sched' res lay mv sv' dv kids
    let selfStablyGone := selfUpdated.isStablyGone
    let invSelf := changed && invPol (ancStablyGone || selfStablyGone)
    let (kids', invKids) := evalVisWithList sv invPol vσ (ancStablyGone || selfStablyGone) kids
    (.node i k vv fl sched' res lay mv sv' dv kids', invSelf || invKids)

def evalVisWithList (sv : SetVisFn) (invPol : InvPolicy) (vσ : VStore) (ancStablyGone : Bool) :
    List GTree → List GTree × Bool
  | [] => ([], false)
  | t :: ts =>
    let (t', i1) := evalVisWith sv invPol vσ ancStablyGone t
    let (ts', i2) := evalVisWithList sv invPol vσ ancStablyGone ts
    (t' :: ts', i1 || i2)
end

abbrev evalVis := evalVisWith setVisFixed
abbrev evalVisList := evalVisWithList setVisFixed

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

/-- Mark a node with poisoned `scheduled` + `resolved`/`layoutVis` (MV≤4 legacy policy). -/
def markLegacyPoisoned (s r : EffectiveVis) : GTree → GTree
  | .node i k vv _ _ _ _ mv sv dv kids =>
    .node i k vv false s r r mv sv dv kids

mutual
/-- Legacy MV≤4 (`ENFORCE_CONSTRAINTS`) layout variant where `BaseModernMeasurePolicy` /
    `LegacyMeasurePolicy` also copy `OVERRIDE_GONE` bits into `mScheduledVisibility`
    (preserving `scheduled.base`). -/
def layoutGLegacyPoisoned (valσ : ValStore) : GTree → GTree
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
          mv sv dv (layoutGLegacyPoisonedList valσ kids)
      | .collapsibleRow limit =>
        let (kids', keptCount) := layoutGCollapsibleKidsPoisoned valσ limit 0 false kids
        let selfRes : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        let selfSched : EffectiveVis :=
          if keptCount == 0 then ⟨sched.base, some .gone⟩ else sched
        .node i (.collapsibleRow limit) vv false selfSched selfRes selfRes mv sv dv kids'
      | .fitBox limit =>
        let (kids', found) := layoutGFitBoxKidsPoisoned valσ limit false kids
        let selfRes : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else ⟨sched.base, none⟩
        let selfSched : EffectiveVis :=
          if !found then ⟨sched.base, some .gone⟩ else sched
        .node i (.fitBox limit) vv false selfSched selfRes selfRes mv sv dv kids'

def layoutGLegacyPoisonedList (valσ : ValStore) : List GTree → List GTree
  | [] => []
  | t :: ts => layoutGLegacyPoisoned valσ t :: layoutGLegacyPoisonedList valσ ts

def layoutGCollapsibleKidsPoisoned (valσ : ValStore) (limit used : Nat) (overflow : Bool) :
    List GTree → List GTree × Nat
  | [] => ([], 0)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', cnt) := layoutGCollapsibleKidsPoisoned valσ limit used overflow ts
      let poisoned : EffectiveVis := ⟨.gone, some .gone⟩
      (t.markLegacyPoisoned poisoned poisoned :: ts', cnt)
    else if !overflow && used + t.mainSize valσ ≤ limit then
      let (ts', cnt) := layoutGCollapsibleKidsPoisoned valσ limit (used + t.mainSize valσ) false ts
      (layoutGLegacyPoisoned valσ t :: ts', cnt + 1)
    else
      let (ts', cnt) := layoutGCollapsibleKidsPoisoned valσ limit used true ts
      let poisoned : EffectiveVis := ⟨t.scheduled.base, some .gone⟩
      (t.markLegacyPoisoned poisoned poisoned :: ts', cnt)

def layoutGFitBoxKidsPoisoned (valσ : ValStore) (limit : Nat) (found : Bool) :
    List GTree → List GTree × Bool
  | [] => ([], found)
  | t :: ts =>
    if t.scheduled.base.isGone then
      let (ts', f) := layoutGFitBoxKidsPoisoned valσ limit found ts
      (t.markGoneSkipped :: ts', f)
    else if !found && t.mainSize valσ ≤ limit then
      let (ts', f) := layoutGFitBoxKidsPoisoned valσ limit true ts
      (layoutGLegacyPoisoned valσ t :: ts', f)
    else
      let (ts', f) := layoutGFitBoxKidsPoisoned valσ limit found ts
      let poisoned : EffectiveVis := ⟨t.scheduled.base, some .gone⟩
      (t.markLegacyPoisoned poisoned poisoned :: ts', f)
end

/-- General full `CoreDocument.paint` frame parameterized by `SetVisFn` (`setVisFixed` vs
    `setVisBuggy`), layout pass (`layoutG` vs `layoutGLegacyPoisoned`), store-write dedup
    (`storeWriteFixed` vs `storeWriteBuggy`), and invalidation policy (`invFixed` vs `invBuggy`). -/
def paintFrameGWith (sv : SetVisFn) (lay : ValStore → GTree → GTree)
    (sw : StoreWriteFn) (invPol : InvPolicy) (vσ : VStore) (valσ : ValStore)
    (st : GFrameState) : GFrameState :=
  let (t1, invVis) := evalVisWith sv invPol vσ false st.tree
  let nm1 := st.rootNeedsMeasure || invVis
  let flag1 := st.needsRepaintFlag || invVis
  let t2 := if nm1 then lay valσ t1 else t1
  let rc2 := if nm1 then st.relayoutCount + 1 else st.relayoutCount
  let (t3, invPaint) := paintPassG sw invPol valσ false false t2
  { tree := t3
    rootNeedsMeasure := invPaint
    needsRepaintFlag := invPaint
    repaintNext := flag1 || invPaint
    relayoutCount := rc2 }

def paintFrameGNWith (sv : SetVisFn) (lay : ValStore → GTree → GTree)
    (sw : StoreWriteFn) (invPol : InvPolicy) (vσ : VStore) (valσ : ValStore) :
    Nat → GFrameState → GFrameState
  | 0, st => st
  | n + 1, st =>
    paintFrameGNWith sv lay sw invPol vσ valσ n
      (paintFrameGWith sv lay sw invPol vσ valσ st)

abbrev paintFrameG (sw : StoreWriteFn) (invPol : InvPolicy) :=
  paintFrameGWith setVisFixed layoutG sw invPol

abbrev paintFrameGN (sw : StoreWriteFn) (invPol : InvPolicy) :=
  paintFrameGNWith setVisFixed layoutG sw invPol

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
private theorem sameLayoutState_refl (t : GTree) : SameLayoutState t t := by
  cases t with
  | node _ _ _ _ _ _ _ _ _ _ kids =>
    exact ⟨rfl, rfl, rfl, rfl, rfl, rfl, rfl, rfl, sameLayoutStateList_refl kids⟩

private theorem sameLayoutStateList_refl (ts : List GTree) : SameLayoutStateList ts ts := by
  cases ts with
  | nil => trivial
  | cons c cs => exact ⟨sameLayoutState_refl c, sameLayoutStateList_refl cs⟩
end

private theorem sameLayoutState_scheduled {t1 t2 : GTree} (h : SameLayoutState t1 t2) :
    t1.scheduled = t2.scheduled := by
  cases t1; cases t2; exact h.2.2.2.2.1

private theorem sameLayoutState_mainSize {t1 t2 : GTree} (valσ : ValStore) (h : SameLayoutState t1 t2) :
    t1.mainSize valσ = t2.mainSize valσ := by
  cases t1 with
  | node _ k1 _ _ _ _ _ _ _ _ _ =>
    cases t2 with
    | node _ k2 _ _ _ _ _ _ _ _ _ =>
      have hk : k1 = k2 := h.2.1
      subst hk
      cases k1 <;> rfl

mutual
private theorem sameLayoutState_visSynced {vσ : VStore} {t1 t2 : GTree}
    (hEq : SameLayoutState t1 t2) (h : GVisSynced vσ t1) : GVisSynced vσ t2 := by
  cases t1 with
  | node _ _ vv1 _ s1 _ _ _ _ _ ks1 =>
    cases t2 with
    | node _ _ vv2 _ s2 _ _ _ _ _ ks2 =>
      rcases hEq with ⟨_, _, hvv, _, hs, _, _, _, hks⟩
      subst hvv; subst hs
      exact ⟨h.1, sameLayoutStateList_visSynced hks h.2⟩

private theorem sameLayoutStateList_visSynced {vσ : VStore} {ks1 ks2 : List GTree}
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
private theorem sameLayoutState_overridesClean {t1 t2 : GTree}
    (hEq : SameLayoutState t1 t2) (h : GOverridesClean t1) : GOverridesClean t2 := by
  cases t1 with
  | node _ _ vv1 _ s1 _ _ _ _ _ ks1 =>
    cases t2 with
    | node _ _ vv2 _ s2 _ _ _ _ _ ks2 =>
      rcases hEq with ⟨_, _, hvv, _, hs, _, _, _, hks⟩
      subst hvv; subst hs
      exact ⟨h.1, sameLayoutStateList_overridesClean hks h.2⟩

private theorem sameLayoutStateList_overridesClean {ks1 ks2 : List GTree}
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

private theorem gVisSynced_markGoneSkipped (vσ : VStore) (t : GTree) (h : GVisSynced vσ t) :
    GVisSynced vσ t.markGoneSkipped := by
  cases t; exact h

private theorem gVisSynced_markOverrideGoneSkipped (vσ : VStore) (t : GTree) (h : GVisSynced vσ t) :
    GVisSynced vσ t.markOverrideGoneSkipped := by
  cases t; exact h

private theorem gVisSynced_measureAndMarkOverrideGone (vσ : VStore) (valσ : ValStore) (t : GTree)
    (h : GVisSynced vσ t) : GVisSynced vσ (t.measureAndMarkOverrideGone valσ) := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> exact h

private theorem gOverridesClean_markGoneSkipped (t : GTree) (h : GOverridesClean t) :
    GOverridesClean t.markGoneSkipped := by
  cases t; exact h

private theorem gOverridesClean_markOverrideGoneSkipped (t : GTree) (h : GOverridesClean t) :
    GOverridesClean t.markOverrideGoneSkipped := by
  cases t; exact h

private theorem gOverridesClean_measureAndMarkOverrideGone (valσ : ValStore) (t : GTree)
    (h : GOverridesClean t) : GOverridesClean (t.measureAndMarkOverrideGone valσ) := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> exact h

mutual
/-- `evalVis` always establishes `GVisSynced vσ` and `GOverridesClean` in one pass. -/
private theorem evalVis_establishes (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (t : GTree) :
    GVisSynced vσ (evalVis invPol vσ anc t).1 ∧ GOverridesClean (evalVis invPol vσ anc t).1 := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases vv with
    | none =>
      have hk := evalVisList_establishes invPol vσ
        (anc || (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone)) kids
      simp only [evalVis, evalVisWith, isStablyGone, GVisSynced, GOverridesClean, reduceCtorEq, false_implies,
        implies_true, true_and]
      exact hk
    | some vid =>
      have hk := evalVisList_establishes invPol vσ
        (anc || (!fl && res.effective.isGone && (⟨vσ vid, none⟩ : EffectiveVis).effective.isGone &&
          lay.effective.isGone)) kids
      simp only [evalVis, evalVisWith, setVisFixed, isStablyGone, GVisSynced, GOverridesClean,
        Option.some.injEq]
      exact ⟨⟨fun _ hv => by subst hv; rfl, hk.1⟩, ⟨fun _ _ => trivial, hk.2⟩⟩

private theorem evalVisList_establishes (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (ts : List GTree) :
    GVisSyncedList vσ (evalVisList invPol vσ anc ts).1 ∧
      GOverridesCleanList (evalVisList invPol vσ anc ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    have ht := evalVis_establishes invPol vσ anc t
    have hts := evalVisList_establishes invPol vσ anc ts
    simp only [evalVisList, evalVisWithList]
    exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩
end

mutual
/-- When `GVisSynced vσ` and `GOverridesClean` hold, `evalVis` is an exact identity with zero
    invalidations. -/
private theorem evalVis_id (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (t : GTree)
    (hs : GVisSynced vσ t) (hc : GOverridesClean t) :
    evalVis invPol vσ anc t = (t, false) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases vv with
    | none =>
      have hk := evalVisList_id invPol vσ
        (anc || (!fl && res.effective.isGone && sched.effective.isGone && lay.effective.isGone))
        kids hs.2 hc.2
      simp only [evalVis, evalVisWith, isStablyGone, hk, Bool.false_and, Bool.false_or]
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
      simp only [evalVis, evalVisWith, setVisFixed, isStablyGone, hBase, bne_self_eq_false, hSched,
        Bool.false_and, hk, Bool.false_or]

private theorem evalVisList_id (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    evalVisList invPol vσ anc ts = (ts, false) := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    have ht := evalVis_id invPol vσ anc t hs.1 hc.1
    have hts := evalVisList_id invPol vσ anc ts hs.2 hc.2
    simp only [evalVisList, evalVisWithList, ht, hts, Bool.false_or]
end

mutual
/-- `layoutG` never modifies `scheduled`, so it preserves `GVisSynced vσ` and `GOverridesClean`. -/
private theorem layoutG_preserves_vis (vσ : VStore) (valσ : ValStore) (t : GTree)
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

private theorem layoutGList_preserves_vis (vσ : VStore) (valσ : ValStore) (ts : List GTree)
    (hs : GVisSyncedList vσ ts) (hc : GOverridesCleanList ts) :
    GVisSyncedList vσ (layoutGList valσ ts) ∧ GOverridesCleanList (layoutGList valσ ts) := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons t ts =>
    have ht := layoutG_preserves_vis vσ valσ t hs.1 hc.1
    have hts := layoutGList_preserves_vis vσ valσ ts hs.2 hc.2
    exact ⟨⟨ht.1, hts.1⟩, ⟨ht.2, hts.2⟩⟩

private theorem layoutGCollapsibleKids_preserves_vis (vσ : VStore) (valσ : ValStore)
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

private theorem layoutGFitBoxKids_preserves_vis (vσ : VStore) (valσ : ValStore)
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

private theorem layoutG_scheduled (valσ : ValStore) (t : GTree) :
    (layoutG valσ t).scheduled = t.scheduled := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ =>
    simp only [layoutG]
    split
    · rfl
    · cases k <;> rfl

private theorem layoutG_mainSize (valσ : ValStore) (t : GTree) :
    (layoutG valσ t).mainSize valσ = t.mainSize valσ := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ _ =>
    simp only [layoutG]
    split
    · cases k <;> rfl
    · cases k <;> rfl

private theorem markGoneSkipped_scheduled (t : GTree) : t.markGoneSkipped.scheduled = t.scheduled := by
  cases t; rfl

private theorem markOverrideGoneSkipped_scheduled (t : GTree) :
    t.markOverrideGoneSkipped.scheduled = t.scheduled := by
  cases t; rfl

private theorem measureAndMarkOverrideGone_scheduled (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).scheduled = t.scheduled := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

private theorem markOverrideGoneSkipped_mainSize (valσ : ValStore) (t : GTree) :
    t.markOverrideGoneSkipped.mainSize valσ = t.mainSize valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

private theorem measureAndMarkOverrideGone_mainSize (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).mainSize valσ = t.mainSize valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

private theorem markGoneSkipped_idem (t : GTree) : t.markGoneSkipped.markGoneSkipped = t.markGoneSkipped := by
  cases t; rfl

private theorem markOverrideGoneSkipped_idem (t : GTree) :
    t.markOverrideGoneSkipped.markOverrideGoneSkipped = t.markOverrideGoneSkipped := by
  cases t; rfl

private theorem measureAndMarkOverrideGone_idem (valσ : ValStore) (t : GTree) :
    (t.measureAndMarkOverrideGone valσ).measureAndMarkOverrideGone valσ =
      t.measureAndMarkOverrideGone valσ := by
  cases t with | node _ k _ _ _ _ _ _ _ _ _ => cases k <;> rfl

mutual
/-- **Layout Idempotence:** under a static `valσ`, running `layoutG valσ` a second time is an
    exact no-op on every tree. -/
private theorem layoutG_idem (valσ : ValStore) (t : GTree) :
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

private theorem layoutGList_idem (valσ : ValStore) (ts : List GTree) :
    layoutGList valσ (layoutGList valσ ts) = layoutGList valσ ts := by
  cases ts with
  | nil => rfl
  | cons t ts =>
    simp only [layoutGList, layoutG_idem valσ t, layoutGList_idem valσ ts]

private theorem layoutGCollapsibleKids_idem (valσ : ValStore) (limit used : Nat) (overflow : Bool)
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

private theorem layoutGFitBoxKids_idem (valσ : ValStore) (limit : Nat) (found : Bool) (ts : List GTree) :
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
private theorem sameLayoutState_layoutG_fixed (valσ : ValStore) (t1 t2 : GTree)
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

private theorem sameLayoutState_layoutGList_fixed (valσ : ValStore) (ks1 ks2 : List GTree)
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

private theorem sameLayoutState_layoutGCollapsibleKids_fixed (valσ : ValStore)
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

private theorem sameLayoutState_layoutGFitBoxKids_fixed (valσ : ValStore) (limit : Nat) (found : Bool)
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
private theorem paintPassG_sameLayoutState (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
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

private theorem paintChildrenG_sameLayoutState (sw : StoreWriteFn) (invPol : InvPolicy) (valσ : ValStore)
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
private theorem paintPassG_fixed_establishes (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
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

private theorem paintChildrenG_fixed_establishes (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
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
private theorem paintPassG_fixed_id (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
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

private theorem paintChildrenG_fixed_id (invPol : InvPolicy) (valσ : ValStore) (anc : Bool)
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

private theorem paintChildrenG_fixed_stablyGone_no_inv (sw : StoreWriteFn) (valσ : ValStore) (anc : Bool)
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
    simp only [paintFrameG, paintFrameGWith, hEv, hPt, Bool.false_or, Bool.false_eq_true, ↓reduceIte]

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
        simp [st2, paintFrameGWith, hEv1, h1Nm]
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
        simp only [paintFrameG, paintFrameGWith, hEv2, Bool.or_false, hT3Eq, hPt2]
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
    | zero => simpa [paintFrameGN, paintFrameGNWith] using hBase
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
    simp [st1, paintFrameGWith, hDirty]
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
    simp only [paintFrameG, paintFrameGWith, hEv1, Bool.or_false, hT2Eq, hPt1]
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


mutual
/-- Predicate asserting a `GTree` contains no `coreText` leaves (pure visibility-only hierarchy,
    used for the MV≤4 `layoutGLegacyPoisoned` 1-frame quiescence law). -/
def NoCoreText : GTree → Prop
  | .node _ (.coreText _) _ _ _ _ _ _ _ _ _ => False
  | .node _ _ _ _ _ _ _ _ _ _ kids => NoCoreTextList kids

def NoCoreTextList : List GTree → Prop
  | [] => True
  | t :: ts => NoCoreText t ∧ NoCoreTextList ts
end

private theorem noCoreText_markLegacyPoisoned (s r : EffectiveVis) (t : GTree) (h : NoCoreText t) :
    NoCoreText (t.markLegacyPoisoned s r) := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ kids => cases k <;> exact h

private theorem noCoreText_markGoneSkipped (t : GTree) (h : NoCoreText t) :
    NoCoreText t.markGoneSkipped := by
  cases t with
  | node _ k _ _ _ _ _ _ _ _ kids => cases k <;> exact h

private theorem gVisSynced_markLegacyPoisoned_sameBase (vσ : VStore) (s r : EffectiveVis) (t : GTree)
    (hSame : s.base = t.scheduled.base) (h : GVisSynced vσ t) :
    GVisSynced vσ (t.markLegacyPoisoned s r) := by
  cases t with
  | node _ _ _ _ sched _ _ _ _ _ kids =>
    exact ⟨fun vid hvv => hSame.trans (h.1 vid hvv), h.2⟩

mutual
private theorem evalVis_synced_no_inv (invPol : InvPolicy) (vσ : VStore) (anc : Bool) (t : GTree)
    (hVis : GVisSynced vσ t) :
    (evalVis invPol vσ anc t).2 = false ∧ GVisSynced vσ (evalVis invPol vσ anc t).1 ∧
      (NoCoreText t → NoCoreText (evalVis invPol vσ anc t).1) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    unfold evalVis evalVisWith
    cases vv with
    | none =>
      have hK := evalVisList_synced_no_inv invPol vσ
        (anc || (GTree.node i k none fl sched res lay mv sv dv kids).isStablyGone) kids hVis.2
      refine ⟨by simp [hK.1], ⟨fun _ h => by cases h; done, hK.2.1⟩, fun hNc => ?_⟩
      cases k with
      | coreText _ => exact hNc
      | _ => exact hK.2.2 hNc
    | some vid =>
      have hBase : sched.base = vσ vid := hVis.1 vid rfl
      have hNe : (vσ vid != sched.base) = false := by simp [hBase]
      have hK := evalVisList_synced_no_inv invPol vσ
        (anc || (GTree.node i k (some vid) fl ⟨vσ vid, none⟩ res lay mv sv dv kids).isStablyGone)
        kids hVis.2
      refine ⟨by simp [setVisFixed, hNe, hK.1],
        ⟨fun _ h => (by cases h; rfl), hK.2.1⟩, fun hNc => ?_⟩
      cases k with
      | coreText _ => exact hNc
      | _ => exact hK.2.2 hNc

private theorem evalVisList_synced_no_inv (invPol : InvPolicy) (vσ : VStore) (anc : Bool)
    (ts : List GTree) (hVis : GVisSyncedList vσ ts) :
    (evalVisList invPol vσ anc ts).2 = false ∧ GVisSyncedList vσ (evalVisList invPol vσ anc ts).1 ∧
      (NoCoreTextList ts → NoCoreTextList (evalVisList invPol vσ anc ts).1) := by
  cases ts with
  | nil => exact ⟨rfl, trivial, fun _ => trivial⟩
  | cons c cs =>
    unfold evalVisList evalVisWithList
    have hc := evalVis_synced_no_inv invPol vσ anc c hVis.1
    have hcs := evalVisList_synced_no_inv invPol vσ anc cs hVis.2
    exact ⟨by simp [hc.1, hcs.1], ⟨hc.2.1, hcs.2.1⟩, fun hNc => ⟨hc.2.2 hNc.1, hcs.2.2 hNc.2⟩⟩
end

mutual
private theorem evalVis_preserves_noCoreText (invPol : InvPolicy) (vσ : VStore) (anc : Bool)
    (t : GTree) (hNc : NoCoreText t) :
    NoCoreText (evalVis invPol vσ anc t).1 := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    unfold evalVis evalVisWith
    cases k with
    | coreText _ => exact hNc
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      exact evalVisList_preserves_noCoreText invPol vσ _ kids hNc

private theorem evalVisList_preserves_noCoreText (invPol : InvPolicy) (vσ : VStore) (anc : Bool)
    (ts : List GTree) (hNc : NoCoreTextList ts) :
    NoCoreTextList (evalVisList invPol vσ anc ts).1 := by
  cases ts with
  | nil => trivial
  | cons c cs =>
    unfold evalVisList evalVisWithList
    exact ⟨evalVis_preserves_noCoreText invPol vσ anc c hNc.1,
           evalVisList_preserves_noCoreText invPol vσ anc cs hNc.2⟩
end

mutual
private theorem layoutGLegacyPoisoned_preserves (vσ : VStore) (valσ : ValStore) (t : GTree)
    (hVis : GVisSynced vσ t) (hNc : NoCoreText t) :
    GVisSynced vσ (layoutGLegacyPoisoned valσ t) ∧ NoCoreText (layoutGLegacyPoisoned valσ t) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    unfold layoutGLegacyPoisoned
    by_cases hG : sched.base.isGone = true
    · simp only [hG, ↓reduceIte]; cases k <;> exact ⟨hVis, hNc⟩
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      cases k with
      | coreText _ => exact False.elim hNc
      | box _ | column _ =>
        have hK := layoutGLegacyPoisonedList_preserves vσ valσ kids hVis.2 hNc
        exact ⟨⟨hVis.1, hK.1⟩, hK.2⟩
      | collapsibleRow lim =>
        have hK := layoutGCollapsibleKidsPoisoned_preserves vσ valσ lim 0 false kids hVis.2 hNc
        by_cases hZ : (layoutGCollapsibleKidsPoisoned valσ lim 0 false kids).2 == 0
        · simp only [hZ, ↓reduceIte]; exact ⟨⟨hVis.1, hK.1⟩, hK.2⟩
        · simp only [hZ, Bool.false_eq_true, ↓reduceIte]; exact ⟨⟨hVis.1, hK.1⟩, hK.2⟩
      | fitBox lim =>
        have hK := layoutGFitBoxKidsPoisoned_preserves vσ valσ lim false kids hVis.2 hNc
        by_cases hF : !(layoutGFitBoxKidsPoisoned valσ lim false kids).2
        · simp only [hF, ↓reduceIte]; exact ⟨⟨hVis.1, hK.1⟩, hK.2⟩
        · simp only [hF, Bool.false_eq_true, ↓reduceIte]; exact ⟨⟨hVis.1, hK.1⟩, hK.2⟩

private theorem layoutGLegacyPoisonedList_preserves (vσ : VStore) (valσ : ValStore)
    (ts : List GTree) (hVis : GVisSyncedList vσ ts) (hNc : NoCoreTextList ts) :
    GVisSyncedList vσ (layoutGLegacyPoisonedList valσ ts) ∧
      NoCoreTextList (layoutGLegacyPoisonedList valσ ts) := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons c cs =>
    unfold layoutGLegacyPoisonedList
    have hc := layoutGLegacyPoisoned_preserves vσ valσ c hVis.1 hNc.1
    have hcs := layoutGLegacyPoisonedList_preserves vσ valσ cs hVis.2 hNc.2
    exact ⟨⟨hc.1, hcs.1⟩, ⟨hc.2, hcs.2⟩⟩

private theorem layoutGCollapsibleKidsPoisoned_preserves (vσ : VStore) (valσ : ValStore)
    (lim used : Nat) (ov : Bool) (ts : List GTree)
    (hVis : GVisSyncedList vσ ts) (hNc : NoCoreTextList ts) :
    GVisSyncedList vσ (layoutGCollapsibleKidsPoisoned valσ lim used ov ts).1 ∧
      NoCoreTextList (layoutGCollapsibleKidsPoisoned valσ lim used ov ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons c cs =>
    unfold layoutGCollapsibleKidsPoisoned
    by_cases hG : c.scheduled.base.isGone = true
    · simp only [hG, ↓reduceIte]
      have hB : c.scheduled.base = .gone := by cases hb : c.scheduled.base <;> simp_all [Visibility.isGone]
      have hcs := layoutGCollapsibleKidsPoisoned_preserves vσ valσ lim used ov cs hVis.2 hNc.2
      exact ⟨⟨gVisSynced_markLegacyPoisoned_sameBase vσ ⟨.gone, some .gone⟩ _ c hB.symm hVis.1, hcs.1⟩,
             ⟨noCoreText_markLegacyPoisoned _ _ c hNc.1, hcs.2⟩⟩
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      by_cases hFit : (!ov && decide (used + c.mainSize valσ ≤ lim)) = true
      · simp only [hFit, ↓reduceIte]
        have hc := layoutGLegacyPoisoned_preserves vσ valσ c hVis.1 hNc.1
        have hcs := layoutGCollapsibleKidsPoisoned_preserves vσ valσ lim (used + c.mainSize valσ) false cs hVis.2 hNc.2
        exact ⟨⟨hc.1, hcs.1⟩, ⟨hc.2, hcs.2⟩⟩
      · simp only [hFit, Bool.false_eq_true, ↓reduceIte]
        have hcs := layoutGCollapsibleKidsPoisoned_preserves vσ valσ lim used true cs hVis.2 hNc.2
        exact ⟨⟨gVisSynced_markLegacyPoisoned_sameBase vσ ⟨c.scheduled.base, some .gone⟩ _ c rfl hVis.1, hcs.1⟩,
               ⟨noCoreText_markLegacyPoisoned _ _ c hNc.1, hcs.2⟩⟩

private theorem layoutGFitBoxKidsPoisoned_preserves (vσ : VStore) (valσ : ValStore)
    (lim : Nat) (found : Bool) (ts : List GTree)
    (hVis : GVisSyncedList vσ ts) (hNc : NoCoreTextList ts) :
    GVisSyncedList vσ (layoutGFitBoxKidsPoisoned valσ lim found ts).1 ∧
      NoCoreTextList (layoutGFitBoxKidsPoisoned valσ lim found ts).1 := by
  cases ts with
  | nil => exact ⟨trivial, trivial⟩
  | cons c cs =>
    unfold layoutGFitBoxKidsPoisoned
    by_cases hG : c.scheduled.base.isGone = true
    · simp only [hG, ↓reduceIte]
      have hcs := layoutGFitBoxKidsPoisoned_preserves vσ valσ lim found cs hVis.2 hNc.2
      exact ⟨⟨gVisSynced_markGoneSkipped vσ c hVis.1, hcs.1⟩,
             ⟨noCoreText_markGoneSkipped c hNc.1, hcs.2⟩⟩
    · simp only [hG, Bool.false_eq_true, ↓reduceIte]
      by_cases hFit : (!found && decide (c.mainSize valσ ≤ lim)) = true
      · simp only [hFit, ↓reduceIte]
        have hc := layoutGLegacyPoisoned_preserves vσ valσ c hVis.1 hNc.1
        have hcs := layoutGFitBoxKidsPoisoned_preserves vσ valσ lim true cs hVis.2 hNc.2
        exact ⟨⟨hc.1, hcs.1⟩, ⟨hc.2, hcs.2⟩⟩
      · simp only [hFit, Bool.false_eq_true, ↓reduceIte]
        have hcs := layoutGFitBoxKidsPoisoned_preserves vσ valσ lim found cs hVis.2 hNc.2
        exact ⟨⟨gVisSynced_markLegacyPoisoned_sameBase vσ ⟨c.scheduled.base, some .gone⟩ _ c rfl hVis.1, hcs.1⟩,
               ⟨noCoreText_markLegacyPoisoned _ _ c hNc.1, hcs.2⟩⟩
end

mutual
private theorem paintPassG_noCoreText_noop (sw : StoreWriteFn) (invPol : InvPolicy)
    (valσ : ValStore) (anc asChild : Bool) (t : GTree) (hNc : NoCoreText t) :
    paintPassG sw invPol valσ anc asChild t = (t, false) := by
  cases t with
  | node i k vv fl sched res lay mv sv dv kids =>
    cases k with
    | coreText _ => exact False.elim hNc
    | box _ | column _ | collapsibleRow _ | fitBox _ =>
      unfold paintPassG
      by_cases hG : res.effective.isGone = true
      · simp [hG]
      · simp only [hG, Bool.false_eq_true, ↓reduceIte]
        have hK := paintChildrenG_noCoreText_noop sw invPol valσ anc kids hNc
        simp [hK]

private theorem paintChildrenG_noCoreText_noop (sw : StoreWriteFn) (invPol : InvPolicy)
    (valσ : ValStore) (anc : Bool) (ts : List GTree) (hNc : NoCoreTextList ts) :
    paintChildrenG sw invPol valσ anc ts = (ts, false) := by
  cases ts with
  | nil => rfl
  | cons c cs =>
    unfold paintChildrenG
    have hc := paintPassG_noCoreText_noop sw invPol valσ anc true c hNc.1
    have hcs := paintChildrenG_noCoreText_noop sw invPol valσ anc cs hNc.2
    simp [hc, hcs]
end

/-- **Universal MV≤4 Legacy-Poisoned 1-Frame Visibility Quiescence Law (b/596730091):**
    Even when legacy MV≤4 `layoutGLegacyPoisoned` poisons `mScheduledVisibility` with
    `OVERRIDE_GONE` bits, `setVisFixed` compares only `scheduled.base`, guaranteeing 1-frame
    quiescence (`repaintNext = false`, zero extra relayouts) for every `n : Nat`. -/
theorem paintFrameG_mv4_poisoned_quiescent (sw : StoreWriteFn) (invPol : InvPolicy)
    (vσ : VStore) (valσ : ValStore) (st : GFrameState) (hNc : NoCoreText st.tree) :
    let st1 := paintFrameGWith setVisFixed layoutGLegacyPoisoned sw invPol vσ valσ st
    ∀ n : Nat,
      let stN := paintFrameGNWith setVisFixed layoutGLegacyPoisoned sw invPol vσ valσ (n + 1) st1
      stN.repaintNext = false ∧ stN.relayoutCount = st1.relayoutCount := by
  intro st1
  have h1 : GVisSynced vσ st1.tree ∧ NoCoreText st1.tree ∧
      st1.rootNeedsMeasure = false ∧ st1.needsRepaintFlag = false := by
    have hEv := evalVis_establishes invPol vσ false st.tree
    have hEvNc := evalVis_preserves_noCoreText invPol vσ false st.tree hNc
    have hT2 : GVisSynced vσ (if st.rootNeedsMeasure || (evalVis invPol vσ false st.tree).2
        then layoutGLegacyPoisoned valσ (evalVis invPol vσ false st.tree).1
        else (evalVis invPol vσ false st.tree).1) ∧
        NoCoreText (if st.rootNeedsMeasure || (evalVis invPol vσ false st.tree).2
        then layoutGLegacyPoisoned valσ (evalVis invPol vσ false st.tree).1
        else (evalVis invPol vσ false st.tree).1) := by
      split
      · exact layoutGLegacyPoisoned_preserves vσ valσ _ hEv.1 hEvNc
      · exact ⟨hEv.1, hEvNc⟩
    have hPt := paintPassG_noCoreText_noop sw invPol valσ false false _ hT2.2
    dsimp only [st1, paintFrameGWith]
    rw [hPt]
    exact ⟨hT2.1, hT2.2, rfl, rfl⟩
  have hInvLoop : ∀ k s, GVisSynced vσ s.tree → NoCoreText s.tree →
      s.rootNeedsMeasure = false → s.needsRepaintFlag = false →
      let r := paintFrameGNWith setVisFixed layoutGLegacyPoisoned sw invPol vσ valσ (k + 1) s
      r.repaintNext = false ∧ r.relayoutCount = s.relayoutCount := by
    intro k
    induction k with
    | zero =>
      intro s hV hN hNm hNf
      have hEv := evalVis_synced_no_inv invPol vσ false s.tree hV
      have hNc1 := hEv.2.2 hN
      have hPt := paintPassG_noCoreText_noop sw invPol valσ false false _ hNc1
      dsimp only [paintFrameGNWith, paintFrameGWith]
      rw [hNm, hNf]
      change (let t1 := (evalVis invPol vσ false s.tree).1
              let invVis := (evalVis invPol vσ false s.tree).2
              let nm1 := false || invVis
              let flag1 := false || invVis
              let t2 := if nm1 then layoutGLegacyPoisoned valσ t1 else t1
              let rc2 := if nm1 then s.relayoutCount + 1 else s.relayoutCount
              let (t3, invPaint) := paintPassG sw invPol valσ false false t2
              ({ tree := t3, rootNeedsMeasure := invPaint, needsRepaintFlag := invPaint,
                 repaintNext := flag1 || invPaint, relayoutCount := rc2 } : GFrameState)).repaintNext = false ∧ _
      simp [hEv.1, hPt]
    | succ j ih =>
      intro s hV hN hNm hNf
      have hEv := evalVis_synced_no_inv invPol vσ false s.tree hV
      have hNc1 := hEv.2.2 hN
      have hPt := paintPassG_noCoreText_noop sw invPol valσ false false _ hNc1
      let s1 := paintFrameGWith setVisFixed layoutGLegacyPoisoned sw invPol vσ valσ s
      have hS1 : s1 = { tree := (evalVis invPol vσ false s.tree).1
                        rootNeedsMeasure := false
                        needsRepaintFlag := false
                        repaintNext := false
                        relayoutCount := s.relayoutCount } := by
        cases s with
        | mk tree nm nf rn rc =>
          simp only at hNm hNf hEv hNc1 hPt ⊢
          subst hNm; subst hNf
          dsimp only [s1, paintFrameGWith]
          change ({ tree := (paintPassG sw invPol valσ false false
                      (if false || (evalVis invPol vσ false tree).2
                       then layoutGLegacyPoisoned valσ (evalVis invPol vσ false tree).1
                       else (evalVis invPol vσ false tree).1)).1
                    rootNeedsMeasure := (paintPassG sw invPol valσ false false _).2
                    needsRepaintFlag := (paintPassG sw invPol valσ false false _).2
                    repaintNext := (false || (evalVis invPol vσ false tree).2) || (paintPassG sw invPol valσ false false _).2
                    relayoutCount := if false || (evalVis invPol vσ false tree).2 then rc + 1 else rc } : GFrameState) = _
          simp [hEv.1, hPt]
      have hNext := ih s1 (by rw [hS1]; exact hEv.2.1) (by rw [hS1]; exact hNc1)
        (by rw [hS1]) (by rw [hS1])
      simpa [paintFrameGNWith, s1, hS1] using hNext
  intro n
  exact hInvLoop n st1 h1.1 h1.2.1 h1.2.2.1 h1.2.2.2

/-- **Unified Infinite-Loop Lifting Lemma** (covers both pre-layout `setVisBuggy` loops and
    post-paint `invBuggy`/`storeWriteBuggy` loops): any 1-frame self-reproducing relayout cycle
    repeats forever (`repaintNext = true`, `relayoutCount = rc + n` for all `n : Nat`). -/
theorem paintFrameGNWith_infinite_loop (sv : SetVisFn) (lay : ValStore → GTree → GTree)
    (sw : StoreWriteFn) (invPol : InvPolicy) (vσ : VStore) (valσ : ValStore)
    (t : GTree) (nm nf : Bool)
    (hStep : ∀ rc, paintFrameGWith sv lay sw invPol vσ valσ ⟨t, nm, nf, true, rc⟩ =
      ⟨t, nm, nf, true, rc + 1⟩)
    (n rc : Nat) :
    paintFrameGNWith sv lay sw invPol vσ valσ n ⟨t, nm, nf, true, rc⟩ =
      ⟨t, nm, nf, true, rc + n⟩ := by
  induction n generalizing rc with
  | zero => rfl
  | succ k ih =>
    simp only [paintFrameGNWith, hStep rc]
    rw [ih (rc + 1)]
    congr 1
    omega

end GTree

end RemoteLayout.IdealSpec
