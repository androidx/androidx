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
  Dual-box Layout-vs-Render Animation Specification (`LayoutSnapshot`, `EasingFn`,
  `bounceEasing`, `overshootEasing`, `Track`, `PresenceTrack`, `VisSequence`,
  `IdealComponent`, `StateLayoutDriver`, and `IdealTree` with generic `map`/`Forall`).
-/
import RemoteLayout.Containers

namespace RemoteLayout.IdealSpec

open RemoteLayout

/-! ## Layout Snapshot & Easing Curves -/

/-- Pure layout snapshot owned exclusively by Measure/Layout (never overwritten by animation).
    `GONE` has `box? = none`. -/
structure LayoutSnapshot where
  box? : Option Rect
  vis : Visibility
deriving Repr, DecidableEq, Inhabited

/-- Abstract easing curve interface: universal theorems hold for EVERY curve with `e 0 = 0 ∧ e 1 = 1`. -/
structure EasingFn where
  eval : Rat → Rat
  atZero : eval 0 = 0
  atOne : eval 1 = 1

def linearEasing : EasingFn :=
  { eval := fun x => x, atZero := rfl, atOne := rfl }

/-- Exact rational translation of `BounceCurve.get(x)` (`BounceCurve.java:31-49`).
    `N1 = 7.5625 = 121/16`, `D1 = 2.75 = 11/4`. -/
def bounceEval (x : Rat) : Rat :=
  let n1 : Rat := 121 / 16
  let d1 : Rat := 11 / 4
  if x < 0 then 0
  else if x < 1 / d1 then
    (1 / (1 + 1 / d1)) * (n1 * x * x + x)
  else if x < 2 / d1 then
    let t := x - (3 / 2) / d1
    n1 * t * t + 3 / 4
  else if x < (5 / 2) / d1 then
    let t := x - (9 / 4) / d1
    n1 * t * t + 15 / 16
  else if x ≤ 1 then
    let t := x - (21 / 8) / d1
    n1 * t * t + 63 / 64
  else 1

theorem bounceEval_zero : bounceEval 0 = 0 := by
  unfold bounceEval; grind

theorem bounceEval_one : bounceEval 1 = 1 := by
  unfold bounceEval; grind

theorem bounceEval_continuous_knot1 :
    let n1 : Rat := 121 / 16
    let d1 : Rat := 11 / 4
    let k := 1 / d1
    (1 / (1 + 1 / d1)) * (n1 * k * k + k) = bounceEval k := by
  unfold bounceEval; grind

theorem bounceEval_continuous_knot2 :
    let n1 : Rat := 121 / 16
    let d1 : Rat := 11 / 4
    let k := 2 / d1
    let t := k - (3 / 2) / d1
    n1 * t * t + 3 / 4 = bounceEval k := by
  unfold bounceEval; grind

theorem bounceEval_continuous_knot3 :
    let n1 : Rat := 121 / 16
    let d1 : Rat := 11 / 4
    let k := (5 / 2) / d1
    let t := k - (9 / 4) / d1
    n1 * t * t + 15 / 16 = bounceEval k := by
  unfold bounceEval; grind

def bounceEasing : EasingFn :=
  { eval := bounceEval, atZero := bounceEval_zero, atOne := bounceEval_one }

/-- Exact rational model of Java `CubicEasing.CUBIC_OVERSHOOT` (`cubic(0.34, 1.56, 0.64, 1.0)`),
    matching `CubicEasing.get(double x)`: 6 halving steps to `range = 1/128 ≤ 0.01`, followed by
    linear interpolation between `(t - range)` and `(t + range)`. -/
def overshootEval (x : Rat) : Rat :=
  if x ≤ 0 then 0
  else if 1 ≤ x then 1
  else
    let mx1 : Rat := 17 / 50
    let my1 : Rat := 39 / 25
    let mx2 : Rat := 16 / 25
    let my2 : Rat := 1
    let getX (t : Rat) : Rat :=
      let t1 := 1 - t
      mx1 * (3 * t1 * t1 * t) + mx2 * (3 * t1 * t * t) + t * t * t
    let getY (t : Rat) : Rat :=
      let t1 := 1 - t
      my1 * (3 * t1 * t1 * t) + my2 * (3 * t1 * t * t) + t * t * t
    let rec bsearch (steps : Nat) (t range : Rat) : Rat × Rat :=
      match steps with
      | 0 => (t, range)
      | n + 1 =>
        let r' := range / 2
        let t' := if getX t < x then t + r' else t - r'
        bsearch n t' r'
    let (t, range) := bsearch 6 (1 / 2) (1 / 2)
    let x1 := getX (t - range)
    let x2 := getX (t + range)
    let y1 := getY (t - range)
    let y2 := getY (t + range)
    (y2 - y1) * (x - x1) / (x2 - x1) + y1

def overshootEasing : EasingFn :=
  { eval := overshootEval,
    atZero := by unfold overshootEval; decide,
    atOne := by unfold overshootEval; decide }

/-! ## Pure Stateless Geometry `Track` -/

/-- Pure stateless 5-field interpolation track. -/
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

def Track.retarget {α : Type} (lerp : α → α → Rat → α) (t : Track α)
    (newTarget : α) (now : Rat) : Track α :=
  { t with start := t.eval lerp now, target := newTarget, startTime := now }

def rectLerp (a b : Rect) (p : Rat) : Rect :=
  ⟨ratLerp a.x b.x p, ratLerp a.y b.y p, ratLerp a.w b.w p, ratLerp a.h b.h p⟩

theorem rectLerp_zero (a b : Rect) : rectLerp a b 0 = a := by
  cases a; cases b; unfold rectLerp; simp [ratLerp_zero]

theorem rectLerp_one (a b : Rect) : rectLerp a b 1 = b := by
  cases a; cases b; unfold rectLerp; simp [ratLerp_one]

/-- Helper: at `now = t.startTime` with positive duration, `Track.eval` equals `t.start`. -/
theorem track_eval_at_start {α : Type} (lerp : α → α → Rat → α)
    (hZero : ∀ a b, lerp a b 0 = a) (t : Track α) (hDur : 0 < t.duration) :
    t.eval lerp t.startTime = t.start := by
  unfold Track.eval Track.progress
  have hd : max 0 t.duration = t.duration := by grind
  have hnotle : ¬ (t.duration ≤ 0) := by grind
  have h0 : t.startTime - t.startTime = 0 := by grind
  simp [hd, hnotle, h0, hZero]

/-- **Universal Track $C^0$ Continuity** for ANY positive duration and ANY easing curve. -/
theorem ideal_track_c0_continuous {α : Type} (lerp : α → α → Rat → α)
    (hZero : ∀ a b, lerp a b 0 = a) (t : Track α) (newTarget : α) (now : Rat)
    (hDur : 0 < t.duration) :
    (t.retarget lerp newTarget now).eval lerp now = t.eval lerp now := by
  exact track_eval_at_start lerp hZero (t.retarget lerp newTarget now) hDur

