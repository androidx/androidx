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
  Deterministic Lean 4.36.0 test-vector generator for RemoteCompose COMPOSITIONAL_MEASURE
  (`LayoutManager.COMPOSITIONAL_MEASURE`).
  Directly evaluates `RemoteLayout.IdealSpec` (`evalModChain`, `measureLinear`,
  `collapsibleSelect`, `fitBoxSelect`, `Track`, `PresenceTrack`, `IdealComponent`, `tickTree`)
  using exact rational (`Rat`) arithmetic and emits Kotlin golden vectors for
  `CompositionalMeasureLeanOracleTest.kt`.
-/
import RemoteLayout.IdealSpec

open RemoteLayout
open RemoteLayout.IdealSpec

private structure Rng where
  state : UInt64

private def Rng.next (r : Rng) : UInt64 × Rng :=
  let s' := r.state * 6364136223846793005 + 1442695040888963407
  (s' >>> 16, ⟨s'⟩)

private def Rng.nextNat (r : Rng) (bound : Nat) : Nat × Rng :=
  if bound == 0 then (0, r)
  else
    let (v, r') := r.next
    (v.toNat % bound, r')

private def Rng.pick {α : Type} [Inhabited α] (r : Rng) (arr : Array α) : α × Rng :=
  let (idx, r') := r.nextNat arr.size
  (arr[idx]!, r')

private abbrev Gen (α : Type) := StateM Rng α

private def gPick {α : Type} [Inhabited α] (arr : Array α) : Gen α := do
  let r ← get
  let (x, r') := r.pick arr
  set r'
  pure x

private def gNat (bound : Nat) : Gen Nat := do
  let r ← get
  let (n, r') := r.nextNat bound
  set r'
  pure n

/-- Format a rational as a decimal rounded to 4 fractional digits (nearest-half). -/
private def fmtDec (q : Rat) : String :=
  if q.den == 1 then s!"{q.num}"
  else
    let neg := q < 0
    let aq := if neg then -q else q
    let scaledNum : Nat := aq.num.toNat * 10000
    let rounded : Nat := (scaledNum + aq.den / 2) / aq.den
    let whole : Nat := rounded / 10000
    let frac : Nat := rounded % 10000
    let pfx := if neg && rounded != 0 then "-" else ""
    if frac == 0 then s!"{pfx}{whole}"
    else
      let s4 :=
        let d3 := frac / 1000
        let d2 := (frac / 100) % 10
        let d1 := (frac / 10) % 10
        let d0 := frac % 10
        s!"{d3}{d2}{d1}{d0}"
      let trimmed := (s4.toList.reverse.dropWhile (· == '0')).reverse
      s!"{pfx}{whole}.{String.ofList trimmed}"

private def fmtOptDec : Option Rat → String
  | none => "-"
  | some q => fmtDec q

private def fmtVis : Visibility → String
  | .visible => "V"
  | .invisible => "I"
  | .gone => "G"

private def fmtAxis : Axis → String
  | .horizontal => "H"
  | .vertical => "V"

private def fmtAlign : Align → String
  | .start => "S"
  | .center => "C"
  | .end_ => "E"

private def fmtArrange : Arrange → String
  | .aligned a sp => s!"A:{fmtAlign a}:{fmtDec sp}"
  | .spaceBetween => "SB"
  | .spaceEvenly => "SE"
  | .spaceAround => "SA"

private def fmtMod : IdealMod → String
  | .padding l t r b => s!"P:{fmtDec l},{fmtDec t},{fmtDec r},{fmtDec b}"
  | .sizeIn ax mn mx req =>
    let r := if req then "1" else "0"
    s!"S:{fmtAxis ax}:{fmtOptDec mn}:{fmtOptDec mx}:{r}"
  | .fill ax f => s!"F:{fmtAxis ax}:{fmtDec f}"
  | .offset dx dy => s!"O:{fmtDec dx},{fmtDec dy}"
  | .draw tag => s!"D:{tag}"
  | .clickable tag => s!"K:{tag}"
  | .scroll ax => s!"SC:{fmtAxis ax}"

/-- 1. Compositional Modifier Chain Vectors (60 vectors: targeted Compose laws + seeded chains). -/
private def genModChainVectors : Gen (List (String × String × String)) := do
  let targeted : List (String × Rat × Rat × Rat × Rat × Rat × Rat × List IdealMod) := [
    ("pad_before_fill_half", 0, 200, 0, 100, 0, 40,
      [.padding 10 0 10 0, .fill .horizontal (1/2), .sizeIn .vertical (some 40) (some 40) false]),
    ("fill_half_before_pad", 0, 200, 0, 100, 0, 40,
      [.fill .horizontal (1/2), .padding 10 0 10 0, .sizeIn .vertical (some 40) (some 40) false]),
    ("pad_before_widthIn", 0, 300, 0, 100, 0, 20,
      [.padding 10 5 10 5, .sizeIn .horizontal (some 50) (some 100) false]),
    ("widthIn_before_pad", 0, 300, 0, 100, 0, 20,
      [.sizeIn .horizontal (some 50) (some 100) false, .padding 10 5 10 5]),
    ("chained_width_outer_wins", 0, 400, 0, 100, 0, 20,
      [.sizeIn .horizontal (some 100) (some 100) false,
       .sizeIn .horizontal (some 50) (some 50) false]),
    ("pad_exact_then_widthIn", 0, 400, 0, 100, 0, 20,
      [.padding 20 0 0 0,
       .sizeIn .horizontal (some 50) (some 50) false,
       .sizeIn .horizontal (some 100) (some 200) false]),
    ("required_overflow_centers", 0, 100, 0, 100, 0, 40,
      [.sizeIn .horizontal (some 150) (some 150) true,
       .sizeIn .vertical (some 40) (some 40) false]),
    ("width_then_required_expand", 0, 500, 0, 100, 0, 40,
      [.sizeIn .horizontal (some 100) (some 100) false,
       .sizeIn .horizontal (some 240) (some 300) true]),
    ("width_then_required_shrink_with_child", 0, 500, 0, 100, 300, 40,
      [.sizeIn .horizontal (some 400) (some 400) false,
       .sizeIn .horizontal (some 150) (some 200) true]),
    ("pad_then_required_overflow", 0, 100, 0, 100, 0, 40,
      [.padding 10 10 10 10,
       .sizeIn .horizontal (some 150) (some 150) true,
       .sizeIn .vertical (some 40) (some 40) false]),
    ("double_padding_around_fill", 0, 200, 0, 200, 0, 0,
      [.padding 10 10 10 10, .fill .horizontal (1/2), .fill .vertical (1/2),
       .padding 5 5 5 5]),
    ("tight_min_clamps_fill_half", 120, 200, 50, 100, 0, 0,
      [.fill .horizontal (1/2), .fill .vertical (1/4)]),
    ("over_padding_clamps_zero", 0, 30, 0, 20, 40, 40,
      [.padding 25 15 25 15]),
    ("scroll_vertical_single_pass", 0, 300, 0, 200, 120, 900,
      [.sizeIn .horizontal (some 300) (some 300) false,
       .sizeIn .vertical (some 200) (some 200) false,
       .scroll .vertical]),
    ("scroll_horizontal_with_padding", 0, 200, 0, 100, 800, 40,
      [.padding 10 5 10 5, .scroll .horizontal])
  ]

  let mut out : List (String × String × String) := []
  for (name, minW, maxW, minH, maxH, childW, childH, mods) in targeted do
    let inner : IdealConstraints → PlaceResult := fun c =>
      let w := c.horiz.clampVal childW
      let h := c.vert.clampVal childH
      { w := w, h := h, contentW := w, contentH := h }
    let c : IdealConstraints := ⟨⟨minW, some maxW⟩, ⟨minH, some maxH⟩, (none, none)⟩
    let res := evalModChain inner mods c
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let spec := s!"{fmtDec minW},{fmtDec maxW},{fmtDec minH},{fmtDec maxH}|{fmtDec childW},{fmtDec childH}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec res.contentW},{fmtDec res.contentH},{fmtDec res.contentOrigin.x},{fmtDec res.contentOrigin.y}"
    out := out ++ [(name, spec, exp)]

  -- 45 seeded random modifier chains
  let pads : Array Rat := #[0, 4, 8, 12, 20]
  let dims : Array Rat := #[20, 40, 60, 80, 120, 180, 260]
  let fracs : Array Rat := #[1/4, 1/2, 3/4, 1]
  for idx in List.range 45 do
    let maxW ← gPick #[100, 160, 200, 300, 400]
    let minW ← gPick #[0, 0, 40, 80]
    let minW := min minW maxW
    let maxH ← gPick #[80, 120, 200, 300]
    let minH ← gPick #[0, 0, 30, 60]
    let minH := min minH maxH
    let childW ← gPick #[0, 30, 70, 140, 220]
    let childH ← gPick #[0, 20, 50, 110]
    let nMods := 2 + (← gNat 4)
    let mut mods : List IdealMod := []
    for _ in List.range nMods do
      let kind ← gNat 5
      if kind == 0 then
        let pl ← gPick pads; let pt ← gPick pads; let pr ← gPick pads; let pb ← gPick pads
        mods := mods ++ [.padding pl pt pr pb]
      else if kind == 1 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let v ← gPick dims
        mods := mods ++ [.sizeIn ax (some v) (some v) false]
      else if kind == 2 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let lo ← gPick #[0, 30, 60, 100]
        let hi ← gPick #[80, 140, 220, 320]
        let hi := max lo hi
        let req ← gPick #[false, false, true]
        mods := mods ++ [.sizeIn ax (some lo) (some hi) req]
      else if kind == 3 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let f ← gPick fracs
        mods := mods ++ [.fill ax f]
      else
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        mods := mods ++ [.sizeIn ax (some (← gPick dims)) none (← gPick #[false, true])]
    let inner : IdealConstraints → PlaceResult := fun c =>
      let w := c.horiz.clampVal childW
      let h := c.vert.clampVal childH
      { w := w, h := h, contentW := w, contentH := h }
    let c : IdealConstraints := ⟨⟨minW, some maxW⟩, ⟨minH, some maxH⟩, (none, none)⟩
    let res := evalModChain inner mods c
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let spec := s!"{fmtDec minW},{fmtDec maxW},{fmtDec minH},{fmtDec maxH}|{fmtDec childW},{fmtDec childH}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec res.contentW},{fmtDec res.contentH},{fmtDec res.contentOrigin.x},{fmtDec res.contentOrigin.y}"
    out := out ++ [(s!"chain_{idx}", spec, exp)]
  pure out

/-- 2. Unified Axis-Polymorphic Linear Layout Vectors (80 vectors: 40 Row + 40 Column,
       covering all arrangements, SpaceBetween(n=1), weights, unbounded scroll, alignBy, GONE/INVISIBLE). -/
private def genLinearVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let arrs : Array Arrange := #[
    .aligned .start 0, .aligned .center 8, .aligned .end_ 12,
    .spaceBetween, .spaceEvenly, .spaceAround
  ]
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]

  for idx in List.range 80 do
    let ax : Axis := if idx < 40 then .horizontal else .vertical
    let unboundedMain := idx % 10 == 9
    let maxW : Option Rat ←
      if ax == .horizontal && unboundedMain then pure none
      else pure (some (← gPick #[120, 200, 300, 400]))
    let minW0 : Rat ←
      if ax == .horizontal && unboundedMain then pure 0
      else gPick #[0, 0, 200]
    let minW := match maxW with | none => minW0 | some mx => min minW0 mx
    let maxH : Option Rat ←
      if ax == .vertical && unboundedMain then pure none
      else pure (some (← gPick #[100, 180, 260, 360]))
    let minH0 : Rat ←
      if ax == .vertical && unboundedMain then pure 0
      else gPick #[0, 0, 160]
    let minH := match maxH with | none => minH0 | some mx => min minH0 mx
    let arr ← if idx % 10 == 0 then pure Arrange.spaceBetween else gPick arrs
    let crossAlign ← gPick aligns
    let nItems ← if idx % 10 == 0 then pure 1 else do pure (1 + (← gNat 4))
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[20, 40, 60, 90, 130]
      let ih ← gPick #[15, 30, 50, 80]
      let useWt := (← gNat 4) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2, 3], true))
        else pure none
      let useAlign := (← gNat 3) == 0 && !useWt
      let ab : Option Rat ←
        if useAlign then do pure (some (← gPick #[5, 12, 20, 35]))
        else pure none
      let v ← if nItems == 1 then pure Visibility.visible else gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, weight := wt, alignBy := ab, vis := v }]
    let c : IdealConstraints := ⟨⟨minW, maxW⟩, ⟨minH, maxH⟩, (none, none)⟩
    let res := measureLinear ax arr crossAlign items c
    let itemStrs := items.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      let abs := fmtOptDec it.alignBy
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{ws},{abs},{fmtVis it.vis}"
    let spec := s!"{fmtAxis ax}|{fmtDec minW},{fmtOptDec maxW},{fmtDec minH},{fmtOptDec maxH}|{fmtArrange arr}|{fmtAlign crossAlign}|{String.intercalate ";" itemStrs}"
    let chStrs := res.children.map fun ch =>
      s!"{ch.id}:{fmtDec ch.rect.x},{fmtDec ch.rect.y},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtVis ch.vis}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h}|{String.intercalate ";" chStrs}"
    out := out ++ [(s!"lin_{fmtAxis ax}_{idx}", spec, exp)]
  pure out

/-- 3. Collapsible & FitBox Vectors (50 vectors: 30 Collapsible + 20 FitBox, testing priority
       selection, INVISIBLE preservation, spacing, and explicit `selfHidden`). -/
private def genCollapsibleAndFitBoxVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let visPool : Array Visibility := #[.visible, .visible, .invisible, .gone]

  for idx in List.range 30 do
    let ax : Axis := if idx < 15 then .horizontal else .vertical
    let limit ← gPick #[40, 100, 160, 240, 320]
    let sp ← gPick #[0, 0, 8, 15]
    let nItems := 1 + (← gNat 4)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[30, 50, 80, 120, 160]
      let ih ← gPick #[20, 40, 70, 110]
      let pr : Option Rat ←
        if (← gNat 4) == 0 then pure none
        else do pure (some (← gPick #[-5, 1, 5, 10, 50, 100]))
      let v ← gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, priority := pr, vis := v }]
    let r := collapsibleSelect ax limit sp items
    let itemStrs := items.map fun it =>
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{fmtOptDec it.priority},{fmtVis it.vis}"
    let spec := s!"C|{fmtAxis ax}|{fmtDec limit}|{fmtDec sp}|{String.intercalate ";" itemStrs}"
    let expVis := String.intercalate ";" (r.items.map fun it => s!"{it.id}:{fmtVis it.vis}")
    let sh := if r.selfHidden then "1" else "0"
    out := out ++ [(s!"col_{fmtAxis ax}_{idx}", spec, s!"{sh}|{expVis}")]

  for idx in List.range 20 do
    let maxW ← gPick #[40, 120, 220, 350]
    let maxH ← gPick #[40, 100, 200]
    let nItems := 1 + (← gNat 4)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[50, 100, 180, 300]
      let ih ← gPick #[30, 80, 160]
      let v ← gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, vis := v }]
    let r := fitBoxSelect maxW maxH items
    let itemStrs := items.map fun it =>
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{fmtVis it.vis}"
    let spec := s!"F|{fmtDec maxW},{fmtDec maxH}|{String.intercalate ";" itemStrs}"
    let sel := match r.selectedId with | none => "-" | some id => s!"{id}"
    let sh := if r.selfHidden then "1" else "0"
    out := out ++ [(s!"fit_{idx}", spec, s!"{sh}|{sel}")]
  pure out

/-- 4. Dual-Box Animation & Top-Down Tick Vectors (20 deterministic multi-step timelines). -/
private def genAnimVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  -- Scenario A: 10 linear geometry retargeting & ancestor-descendant POS_ROOT timelines
  for idx in List.range 10 do
    let x0 : Rat := (← gPick #[0, 20, 50])
    let x1 : Rat := (← gPick #[100, 160, 240])
    let x2 : Rat := (← gPick #[40, 180, 300])
    let childX : Rat := (← gPick #[5, 10, 25])
    let dur : Rat := 100
    let tMid : Rat := (← gPick #[20, 40, 50, 75])
    let tAfter : Rat := tMid + 50
    let tDone : Rat := tMid + dur
    let p0 : IdealComponent := { layout := ⟨some ⟨x0, 0, 100, 50⟩, .visible⟩ }
    let p1 := p0.applyLayout ⟨some ⟨x1, 0, 100, 50⟩, .visible⟩ true dur dur linearEasing 0
    let p2 := p1.applyLayout ⟨some ⟨x2, 0, 100, 50⟩, .visible⟩ true dur dur linearEasing tMid
    let c0 : IdealComponent := { layout := ⟨some ⟨childX, 10, 30, 20⟩, .visible⟩ }
    let pubMid := tickTree 0 0 tMid (.node 1 p2 [.node 2 c0 []])
    let pubAfter := tickTree 0 0 tAfter (.node 1 p2 [.node 2 c0 []])
    let pubDone := tickTree 0 0 tDone (.node 1 p2 [.node 2 c0 []])
    let fmtPub (ps : List (Nat × PublishedValues)) : String :=
      match ps with
      | [(_, pv1), (_, pv2)] => s!"{fmtDec pv1.posX},{fmtDec pv2.posRootX}"
      | _ => "ERR"
    let spec := s!"G|{fmtDec x0},{fmtDec x1},{fmtDec x2},{fmtDec childX},{fmtDec dur},{fmtDec tMid},{fmtDec tAfter},{fmtDec tDone}"
    let exp := s!"{fmtPub pubMid};{fmtPub pubAfter};{fmtPub pubDone}|{fmtDec p2.layout.box?.get!.x}"
    out := out ++ [(s!"anim_geom_{idx}", spec, exp)]

  -- Scenario B: 10 C0 opacity reversal timelines (VISIBLE -> GONE -> VISIBLE at tRev)
  for idx in List.range 10 do
    let dur : Rat := 100
    let tRev : Rat := (← gPick #[10, 20, 30, 50, 70, 80])
    let tHalf : Rat := tRev + 50
    let tDone : Rat := tRev + dur
    let pt0 := PresenceTrack.steady .visible
    let pt1 := pt0.retarget .gone 0 dur linearEasing 0
    let pt2 := pt1.retarget .visible 0 dur linearEasing tRev
    let spec := s!"P|{fmtDec dur},{fmtDec tRev},{fmtDec tHalf},{fmtDec tDone}"
    let exp := s!"{fmtDec (pt1.alpha tRev)},{fmtDec (pt2.alpha tRev)},{fmtDec (pt2.alpha tHalf)},{fmtDec (pt2.alpha tDone)}"
    out := out ++ [(s!"anim_pres_{idx}", spec, exp)]
  pure out

def main : IO Unit := do
  let seed : Rng := ⟨20260606⟩
  let ((mods, lins, cfbs, anims), _) :=
    (do
      let m ← genModChainVectors
      let l ← genLinearVectors
      let c ← genCollapsibleAndFitBoxVectors
      let a ← genAnimVectors
      pure (m, l, c, a)).run seed
  IO.println s!"// GENERATED BY LeanCompositionalTestGen.lean ({mods.length + lins.length + cfbs.length + anims.length} IdealSpec vectors)"
  let emit (tag : String) (vs : List (String × String × String)) : IO Unit := do
    IO.println s!"BEGIN {tag} {vs.length}"
    for (n, s, e) in vs do
      IO.println s!"{n} || {s} || {e}"
    IO.println s!"END {tag}"
  emit "MOD_CHAIN" mods
  emit "LINEAR" lins
  emit "COLLAPSIBLE_FITBOX" cfbs
  emit "ANIMATION" anims