/-- **Universal Track Elapsed-Time Completion**: overshoot curves never finish prematurely. -/
theorem ideal_track_not_premature {α : Type} (t : Track α) (now : Rat)
    (hlt : now - t.startTime < t.duration) :
    t.isDone now = false := by
  unfold Track.isDone
  have h : ¬ (max 0 t.duration ≤ now - t.startTime) := by grind
  simp [h]

/-- **Universal Track Exact Snap at Completion**: once `now - startTime ≥ max 0 duration`,
    `t.isDone = true` and `t.eval = t.target`. -/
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

/-! ## Visibility Sequencing & Orthogonal `PresenceTrack` -/

/-- Visibility animation sequencing mode relative to layout motion (`AnimationSpec.java`). -/
inductive VisSequence where
  | concurrent
  | before
  | after
deriving Repr, DecidableEq, Inhabited

/-- Pure orthogonal visibility/opacity track with explicit `(startAlpha, targetAlpha, frozenDelay)`. -/
inductive PresenceTrack where
  | steady (vis : Visibility)
  | fading (startAlpha targetAlpha startTime delay duration : Rat) (easing : EasingFn)

def visTargetAlpha : Visibility → Rat
  | .visible => 1
  | .invisible | .gone => 0

/-- Whether a `PresenceTrack` is currently inside its positive frozen delay window
    (`0 < max 0 delay ∧ now - sT < max 0 delay`). -/
def PresenceTrack.inFrozenDelay (pt : PresenceTrack) (now : Rat) : Bool :=
  match pt with
  | .steady _ => false
  | .fading _ _ sT delay _ _ =>
    let d := max 0 delay
    decide (0 < d ∧ now - sT < d)

/-- Opacity in `[0, 1]` at timestamp `now`.
    Uses `0 < d ∧ el < d` consistently with `inFrozenDelay`/`progress`/`isDone`, so zero-duration
    tracks (`dur = 0`) snap cleanly to `clamp 0 1 tA` at `now = sT + d`! -/
def PresenceTrack.alpha (pt : PresenceTrack) (now : Rat) : Rat :=
  match pt with
  | .steady v => visTargetAlpha v
  | .fading sA tA sT delay dur eas =>
    let d := max 0 delay
    let el := now - sT
    if 0 < d ∧ el < d then clamp 0 1 sA
    else
      let tr : Track Rat := ⟨sA, tA, sT + d, dur, eas⟩
      clamp 0 1 (tr.eval ratLerp now)

/-- Raw eased `[0, 1]` progress of a `PresenceTrack` (`0` during frozen delay, `1` when steady/done). -/
def PresenceTrack.progress (pt : PresenceTrack) (now : Rat) : Rat :=
  match pt with
  | .steady _ => 1
  | .fading sA tA sT delay dur eas =>
    let d := max 0 delay
    if 0 < d ∧ now - sT < d then 0
    else (Track.mk sA tA (sT + d) dur eas).progress now

/-- Whether a `PresenceTrack` has completed by elapsed time (`max 0 delay + max 0 dur ≤ now - sT`). -/
def PresenceTrack.isDone (pt : PresenceTrack) (now : Rat) : Bool :=
  match pt with
  | .steady _ => true
  | .fading _ _ sT delay dur _ =>
    decide (max 0 delay + max 0 dur ≤ now - sT)

def PresenceTrack.retarget (pt : PresenceTrack) (newVis : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat) : PresenceTrack :=
  let curA := pt.alpha now
  let tgtA := visTargetAlpha newVis
  if curA == tgtA then .steady newVis
  else .fading curA tgtA now (max 0 delay) (max 0 duration) eas

theorem ideal_presence_alpha_in_unit_interval (pt : PresenceTrack) (now : Rat) :
    0 ≤ pt.alpha now ∧ pt.alpha now ≤ 1 := by
  cases pt with
  | steady v => cases v <;> simp [PresenceTrack.alpha, visTargetAlpha] <;> decide
  | fading sA tA sT delay dur eas =>
    unfold PresenceTrack.alpha
    dsimp only
    split <;> exact ⟨clamp_ge_lo (by decide), clamp_le_hi 0 1 _⟩

/-- **Universal $C^0$ Opacity Continuity on Mid-Flight Visibility Reversal** (for any positive
    delay or duration): interrupting a fade at ANY alpha preserves exact `alpha` at `now`. -/
theorem ideal_presence_retarget_c0_continuous (pt : PresenceTrack) (newVis : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat)
    (hPos : 0 < delay ∨ 0 < duration) :
    (pt.retarget newVis delay duration eas now).alpha now = pt.alpha now := by
  have hunit := ideal_presence_alpha_in_unit_interval pt now
  by_cases heq : (pt.alpha now == visTargetAlpha newVis) = true
  · have hret : pt.retarget newVis delay duration eas now = .steady newVis := by
      unfold PresenceTrack.retarget; simp [heq]
    rw [hret]
    unfold PresenceTrack.alpha
    exact (beq_iff_eq.mp heq).symm
  · have hret : pt.retarget newVis delay duration eas now =
        .fading (pt.alpha now) (visTargetAlpha newVis) now (max 0 delay) (max 0 duration) eas := by
      unfold PresenceTrack.retarget; simp [heq]
    rw [hret]
    generalize pt.alpha now = x at hunit ⊢
    unfold PresenceTrack.alpha
    dsimp only
    have hClampX : clamp 0 1 x = x := clamp_of_bounds hunit.1 hunit.2
    rcases hPos with hDel | hDur
    · have hCond : 0 < max 0 (max 0 delay) ∧ now - now < max 0 (max 0 delay) := by grind
      split
      · exact hClampX
      · contradiction
    · split
      · exact hClampX
      · rename_i hCond
        have hd0 : max 0 (max 0 delay) = 0 := by grind
        have hAdd0 : now + 0 = now := by grind
        rw [hd0, hAdd0]
        rw [track_eval_at_start ratLerp ratLerp_zero
          ⟨x, visTargetAlpha newVis, now, max 0 duration, eas⟩ (by grind)]
        exact hClampX

/-- **Universal Hidden-to-Hidden Silence**: transitioning any zero-alpha `PresenceTrack` to
    any hidden visibility (`INVISIBLE` or `GONE`) immediately returns `.steady newVis` with `alpha = 0`. -/
theorem ideal_presence_hidden_to_hidden_silent (pt : PresenceTrack) (v2 : Visibility)
    (delay duration : Rat) (eas : EasingFn) (now : Rat)
    (hZero : pt.alpha now = 0) (h2 : v2 ≠ .visible) :
    let pt' := pt.retarget v2 delay duration eas now
    pt'.alpha now = 0 ∧ pt' = .steady v2 := by
  have ha2 : visTargetAlpha v2 = 0 := by cases v2 <;> simp [visTargetAlpha] at h2 ⊢
  dsimp only
  unfold PresenceTrack.retarget
  rw [hZero, ha2]
  simp [PresenceTrack.alpha, ha2]

/-- **Universal Frozen-Delay Law (`AFTER` Sequencing)**:
    during any positive frozen delay (`0 < delay ∧ now - sT < delay`), `inFrozenDelay = true`,
    `progress = 0`, and `alpha` stays clamped at `startAlpha`. -/
theorem ideal_presence_frozen_delay_holds_start
    (sA tA sT delay dur now : Rat) (eas : EasingFn)
    (hDelay : 0 < delay) (hBefore : now - sT < delay) :
    let pt := PresenceTrack.fading sA tA sT delay dur eas
    pt.inFrozenDelay now = true ∧ pt.progress now = 0 ∧ pt.alpha now = clamp 0 1 sA := by
  dsimp only
  have hm : max 0 delay = delay := by grind
  refine ⟨?_, ?_, ?_⟩
  · unfold PresenceTrack.inFrozenDelay; simp [hm, hDelay, hBefore]
  · unfold PresenceTrack.progress; simp [hm, hDelay, hBefore]
  · unfold PresenceTrack.alpha; simp [hm, hDelay, hBefore]

/-- **Universal Linear-Easing Midpoint Law**:
    at `tMid = sT + delay + dur / 2` (for `0 ≤ delay`, `0 < dur`), `inFrozenDelay = false`,
    `progress = 1 / 2`, and `alpha = clamp 0 1 ((sA + tA) / 2)`. -/
theorem ideal_presence_linear_midpoint
    (sA tA sT delay dur : Rat)
    (hDelay : 0 ≤ delay) (hDur : 0 < dur) :
    let pt := PresenceTrack.fading sA tA sT delay dur linearEasing
    let tMid := sT + delay + dur / 2
    pt.inFrozenDelay tMid = false ∧
    pt.progress tMid = 1 / 2 ∧
    pt.alpha tMid = clamp 0 1 ((sA + tA) / 2) := by
  dsimp only
  have hmd : max 0 delay = delay := by grind
  have hmdur : max 0 dur = dur := by grind
  have hNotLt : ¬ (sT + delay + dur / 2 - sT < delay) := by grind
  have hNotLe0 : ¬ (sT + delay + dur / 2 - (sT + delay) ≤ 0) := by grind
  have hNotLeDur : ¬ (dur ≤ 0) := by grind
  have hNotDone : ¬ (dur ≤ sT + delay + dur / 2 - (sT + delay)) := by grind
  have hDiv : (sT + delay + dur / 2 - (sT + delay)) / dur = 1 / 2 := by
    have hne : dur ≠ 0 := by grind
    have hnum : sT + delay + dur / 2 - (sT + delay) = dur / 2 := by grind
    rw [hnum]; grind
  refine ⟨?_, ?_, ?_⟩
  · unfold PresenceTrack.inFrozenDelay; simp [hmd, hNotLt]
  · unfold PresenceTrack.progress Track.progress linearEasing
    simp [hmd, hmdur, hNotLt, hNotLe0, hNotLeDur, hNotDone, hDiv]
  · unfold PresenceTrack.alpha Track.eval Track.progress linearEasing ratLerp
    simp only [hmd, hmdur, hNotLt, and_false, ↓reduceIte, hNotLe0, hNotLeDur, hNotDone, hDiv]
    have hAvg : sA * (1 - 1 / 2) + tA * (1 / 2) = (sA + tA) / 2 := by grind
    rw [hAvg]

/-- **Universal Presence Completion Snap Law (INCLUDING `dur = 0`!)**:
    for ANY `0 ≤ delay`, `0 ≤ dur`, and ANY `now ≥ sT + delay + dur`, `isDone = true`,
    `inFrozenDelay = false`, `progress = 1`, and `alpha = clamp 0 1 tA`. -/
theorem ideal_presence_done_at_end
    (sA tA sT delay dur now : Rat) (eas : EasingFn)
    (hDelay : 0 ≤ delay) (hDur : 0 ≤ dur) (hNow : sT + delay + dur ≤ now) :
    let pt := PresenceTrack.fading sA tA sT delay dur eas
    pt.isDone now = true ∧ pt.inFrozenDelay now = false ∧
    pt.progress now = 1 ∧ pt.alpha now = clamp 0 1 tA := by
  dsimp only
  have hmd : max 0 delay = delay := by grind
  have hmdur : max 0 dur = dur := by grind
  have hDone : delay + dur ≤ now - sT := by grind
  have hNotLt : ¬ (now - sT < delay) := by grind
  have hTrDone : max 0 dur ≤ now - (sT + delay) := by grind
  have hTr := ideal_track_snaps_to_target ratLerp ratLerp_one ⟨sA, tA, sT + delay, dur, eas⟩ now hTrDone
  have hTrProg : (Track.mk sA tA (sT + delay) dur eas).progress now = 1 := by
    unfold Track.progress
    by_cases hd : max 0 dur ≤ 0
    · have hnn : ¬ (now - (sT + delay) < 0) := by grind
      simp [hd, hnn]
    · have hpos : ¬ (now - (sT + delay) ≤ 0) := by grind
      simp [hd, hpos, hTrDone]
  refine ⟨by unfold PresenceTrack.isDone; simp [hmd, hmdur, hDone],
          by unfold PresenceTrack.inFrozenDelay; simp [hmd, hNotLt],
          by unfold PresenceTrack.progress; simp [hmd, hNotLt, hTrProg], ?_⟩
  unfold PresenceTrack.alpha
  simp only [hmd, hNotLt, and_false, ↓reduceIte]
  rw [hTr.2]

/-! ## Dual-Box `IdealComponent` & `StateLayoutDriver` -/

/-- Component state with dual-box Layout-vs-Presented separation. -/
structure IdealComponent where
  layout : LayoutSnapshot
  geomAnim : Option (Track Rect) := none
  presence : PresenceTrack := .steady .visible
  exitBox? : Option Rect := none
  firstLayout : Bool := false

def IdealComponent.uninitialized : IdealComponent :=
  { layout := ⟨some ⟨0, 0, 0, 0⟩, .visible⟩,
    geomAnim := none,
    presence := .steady .visible,
    exitBox? := none,
    firstLayout := true }

def IdealComponent.presentedBox (c : IdealComponent) (now : Rat) : Option Rect :=
  match c.geomAnim with
  | some tr => some (tr.eval rectLerp now)
  | none =>
    match c.layout.box? with
    | some b => some b
    | none => if c.presence.alpha now > 0 then c.exitBox? else none

/-- Cross-state transition origin handoff (`Component.seedCompositionalTransitionOrigin`). -/
def IdealComponent.seedTransitionOrigin (target source : IdealComponent) (now : Rat) :
    IdealComponent :=
  if source.firstLayout then target
  else
    let srcBox? : Option Rect :=
      match source.geomAnim with
      | some tr => some (tr.eval rectLerp now)
      | none => source.layout.box?
    { layout := ⟨srcBox?, source.layout.vis⟩,
      geomAnim := none,
      presence := .steady source.layout.vis,
      exitBox? := none,
      firstLayout := false }

/-- Dual-box compositional layout update:
    - Uses `visTargetAlpha c.layout.vis == visTargetAlpha next.vis` (matching Java
      `ComponentAnimation.java:322`), so switching `INVISIBLE ↔ GONE` mid-fade never restarts
      an active presence fade!
    - Supports optional `visDelay` (default `0`, set to `dur` for `AFTER` sequencing). -/
def IdealComponent.applyLayout (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (visDelay : Rat := 0) : IdealComponent :=
  if c.firstLayout || !animEnabled then
    { layout := next, geomAnim := none, presence := .steady next.vis,
      exitBox? := none, firstLayout := false }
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
      if visTargetAlpha c.layout.vis == visTargetAlpha next.vis then c.presence
      else c.presence.retarget next.vis visDelay visDur eas now
    let nextExitBox : Option Rect :=
      match next.box? with
      | some _ => none
      | none => curPresented
    { layout := next, geomAnim := nextGeom, presence := nextPres,
      exitBox? := nextExitBox, firstLayout := false }

/-- Computes the frozen presence delay for a `VisSequence` mode
    (`ComponentAnimation.onLayoutChanged`):
    - `.concurrent` and `.before` return `0`.
    - `.after` waits for the remaining duration of an *active* (`!tr.isDone now`) geometry track,
      or falls back to `max 0 motionDur` when there is no geometry track or the track has already
      completed (`tr.isDone now = true`). -/
def computeSequenceDelay (seq : VisSequence) (geom : Option (Track Rect))
    (motionDur now : Rat) : Rat :=
  match seq with
  | .after =>
    match geom with
    | some tr =>
      if tr.isDone now then max 0 motionDur
      else max 0 (max 0 tr.duration - max 0 (now - tr.startTime))
    | none => max 0 motionDur
  | .concurrent | .before => 0

/-- **Universal Sequence-Delay Non-Negativity**: `computeSequenceDelay` is always `≥ 0`. -/
theorem ideal_sequence_delay_nonneg (seq : VisSequence) (geom : Option (Track Rect))
    (motionDur now : Rat) :
    0 ≤ computeSequenceDelay seq geom motionDur now := by
  cases seq with
  | concurrent | before => simp [computeSequenceDelay]
  | after =>
    cases geom with
    | none => unfold computeSequenceDelay; grind
    | some tr =>
      unfold computeSequenceDelay
      split <;> grind

/-- **Universal `SEQUENCE.AFTER` Completed-Geometry Ignore Law**:
    once a prior geometry track has completed (`tr.isDone now = true`), `.after` ignores the
    stale track and falls back to `max 0 motionDur` (never computing a `0` remaining delay). -/
theorem ideal_sequence_delay_after_ignores_done_geom (tr : Track Rect) (motionDur now : Rat)
    (hDone : tr.isDone now = true) :
    computeSequenceDelay .after (some tr) motionDur now = max 0 motionDur := by
  simp [computeSequenceDelay, hDone]

/-- **Universal `SEQUENCE.AFTER` Active-Geometry Remaining-Duration Law**:
    while a geometry track is actively running (`0 < tr.duration`, `tr.startTime ≤ now`,
    `now - tr.startTime < tr.duration`), `.after` freezes presence for the exact remaining
    geometry time `tr.duration - (now - tr.startTime)`. -/
theorem ideal_sequence_delay_after_active_geom_remaining (tr : Track Rect) (motionDur now : Rat)
    (hDur : 0 < tr.duration) (hStart : tr.startTime ≤ now) (hLt : now - tr.startTime < tr.duration) :
    computeSequenceDelay .after (some tr) motionDur now = tr.duration - (now - tr.startTime) := by
  have hNotDone : tr.isDone now = false := ideal_track_not_premature tr now hLt
  unfold computeSequenceDelay
  simp only [hNotDone, Bool.false_eq_true, ↓reduceIte]
  grind

/-- Dual-box layout update with automatic `VisSequence` frozen-delay computation
    (matching Java `ComponentAnimation.onLayoutChanged` step 1 + step 2):
    first updates `geomAnim`, then computes `visDelay` from `enterSeq`/`exitSeq` and the
    updated `nextGeom` (ignoring a completed geometry track). -/
def IdealComponent.applyLayoutSequenced (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (enterSeq exitSeq : VisSequence) : IdealComponent :=
  if c.firstLayout || !animEnabled then
    { layout := next, geomAnim := none, presence := .steady next.vis,
      exitBox? := none, firstLayout := false }
  else
    let nextGeom : Option (Track Rect) :=
      match c.layout.box?, next.box? with
      | some oldB, some newB =>
        if oldB == newB then c.geomAnim
        else
          match c.geomAnim with
          | some tr => some (tr.retarget rectLerp newB now)
          | none => some ⟨oldB, newB, now, max 0 dur, eas⟩
      | _, _ => none
    let entering := decide (c.presence.alpha now < visTargetAlpha next.vis)
    let seq := if entering then enterSeq else exitSeq
    let visDelay := computeSequenceDelay seq nextGeom dur now
    c.applyLayout next true dur visDur eas now visDelay

/-- **Universal Sequenced-Layout $C^0$ Opacity Continuity**:
    applying `applyLayoutSequenced` with any `(enterSeq, exitSeq)` and positive `visDur`
    preserves exact presented opacity at `now` (`c'.presence.alpha now = c.presence.alpha now`)
    and records `c'.layout = next`. -/
theorem ideal_applyLayoutSequenced_c0_continuous (c : IdealComponent) (next : LayoutSnapshot)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) (enterSeq exitSeq : VisSequence)
    (hLaidOut : c.firstLayout = false) (hVisDur : 0 < visDur) :
    let c' := c.applyLayoutSequenced next true dur visDur eas now enterSeq exitSeq
    c'.layout = next ∧ c'.presence.alpha now = c.presence.alpha now := by
  dsimp only
  unfold IdealComponent.applyLayoutSequenced
  simp only [hLaidOut, Bool.false_or, Bool.not_true]
  unfold IdealComponent.applyLayout
  simp only [hLaidOut, Bool.false_or, Bool.not_true]
  refine ⟨rfl, ?_⟩
  by_cases hSame : (visTargetAlpha c.layout.vis == visTargetAlpha next.vis) = true
  · simp [hSame]
  · simp only [hSame]
    exact ideal_presence_retarget_c0_continuous c.presence next.vis _ visDur eas now
      (Or.inr hVisDur)

/-- **Universal Stale-Geometry `AFTER` Delay Soundness**:
    if an already-laid-out component has a completed geometry track (`tr.isDone now = true`)
    and toggles visibility on unchanged bounds with `enterSeq = .after` and `exitSeq = .after`
    (`0 < dur`), the new presence track freezes at `c.presence.alpha now` (`inFrozenDelay = true`)
    for the full `dur`. -/
theorem ideal_applyLayoutSequenced_done_geom_freezes_after (c : IdealComponent)
    (b : Rect) (tr : Track Rect) (nextVis : Visibility)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : c.firstLayout = false)
    (hBox : c.layout.box? = some b)
    (hGeom : c.geomAnim = some tr)
    (hDone : tr.isDone now = true)
    (hVisChg : visTargetAlpha c.layout.vis ≠ visTargetAlpha nextVis)
    (hAlphaNe : c.presence.alpha now ≠ visTargetAlpha nextVis)
    (hDur : 0 < dur) :
    let c' := c.applyLayoutSequenced ⟨some b, nextVis⟩ true dur visDur eas now .after .after
    c'.presence.inFrozenDelay now = true ∧ c'.presence.alpha now = c.presence.alpha now := by
  dsimp only
  have hBeqVis : (visTargetAlpha c.layout.vis == visTargetAlpha nextVis) = false :=
    beq_false_of_ne hVisChg
  have hBeqAlpha : (c.presence.alpha now == visTargetAlpha nextVis) = false :=
    beq_false_of_ne hAlphaNe
  have hSeqIf : ∀ cond : Bool, (if cond then VisSequence.after else VisSequence.after) = .after :=
    fun cond => by cases cond <;> rfl
  have hDelay : computeSequenceDelay .after (some tr) dur now = max 0 dur :=
    ideal_sequence_delay_after_ignores_done_geom tr dur now hDone
  have hPosMax : 0 < max 0 (max 0 dur) := by grind
  have hNotLt : now - now < max 0 (max 0 dur) := by grind
  have hPres :
      (c.applyLayoutSequenced ⟨some b, nextVis⟩ true dur visDur eas now .after .after).presence =
      .fading (c.presence.alpha now) (visTargetAlpha nextVis) now (max 0 dur) (max 0 visDur) eas := by
    unfold IdealComponent.applyLayoutSequenced
    simp only [hLaidOut, Bool.false_or, Bool.not_true, ↓reduceIte, hBox, beq_self_eq_true,
      hGeom, hSeqIf, hDelay]
    unfold IdealComponent.applyLayout
    simp only [hLaidOut, Bool.false_or, Bool.not_true, hBeqVis]
    unfold PresenceTrack.retarget
    simp only [hBeqAlpha, Bool.false_eq_true, ↓reduceIte]
    have hIdem : max 0 (max 0 dur) = max 0 dur := by grind
    rw [hIdem]
  rw [hPres]
  have hUnit := ideal_presence_alpha_in_unit_interval c.presence now
  generalize c.presence.alpha now = curA at hUnit ⊢
  refine ⟨?_, ?_⟩
  · unfold PresenceTrack.inFrozenDelay
    simp [hPosMax, hNotLt]
  · unfold PresenceTrack.alpha
    simp [hPosMax, hNotLt, clamp_of_bounds hUnit.1 hUnit.2]

/-- **Structural Immunity Theorem**:
    1. `applyLayout` always records exact `next` in `layout`.
    2. Disabling animation clears `geomAnim` and snaps `presence`.
    3. Re-running layout with the same target alpha (including `INVISIBLE ↔ GONE`) preserves `presence`. -/
theorem ideal_component_layout_render_separation (c : IdealComponent) (next : LayoutSnapshot)
    (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) (visDelay : Rat := 0) :
    (c.applyLayout next animEnabled dur visDur eas now visDelay).layout = next ∧
    (animEnabled = false →
      (c.applyLayout next false dur visDur eas now visDelay).geomAnim = none) ∧
    (c.firstLayout = false → animEnabled = true →
      visTargetAlpha c.layout.vis = visTargetAlpha next.vis →
      (c.applyLayout next true dur visDur eas now visDelay).presence = c.presence) := by
  refine ⟨?_, ?_, ?_⟩
  · unfold IdealComponent.applyLayout; split <;> rfl
  · intro _; unfold IdealComponent.applyLayout; simp
  · intro hfl _ hvis; unfold IdealComponent.applyLayout; simp [hfl, hvis]

/-- **First Cross-State Handoff Theorem**: prevents `(0, 0)` origin regression on first switch. -/
theorem ideal_first_state_handoff_starts_at_previous_box
    (prev : IdealComponent) (b0 b1 : Rect) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : prev.firstLayout = false)
    (hIdle : prev.geomAnim = none)
    (hPrevBox : prev.layout = ⟨some b0, .visible⟩)
    (hDur : 0 < dur) :
    let seeded := IdealComponent.uninitialized.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b1, .visible⟩ true dur visDur eas now
    after.layout = ⟨some b1, .visible⟩ ∧
    after.presentedBox now = some b0 ∧
    after.presentedBox (now + dur) = some b1 := by
  dsimp only
  have hSeed : IdealComponent.uninitialized.seedTransitionOrigin prev now =
      { layout := ⟨some b0, .visible⟩, geomAnim := none, presence := .steady .visible,
        exitBox? := none, firstLayout := false } := by
    unfold IdealComponent.seedTransitionOrigin; simp [hLaidOut, hIdle, hPrevBox]
  rw [hSeed]
  by_cases hEq : b0 = b1
  · subst hEq; unfold IdealComponent.applyLayout IdealComponent.presentedBox; simp
  · have hBeq : (b0 == b1) = false := beq_false_of_ne hEq
    have hAfter :
        ({ layout := ⟨some b0, .visible⟩, geomAnim := none, presence := .steady .visible,
           exitBox? := none, firstLayout := false } : IdealComponent).applyLayout
          ⟨some b1, .visible⟩ true dur visDur eas now =
        { layout := ⟨some b1, .visible⟩,
          geomAnim := some ⟨b0, b1, now, max 0 dur, eas⟩,
          presence := .steady .visible, exitBox? := none, firstLayout := false } := by
      unfold IdealComponent.applyLayout; simp [hBeq]
    rw [hAfter]
    refine ⟨rfl, ?_, ?_⟩
    · unfold IdealComponent.presentedBox
      dsimp only
      exact congrArg some
        (track_eval_at_start rectLerp rectLerp_zero ⟨b0, b1, now, max 0 dur, eas⟩ (by grind))
    · unfold IdealComponent.presentedBox
      dsimp only
      have hDone : max 0 (max 0 dur) ≤ (now + dur) - now := by grind
      exact congrArg some
        (ideal_track_snaps_to_target rectLerp rectLerp_one ⟨b0, b1, now, max 0 dur, eas⟩
          (now + dur) hDone).2

/-- **Universal Mid-Flight Cross-State $C^0$ Continuity Theorem**. -/
theorem ideal_mid_flight_state_handoff_c0_continuous
    (target prev : IdealComponent) (tr : Track Rect) (b2 : Rect)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : prev.firstLayout = false)
    (hAnim : prev.geomAnim = some tr)
    (hDur : 0 < dur) :
    let seeded := target.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b2, .visible⟩ true dur visDur eas now
    after.presentedBox now = prev.presentedBox now ∧
    after.layout = ⟨some b2, .visible⟩ := by
  dsimp only
  have hPrevPres : prev.presentedBox now = some (tr.eval rectLerp now) := by
    unfold IdealComponent.presentedBox; simp [hAnim]
  rw [hPrevPres]
  have hSeed : target.seedTransitionOrigin prev now =
      { layout := ⟨some (tr.eval rectLerp now), prev.layout.vis⟩,
        geomAnim := none, presence := .steady prev.layout.vis,
        exitBox? := none, firstLayout := false } := by
    unfold IdealComponent.seedTransitionOrigin; simp [hLaidOut, hAnim]
  rw [hSeed]
  generalize tr.eval rectLerp now = curB
  by_cases hEq : curB = b2
  · subst hEq; unfold IdealComponent.applyLayout IdealComponent.presentedBox; simp
  · have hBeq : (curB == b2) = false := beq_false_of_ne hEq
    refine ⟨?_, by unfold IdealComponent.applyLayout; simp⟩
    unfold IdealComponent.applyLayout
    simp only [Bool.false_or, Bool.not_true, Bool.false_eq_true, ↓reduceIte, hBeq]
    unfold IdealComponent.presentedBox
    exact congrArg some (track_eval_at_start rectLerp rectLerp_zero _ (by grind))

/-- **Unlaid-Out Source Guard Theorem**. -/
theorem ideal_unlaid_out_source_never_flies_from_zero
    (prev : IdealComponent) (b1 : Rect) (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hUnlaidOut : prev.firstLayout = true) :
    let seeded := IdealComponent.uninitialized.seedTransitionOrigin prev now
    let after := seeded.applyLayout ⟨some b1, .visible⟩ true dur visDur eas now
    after.geomAnim = none ∧ after.presentedBox now = some b1 ∧ after.firstLayout = false := by
  dsimp only
  unfold IdealComponent.seedTransitionOrigin IdealComponent.uninitialized
    IdealComponent.applyLayout IdealComponent.presentedBox
  simp [hUnlaidOut]

/-- **Universal Mid-Animation Relayout Stability Law** (generalized to ANY laid-out component `c`
    with `c.firstLayout = false`, whether idle or mid-flight on ANY geometry/presence track!):
    re-applying the SAME authoritative visible snapshot leaves `c` completely unchanged! -/
theorem ideal_mid_animation_relayout_same_target_no_restart
    (c : IdealComponent) (b : Rect) (dur visDur now : Rat) (eas : EasingFn)
    (hLaidOut : c.firstLayout = false)
    (hLayout : c.layout = ⟨some b, .visible⟩)
    (hExit : c.exitBox? = none) :
    let c' := c.applyLayout ⟨some b, .visible⟩ true dur visDur eas now
    c' = c ∧ ∀ t : Rat, c'.presentedBox t = c.presentedBox t := by
  have hEq : c.applyLayout ⟨some b, .visible⟩ true dur visDur eas now = c := by
    cases c with
    | mk layout geomAnim presence exitBox? firstLayout =>
      simp only at hLaidOut hLayout hExit
      subst hLaidOut; subst hLayout; subst hExit
      unfold IdealComponent.applyLayout
      simp
  exact ⟨hEq, fun t => by rw [hEq]⟩

/-- Verified `StateLayout` cross-state handoff driver matching `StateLayout.measure` +
    `Component.seedCompositionalTransitionOrigin` + `IdealComponent.applyLayout`. -/
structure StateLayoutDriver where
  states : List IdealComponent
  currentIdx : Nat
  previousIdx : Option Nat
  measuredIdx : Option Nat

def StateLayoutDriver.init (numStates : Nat) : StateLayoutDriver :=
  { states := List.replicate numStates IdealComponent.uninitialized,
    currentIdx := 0, previousIdx := none, measuredIdx := none }

def StateLayoutDriver.switchState (st : StateLayoutDriver) (rawIdx : Int) : StateLayoutDriver :=
  let nextIdx := (selectStateIndex st.states.length rawIdx).getD 0
  if nextIdx == st.currentIdx then st
  else { st with previousIdx := some st.currentIdx, currentIdx := nextIdx }

def StateLayoutDriver.measureAndLayout (st : StateLayoutDriver)
    (measuredTarget : LayoutSnapshot) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) : StateLayoutDriver :=
  let target := st.states.getD st.currentIdx IdealComponent.uninitialized
  let seeded :=
    match st.previousIdx with
    | some pIdx =>
      if pIdx != st.currentIdx && st.measuredIdx != some st.currentIdx then
        let prev := st.states.getD pIdx IdealComponent.uninitialized
        target.seedTransitionOrigin prev now
      else target
    | none => target
  let updated := seeded.applyLayout measuredTarget animEnabled dur visDur eas now
  { st with states := st.states.set st.currentIdx updated, measuredIdx := some st.currentIdx }

def StateLayoutDriver.activePresentedBox (st : StateLayoutDriver) (now : Rat) : Option Rect :=
  (st.states.getD st.currentIdx IdealComponent.uninitialized).presentedBox now

/-! ## Component Tree (`IdealTree`) with Generic Combinators -/

/-- Live `ComponentValue` snapshot published during the pre-paint Animation Tick. -/
structure PublishedValues where
  posX : Rat
  posY : Rat
  posRootX : Rat
  posRootY : Rat
  width : Rat
  height : Rat
  alpha : Rat
deriving Repr, DecidableEq, Inhabited

/-- Component tree for top-down pre-paint Animation Tick & tree-recursive layout. -/
inductive IdealTree where
  | node (id : Nat) (comp : IdealComponent) (children : List IdealTree)

/-- Sparse per-pass measurement table (mirrors Java `MeasurePass`). -/
abbrev MeasureMap := Nat → Option LayoutSnapshot

mutual
def IdealTree.nodeWeight : IdealTree → Nat
  | .node _ _ children => 1 + IdealTree.listNodeWeight children

def IdealTree.listNodeWeight : List IdealTree → Nat
  | [] => 0
  | t :: ts => 1 + t.nodeWeight + IdealTree.listNodeWeight ts
end

mutual
/-- Generic component-level map over an `IdealTree`. -/
def IdealTree.map (f : IdealComponent → IdealComponent) : IdealTree → IdealTree
  | .node id comp children => .node id (f comp) (IdealTree.mapList f children)

def IdealTree.mapList (f : IdealComponent → IdealComponent) : List IdealTree → List IdealTree
  | [] => []
  | t :: ts => t.map f :: IdealTree.mapList f ts
end

mutual
/-- Generic universal predicate over all components in an `IdealTree`. -/
def IdealTree.Forall (P : IdealComponent → Prop) : IdealTree → Prop
  | .node _ comp children => P comp ∧ IdealTree.ForallList P children

def IdealTree.ForallList (P : IdealComponent → Prop) : List IdealTree → Prop
  | [] => True
  | t :: ts => t.Forall P ∧ IdealTree.ForallList P ts
end

mutual
private theorem IdealTree.map_nodeWeight (f : IdealComponent → IdealComponent) :
    ∀ t : IdealTree, (t.map f).nodeWeight = t.nodeWeight
  | .node _ _ children => by
    simp only [IdealTree.map, IdealTree.nodeWeight, IdealTree.mapList_nodeWeight]

private theorem IdealTree.mapList_nodeWeight (f : IdealComponent → IdealComponent) :
    ∀ ts : List IdealTree, IdealTree.listNodeWeight (IdealTree.mapList f ts) = IdealTree.listNodeWeight ts
  | [] => rfl
  | t :: ts => by
    simp only [IdealTree.mapList, IdealTree.listNodeWeight,
      IdealTree.map_nodeWeight, IdealTree.mapList_nodeWeight]
end

mutual
private theorem IdealTree.Forall_mono {P Q : IdealComponent → Prop} (h : ∀ c, P c → Q c) :
    ∀ t : IdealTree, t.Forall P → t.Forall Q
  | .node _ comp children, ⟨hp, hch⟩ => ⟨h comp hp, IdealTree.ForallList_mono h children hch⟩

private theorem IdealTree.ForallList_mono {P Q : IdealComponent → Prop} (h : ∀ c, P c → Q c) :
    ∀ ts : List IdealTree, IdealTree.ForallList P ts → IdealTree.ForallList Q ts
  | [], _ => trivial
  | t :: ts, ⟨ht, hts⟩ => ⟨IdealTree.Forall_mono h t ht, IdealTree.ForallList_mono h ts hts⟩
end

mutual
private theorem IdealTree.Forall_map {P : IdealComponent → Prop}
    (f : IdealComponent → IdealComponent) (hf : ∀ c, P (f c)) :
    ∀ t : IdealTree, (t.map f).Forall P
  | .node _ comp children => ⟨hf comp, IdealTree.ForallList_map f hf children⟩

private theorem IdealTree.ForallList_map {P : IdealComponent → Prop}
    (f : IdealComponent → IdealComponent) (hf : ∀ c, P (f c)) :
    ∀ ts : List IdealTree, IdealTree.ForallList P (IdealTree.mapList f ts)
  | [] => trivial
  | t :: ts => ⟨IdealTree.Forall_map f hf t, IdealTree.ForallList_map f hf ts⟩
end

/-- Resets `firstLayout := true` and clears stale `geomAnim` across a subtree when an ancestor
    re-enters from `GONE` (`Component.prepareChildrenForAncestorEnterFromGone`). -/
def prepareSubtreeForAncestorEnter : IdealTree → IdealTree :=
  IdealTree.map fun comp => { comp with geomAnim := none, firstLayout := true }

def prepareListForAncestorEnter : List IdealTree → List IdealTree :=
  IdealTree.mapList fun comp => { comp with geomAnim := none, firstLayout := true }

abbrev IdealTree.allFirstLayout (t : IdealTree) : Prop :=
  t.Forall fun c => c.firstLayout = true ∧ c.geomAnim = none

abbrev IdealTree.listAllFirstLayout (ts : List IdealTree) : Prop :=
  IdealTree.ForallList (fun c => c.firstLayout = true ∧ c.geomAnim = none) ts

abbrev IdealTree.allSnapped (t : IdealTree) : Prop :=
  t.Forall fun c => c.geomAnim = none

abbrev IdealTree.listAllSnapped (ts : List IdealTree) : Prop :=
  IdealTree.ForallList (fun c => c.geomAnim = none) ts

mutual
/-- Top-down pre-paint Animation Tick publishing live `POS_ROOT_X/Y` to all descendants. -/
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

/-- **Universal Live Ancestor-to-Descendant `POS_ROOT` Propagation Law**:
    for ANY parent box `pBox` (animated or static) and ANY non-animating visible child at local
    `cBox`, `tickTree` publishes `child.posRootX = rootX + pBox.x + cBox.x` and
    `child.posRootY = rootY + pBox.y + cBox.y` without mutating `parent.layout`. -/
theorem ideal_tick_propagates_ancestor_motion_to_descendant_root_pos
    (pId cId : Nat) (parentComp childComp : IdealComponent)
    (rootX rootY now : Rat) (pBox cBox : Rect)
    (hpBox : parentComp.presentedBox now = some pBox)
    (hcBox : childComp.presentedBox now = some cBox) :
    tickTree rootX rootY now (.node pId parentComp [.node cId childComp []]) =
      [(pId, ⟨pBox.x, pBox.y, rootX + pBox.x, rootY + pBox.y, pBox.w, pBox.h,
              parentComp.presence.alpha now⟩),
       (cId, ⟨cBox.x, cBox.y, rootX + pBox.x + cBox.x, rootY + pBox.y + cBox.y, cBox.w, cBox.h,
              childComp.presence.alpha now⟩)] := by
  simp [tickTree, tickTreeList, hpBox, hcBox]

mutual
/-- Tree-recursive compositional layout pass (`LayoutManager.layout` + `applyCompositionalLayout`). -/
def applyLayoutTree (mp : MeasureMap) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) : IdealTree → IdealTree
  | .node id comp children =>
    let snap := (mp id).getD comp.layout
    let wasLayoutGone := !comp.firstLayout && comp.layout.vis.isGone
    let comp' := comp.applyLayout snap animEnabled dur visDur eas now
    if snap.vis.isGone then
      .node id comp' children
    else
      let prepped := if wasLayoutGone then prepareListForAncestorEnter children else children
      .node id comp' (applyLayoutTreeList mp animEnabled dur visDur eas now prepped)
termination_by t => t.nodeWeight
decreasing_by
  simp only [IdealTree.nodeWeight, prepareListForAncestorEnter]
  split
  · rw [IdealTree.mapList_nodeWeight]; omega
  · omega

def applyLayoutTreeList (mp : MeasureMap) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat) : List IdealTree → List IdealTree
  | [] => []
  | t :: ts =>
    applyLayoutTree mp animEnabled dur visDur eas now t ::
      applyLayoutTreeList mp animEnabled dur visDur eas now ts
termination_by ts => IdealTree.listNodeWeight ts
decreasing_by
  · simp only [IdealTree.listNodeWeight]; omega
  · simp only [IdealTree.listNodeWeight]; omega
end

def IdealComponent.isPaintedAt (c : IdealComponent) (now : Rat) : Bool :=
  decide (0 < c.presence.alpha now)

mutual
def paintVisibleIds (now : Rat) : IdealTree → List Nat
  | .node id comp children =>
    if comp.isPaintedAt now then id :: paintVisibleIdsList now children
    else []

def paintVisibleIdsList (now : Rat) : List IdealTree → List Nat
  | [] => []
  | t :: ts => paintVisibleIds now t ++ paintVisibleIdsList now ts
end

/-- **Universal Unmeasured `GONE` Subtree Preservation Law**. -/
theorem ideal_tree_layout_gone_preserves_unmeasured_children
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (snap : LayoutSnapshot) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hMp : mp id = some snap) (hGone : snap.vis = .gone) :
    applyLayoutTree mp animEnabled dur visDur eas now (.node id comp children) =
      .node id (comp.applyLayout snap animEnabled dur visDur eas now) children := by
  unfold applyLayoutTree
  simp [hMp, hGone, Visibility.isGone]

mutual
/-- **Universal Arbitrary-Depth First-Mount Snap Law**. -/
theorem ideal_tree_first_layout_all_snapped
    (mp : MeasureMap) (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    ∀ t : IdealTree, t.allFirstLayout →
      (applyLayoutTree mp animEnabled dur visDur eas now t).allSnapped
  | .node id comp children, ⟨⟨hFL, _⟩, hCh⟩ => by
    unfold applyLayoutTree
    have hCompSnap :
        (comp.applyLayout ((mp id).getD comp.layout) animEnabled dur visDur eas now).geomAnim = none := by
      unfold IdealComponent.applyLayout; simp [hFL]
    by_cases hG : ((mp id).getD comp.layout).vis.isGone = true
    · simp only [hG, ↓reduceIte, IdealTree.allSnapped, IdealTree.Forall]
      exact ⟨hCompSnap, IdealTree.ForallList_mono (fun _ h => h.2) children hCh⟩
    · simp only [hG, Bool.false_eq_true, ↓reduceIte, hFL, Bool.not_true, Bool.false_and,
        IdealTree.allSnapped, IdealTree.Forall]
      exact ⟨hCompSnap, ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now
        children hCh⟩
termination_by t => t.nodeWeight
decreasing_by
  simp only [IdealTree.nodeWeight]; omega

theorem ideal_tree_first_layout_list_all_snapped
    (mp : MeasureMap) (animEnabled : Bool) (dur visDur : Rat) (eas : EasingFn) (now : Rat) :
    ∀ ts : List IdealTree, IdealTree.listAllFirstLayout ts →
      IdealTree.listAllSnapped (applyLayoutTreeList mp animEnabled dur visDur eas now ts)
  | [], _ => by unfold applyLayoutTreeList IdealTree.listAllSnapped IdealTree.ForallList; trivial
  | t :: ts, ⟨ht, hts⟩ => by
    unfold applyLayoutTreeList IdealTree.listAllSnapped IdealTree.ForallList
    exact ⟨ideal_tree_first_layout_all_snapped mp animEnabled dur visDur eas now t ht,
      ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now ts hts⟩
termination_by ts => IdealTree.listNodeWeight ts
decreasing_by
  · simp only [IdealTree.listNodeWeight]; omega
  · simp only [IdealTree.listNodeWeight]; omega
end

/-- **Universal Arbitrary-Depth Ancestor `GONE → VISIBLE` Re-Entry Snap Law**. -/
theorem ideal_tree_ancestor_reenter_snaps_all_descendants
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (snap : LayoutSnapshot) (animEnabled : Bool)
    (dur visDur : Rat) (eas : EasingFn) (now : Rat)
    (hLaidOut : comp.firstLayout = false)
    (hWasGone : comp.layout.vis = .gone)
    (hMp : mp id = some snap)
    (hNotGone : snap.vis.isGone = false) :
    match applyLayoutTree mp animEnabled dur visDur eas now (.node id comp children) with
    | .node _ _ children' => IdealTree.listAllSnapped children' := by
  unfold applyLayoutTree
  have hWasGoneB : comp.layout.vis.isGone = true := by simp [hWasGone, Visibility.isGone]
  simp only [hMp, Option.getD_some, hNotGone, hLaidOut, hWasGoneB,
    Bool.not_false, Bool.and_self, Bool.false_eq_true, ↓reduceIte]
  exact ideal_tree_first_layout_list_all_snapped mp animEnabled dur visDur eas now
    (prepareListForAncestorEnter children)
    (IdealTree.ForallList_map _ (fun _ => ⟨rfl, rfl⟩) children)

/-- **Universal Arbitrary-Subtree Exit-Fade Lifecycle Law**. -/
theorem ideal_tree_exit_fade_paints_then_hides
    (id : Nat) (comp : IdealComponent) (children : List IdealTree)
    (mp : MeasureMap) (dur visDur now : Rat)
    (hLaidOut : comp.firstLayout = false)
    (hWasVis : comp.layout.vis = .visible)
    (hSteady : comp.presence = .steady .visible)
    (hMp : mp id = some ⟨none, .gone⟩)
    (hVisDur : 0 < visDur) :
    let tree' := applyLayoutTree mp true dur visDur linearEasing now (.node id comp children)
    tree' = .node id (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now) children ∧
    paintVisibleIds (now + visDur / 2) tree' = id :: paintVisibleIdsList (now + visDur / 2) children ∧
    paintVisibleIds (now + visDur) tree' = [] := by
  dsimp only
  have hTree := ideal_tree_layout_gone_preserves_unmeasured_children id comp children mp
    ⟨none, .gone⟩ true dur visDur linearEasing now hMp rfl
  rw [hTree]
  have hPres :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).presence =
      PresenceTrack.fading 1 0 now 0 (max 0 visDur) linearEasing := by
    have h10 : ((1 : Rat) == 0) = false := by decide
    have hMax0 : max (0 : Rat) 0 = 0 := by grind
    unfold IdealComponent.applyLayout
    simp [hLaidOut, hWasVis, hSteady, PresenceTrack.retarget, PresenceTrack.alpha,
      visTargetAlpha, h10, hMax0]
  have hVisMax : max (0 : Rat) visDur = visDur := by grind
  have hNowZero : now + 0 = now := by grind
  have hMid :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).isPaintedAt
        (now + visDur / 2) = true := by
    unfold IdealComponent.isPaintedAt
    rw [hPres, hVisMax]
    have h := (ideal_presence_linear_midpoint 1 0 now 0 visDur (by decide) hVisDur).2.2
    rw [hNowZero] at h
    rw [h]; unfold clamp; simp; grind
  have hDone :
      (comp.applyLayout ⟨none, .gone⟩ true dur visDur linearEasing now).isPaintedAt
        (now + visDur) = false := by
    unfold IdealComponent.isPaintedAt
    rw [hPres, hVisMax]
    have h := (ideal_presence_done_at_end 1 0 now 0 visDur (now + visDur) linearEasing
      (by decide) (by grind) (by grind)).2.2.2
    rw [h]; unfold clamp; simp; grind
  refine ⟨rfl, ?_, ?_⟩
  · unfold paintVisibleIds; simp [hMid]
  · unfold paintVisibleIds; simp [hDone]

end RemoteLayout.IdealSpec
