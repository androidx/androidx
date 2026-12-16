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
  Directly evaluates `RemoteLayout.IdealSpec` (`evalModChain`, `evalModChainWithIntrinsic`,
  `evalIntrinsicChain`, `computeLinearIntrinsic`, `measureLinear`, `measureBox`, `measureFlow`,
  `collapsibleSelect`, `collapsibleSelectTree`, `fitBoxSelect`, `zOrderHitTest`, `Length.toPx`,
  `chainEffectiveVis`, `Track`, `PresenceTrack`, `IdealComponent`, `StateLayoutDriver`,
  `bounceEasing`, `overshootEasing`, `applyLayoutTree`, `paintVisibleIds`, `tickTree`,
  `ITree.partialPass`, `GTree.paintFrameG`) using
  exact rational (`Rat`) arithmetic and emits 2,450 cross-player oracle vectors to stdout
  (redirected into `src/test/resources/lean_compositional_oracles.txt` for JVM and
  cross-player verification).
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

private def fmtR (r : Rect) : String :=
  s!"{fmtDec r.x},{fmtDec r.y},{fmtDec r.w},{fmtDec r.h}"

private def fmtRectOpt : Option Rect → String
  | some r => fmtR r
  | none => "NONE"

private def leafInner (childW childH : Rat) : IdealConstraints → PlaceResult := fun c =>
  let w := c.horiz.clampVal childW
  let h := c.vert.clampVal childH
  { w := w, h := h, contentW := w, contentH := h }

private def fmtMod : IdealMod → String
  | .padding l t r b => s!"P:{fmtDec l},{fmtDec t},{fmtDec r},{fmtDec b}"
  | .sizeIn ax mn mx req =>
    let r := if req then "1" else "0"
    s!"S:{fmtAxis ax}:{fmtOptDec mn}:{fmtOptDec mx}:{r}"
  | .fill ax f => s!"F:{fmtAxis ax}:{fmtDec f}"
  | .fillParentMax ax f => s!"FP:{fmtAxis ax}:{fmtDec f}"
  | .intrinsic ax isMax => s!"IN:{fmtAxis ax}:{if isMax then 1 else 0}"
  | .offset dx dy => s!"O:{fmtDec dx},{fmtDec dy}"
  | .draw tag => s!"D:{tag}"
  | .clickable tag => s!"K:{tag}"
  | .scroll ax => s!"SC:{fmtAxis ax}"

private def scaleModDp (density : Rat) : IdealMod → IdealMod
  | .padding l t r b =>
    .padding
      ((Length.dp l).toPx density)
      ((Length.dp t).toPx density)
      ((Length.dp r).toPx density)
      ((Length.dp b).toPx density)
  | .sizeIn ax mn mx req =>
    .sizeIn ax
      (mn.map fun v => (Length.dp v).toPx density)
      (mx.map fun v => (Length.dp v).toPx density)
      req
  | .fill ax f => .fill ax f
  | .fillParentMax ax f => .fillParentMax ax f
  | .intrinsic ax isMax => .intrinsic ax isMax
  | .offset dx dy =>
    .offset ((Length.dp dx).toPx density) ((Length.dp dy).toPx density)
  | .draw tag => .draw tag
  | .clickable tag => .clickable tag
  | .scroll ax => .scroll ax

private def scaleArrangeDp (density : Rat) : Arrange → Arrange
  | .aligned a sp => .aligned a ((Length.dp sp).toPx density)
  | .spaceBetween => .spaceBetween
  | .spaceEvenly => .spaceEvenly
  | .spaceAround => .spaceAround

/-- 1. Compositional Modifier Chain Vectors (250 vectors: 15 targeted Compose laws + 235 seeded chains). -/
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

  -- 235 seeded random modifier chains
  let pads : Array Rat := #[0, 4, 8, 12, 20, 32]
  let dims : Array Rat := #[20, 40, 60, 80, 120, 180, 260, 340]
  let fracs : Array Rat := #[1/4, 1/2, 3/4, 1]
  for idx in List.range 235 do
    let maxW ← gPick #[80, 100, 160, 200, 300, 400, 500]
    let minW ← gPick #[0, 0, 0, 40, 80, 120]
    let minW := min minW maxW
    let maxH ← gPick #[60, 80, 120, 200, 300, 400]
    let minH ← gPick #[0, 0, 0, 30, 60, 100]
    let minH := min minH maxH
    let childW ← gPick #[0, 30, 70, 140, 220, 360]
    let childH ← gPick #[0, 20, 50, 110, 240]
    let nMods := 2 + (← gNat 5)
    let mut mods : List IdealMod := []
    for _ in List.range nMods do
      let kind ← gNat 6
      if kind == 0 then
        let pl ← gPick pads; let pt ← gPick pads; let pr ← gPick pads; let pb ← gPick pads
        mods := mods ++ [.padding pl pt pr pb]
      else if kind == 1 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let v ← gPick dims
        mods := mods ++ [.sizeIn ax (some v) (some v) false]
      else if kind == 2 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let lo ← gPick #[0, 30, 60, 100, 160]
        let hi ← gPick #[80, 140, 220, 320]
        let hi := max lo hi
        let req ← gPick #[false, false, true]
        mods := mods ++ [.sizeIn ax (some lo) (some hi) req]
      else if kind == 3 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        let f ← gPick fracs
        mods := mods ++ [.fill ax f]
      else if kind == 4 then
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        mods := mods ++ [.sizeIn ax (some (← gPick dims)) none (← gPick #[false, true])]
      else
        let ax ← gPick #[Axis.horizontal, Axis.vertical]
        mods := mods ++ [.sizeIn ax none (some (← gPick dims)) (← gPick #[false, true])]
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

/-- 2. Unified Axis-Polymorphic Linear Layout Vectors (250 vectors: 125 Row + 125 Column,
       covering all arrangements, SpaceBetween(n=1), weights, unbounded scroll, alignBy, GONE/INVISIBLE). -/
private def genLinearVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let arrs : Array Arrange := #[
    .aligned .start 0, .aligned .start 6, .aligned .center 8, .aligned .end_ 12,
    .spaceBetween, .spaceEvenly, .spaceAround
  ]
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]

  for idx in List.range 250 do
    let ax : Axis := if idx < 125 then .horizontal else .vertical
    let unboundedMain := idx % 10 == 9
    let maxW : Option Rat ←
      if ax == .horizontal && unboundedMain then pure none
      else pure (some (← gPick #[80, 120, 200, 300, 400, 520]))
    let minW0 : Rat ←
      if ax == .horizontal && unboundedMain then pure 0
      else gPick #[0, 0, 100, 200]
    let minW := match maxW with | none => minW0 | some mx => min minW0 mx
    let maxH : Option Rat ←
      if ax == .vertical && unboundedMain then pure none
      else pure (some (← gPick #[80, 100, 180, 260, 360, 480]))
    let minH0 : Rat ←
      if ax == .vertical && unboundedMain then pure 0
      else gPick #[0, 0, 80, 160]
    let minH := match maxH with | none => minH0 | some mx => min minH0 mx
    let arr ← if idx % 10 == 0 then pure Arrange.spaceBetween else gPick arrs
    let crossAlign ← gPick aligns
    let nItems ← if idx % 10 == 0 then pure 1 else do pure (1 + (← gNat 5))
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[20, 40, 60, 90, 130, 170]
      let ih ← gPick #[15, 30, 50, 80, 120]
      let useWt := (← gNat 4) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2, 3, 5], true))
        else pure none
      let useAlign := (← gNat 3) == 0 && !useWt
      let ab : Option Rat ←
        if useAlign then do pure (some (← gPick #[5, 12, 20, 35, 50]))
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

/-- 3. Collapsible & FitBox Vectors (150 vectors: 80 Collapsible incl. weighted items + 70 FitBox,
       testing priority selection, weighted explicit min-cost, INVISIBLE preservation, spacing,
       and explicit `selfHidden`). -/
private def genCollapsibleAndFitBoxVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let visPool : Array Visibility := #[.visible, .visible, .invisible, .gone]

  for idx in List.range 80 do
    let ax : Axis := if idx < 40 then .horizontal else .vertical
    let limit ← gPick #[40, 80, 120, 180, 240, 320, 420]
    let sp ← gPick #[0, 0, 8, 15, 20]
    let nItems := 1 + (← gNat 5)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[30, 50, 80, 120, 160]
      let ih ← gPick #[20, 40, 70, 110]
      let pr : Option Rat ←
        if (← gNat 4) == 0 then pure none
        else do pure (some (← gPick #[-5, 1, 5, 10, 25, 50, 100]))
      let useWt := (← gNat 4) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2, 3], true))
        else pure none
      let minMain : Rat ←
        if useWt then gPick #[0, 0, 30, 60, 100]
        else pure 0
      let minSz : Vec2 := if ax == .horizontal then ⟨minMain, 0⟩ else ⟨0, minMain⟩
      let v ← gPick visPool
      items := items ++ [{
        id := k + 2, size := ⟨iw, ih⟩, minSize := minSz,
        weight := wt, priority := pr, vis := v
      }]
    let r := collapsibleSelect ax limit sp items
    let itemStrs := items.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      let ms := match it.weight with
        | none => "-"
        | some _ =>
          let mv := it.minSize.main ax
          if mv == 0 then "-" else fmtDec mv
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{fmtOptDec it.priority},{fmtVis it.vis},{ws},{ms}"
    let spec := s!"C|{fmtAxis ax}|{fmtDec limit}|{fmtDec sp}|{String.intercalate ";" itemStrs}"
    let expVis := String.intercalate ";" (r.items.map fun it => s!"{it.id}:{fmtVis it.vis}")
    let sh := if r.selfHidden then "1" else "0"
    out := out ++ [(s!"col_{fmtAxis ax}_{idx}", spec, s!"{sh}|{expVis}")]

  for idx in List.range 70 do
    let maxW ← gPick #[40, 90, 140, 220, 350]
    let maxH ← gPick #[30, 80, 140, 220]
    let nItems := 1 + (← gNat 5)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[35, 60, 100, 180, 300]
      let ih ← gPick #[25, 50, 90, 160, 240]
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

/-- 4. Dual-Box Animation & Top-Down Tick Vectors (100 deterministic multi-step timelines). -/
private def genAnimVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  -- Scenario A: 50 linear geometry retargeting & ancestor-descendant POS_ROOT timelines
  for idx in List.range 50 do
    let x0 : Rat := (← gPick #[0, 10, 20, 50, 80])
    let x1 : Rat := (← gPick #[60, 100, 160, 240, 320])
    let x2 : Rat := (← gPick #[0, 40, 120, 180, 300, 400])
    let childX : Rat := (← gPick #[0, 5, 10, 25, 40])
    let dur : Rat := (← gPick #[100, 200, 400])
    let tMidFrac : Rat := (← gPick #[1/5, 1/4, 2/5, 1/2, 3/4])
    let tMid : Rat := dur * tMidFrac
    let tAfter : Rat := tMid + dur / 2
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

  -- Scenario B: 50 C0 opacity reversal timelines (VISIBLE -> GONE -> VISIBLE at tRev)
  for idx in List.range 50 do
    let dur : Rat := (← gPick #[100, 150, 200, 250, 300, 400, 500, 600, 800, 1000])
    let tRevFrac : Rat := (← gPick #[1/10, 3/20, 1/5, 1/4, 3/10, 2/5, 1/2, 3/5, 7/10, 4/5, 9/10])
    let halfFrac : Rat := (← gPick #[1/4, 1/2, 3/4])
    let tRev : Rat := dur * tRevFrac
    let tHalf : Rat := tRev + dur * halfFrac
    let tDone : Rat := tRev + dur
    let pt0 := PresenceTrack.steady .visible
    let pt1 := pt0.retarget .gone 0 dur linearEasing 0
    let pt2 := pt1.retarget .visible 0 dur linearEasing tRev
    let spec := s!"P|{fmtDec dur},{fmtDec tRev},{fmtDec tHalf},{fmtDec tDone}"
    let exp := s!"{fmtDec (pt1.alpha tRev)},{fmtDec (pt2.alpha tRev)},{fmtDec (pt2.alpha tHalf)},{fmtDec (pt2.alpha tDone)}"
    out := out ++ [(s!"anim_pres_{idx}", spec, exp)]
  pure out

/-- 5. Hit-Testing Vectors (100 vectors: 50 modifier-chain coordinator-frame probes +
       50 zOrderHitTest overlapping-sibling probes). -/
private def genHitTestVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let pads : Array Rat := #[0, 10, 16, 24]
  let offs : Array Rat := #[-20, -10, 0, 15, 25, 40]
  let dims : Array Rat := #[40, 60, 80, 120, 180]

  -- Part A: 50 modifier-chain interactive hit-test vectors (4 probe points each = 200 probes)
  for idx in List.range 50 do
    let maxW ← gPick #[100, 160, 240]
    let maxH ← gPick #[80, 120, 200]
    let pl ← gPick pads; let pt ← gPick pads
    let dx ← gPick offs; let dy ← gPick offs
    let w ← gPick dims; let h ← gPick #[40, 60, 80, 120]
    let req ← gPick #[false, false, true]
    let pattern ← gNat 4
    let mods : List IdealMod :=
      if pattern == 0 then
        -- offset before clickable
        [.padding pl pt pl pt, .offset dx dy, .clickable 1,
         .sizeIn .horizontal (some w) (some w) req,
         .sizeIn .vertical (some h) (some h) false]
      else if pattern == 1 then
        -- clickable before offset
        [.padding pl pt pl pt, .clickable 1, .offset dx dy,
         .sizeIn .horizontal (some w) (some w) req,
         .sizeIn .vertical (some h) (some h) false]
      else if pattern == 2 then
        -- clickable before padding
        [.clickable 1, .padding pl pt pl pt,
         .sizeIn .horizontal (some w) (some w) false,
         .sizeIn .vertical (some h) (some h) false]
      else
        -- required* overflow with clickable inside
        [.sizeIn .horizontal (some 80) (some 80) false,
         .sizeIn .horizontal (some 160) (some 160) true,
         .offset dx dy, .clickable 1,
         .sizeIn .vertical (some 60) (some 60) false]
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain (leafInner 0 0) mods c
    let probes : List (Rat × Rat) :=
      [ (pl + w / 2, pt + h / 2),                       -- un-offset interior (hits pattern 1/2, misses pattern 0 if |dx| large)
        (pl + dx + w / 2, pt + dy + h / 2),             -- offset-shifted interior (hits pattern 0/3, misses pattern 1 if |dx| large)
        (pl / 2, pt / 2),                               -- inside outer padding ring (hits pattern 2 clickable-before-padding)
        (res.w / 2, res.h / 2) ]                        -- outer box center (tests required overflow & offset shifts)
    let hits := probes.map fun (px, py) =>
      if res.hitRects.any (fun (_, r) => r.contains px py) then "1" else "0"
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let probeStr := String.intercalate ";" (probes.map fun (px, py) => s!"{fmtDec px},{fmtDec py}")
    let spec := s!"M|{fmtDec maxW},{fmtDec maxH}|{modStr}|{probeStr}"
    let exp := String.intercalate ";" hits
    out := out ++ [(s!"hit_mod_{idx}", spec, exp)]

  -- Part B: 50 z-order hit-test vectors (overlapping siblings with zIndex, vis, interactive)
  let zVals : Array Rat := #[-2, -1/2, 0, 0, 1/4, 1/2, 1, 2, 5]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]
  for idx in List.range 50 do
    let nItems := 2 + (← gNat 4)
    let mut placed : List PlacedChild := []
    for k in List.range nItems do
      let x ← gPick #[0, 10, 20, 40]
      let y ← gPick #[0, 10, 20, 30]
      let w ← gPick #[40, 60, 80, 100]
      let h ← gPick #[40, 60, 80]
      let z ← gPick zVals
      let v ← gPick visPool
      let inter ← gPick #[true, true, false]
      placed := placed ++ [{
        id := k + 2, rect := ⟨x, y, w, h⟩, vis := v, zIndex := z, interactive := inter
      }]
    let px ← gPick #[15, 25, 35, 55, 75]
    let py ← gPick #[15, 25, 35, 55]
    let hitId := zOrderHitTest placed px py
    let itemStrs := placed.map fun ch =>
      let is := if ch.interactive then "1" else "0"
      s!"{ch.id},{fmtDec ch.rect.x},{fmtDec ch.rect.y},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtDec ch.zIndex},{fmtVis ch.vis},{is}"
    let spec := s!"Z|{fmtDec px},{fmtDec py}|{String.intercalate ";" itemStrs}"
    let exp := match hitId with | none => "-" | some id => s!"{id}"
    out := out ++ [(s!"hit_z_{idx}", spec, exp)]
  pure out

/-- 6. DP Density Scaling Vectors (80 vectors: 40 DP modifier chains + 40 DP linear containers
       evaluated via `Length.toPx` at density ∈ {1.5, 2.0, 2.5, 3.0}). -/
private def genDensityVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let densities : Array Rat := #[3/2, 2, 5/2, 3]
  let pads : Array Rat := #[0, 4, 8, 12, 16]
  let dims : Array Rat := #[20, 40, 60, 80, 100]

  -- Part A: 40 DP modifier chains
  for idx in List.range 40 do
    let dens ← gPick densities
    let maxW ← gPick #[300, 400, 600]
    let maxH ← gPick #[240, 360, 500]
    let pl ← gPick pads; let pt ← gPick pads; let pr ← gPick pads; let pb ← gPick pads
    let w ← gPick dims; let h ← gPick dims
    let useIn := (← gNat 2) == 0
    let modsDp : List IdealMod ←
      if useIn then do
        let lo ← gPick #[20, 40, 60]
        let hi ← gPick #[80, 120, 160]
        let req ← gPick #[false, true]
        pure [.padding pl pt pr pb, .sizeIn .horizontal (some lo) (some hi) req,
              .sizeIn .vertical (some h) (some h) false]
      else do
        let frac ← gPick #[1/2, 3/4, 1]
        if (← gNat 2) == 0 then
          pure [.padding pl pt pr pb, .sizeIn .horizontal (some w) (some w) false,
                .sizeIn .vertical (some h) (some h) false]
        else
          pure [.padding pl pt pr pb, .fill .horizontal frac,
                .sizeIn .vertical (some h) (some h) false]
    let modsPx := modsDp.map (scaleModDp dens)
    let inner : IdealConstraints → PlaceResult := fun c =>
      let iw := c.horiz.clampVal 0
      let ih := c.vert.clampVal 0
      { w := iw, h := ih, contentW := iw, contentH := ih }
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain inner modsPx c
    let modStr := String.intercalate ";" (modsDp.map fmtMod)
    let spec := s!"DM|{fmtDec dens}|{fmtDec maxW},{fmtDec maxH}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec res.contentW},{fmtDec res.contentH},{fmtDec res.contentOrigin.x},{fmtDec res.contentOrigin.y}"
    out := out ++ [(s!"dp_mod_{idx}", spec, exp)]

  -- Part B: 40 DP linear containers (Row & Column with DP children and DP spacedBy)
  let arrs : Array Arrange := #[.aligned .start 8, .aligned .center 10, .aligned .end_ 6, .spaceBetween]
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .invisible, .gone]
  for idx in List.range 40 do
    let dens ← gPick densities
    let ax : Axis := if idx < 20 then .horizontal else .vertical
    let maxW ← gPick #[360, 480, 600]
    let maxH ← gPick #[300, 420, 540]
    let arrDp ← gPick arrs
    let arrPx := scaleArrangeDp dens arrDp
    let crossAlign ← gPick aligns
    let nItems := 2 + (← gNat 3)
    let mut itemsDp : List IdealItem := []
    let mut itemsPx : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[20, 30, 40, 60]
      let ih ← gPick #[16, 24, 36, 48]
      let useWt := (← gNat 4) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2], true))
        else pure none
      let v ← gPick visPool
      itemsDp := itemsDp ++ [{ id := k + 2, size := ⟨iw, ih⟩, weight := wt, vis := v }]
      itemsPx := itemsPx ++ [{
        id := k + 2,
        size := ⟨(Length.dp iw).toPx dens, (Length.dp ih).toPx dens⟩,
        weight := wt, vis := v
      }]
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := measureLinear ax arrPx crossAlign itemsPx c
    let itemStrs := itemsDp.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{ws},{fmtVis it.vis}"
    let spec := s!"DL|{fmtDec dens}|{fmtAxis ax}|{fmtDec maxW},{fmtDec maxH}|{fmtArrange arrDp}|{fmtAlign crossAlign}|{String.intercalate ";" itemStrs}"
    let chStrs := res.children.map fun ch =>
      s!"{ch.id}:{fmtDec ch.rect.x},{fmtDec ch.rect.y},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtVis ch.vis}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h}|{String.intercalate ";" chStrs}"
    out := out ++ [(s!"dp_lin_{fmtAxis ax}_{idx}", spec, exp)]
  pure out

/-- 7. Nested Two-Level Container Vectors (70 vectors: 35 Column-of-Rows + 35 Row-of-Columns
       with outer/mid padding, weights, spacedBy, GONE/INVISIBLE, composed via `evalModChain` +
       `measureLinear`). -/
private def genNestedVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let arrs : Array Arrange := #[.aligned .start 0, .aligned .center 6, .aligned .end_ 8, .spaceBetween]
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]

  for idx in List.range 70 do
    let outerAx : Axis := if idx < 35 then .vertical else .horizontal
    let innerAx : Axis := outerAx.other
    let outerMaxW ← gPick #[240, 320, 420]
    let outerMaxH ← gPick #[240, 320, 420]
    let outerPad ← gPick #[0, 8, 12]
    let outerArr ← gPick arrs
    let outerCross ← gPick aligns
    let nMid := 2 + (← gNat 2) -- 2 or 3 inner containers

    let innerMaxW := max 0 (outerMaxW - 2 * outerPad)
    let innerMaxH := max 0 (outerMaxH - 2 * outerPad)

    -- Generate each mid container (with fixed cross/main or wrap, padding, and 2-3 leaf children)
    let mut midSpecs : List String := []
    let mut midItems : List IdealItem := []
    let mut midChildSpecs : List (Nat × Rat × PlaceResult) := []
    let mut nextId : Nat := 2

    for _ in List.range nMid do
      let midId := nextId
      nextId := nextId + 1
      let midPad ← gPick #[0, 4, 8]
      let midArr ← gPick arrs
      let midCross ← gPick aligns
      let midVis ← gPick #[Visibility.visible, Visibility.visible, Visibility.visible, Visibility.gone]
      let nLeaves := 2 + (← gNat 2)
      let mut leaves : List IdealItem := []
      for _ in List.range nLeaves do
        let lid := nextId
        nextId := nextId + 1
        let lw ← gPick #[20, 40, 60, 80]
        let lh ← gPick #[16, 28, 44, 60]
        let lv ← gPick visPool
        leaves := leaves ++ [{ id := lid, size := ⟨lw, lh⟩, vis := lv }]
      -- Each mid container is measured with loose bounds matching outer's Pass-1 cross bound
      -- (and explicit main size from its padded inner linear measurement; no outer weights so
      -- each mid container's single-pass measurement is exact under outer's remaining budget
      -- whenever sum <= available — we pick modest leaf sizes or clamp against remaining).
      let midMods : List IdealMod := if midPad > 0 then [.padding midPad midPad midPad midPad] else []
      let leafStrs := leaves.map fun lf =>
        s!"{lf.id},{fmtDec lf.size.x},{fmtDec lf.size.y},{fmtVis lf.vis}"
      midSpecs := midSpecs ++ [s!"{midId},{fmtDec midPad},{fmtArrange midArr},{fmtAlign midCross},{fmtVis midVis}@{String.intercalate "/" leafStrs}"]
      -- Measure mid container under (0..innerMaxW, 0..innerMaxH)
      let midRes := evalModChain (measureLinear innerAx midArr midCross leaves) midMods
        ⟨⟨0, some innerMaxW⟩, ⟨0, some innerMaxH⟩, (none, none)⟩
      midItems := midItems ++ [{ id := midId, size := ⟨midRes.w, midRes.h⟩, vis := midVis }]
      midChildSpecs := midChildSpecs ++ [(midId, midPad, midRes)]

    -- Guard against sequential Pass-1 remaining-main clamping differing from pre-measured midRes:
    -- ensure sum of non-gone mid main sizes + gaps fits inside outer's inner main limit.
    let activeMids := midItems.filter fun it => !it.vis.isGone
    let sumMidMain := activeMids.foldl (fun acc it => acc + it.size.main outerAx) (0 : Rat)
    let outerGaps := if activeMids.length ≤ 1 then 0 else ((activeMids.length - 1 : Nat) : Rat) * outerArr.measureSpacing
    let neededMain := sumMidMain + outerGaps + 2 * outerPad
    let effMaxW := if outerAx == .horizontal then max outerMaxW neededMain else outerMaxW
    let effMaxH := if outerAx == .vertical then max outerMaxH neededMain else outerMaxH
    let outerMods : List IdealMod := if outerPad > 0 then [.padding outerPad outerPad outerPad outerPad] else []
    let outerRes := evalModChain (measureLinear outerAx outerArr outerCross midItems) outerMods
      ⟨⟨0, some effMaxW⟩, ⟨0, some effMaxH⟩, (none, none)⟩

    -- Notice: outerRes.children are shifted by `outerPad` in IdealSpec, whereas Java's ComponentMeasure
    -- stores child coordinates relative to the parent's inner content origin (`outerPad` is on contentOrigin).
    let outerChStrs := outerRes.children.map fun ch =>
      let lx := ch.rect.x - outerPad
      let ly := ch.rect.y - outerPad
      s!"{ch.id}:{fmtDec lx},{fmtDec ly},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtVis ch.vis}"
    let mut leafExpStrs : List String := []
    for (midId, midPad, midRes) in midChildSpecs do
      let midIsActive := outerRes.children.any fun ch => ch.id == midId
      if midIsActive then
        for lch in midRes.children do
          let lx := lch.rect.x - midPad
          let ly := lch.rect.y - midPad
          leafExpStrs := leafExpStrs ++ [s!"{lch.id}:{fmtDec lx},{fmtDec ly},{fmtDec lch.rect.w},{fmtDec lch.rect.h},{fmtVis lch.vis}"]

    let spec := s!"{fmtAxis outerAx}|{fmtDec effMaxW},{fmtDec effMaxH}|{fmtDec outerPad}|{fmtArrange outerArr}|{fmtAlign outerCross}|{String.intercalate ";" midSpecs}"
    let exp := s!"{fmtDec outerRes.w},{fmtDec outerRes.h}|{String.intercalate ";" outerChStrs}|{String.intercalate ";" leafExpStrs}"
    out := out ++ [(s!"nest_{fmtAxis outerAx}_{idx}", spec, exp)]
  pure out

/-- 8. BoxLayout Vectors (100 vectors: all 9 alignment pairs, fixed/wrap container bounds,
       fractional `fillMaxWidth`/`fillMaxHeight`, `VISIBLE`/`INVISIBLE`/`GONE` children). -/
private def genBoxVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]
  let fracs : Array (Option Rat) := #[none, none, none, some (1/2), some (3/4), some 1]
  for idx in List.range 100 do
    let hAlign := aligns[idx % 3]!
    let vAlign := aligns[(idx / 3) % 3]!
    let minW ← gPick #[0, 0, 80, 140]
    let maxW ← gPick #[180, 240, 320]
    let minH ← gPick #[0, 0, 60, 120]
    let maxH ← gPick #[160, 220, 300]
    let effMinW := min minW maxW
    let effMinH := min minH maxH
    let nItems := 1 + (← gNat 4)
    let mut items : List BoxItem := []
    for k in List.range nItems do
      let iw ← gPick #[20, 40, 80, 120, 220]
      let ih ← gPick #[20, 40, 70, 110, 200]
      let fw ← gPick fracs
      let fh ← gPick fracs
      let v ← gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, fillW := fw, fillH := fh, vis := v }]
    let c : IdealConstraints := ⟨⟨effMinW, some maxW⟩, ⟨effMinH, some maxH⟩, (none, none)⟩
    let res := measureBox hAlign vAlign items c
    let itemStrs := items.map fun it =>
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{fmtOptDec it.fillW},{fmtOptDec it.fillH},{fmtVis it.vis}"
    let chStrs := res.children.map fun ch =>
      s!"{ch.id}:{fmtDec ch.rect.x},{fmtDec ch.rect.y},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtVis ch.vis}"
    let spec := s!"{fmtDec effMinW},{fmtDec maxW},{fmtDec effMinH},{fmtDec maxH}|{fmtAlign hAlign},{fmtAlign vAlign}|{String.intercalate ";" itemStrs}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h}|{String.intercalate ";" chStrs}"
    out := out ++ [(s!"box_{idx}", spec, exp)]
  pure out

/-- 9. FlowLayout Vectors (150 vectors: multi-row wrapping, `maxItemsInEachRow`, `maxLines`,
       `spacedBy`, weighted rows with optional minW, `SPACE_*`, vertical alignment, `GONE`/`INVISIBLE`). -/
private def genFlowVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let arrs : Array Arrange := #[
    .aligned .start 0, .aligned .start 8, .aligned .center 6,
    .aligned .end_ 10, .spaceBetween, .spaceEvenly, .spaceAround
  ]
  let aligns : Array Align := #[.start, .center, .end_]
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]
  for idx in List.range 150 do
    let maxW ← gPick #[120, 180, 240, 320]
    let maxH ← gPick #[60, 100, 160, 260]
    let minW ← gPick #[0, 0, 100]
    let minH ← gPick #[0, 0, 80]
    let effMinW := min minW maxW
    let effMinH := min minH maxH
    let hArr ← gPick arrs
    let vAlign ← gPick aligns
    let maxItems ← gPick #[1, 2, 3, 4, 99]
    let maxLines ← gPick #[1, 2, 3, 99]
    let nItems := 2 + (← gNat 6)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[30, 50, 70, 100, 140]
      let ih ← gPick #[20, 30, 45, 60]
      let useWt := (← gNat 5) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2, 3], true)) else pure none
      let minMainW : Rat ←
        if useWt then gPick #[0, 20, 40, 60] else pure 0
      let v ← gPick visPool
      items := items ++ [{
        id := k + 2, size := ⟨iw, ih⟩, minSize := ⟨minMainW, ih⟩, weight := wt, vis := v
      }]
    let c : IdealConstraints := ⟨⟨effMinW, some maxW⟩, ⟨effMinH, some maxH⟩, (none, none)⟩
    let res := measureFlow hArr vAlign maxItems maxLines items c
    let itemStrs := items.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      let mws := match it.weight with | none => "-" | some _ => if it.minSize.x > 0 then fmtDec it.minSize.x else "-"
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{ws},{mws},{fmtVis it.vis}"
    let chStrs := res.children.map fun ch =>
      s!"{ch.id}:{fmtDec ch.rect.x},{fmtDec ch.rect.y},{fmtDec ch.rect.w},{fmtDec ch.rect.h},{fmtVis ch.vis}"
    let spec := s!"{fmtDec effMinW},{fmtDec maxW},{fmtDec effMinH},{fmtDec maxH}|{fmtArrange hArr}|{fmtAlign vAlign}|{maxItems},{maxLines}|{String.intercalate ";" itemStrs}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h}|{String.intercalate ";" chStrs}"
    out := out ++ [(s!"flow_{idx}", spec, exp)]
  pure out

/-- 10. Paint-Phase Draw Frame Vectors (100 vectors from `evalModChain.drawRects`: interleaved
        `padding`, `offset`, `sizeIn`, `required*` overflow centering, `fill`, and 2–3 `.draw tag`
        decorators verified directly against `ComponentModifiers.paintCompositional`). -/
private def genDrawFrameVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let pads : Array Rat := #[0, 6, 10, 16, 20]
  let offs : Array Rat := #[-15, -5, 0, 8, 18]
  let dims : Array Rat := #[30, 60, 100, 150, 200]
  for idx in List.range 100 do
    let maxW ← gPick #[120, 180, 240]
    let maxH ← gPick #[100, 160, 220]
    let childW ← gPick #[0, 40, 80]
    let childH ← gPick #[0, 30, 60]
    let p1l ← gPick pads; let p1t ← gPick pads; let p1r ← gPick pads; let p1b ← gPick pads
    let p2 ← gPick pads
    let dx ← gPick offs; let dy ← gPick offs
    let reqW ← gPick dims; let reqH ← gPick dims
    let isReq ← gPick #[false, true]
    let shape ← gNat 4
    let mods : List IdealMod :=
      match shape with
      | 0 =>
        [.draw 1, .padding p1l p1t p1r p1b, .draw 2, .padding p2 p2 p2 p2, .draw 3,
         .sizeIn .horizontal (some reqW) (some reqW) isReq,
         .sizeIn .vertical (some reqH) (some reqH) false]
      | 1 =>
        [.padding p1l p1t p1r p1b, .draw 1, .offset dx dy, .draw 2,
         .sizeIn .horizontal (some reqW) (some reqW) isReq,
         .sizeIn .vertical (some reqH) (some reqH) isReq, .draw 3]
      | 2 =>
        [.offset dx dy, .draw 1, .padding p1l p1t p1r p1b,
         .sizeIn .horizontal (some reqW) (some reqW) true, .draw 2,
         .sizeIn .vertical (some reqH) (some reqH) false]
      | _ =>
        [.draw 1, .fill .horizontal (1/2), .padding p1l p1t p1r p1b, .draw 2,
         .offset dx dy, .sizeIn .vertical (some reqH) (some reqH) isReq, .draw 3]
    let inner : IdealConstraints → PlaceResult := fun c =>
      let iw := c.horiz.clampVal childW
      let ih := c.vert.clampVal childH
      { w := iw, h := ih, contentW := iw, contentH := ih }
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain inner mods c
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let drStrs := res.drawRects.map fun (t, r) =>
      s!"{t}:{fmtDec r.x},{fmtDec r.y},{fmtDec r.w},{fmtDec r.h}"
    let spec := s!"{fmtDec maxW},{fmtDec maxH}|{fmtDec childW},{fmtDec childH}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h}|{String.intercalate ";" drStrs}"
    out := out ++ [(s!"draw_{idx}", spec, exp)]
  pure out

/-- 11. Scroll Vectors (50 vectors from `evalModChain.scrollMax`: H & V scroll containers with
        outer padding, constrained viewport bounds, overflowing & underflowing inner content). -/
private def genScrollVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let pads : Array Rat := #[0, 8, 16]
  let contentDims : Array Rat := #[40, 80, 120, 200, 320, 480]
  for idx in List.range 50 do
    let ax : Axis := if idx < 25 then .horizontal else .vertical
    let maxW ← gPick #[120, 180, 240]
    let maxH ← gPick #[100, 160, 220]
    let pad ← gPick pads
    let cw ← gPick contentDims
    let ch ← gPick contentDims
    let innerPad ← gPick #[0, 10]
    let mods : List IdealMod :=
      (if pad > 0 then [.padding pad pad pad pad] else []) ++
      [.scroll ax] ++
      (if innerPad > 0 then [.padding innerPad innerPad innerPad innerPad] else [])
    let inner : IdealConstraints → PlaceResult := fun c =>
      let iw := c.horiz.clampVal cw
      let ih := c.vert.clampVal ch
      { w := iw, h := ih, contentW := iw, contentH := ih }
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain inner mods c
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let sMax := if ax == .horizontal then res.scrollMax.x else res.scrollMax.y
    let contentDim := if ax == .horizontal then res.contentW + 2 * innerPad else res.contentH + 2 * innerPad
    let spec := s!"{fmtAxis ax}|{fmtDec maxW},{fmtDec maxH}|{fmtDec cw},{fmtDec ch}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec sMax},{fmtDec contentDim}"
    out := out ++ [(s!"scroll_{fmtAxis ax}_{idx}", spec, exp)]
  pure out

/-- 12. `StateLayout` Cross-State Handoff & Multi-State Transition Vectors (100 vectors:
        50 two-state first-transition + mid-transition relayout timelines +
        50 three-state mid-flight handoff C0-continuity timelines). -/
private def genStateTransitionVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let aligns : Array Align := #[.start, .center, .end_]
  let boxRect (cw ch : Rat) (ha va : Align) (bw bh : Rat) : Rect :=
    ⟨ha.offset cw bw, va.offset ch bh, bw, bh⟩

  -- Part A: 50 two-state first-transition + unrelated mid-transition relayout timelines
  for idx in List.range 50 do
    let cw ← gPick #[240, 300, 360]
    let ch ← gPick #[180, 240, 300]
    let ha0 ← gPick aligns; let va0 ← gPick aligns
    let bw0 ← gPick #[40, 60, 80, 120]
    let bh0 ← gPick #[40, 60, 80]
    let ha1 ← gPick aligns; let va1 ← gPick aligns
    let bw1 ← gPick #[50, 70, 100, 140]
    let bh1 ← gPick #[50, 80, 110]
    let dur : Rat := (← gPick #[100, 200, 400])
    let frac : Rat := (← gPick #[1/5, 1/4, 2/5, 1/2, 3/4])
    let tSwitch : Rat := 100
    let tMid : Rat := tSwitch + dur * frac
    let tDone : Rat := tSwitch + dur
    let b0 := boxRect cw ch ha0 va0 bw0 bh0
    let b1 := boxRect cw ch ha1 va1 bw1 bh1
    let s0 := (StateLayoutDriver.init 2).measureAndLayout ⟨some b0, .visible⟩ true dur dur linearEasing 0
    let s1 := (s0.switchState 1).measureAndLayout ⟨some b1, .visible⟩ true dur dur linearEasing tSwitch
    let pStart := s1.activePresentedBox tSwitch
    let pMid := s1.activePresentedBox tMid
    let sRel := s1.measureAndLayout ⟨some b1, .visible⟩ true dur dur linearEasing tMid
    let pAfterRel := sRel.activePresentedBox tMid
    let pDone := sRel.activePresentedBox tDone
    let spec :=
      s!"F|{fmtDec cw},{fmtDec ch}|{fmtAlign ha0},{fmtAlign va0},{fmtDec bw0},{fmtDec bh0}|" ++
      s!"{fmtAlign ha1},{fmtAlign va1},{fmtDec bw1},{fmtDec bh1}|" ++
      s!"{fmtDec dur},{fmtDec tSwitch},{fmtDec tMid},{fmtDec tDone}"
    let exp :=
      s!"{fmtRectOpt pStart};{fmtRectOpt pMid};{fmtRectOpt pAfterRel};{fmtRectOpt pDone}"
    out := out ++ [(s!"state_first_{idx}", spec, exp)]

  -- Part B: 50 three-state mid-flight handoff timelines (0 -> 1 interrupted at tCut into 1 -> 2)
  for idx in List.range 50 do
    let cw ← gPick #[240, 300, 360]
    let ch ← gPick #[180, 240, 300]
    let ha0 ← gPick aligns; let va0 ← gPick aligns
    let bw0 ← gPick #[40, 60, 80]
    let bh0 ← gPick #[40, 60]
    let ha1 ← gPick aligns; let va1 ← gPick aligns
    let bw1 ← gPick #[60, 90, 120]
    let bh1 ← gPick #[50, 80]
    let ha2 ← gPick aligns; let va2 ← gPick aligns
    let bw2 ← gPick #[40, 70, 100]
    let bh2 ← gPick #[40, 70, 100]
    let dur : Rat := (← gPick #[100, 200, 400])
    let frac : Rat := (← gPick #[1/5, 1/4, 2/5, 1/2, 3/4])
    let t1 : Rat := 100
    let tCut : Rat := t1 + dur * frac
    let tMid2 : Rat := tCut + dur / 2
    let tDone2 : Rat := tCut + dur
    let b0 := boxRect cw ch ha0 va0 bw0 bh0
    let b1 := boxRect cw ch ha1 va1 bw1 bh1
    let b2 := boxRect cw ch ha2 va2 bw2 bh2
    let s0 := (StateLayoutDriver.init 3).measureAndLayout ⟨some b0, .visible⟩ true dur dur linearEasing 0
    let s1 := (s0.switchState 1).measureAndLayout ⟨some b1, .visible⟩ true dur dur linearEasing t1
    let pBeforeCut := s1.activePresentedBox tCut
    let s2 := (s1.switchState 2).measureAndLayout ⟨some b2, .visible⟩ true dur dur linearEasing tCut
    let pAtCut := s2.activePresentedBox tCut
    let pMid2 := s2.activePresentedBox tMid2
    let pDone2 := s2.activePresentedBox tDone2
    let spec :=
      s!"M|{fmtDec cw},{fmtDec ch}|{fmtAlign ha0},{fmtAlign va0},{fmtDec bw0},{fmtDec bh0}|" ++
      s!"{fmtAlign ha1},{fmtAlign va1},{fmtDec bw1},{fmtDec bh1}|" ++
      s!"{fmtAlign ha2},{fmtAlign va2},{fmtDec bw2},{fmtDec bh2}|" ++
      s!"{fmtDec dur},{fmtDec t1},{fmtDec tCut},{fmtDec tMid2},{fmtDec tDone2}"
    let exp :=
      s!"{fmtRectOpt pBeforeCut};{fmtRectOpt pAtCut};{fmtRectOpt pMid2};{fmtRectOpt pDone2}"
    out := out ++ [(s!"state_multi_{idx}", spec, exp)]
  pure out

/-- 13. Nested Same-Axis Collapsible & Multi-Frame Shrink-to-Zero Recovery Vectors (100 vectors:
        60 four-frame `(high → partial → zero → high)` nested `CollapsibleColumn`/`CollapsibleRow`
        sequences with padding, spacing, and priority reordering +
        40 four-frame `(wide → mid → tiny-self-hide → wide)` `StatefulFitBox` recovery sequences). -/
private def genNestedCollapsibleVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []

  -- Part A: 60 four-frame nested same-axis Collapsible sequences (`NC`)
  for idx in List.range 60 do
    let ax : Axis := if idx < 35 then .vertical else .horizontal
    let outerSp ← gPick #[0, 4, 8]
    let padSide ← gPick #[0, 8, 12, 24]
    let padMain : Rat := 2 * padSide
    let innerSp ← gPick #[0, 4, 6]
    let usePrio := (idx % 3) != 0
    let nestedFirst := (idx % 2) == 1 && usePrio

    let hdrMain ← gPick #[40, 60, 90]
    let subMain ← gPick #[30, 50, 80]
    let hasSecondLeaf := (← gNat 2) == 0
    let nInner := 4 + (← gNat 5) -- 4..8 inner items
    let itemMain ← gPick #[20, 24, 32, 40]
    let crossDim : Rat := 120

    let makeSize (m : Rat) : Vec2 :=
      match ax with
      | .vertical => ⟨crossDim, m⟩
      | .horizontal => ⟨m, crossDim⟩

    let mut innerNodes : List CollapsibleNode := []
    let mut innerItems : List IdealItem := []
    for k in List.range nInner do
      let it : IdealItem := { id := 40 + k, size := makeSize itemMain }
      innerItems := innerItems ++ [it]
      innerNodes := innerNodes ++ [.leaf it]

    let leaf1Prio : Option Rat := if usePrio then some 10 else none
    let leaf2Prio : Option Rat := if usePrio then some 8 else none
    let nestedPrio : Option Rat := if usePrio then some 2 else none

    let leaf1 : CollapsibleNode :=
      .leaf { id := 10, size := makeSize hdrMain, priority := leaf1Prio }
    let leaf2 : CollapsibleNode :=
      .leaf { id := 11, size := makeSize subMain, priority := leaf2Prio }
    let nestedCh : CollapsibleNode :=
      .group 20 padMain innerSp nestedPrio .visible innerNodes

    let outerChildren : List CollapsibleNode :=
      if nestedFirst then
        if hasSecondLeaf then [nestedCh, leaf1, leaf2] else [nestedCh, leaf1]
      else
        if hasSecondLeaf then [leaf1, leaf2, nestedCh] else [leaf1, nestedCh]

    let fixedLeavesMain : Rat :=
      if hasSecondLeaf then hdrMain + outerSp + subMain else hdrMain
    let allInnerSpan : Rat :=
      (nInner : Rat) * itemMain + ((nInner - 1 : Nat) : Rat) * innerSp
    let fullNeed : Rat := fixedLeavesMain + outerSp + padMain + allInnerSpan
    let partialK : Nat := max 1 (nInner / 2)
    let partialInnerSpan : Rat :=
      (partialK : Rat) * itemMain + ((partialK - 1 : Nat) : Rat) * innerSp
    let limHigh : Rat := fullNeed + 40
    let limPartial : Rat := fixedLeavesMain + outerSp + padMain + partialInnerSpan + (itemMain / 2)
    let limZero : Rat :=
      if (idx % 4) == 0 then 10 -- hides ENTIRE outer container too!
      else fixedLeavesMain + padMain -- keeps fixed leaves, self-hides nested container!
    let limits : List Rat := [limHigh, limPartial, limZero, limHigh]

    let evalFrame (lim : Rat) : String :=
      let r := collapsibleSelectTree ax lim outerSp outerChildren
      let nestedSel := (r.selections.find? fun s => s.id == 20).getD default
      let keptIds := (nestedSel.children.filter (·.kept)).map (·.id)
      let keptCount := if nestedSel.kept then keptIds.length else 0
      let sh := if r.selfHidden then "1" else "0"
      let nk := if nestedSel.kept then "1" else "0"
      let idStr :=
        if nestedSel.kept then String.intercalate "," (keptIds.map toString) else "-"
      s!"{fmtDec r.usedMain},{sh},{nk},{keptCount},{idStr}"

    let fmtChild : CollapsibleNode → String
      | .leaf it =>
        s!"L:{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{fmtOptDec it.priority}"
      | .adaptive n pr =>
        s!"A:{n.id},{fmtOptDec pr}"
      | .group nid _ _ pr _ _ =>
        let inStr := String.intercalate "/" (innerItems.map fun it => s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y}")
        s!"N:{nid},{fmtOptDec pr}@{inStr}"

    let limStr := String.intercalate "," (limits.map fmtDec)
    let chStr := String.intercalate ";" (outerChildren.map fmtChild)
    let spec := s!"NC|{fmtAxis ax}|{fmtDec outerSp}|{fmtDec padSide},{fmtDec innerSp}|{limStr}|{chStr}"
    let exp := String.intercalate ";" (limits.map evalFrame)
    out := out ++ [(s!"nested_coll_{fmtAxis ax}_{idx}", spec, exp)]

  -- Part B: 40 four-frame `fitBoxSelect` shrink-to-zero recovery sequences (`FR`)
  for idx in List.range 40 do
    let nCand := 2 + (← gNat 3) -- 2..4 candidates with distinct widths & heights
    let mut cands : List IdealItem := []
    let baseW ← gPick #[240, 280, 320]
    let stepW ← gPick #[60, 80]
    for k in List.range nCand do
      let cw : Rat := max 40 (baseW - (k : Rat) * stepW)
      let ch ← gPick #[40, 60, 80, 100]
      cands := cands ++ [{ id := 10 + k, size := ⟨cw, ch⟩ }]
    let w0 : Rat := baseW + (← gPick #[20, -20, -60])
    let h0 ← gPick #[50, 70, 90, 120]
    let w1 : Rat := max 40 (baseW - (← gPick #[stepW, 2 * stepW]))
    let h1 ← gPick #[50, 70, 120]
    let wTiny : Rat := 20 -- smaller than EVERY candidate -> selfHidden = true!
    let wRec : Rat := baseW + 20
    let frames : List (Rat × Rat) := [(w0, h0), (w1, h1), (wTiny, 120), (wRec, 120)]
    let mut exps : List String := []
    for (fw, fh) in frames do
      let res := fitBoxSelect fw fh cands
      let selStr := match res.selectedId with | none => "-" | some id => s!"{id}"
      let hidStr := if res.selfHidden then "1" else "0"
      exps := exps ++ [s!"{selStr},{hidStr}"]
    let frameStr := String.intercalate ";" (frames.map fun (fw, fh) => s!"{fmtDec fw},{fmtDec fh}")
    let candStr := String.intercalate ";" (cands.map fun it => s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y}")
    let spec := s!"FR|{frameStr}|{candStr}"
    let exp := String.intercalate ";" exps
    out := out ++ [(s!"fitbox_rec_{idx}", spec, exp)]
  pure out

/-- 14. Multi-Frame Tree Layout, Ancestor Re-Entry Snap, Exit-Fade Painting & Live Animated
        Decorator Vectors (100 vectors:
        50 `FS` three-frame `FitBox` swap + exit-fade visibility + re-entry snap timelines via
        `fitBoxSelect` + `applyLayoutTree` / `paintVisibleIds` +
        50 `AD` live animated decorator bounds via `evalModChain` at `IdealComponent.presentedBox`
        + mid-flight relayout stability). -/
private def genMultiFrameTreeVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []

  -- Part A: 50 `FitBox` swap + exit-fade + ancestor re-entry snap timelines (`FS`)
  for idx in List.range 50 do
    let minWide ← gPick #[200, 240, 280]
    let w0 : Rat := minWide + (← gPick #[20, 60, 100])
    let w1 : Rat := minWide - (← gPick #[40, 60, 80])
    let w2 : Rat := minWide + (← gPick #[120, 160]) -- guaranteed distinct from w0!
    let hWide ← gPick #[60, 80, 100]
    let hNarrow ← gPick #[50, 70, 90]
    let cwWide ← gPick #[60, 80, 100]
    let chWide ← gPick #[20, 30, 40]
    let cwNarrow ← gPick #[40, 60, 80]
    let chNarrow ← gPick #[20, 30]
    let dur ← gPick #[100, 200]
    let visDur ← gPick #[100, 200, 400]
    let t0 : Rat := 0
    let t1 : Rat := 100
    let tMid : Rat := t1 + visDur / 2
    let tDone : Rat := t1 + visDur
    let t2 : Rat := tDone + 100

    let makeFrameMp (fw : Rat) : MeasureMap :=
      let cands : List IdealItem := [
        { id := 2, size := ⟨max minWide fw, hWide⟩ },
        { id := 3, size := ⟨fw, hNarrow⟩ }
      ]
      let sel := (fitBoxSelect fw 300 cands).selectedId
      if sel == some 2 then
        let bWide : Rect := ⟨0, 0, fw, hWide⟩
        let cWide : Rect := ⟨fw - cwWide, (hWide - chWide) / 2, cwWide, chWide⟩
        fun id => match id with
          | 1 => some ⟨some bWide, .visible⟩
          | 2 => some ⟨some bWide, .visible⟩
          | 20 => some ⟨some cWide, .visible⟩
          | 3 => some ⟨none, .gone⟩
          | _ => none
      else
        let bNarrow : Rect := ⟨0, 0, fw, hNarrow⟩
        let cNarrow : Rect := ⟨(fw - cwNarrow) / 2, (hNarrow - chNarrow) / 2, cwNarrow, chNarrow⟩
        fun id => match id with
          | 1 => some ⟨some bNarrow, .visible⟩
          | 2 => some ⟨none, .gone⟩
          | 3 => some ⟨some bNarrow, .visible⟩
          | 30 => some ⟨some cNarrow, .visible⟩
          | _ => none

    let initTree : IdealTree :=
      .node 1 IdealComponent.uninitialized [
        .node 2 IdealComponent.uninitialized [.node 20 IdealComponent.uninitialized []],
        .node 3 IdealComponent.uninitialized [.node 30 IdealComponent.uninitialized []]
      ]

    let tree0 := applyLayoutTree (makeFrameMp w0) true dur visDur linearEasing t0 initTree
    let tree1 := applyLayoutTree (makeFrameMp w1) true dur visDur linearEasing t1 tree0
    let tree2 := applyLayoutTree (makeFrameMp w2) true dur visDur linearEasing t2 tree1

    let (narrowChildBox1, wideChildBox1, midVis, doneVis, wideExitAlphaMid, narrowEnterAlphaMid) :=
      match tree1 with
      | .node 1 _ [.node 2 wideC [.node 20 wideChildC []], .node 3 narrowC [.node 30 narrowChildC []]] =>
        (narrowChildC.presentedBox t1, wideChildC.presentedBox t1,
         paintVisibleIds tMid tree1, paintVisibleIds tDone tree1,
         wideC.presence.alpha tMid, narrowC.presence.alpha tMid)
      | _ => (none, none, [], [], 0, 0)
    let (wideChildBox2, wideChildAnim2) :=
      match tree2 with
      | .node 1 _ [.node 2 _ [.node 20 wideChildC []], _] =>
        (wideChildC.presentedBox t2, wideChildC.geomAnim.isSome)
      | _ => (none, true)

    let fmtIds (ids : List Nat) : String := String.intercalate "," (ids.map toString)
    let spec :=
      s!"FS|{fmtDec minWide},{fmtDec w0},{fmtDec w1},{fmtDec w2}|" ++
      s!"{fmtDec hWide},{fmtDec cwWide},{fmtDec chWide}|" ++
      s!"{fmtDec hNarrow},{fmtDec cwNarrow},{fmtDec chNarrow}|" ++
      s!"{fmtDec dur},{fmtDec visDur},{fmtDec t1},{fmtDec tMid},{fmtDec tDone},{fmtDec t2}"
    let exp :=
      s!"{fmtRectOpt narrowChildBox1};{fmtRectOpt wideChildBox1};" ++
      s!"{fmtIds midVis};{fmtIds doneVis};" ++
      s!"{fmtDec wideExitAlphaMid},{fmtDec narrowEnterAlphaMid};" ++
      s!"{fmtRectOpt wideChildBox2},{if wideChildAnim2 then 1 else 0}"
    out := out ++ [(s!"fitbox_swap_{idx}", spec, exp)]

  -- Part B: 50 live animated decorator bounds + mid-flight relayout stability (`AD`)
  for idx in List.range 50 do
    let pl ← gPick #[4, 8, 12, 16]
    let pt ← gPick #[4, 8, 12, 16]
    let pr ← gPick #[4, 8, 12, 16]
    let pb ← gPick #[4, 8, 12, 16]
    let w0 ← gPick #[120, 160, 200, 280]
    let h0 ← gPick #[80, 100, 140, 180]
    let w1 ← gPick #[100, 180, 240, 320]
    let h1 ← gPick #[60, 120, 160, 220]
    let dur ← gPick #[100, 200, 400]
    let frac ← gPick #[1/4, 1/2, 3/4]
    let t0 : Rat := 0
    let t1 : Rat := 100
    let tMid : Rat := t1 + dur * frac
    let tDone : Rat := t1 + dur

    let b0 : Rect := ⟨0, 0, w0, h0⟩
    let b1 : Rect := ⟨0, 0, w1, h1⟩
    let c0 := IdealComponent.uninitialized.applyLayout ⟨some b0, .visible⟩ true dur dur linearEasing t0
    let c1 := c0.applyLayout ⟨some b1, .visible⟩ true dur dur linearEasing t1
    let cRel := c1.applyLayout ⟨some b1, .visible⟩ true dur dur linearEasing tMid

    let mods : List IdealMod := [.padding pl pt pr pb, .draw 1]
    let inner : IdealConstraints → PlaceResult := fun c =>
      let iw := c.horiz.clampVal 0
      let ih := c.vert.clampVal 0
      { w := iw, h := ih, contentW := iw, contentH := ih }
    let evalDec (c : IdealComponent) (t : Rat) : Rect :=
      match c.presentedBox t with
      | some pbRect =>
        let res := evalModChain inner mods
          ⟨⟨pbRect.w, some pbRect.w⟩, ⟨pbRect.h, some pbRect.h⟩, (none, none)⟩
        match res.drawRects with
        | (_, r) :: _ => r
        | [] => ⟨0, 0, 0, 0⟩
      | none => ⟨0, 0, 0, 0⟩

    let dMid := evalDec c1 tMid
    let dAfterRel := evalDec cRel tMid
    let dDone := evalDec cRel tDone
    let fmtR (r : Rect) : String := s!"{fmtDec r.x},{fmtDec r.y},{fmtDec r.w},{fmtDec r.h}"
    let spec :=
      s!"AD|{fmtDec pl},{fmtDec pt},{fmtDec pr},{fmtDec pb}|" ++
      s!"{fmtDec w0},{fmtDec h0}|{fmtDec w1},{fmtDec h1}|" ++
      s!"{fmtDec dur},{fmtDec t1},{fmtDec tMid},{fmtDec tDone}"
    let exp := s!"{fmtR dMid};{fmtR dAfterRel};{fmtR dDone}"
    out := out ++ [(s!"anim_dec_{idx}", spec, exp)]
  pure out

/-- 15. Custom Visibility Paint Dispatch & Sequencing Vectors (100 vectors evaluated directly via
        core `PresenceTrack` (`retarget`, `inFrozenDelay`, `progress`, `isDone`):
        60 `CE` full `VISIBLE → GONE → VISIBLE` round-trips across all 4 `(exitSeq, enterSeq)`
        pairs `{CONCURRENT, BEFORE} × {CONCURRENT, AFTER}` verifying sibling layout hold/collapse,
        `AFTER` frozen delay, exact `@progress`, and `DrawContent` `saveLayer`/`drawRect` painting +
        40 `CR` mid-flight custom exit interrupted back to `VISIBLE` verifying `DrawContent`
        continuity and reversal progress). -/
private def genCustomVisibilityVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let evalPaint (pt : PresenceTrack) (targetVis : Visibility) (isEnter : Bool) (t : Rat) : String :=
    if pt.isDone t then
      if targetVis == .visible then "D" else "N"
    else if pt.inFrozenDelay t then
      if isEnter then "N" else "D"
    else
      s!"C:{fmtDec (pt.progress t)}:1"

  -- Part A: 60 full exit + enter round-trips (`CE`)
  let exitSeqs : Array String := #["C", "B"]
  let enterSeqs : Array String := #["C", "A"]
  for idx in List.range 60 do
    let exitSeq := exitSeqs[idx % 2]!
    let enterSeq := enterSeqs[(idx / 2) % 2]!
    let cardW ← gPick #[200, 260, 300]
    let cardH ← gPick #[40, 64, 80]
    let motDur ← gPick #[200, 400, 600]
    let visDur ← gPick #[400, 600, 1000]
    let exitFrac ← gPick #[1/4, 1/2, 3/4]
    let enterFrac ← gPick #[1/4, 1/2, 3/4]

    let tExit0 : Rat := 1000
    let tExitMid : Rat := tExit0 + visDur * exitFrac
    let tExitDone : Rat := tExit0 + visDur
    let tEnter0 : Rat := tExitDone + 400
    let enterDelay : Rat := if enterSeq == "A" then motDur else 0
    let tEnterEarly : Rat :=
      if enterSeq == "A" then tEnter0 + motDur / 2 else tEnter0 + visDur / 4
    let tEnterMid : Rat := tEnter0 + enterDelay + visDur * enterFrac
    let tEnterDone : Rat := tEnter0 + enterDelay + visDur

    let ptExit := (PresenceTrack.steady .visible).retarget .gone 0 visDur linearEasing tExit0
    let sibYExitMid : Rat := if exitSeq == "B" && !ptExit.isDone tExitMid then cardH else 0
    let actExitMid := evalPaint ptExit .gone false tExitMid
    let sibYExitDone : Rat := if exitSeq == "B" && !ptExit.isDone tExitDone then cardH else 0
    let actExitDone := evalPaint ptExit .gone false tExitDone

    let ptEnter := (PresenceTrack.steady .gone).retarget .visible enterDelay visDur linearEasing tEnter0
    let actEnterEarly := evalPaint ptEnter .visible true tEnterEarly
    let actEnterMid := evalPaint ptEnter .visible true tEnterMid
    let actEnterDone := evalPaint ptEnter .visible true tEnterDone

    let spec :=
      s!"CE|{exitSeq},{enterSeq}|{fmtDec cardW},{fmtDec cardH}|" ++
      s!"{fmtDec motDur},{fmtDec visDur}|" ++
      s!"{fmtDec tExit0},{fmtDec tExitMid},{fmtDec tExitDone},{fmtDec tEnter0},{fmtDec tEnterEarly},{fmtDec tEnterMid},{fmtDec tEnterDone}"
    let exp :=
      s!"{fmtDec sibYExitMid},{actExitMid};" ++
      s!"{fmtDec sibYExitDone},{actExitDone};" ++
      s!"{actEnterEarly};{actEnterMid};{actEnterDone}"
    out := out ++ [(s!"custom_vis_{idx}", spec, exp)]

  -- Part B: 40 mid-flight custom exit reversed back to VISIBLE (`CR`)
  for idx in List.range 40 do
    let enterSeq := enterSeqs[idx % 2]!
    let cardW ← gPick #[200, 260, 300]
    let cardH ← gPick #[40, 64, 80]
    let motDur ← gPick #[200, 400]
    let visDur ← gPick #[400, 600, 800, 1000]
    let revFrac ← gPick #[1/5, 1/4, 2/5, 1/2, 3/5, 3/4, 4/5]
    let revMidFrac ← gPick #[1/4, 2/5, 1/2, 3/4]

    let tExit0 : Rat := 1000
    let tRev : Rat := tExit0 + visDur * revFrac
    let enterDelay : Rat := if enterSeq == "A" then motDur else 0
    let tRevMid : Rat := tRev + enterDelay + visDur * revMidFrac
    let tRevDone : Rat := tRev + enterDelay + visDur

    let ptExit := (PresenceTrack.steady .visible).retarget .gone 0 visDur linearEasing tExit0
    let actBeforeRev := evalPaint ptExit .gone false tRev

    let ptRev := ptExit.retarget .visible enterDelay visDur linearEasing tRev
    let actRevMid := evalPaint ptRev .visible true tRevMid
    let actRevDone := evalPaint ptRev .visible true tRevDone

    let spec :=
      s!"CR|{enterSeq}|{fmtDec cardW},{fmtDec cardH}|" ++
      s!"{fmtDec motDur},{fmtDec visDur}|" ++
      s!"{fmtDec tExit0},{fmtDec tRev},{fmtDec tRevMid},{fmtDec tRevDone}"
    let exp := s!"{actBeforeRev};{actRevMid};{actRevDone}"
    out := out ++ [(s!"custom_rev_{idx}", spec, exp)]
  pure out

/-- 16. Visibility Edge Cases, 3-Level Parent-Child Visibility Composition & Depth-3 Multi-Ancestor
        Tree Propagation Vectors (100 vectors):
        - Part A1 (`HG`, 15 vectors): `GONE ↔ INVISIBLE` hidden-to-hidden silence across `FADE` and
          `CUSTOM` presets and `{CONCURRENT, BEFORE, AFTER}` sequencing (`PresenceTrack.retarget`).
        - Part A2 (`VI`, 15 vectors): `VISIBLE ↔ INVISIBLE` round-trip (`FADE` & `CUSTOM`,
          `exitSeq, enterSeq ∈ {CONCURRENT, BEFORE}`) with child component verifying preserved
          sibling space and subtree paint inside active fade/custom layers.
        - Part B (`CV`, 40 vectors): 3-level parent-child visibility composition
          (`chainEffectiveVis`) across all 27 `{V, I, G}³` combinations + overlapping background
          sibling hit-testing (`zOrderHitTest`) + dynamic recovery to `[V, V, V]`.
        - Part C (`DT`, 30 vectors): Depth-3 `applyLayoutTree` + 2D `(x, y, w, h)` multi-ancestor
          `tickTree` propagation (`POS_X`, `POS_Y`, `POS_ROOT_X`, `POS_ROOT_Y`, `WIDTH`, `HEIGHT`)
          and ancestor `GONE → VISIBLE` depth-3 descendant snap. -/
private def genVisibilityAndHierarchyVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []

  -- Part A1 (`HG`, 15 vectors): GONE <-> INVISIBLE silence
  let seqs3 : Array String := #["C", "B", "A"]
  for idx in List.range 15 do
    let initVis : Visibility := if idx % 2 == 0 then .gone else .invisible
    let midVis : Visibility := if idx % 2 == 0 then .invisible else .gone
    let preset : String := if (idx / 2) % 2 == 0 then "F" else "C"
    let exitSeq := seqs3[idx % 3]!
    let enterSeq := seqs3[(idx / 3) % 3]!
    let cardW ← gPick #[200, 260, 300]
    let cardH ← gPick #[40, 64, 80]
    let motDur ← gPick #[200, 400]
    let visDur ← gPick #[400, 600]
    let t1 : Rat := 1000
    let tMid1 : Rat := t1 + visDur / 2
    let t2 : Rat := t1 + visDur + 200
    let tMid2 : Rat := t2 + visDur / 2

    let delay1 : Rat := if enterSeq == "A" then motDur else 0
    let delay2 : Rat := if exitSeq == "A" then motDur else 0
    let pt1 := (PresenceTrack.steady initVis).retarget midVis delay1 visDur linearEasing t1
    let isSteady1 := match pt1 with | .steady _ => "1" | .fading .. => "0"
    let alpha1 := pt1.alpha tMid1
    let sibY1 : Rat := if midVis == .gone then 0 else cardH

    let pt2 := pt1.retarget initVis delay2 visDur linearEasing t2
    let isSteady2 := match pt2 with | .steady _ => "1" | .fading .. => "0"
    let alpha2 := pt2.alpha tMid2
    let sibY2 : Rat := if initVis == .gone then 0 else cardH

    let spec :=
      s!"HG|{fmtVis initVis},{fmtVis midVis}|{preset}|{exitSeq},{enterSeq}|" ++
      s!"{fmtDec cardW},{fmtDec cardH}|{fmtDec motDur},{fmtDec visDur}|" ++
      s!"{fmtDec t1},{fmtDec tMid1},{fmtDec t2},{fmtDec tMid2}"
    let exp :=
      s!"{isSteady1},{fmtDec alpha1},{fmtDec sibY1};{isSteady2},{fmtDec alpha2},{fmtDec sibY2}"
    out := out ++ [(s!"vis_hidden_silent_{idx}", spec, exp)]

  -- Part A2 (`VI`, 15 vectors): VISIBLE <-> INVISIBLE round-trip (FADE & CUSTOM, CONCURRENT & BEFORE)
  let seqsCB : Array String := #["C", "B"]
  for idx in List.range 15 do
    let preset : String := if idx < 8 then "F" else "C"
    let exitSeq := seqsCB[idx % 2]!
    let enterSeq := seqsCB[(idx / 2) % 2]!
    let cardW ← gPick #[200, 260, 300]
    let cardH ← gPick #[40, 64, 80]
    let visDur ← gPick #[400, 600, 800]
    let exitFrac ← gPick #[1/4, 1/2, 3/4]
    let enterFrac ← gPick #[1/4, 1/2, 3/4]
    let tExit0 : Rat := 1000
    let tExitMid : Rat := tExit0 + visDur * exitFrac
    let tExitDone : Rat := tExit0 + visDur
    let tEnter0 : Rat := tExitDone + 400
    let tEnterMid : Rat := tEnter0 + visDur * enterFrac
    let tEnterDone : Rat := tEnter0 + visDur

    let ptExit := (PresenceTrack.steady .visible).retarget .invisible 0 visDur linearEasing tExit0
    let exitMidVal := if preset == "F" then ptExit.alpha tExitMid else ptExit.progress tExitMid
    let exitDoneEff := chainEffectiveVis [⟨.invisible, none⟩, ⟨.visible, none⟩]

    let ptEnter := (PresenceTrack.steady .invisible).retarget .visible 0 visDur linearEasing tEnter0
    let enterMidVal := if preset == "F" then ptEnter.alpha tEnterMid else ptEnter.progress tEnterMid
    let enterDoneEff := chainEffectiveVis [⟨.visible, none⟩, ⟨.visible, none⟩]

    let spec :=
      s!"VI|{preset}|{exitSeq},{enterSeq}|{fmtDec cardW},{fmtDec cardH}|{fmtDec visDur}|" ++
      s!"{fmtDec tExit0},{fmtDec tExitMid},{fmtDec tExitDone},{fmtDec tEnter0},{fmtDec tEnterMid},{fmtDec tEnterDone}"
    let exp :=
      s!"{fmtDec cardH},{fmtDec exitMidVal};{fmtDec cardH},{fmtVis exitDoneEff};" ++
      s!"{fmtDec cardH},{fmtDec enterMidVal};{fmtDec cardH},{fmtVis enterDoneEff}"
    out := out ++ [(s!"vis_invis_anim_{idx}", spec, exp)]

  -- Part B (`CV`, 40 vectors): 3-level parent-child visibility composition + hit-testing + recovery
  let allVis : Array Visibility := #[.visible, .invisible, .gone]
  let extraTriples : Array (Visibility × Visibility × Visibility) := #[
    (.visible, .visible, .visible),
    (.invisible, .visible, .visible),
    (.gone, .visible, .visible),
    (.visible, .invisible, .visible),
    (.visible, .gone, .visible),
    (.visible, .visible, .invisible),
    (.visible, .visible, .gone),
    (.invisible, .gone, .visible),
    (.gone, .invisible, .visible),
    (.invisible, .invisible, .invisible),
    (.gone, .gone, .gone),
    (.visible, .invisible, .gone),
    (.invisible, .visible, .gone)
  ]
  for idx in List.range 40 do
    let (vGp, vP, vCh, hasBg) : Visibility × Visibility × Visibility × Bool :=
      if idx < 27 then
        let g := allVis[idx / 9]!
        let p := allVis[(idx / 3) % 3]!
        let c := allVis[idx % 3]!
        (g, p, c, (idx % 2) == 1)
      else
        let (g, p, c) := extraTriples[idx - 27]!
        let origIdx :=
          (match g with | .visible => 0 | .invisible => 1 | .gone => 2) * 9 +
          (match p with | .visible => 0 | .invisible => 1 | .gone => 2) * 3 +
          (match c with | .visible => 0 | .invisible => 1 | .gone => 2)
        (g, p, c, (origIdx % 2) == 0)
    let eff := chainEffectiveVis [⟨vGp, none⟩, ⟨vP, none⟩, ⟨vCh, none⟩]
    let isVis := if eff == .visible then "1" else "0"
    let hitCandidates : List PlacedChild :=
      (if hasBg then [{ id := 99, rect := ⟨0, 0, 200, 200⟩, vis := .visible, zIndex := 0, interactive := true }] else []) ++
      [{ id := 30, rect := ⟨0, 0, 200, 200⟩, vis := eff, zIndex := 0, interactive := true }]
    let hitId := match zOrderHitTest hitCandidates 100 100 with | some id => s!"{id}" | none => "-"
    let recEff := chainEffectiveVis [⟨.visible, none⟩, ⟨.visible, none⟩, ⟨.visible, none⟩]
    let recIsVis := if recEff == .visible then "1" else "0"
    let recCandidates : List PlacedChild :=
      (if hasBg then [{ id := 99, rect := ⟨0, 0, 200, 200⟩, vis := .visible, zIndex := 0, interactive := true }] else []) ++
      [{ id := 30, rect := ⟨0, 0, 200, 200⟩, vis := recEff, zIndex := 0, interactive := true }]
    let recHitId := match zOrderHitTest recCandidates 100 100 with | some id => s!"{id}" | none => "-"
    let spec := s!"CV|{fmtVis vGp},{fmtVis vP},{fmtVis vCh}|{if hasBg then 1 else 0}"
    let exp := s!"{fmtVis eff},{isVis},{hitId}|{fmtVis recEff},{recIsVis},{recHitId}"
    out := out ++ [(s!"vis_chain_{idx}", spec, exp)]

  -- Part C (`DT`, 30 vectors): Depth-3 applyLayoutTree + 2D multi-ancestor tickTree + re-entry snap
  for idx in List.range 30 do
    let gpX0 ← gPick #[0, 10, 20, 40]
    let gpY0 ← gPick #[0, 12, 24]
    let gpW0 ← gPick #[240, 280, 320]
    let gpH0 ← gPick #[200, 240, 280]
    let pX0 ← gPick #[8, 16, 24]
    let pY0 ← gPick #[10, 20, 30]
    let pW0 ← gPick #[120, 160]
    let pH0 ← gPick #[90, 120]
    let cX0 ← gPick #[4, 12, 20]
    let cY0 ← gPick #[6, 14, 22]
    let cW0 ← gPick #[40, 60]
    let cH0 ← gPick #[24, 36]

    let gpX1 : Rat := gpX0 + (← gPick #[40, 60, 80])
    let gpY1 : Rat := gpY0 + (← gPick #[20, 40, 60])
    let gpW1 : Rat := gpW0 + (← gPick #[40, 80])
    let gpH1 : Rat := gpH0 + (← gPick #[20, 40])
    let pX1 : Rat := pX0 + (← gPick #[20, 40])
    let pY1 : Rat := pY0 + (← gPick #[16, 32])
    let pW1 : Rat := pW0 + (← gPick #[20, 40])
    let pH1 : Rat := pH0 + (← gPick #[20, 30])
    -- Even idx: c is static locally under two animating ancestors; odd idx: c also moves/resizes.
    let cX1 : Rat := if idx % 2 == 0 then cX0 else cX0 + 16
    let cY1 : Rat := if idx % 2 == 0 then cY0 else cY0 + 12
    let cW1 : Rat := if idx % 2 == 0 then cW0 else cW0 + 20
    let cH1 : Rat := if idx % 2 == 0 then cH0 else cH0 + 12

    -- Frame 3 re-entry bounds (strictly distinct from Frame 1 for all 3 levels!)
    let gpX3 : Rat := gpX1 + 30
    let gpY3 : Rat := gpY1 + 25
    let gpW3 : Rat := gpW1 - 20
    let gpH3 : Rat := gpH1 + 30
    let pX3 : Rat := pX1 + 15
    let pY3 : Rat := pY1 + 10
    let pW3 : Rat := pW1 + 10
    let pH3 : Rat := pH1 - 10
    let cX3 : Rat := cX1 + 18
    let cY3 : Rat := cY1 + 14
    let cW3 : Rat := cW1 + 12
    let cH3 : Rat := cH1 + 8

    let dur ← gPick #[200, 400]
    let visDur ← gPick #[200, 400]
    let frac ← gPick #[1/4, 1/2, 3/4]
    let t0 : Rat := 0
    let t1 : Rat := 100
    let tMid : Rat := t1 + dur * frac
    let tDone : Rat := t1 + dur
    let t2 : Rat := tDone + 100
    let t2Done : Rat := t2 + visDur
    let t3 : Rat := t2Done + 100

    let gp0 : Rect := ⟨gpX0, gpY0, gpW0, gpH0⟩
    let p0 : Rect := ⟨pX0, pY0, pW0, pH0⟩
    let c0 : Rect := ⟨cX0, cY0, cW0, cH0⟩
    let gp1 : Rect := ⟨gpX1, gpY1, gpW1, gpH1⟩
    let p1 : Rect := ⟨pX1, pY1, pW1, pH1⟩
    let c1 : Rect := ⟨cX1, cY1, cW1, cH1⟩
    let gp3 : Rect := ⟨gpX3, gpY3, gpW3, gpH3⟩
    let p3 : Rect := ⟨pX3, pY3, pW3, pH3⟩
    let c3 : Rect := ⟨cX3, cY3, cW3, cH3⟩

    let initTree : IdealTree :=
      .node 1 IdealComponent.uninitialized [
        .node 2 IdealComponent.uninitialized [
          .node 3 IdealComponent.uninitialized []
        ]
      ]
    let mp0 : MeasureMap := fun id =>
      match id with
      | 1 => some ⟨some gp0, .visible⟩
      | 2 => some ⟨some p0, .visible⟩
      | 3 => some ⟨some c0, .visible⟩
      | _ => none
    let mp1 : MeasureMap := fun id =>
      match id with
      | 1 => some ⟨some gp1, .visible⟩
      | 2 => some ⟨some p1, .visible⟩
      | 3 => some ⟨some c1, .visible⟩
      | _ => none
    let mp2 : MeasureMap := fun id =>
      match id with
      | 1 => some ⟨none, .gone⟩
      | _ => none
    let mp3 : MeasureMap := fun id =>
      match id with
      | 1 => some ⟨some gp3, .visible⟩
      | 2 => some ⟨some p3, .visible⟩
      | 3 => some ⟨some c3, .visible⟩
      | _ => none

    let tree0 := applyLayoutTree mp0 true dur visDur linearEasing t0 initTree
    let tree1 := applyLayoutTree mp1 true dur visDur linearEasing t1 tree0
    let tree2 := applyLayoutTree mp2 true dur visDur linearEasing t2 tree1
    let tree3 := applyLayoutTree mp3 true dur visDur linearEasing t3 tree2

    let lookupPub (pubs : List (Nat × PublishedValues)) (nid : Nat) : PublishedValues :=
      ((pubs.find? fun (i, _) => i == nid).map Prod.snd).getD default
    let fmtPub6 (pv : PublishedValues) : String :=
      s!"{fmtDec pv.posX},{fmtDec pv.posY},{fmtDec pv.posRootX},{fmtDec pv.posRootY},{fmtDec pv.width},{fmtDec pv.height}"

    let pubsMid := tickTree 0 0 tMid tree1
    let pMidPub := lookupPub pubsMid 2
    let cMidPub := lookupPub pubsMid 3
    let pubsDone := tickTree 0 0 tDone tree1
    let cDonePub := lookupPub pubsDone 3
    let pubs3 := tickTree 0 0 t3 tree3
    let c3Pub := lookupPub pubs3 3

    let (p3Box, p3Anim, c3Box, c3Anim) :=
      match tree3 with
      | .node 1 _ [.node 2 pComp [.node 3 cComp []]] =>
        (pComp.presentedBox t3, pComp.geomAnim.isSome, cComp.presentedBox t3, cComp.geomAnim.isSome)
      | _ => (none, true, none, true)

    let spec :=
      s!"DT|{fmtR gp0}|{fmtR p0}|{fmtR c0}|{fmtR gp1}|{fmtR p1}|{fmtR c1}|" ++
      s!"{fmtR gp3}|{fmtR p3}|{fmtR c3}|" ++
      s!"{fmtDec dur},{fmtDec visDur},{fmtDec t1},{fmtDec tMid},{fmtDec tDone},{fmtDec t2},{fmtDec t2Done},{fmtDec t3}"
    let exp :=
      s!"{fmtDec pMidPub.posRootX},{fmtDec pMidPub.posRootY}|{fmtPub6 cMidPub}|{fmtPub6 cDonePub}|" ++
      s!"{fmtRectOpt p3Box},{if p3Anim then 1 else 0}|{fmtRectOpt c3Box},{if c3Anim then 1 else 0}|" ++
      s!"{fmtDec c3Pub.posRootX},{fmtDec c3Pub.posRootY}"
    out := out ++ [(s!"depth3_tree_{idx}", spec, exp)]
  pure out

/-- 17. Depth-3 Nested Same-Axis `Collapsible` & Non-Linear Overshoot/Bounce Easing Vectors
        (100 vectors):
        - Part A (`D3`, 60 vectors): Depth-3 nested same-axis `Collapsible` (`outer → [leaf1
          (fixed or weighted w/ explicit minSize, prio=10), mid(prio=5) → [midLeaf(prio=10),
          inner(prio=2) → 4..6 leaves]]`), 30 vertical + 30 horizontal, 4-frame resize sequences
          evaluated directly via arbitrary-depth `collapsibleSelectTree`.
        - Part B (`OE`, 40 vectors): 20 `CUBIC_OVERSHOOT` + 20 `EASE_OUT_BOUNCE` 2D geometry
          timelines evaluated via `Track.isDone` and `Track.eval rectLerp` verifying overshoot
          (`p > 1`), bounce ripples, non-premature completion at 95%, and exact snap at 100%. -/
private def genDeepCollapsibleAndEasingVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []

  -- Part A (`D3`, 60 vectors): Depth-3 nested same-axis Collapsible + optional weighted outer leaf
  for idx in List.range 60 do
    let ax : Axis := if idx < 30 then .vertical else .horizontal
    let isWeighted := (idx % 2) == 1
    let outerSp ← gPick #[0, 4, 8]
    let leaf1Dim ← gPick #[40, 60, 80]
    let midPadSide ← gPick #[0, 6, 12]
    let midPadMain : Rat := 2 * midPadSide
    let midSp ← gPick #[0, 4, 6]
    let midLeafMain ← gPick #[30, 40, 50]
    let innerPadSide ← gPick #[0, 4, 8]
    let innerPadMain : Rat := 2 * innerPadSide
    let innerSp ← gPick #[0, 4]
    let nInner := 4 + (← gNat 3) -- 4..6 inner leaves
    let itemMain ← gPick #[20, 24, 30]
    let useInnerPrio := (idx % 3) == 0
    let crossDim : Rat := 120

    let makeSize (m : Rat) : Vec2 :=
      match ax with
      | .vertical => ⟨crossDim, m⟩
      | .horizontal => ⟨m, crossDim⟩

    let mut innerNodes : List CollapsibleNode := []
    let mut innerSpecs : List String := []
    for k in List.range nInner do
      let pr : Option Rat :=
        if useInnerPrio then
          some (if k % 2 == 1 then ((20 - k : Nat) : Rat) else ((10 - k : Nat) : Rat))
        else none
      let it : IdealItem := { id := 40 + k, size := makeSize itemMain, priority := pr }
      innerNodes := innerNodes ++ [.leaf it]
      innerSpecs := innerSpecs ++ [s!"{it.id},{fmtDec itemMain},{fmtOptDec pr}"]

    let leaf1Item : IdealItem :=
      if isWeighted then
        { id := 10, size := makeSize leaf1Dim, weight := some (1, true), minSize := makeSize leaf1Dim,
          priority := some 10 }
      else
        { id := 10, size := makeSize leaf1Dim, priority := some 10 }
    let midLeafNode : CollapsibleNode :=
      .leaf { id := 21, size := makeSize midLeafMain, priority := some 10 }
    let innerGroup : CollapsibleNode :=
      .group 30 innerPadMain innerSp (some 2) .visible innerNodes
    let midGroup : CollapsibleNode :=
      .group 20 midPadMain midSp (some 5) .visible [midLeafNode, innerGroup]
    let outerChildren : List CollapsibleNode := [.leaf leaf1Item, midGroup]

    let allInnerSpan : Rat :=
      (nInner : Rat) * itemMain + ((nInner - 1 : Nat) : Rat) * innerSp
    let fullNeed : Rat :=
      leaf1Dim + outerSp + midPadMain + midLeafMain + midSp + innerPadMain + allInnerSpan
    let partialK : Nat := max 1 (nInner / 2)
    let partialInnerSpan : Rat :=
      (partialK : Rat) * itemMain + ((partialK - 1 : Nat) : Rat) * innerSp
    let limFull : Rat := fullNeed + 40
    let limPartial : Rat :=
      leaf1Dim + outerSp + midPadMain + midLeafMain + midSp + innerPadMain + partialInnerSpan + (itemMain / 2)
    let limTight : Rat :=
      match idx % 3 with
      | 0 => leaf1Dim + outerSp + midPadMain + midLeafMain + innerPadMain -- inner self-hides, mid keeps midLeaf!
      | 1 => leaf1Dim + outerSp + midPadMain -- mid & inner both self-hide, outer keeps leaf1!
      | _ => 10 -- entire outer self-hides!
    let limits : List Rat := [limFull, limPartial, limTight, limFull]

    let evalFrame (lim : Rat) : String :=
      let r := collapsibleSelectTree ax lim outerSp outerChildren
      let outerMain : Rat :=
        if r.selfHidden then 0
        else if isWeighted then lim
        else r.usedMain
      let midSel := (r.selections.find? fun s => s.id == 20).getD default
      let midLeafSel := (midSel.children.find? fun s => s.id == 21).getD default
      let innerSel := (midSel.children.find? fun s => s.id == 30).getD default
      let midKept := !r.selfHidden && midSel.kept
      let midMain : Rat := if midKept then midSel.usedMain else 0
      let midLeafKept := midKept && midLeafSel.kept
      let innerKept := midKept && innerSel.kept
      let keptInnerIds := (innerSel.children.filter (·.kept)).map (·.id)
      let idStr :=
        if innerKept then String.intercalate "," (keptInnerIds.map toString) else "-"
      s!"{if r.selfHidden then 1 else 0},{fmtDec outerMain}," ++
      s!"{if midKept then 1 else 0},{fmtDec midMain}," ++
      s!"{if midLeafKept then 1 else 0},{if innerKept then 1 else 0},{idStr}"

    let limStr := String.intercalate "," (limits.map fmtDec)
    let inStr := String.intercalate ";" innerSpecs
    let lKind := if isWeighted then "W" else "F"
    let spec :=
      s!"D3|{fmtAxis ax}|{fmtDec outerSp}|{lKind},{fmtDec leaf1Dim}|" ++
      s!"{fmtDec midPadSide},{fmtDec midSp},{fmtDec midLeafMain}|" ++
      s!"{fmtDec innerPadSide},{fmtDec innerSp}|{limStr}|{inStr}"
    let exp := String.intercalate ";" (limits.map evalFrame)
    out := out ++ [(s!"depth3_coll_{fmtAxis ax}_{idx}", spec, exp)]

  -- Part B (`OE`, 40 vectors): 20 CUBIC_OVERSHOOT + 20 EASE_OUT_BOUNCE timelines
  for idx in List.range 40 do
    let isOvershoot := idx < 20
    let curveTag := if isOvershoot then "OV" else "BN"
    let eas : EasingFn := if isOvershoot then overshootEasing else bounceEasing
    let x0 ← gPick #[0, 20, 40, 80]
    let y0 ← gPick #[0, 10, 30, 60]
    let w0 ← gPick #[60, 80, 120]
    let h0 ← gPick #[40, 60, 80]
    let dx ← gPick #[80, 120, 160, 200]
    let dy ← gPick #[40, 80, 120]
    let dw ← gPick #[40, 80, 100]
    let dh ← gPick #[20, 60, 80]
    let signX : Rat := if idx % 3 == 0 then -1 else 1
    let x1 : Rat := if signX < 0 then x0 + 200 else x0 + dx
    let xStart : Rat := if signX < 0 then x0 + 200 + dx else x0
    let b0 : Rect := ⟨xStart, y0, w0, h0⟩
    let b1 : Rect := ⟨x1, y0 + dy, w0 + dw, h0 + dh⟩
    let dur ← gPick #[200, 400, 800, 1000]
    let tStart : Rat := 100
    let fracs : List Rat :=
      if isOvershoot then [1/4, 1/2, 3/4, 19/20, 1]
      else [1/4, 2/5, 3/4, 19/20, 1]
    let ts := fracs.map fun f => tStart + dur * f
    let tr : Track Rect := ⟨b0, b1, tStart, dur, eas⟩
    let evalSample (t : Rat) : String :=
      let doneFlag := if tr.isDone t then "1" else "0"
      let box := tr.eval rectLerp t
      s!"{doneFlag},{fmtR box}"
    let tStr := String.intercalate "," (ts.map fmtDec)
    let spec := s!"OE|{curveTag}|{fmtR b0}|{fmtR b1}|{fmtDec dur}|{tStr}"
    let exp := String.intercalate ";" (ts.map evalSample)
    out := out ++ [(s!"easing_{curveTag}_{idx}", spec, exp)]
  pure out

/-- 18. Intrinsic Size Queries & Modifier Chains (`INTRINSIC`, 50 vectors):
        - Part A (`IL`, 25 vectors): Direct `evalIntrinsicChain` + `computeLinearIntrinsic` on
          `Row`/`Column` containers with outer padding, `spacedBy`, fixed + weighted children,
          and `GONE`/`INVISIBLE` children.
        - Part B (`IM`, 25 vectors): Full `evalModChainWithIntrinsic` with `.intrinsic`
          (`INTRINSIC_MIN`/`INTRINSIC_MAX`), outer & inner padding, and optional `sizeIn` bounds
          wrapping a linear container. -/
private def genIntrinsicVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let visPool : Array Visibility := #[.visible, .visible, .visible, .invisible, .gone]

  -- Part A (`IL`, 25 vectors): Direct `evalIntrinsicChain` + `computeLinearIntrinsic`
  for idx in List.range 25 do
    let contAx : Axis := if idx < 13 then .horizontal else .vertical
    let queryAx : Axis := if idx % 2 == 0 then contAx else contAx.other
    let isMax : Bool := (idx / 2) % 2 == 1
    let sp ← gPick #[0, 6, 10, 16]
    let pad ← gPick #[0, 8, 12]
    let nItems := 2 + (← gNat 4)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[30, 50, 80, 120]
      let ih ← gPick #[20, 40, 70, 100]
      let useWt := (← gNat 3) == 0
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2, 3], true)) else pure none
      let v ← gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, weight := wt, vis := v }]
    let mods : List IdealMod := if pad > 0 then [.padding pad pad pad pad] else []
    let innerIntr : Axis → Bool → Option Rat → Rat :=
      fun qAx _ ca => computeLinearIntrinsic contAx qAx (.aligned .start sp) items ca
    let intr := evalIntrinsicChain innerIntr mods queryAx isMax none
    let itemStrs := items.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{ws},{fmtVis it.vis}"
    let spec :=
      s!"IL|{fmtAxis contAx},{fmtAxis queryAx},{if isMax then 1 else 0}|" ++
      s!"{fmtDec sp},{fmtDec pad}|{String.intercalate ";" itemStrs}"
    out := out ++ [(s!"intr_lin_{idx}", spec, fmtDec intr)]

  -- Part B (`IM`, 25 vectors): Full `evalModChainWithIntrinsic` with `.intrinsic` + padding
  for idx in List.range 25 do
    let contAx : Axis := if idx < 13 then .horizontal else .vertical
    let intrAx : Axis := if idx % 2 == 0 then contAx else contAx.other
    let isMax : Bool := (idx / 2) % 2 == 1
    let maxW ← gPick #[180, 260, 360]
    let maxH ← gPick #[140, 220, 320]
    let pOut ← gPick #[0, 8, 12]
    let pIn ← gPick #[0, 6, 10]
    let sp ← gPick #[0, 8, 12]
    let nItems := 2 + (← gNat 3)
    let mut items : List IdealItem := []
    for k in List.range nItems do
      let iw ← gPick #[30, 50, 80, 110]
      let ih ← gPick #[24, 44, 68, 90]
      let useWt := (← gNat 4) == 0 && intrAx == contAx
      let wt : Option (Rat × Bool) ←
        if useWt then do pure (some (← gPick #[1, 2], true)) else pure none
      let v ← gPick visPool
      items := items ++ [{ id := k + 2, size := ⟨iw, ih⟩, weight := wt, vis := v }]
    let mods : List IdealMod :=
      (if pOut > 0 then [.padding pOut pOut pOut pOut] else []) ++
      [.intrinsic intrAx isMax] ++
      (if pIn > 0 then [.padding pIn pIn pIn pIn] else [])
    let inner : IdealConstraints → PlaceResult :=
      measureLinear contAx (.aligned .start sp) .start items
    let innerIntr : Axis → Bool → Option Rat → Rat :=
      fun qAx _ ca => computeLinearIntrinsic contAx qAx (.aligned .start sp) items ca
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChainWithIntrinsic inner innerIntr mods c
    let itemStrs := items.map fun it =>
      let ws := match it.weight with | none => "-" | some (w, _) => fmtDec w
      s!"{it.id},{fmtDec it.size.x},{fmtDec it.size.y},{ws},{fmtVis it.vis}"
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let spec :=
      s!"IM|{fmtAxis contAx}|{fmtDec maxW},{fmtDec maxH}|{fmtDec sp}|{modStr}|" ++
      s!"{String.intercalate ";" itemStrs}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec res.contentW},{fmtDec res.contentH}"
    out := out ++ [(s!"intr_mod_{idx}", spec, exp)]
  pure out

/-- 19. Scroll Viewport `FILL_PARENT_MAX_*` Vectors (`FILL_PARENT_MAX`, 50 vectors):
        - Part A (`FP_SELF`, 25 vectors): Single scrolling component `[padOut, scroll, padIn,
          fillParentMax]` evaluating viewport shrinking through padding via `evalModChain`.
        - Part B (`FP_CHILD`, 25 vectors): Scrolling parent `[padOut, scroll]` wrapping a child
          with `[padChild, fillParentMax, optional sizeIn]` propagating viewport across component
          boundaries. -/
private def genFillParentMaxVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let fracs : Array Rat := #[1/4, 1/2, 3/4, 1]

  -- Part A (`FP_SELF`, 25 vectors)
  for idx in List.range 25 do
    let ax : Axis := if idx < 13 then .horizontal else .vertical
    let maxW ← gPick #[200, 280, 360]
    let maxH ← gPick #[160, 240, 320]
    let pOut ← gPick #[0, 10, 20]
    let pIn ← gPick #[0, 8, 16]
    let frac ← gPick fracs
    let crossDim ← gPick #[40, 80, 120]
    let mods : List IdealMod :=
      (if pOut > 0 then [.padding pOut pOut pOut pOut] else []) ++
      [.scroll ax] ++
      (if pIn > 0 then [.padding pIn pIn pIn pIn] else []) ++
      [.fillParentMax ax frac, .sizeIn ax.other (some crossDim) (some crossDim) false]
    let c : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let res := evalModChain (leafInner 0 0) mods c
    let modStr := String.intercalate ";" (mods.map fmtMod)
    let spec := s!"FP_SELF|{fmtAxis ax}|{fmtDec maxW},{fmtDec maxH}|{modStr}"
    let exp := s!"{fmtDec res.w},{fmtDec res.h},{fmtDec res.contentW},{fmtDec res.contentH}"
    out := out ++ [(s!"fpm_self_{fmtAxis ax}_{idx}", spec, exp)]

  -- Part B (`FP_CHILD`, 25 vectors): scrolling host with child using fillParentMax
  for idx in List.range 25 do
    let ax : Axis := if idx < 13 then .horizontal else .vertical
    let maxW ← gPick #[200, 300, 400]
    let maxH ← gPick #[180, 260, 340]
    let pOut ← gPick #[0, 10, 20]
    let pChild ← gPick #[0, 6, 12]
    let frac ← gPick fracs
    let crossDim ← gPick #[50, 80, 110]
    let minClamp? : Option Rat ← if idx % 3 == 0 then do pure (some (← gPick #[60, 120])) else pure none
    let hostMods : List IdealMod :=
      (if pOut > 0 then [.padding pOut pOut pOut pOut] else []) ++ [.scroll ax]
    let childMods : List IdealMod :=
      (if pChild > 0 then [.padding pChild pChild pChild pChild] else []) ++
      (match minClamp? with | some lo => [.sizeIn ax (some lo) none false] | none => []) ++
      [.fillParentMax ax frac, .sizeIn ax.other (some crossDim) (some crossDim) false]
    let childInner (cChild : IdealConstraints) : PlaceResult :=
      evalModChain (leafInner 0 0) childMods cChild
    let cHost : IdealConstraints := ⟨⟨0, some maxW⟩, ⟨0, some maxH⟩, (none, none)⟩
    let hostRes := evalModChain childInner hostMods cHost
    -- Child's own result under viewport propagated by Scroll
    let vpMain : Rat := max 0 ((if ax == .horizontal then maxW else maxH) - 2 * pOut)
    let crossLim : Rat := max 0 ((if ax == .horizontal then maxH else maxW) - 2 * pOut)
    let cChildDirect : IdealConstraints :=
      match ax with
      | .horizontal => ⟨⟨0, none⟩, ⟨0, some crossLim⟩, (some vpMain, none)⟩
      | .vertical => ⟨⟨0, some crossLim⟩, ⟨0, none⟩, (none, some vpMain)⟩
    let childRes := evalModChain (leafInner 0 0) childMods cChildDirect
    let hostModStr := String.intercalate ";" (hostMods.map fmtMod)
    let childModStr := String.intercalate ";" (childMods.map fmtMod)
    let spec := s!"FP_CHILD|{fmtAxis ax}|{fmtDec maxW},{fmtDec maxH}|{hostModStr}|{childModStr}"
    let exp := s!"{fmtDec hostRes.w},{fmtDec hostRes.h}|{fmtDec childRes.w},{fmtDec childRes.h}"
    out := out ++ [(s!"fpm_child_{fmtAxis ax}_{idx}", spec, exp)]
  pure out


/-! ### 20. `INCREMENTAL_RELAYOUT`: dynamic partial relayout protocol (`RemoteLayout.Incremental`)

Random nested `Column`/`Box` trees (wrap or exact containers, exact leaves) under an exact root,
driven through 2–3 frames of leaf/container size edits and extra invalidations. Expected rects are
the denotational `layoutFull` after every frame; the generator additionally asserts that the
model's `partialPass` (dirty-boundary queue + escalation) reproduces them, so every vector is an
executable witness of the incremental protocol's soundness. The model does not specify constraint
coercion (that is `IdealSpec`'s job), so sizes are chosen such that nothing ever overflows its
parent, which the generator also asserts. -/

private structure IncNodeSpec where
  id : Nat
  parent : Nat
  kind : String -- "C" column, "B" box, "L" leaf
  exact : Option (Nat × Nat)
  deriving Inhabited

private def incFmtExact : Option (Nat × Nat) → String
  | some (w, h) => s!"{w},{h}"
  | none => "-,-"

/-- Build a random subtree; returns the node, the flat spec list, and the next free id. -/
private def genIncSubtree (depth : Nat) (parent : Nat) (nextId : Nat) :
    Gen (ITree × List IncNodeSpec × Nat) := do
  match depth with
  | 0 =>
    let w ← gPick #[20, 30, 40, 50, 60, 80]
    let h ← gPick #[10, 15, 20, 25, 30, 40]
    pure (ITree.leafNode nextId w h, [⟨nextId, parent, "L", some (w, h)⟩], nextId + 1)
  | d + 1 =>
    let isLeaf ← gPick #[true, false, false]
    if isLeaf then
      let w ← gPick #[20, 30, 40, 50, 60, 80]
      let h ← gPick #[10, 15, 20, 25, 30, 40]
      pure (ITree.leafNode nextId w h, [⟨nextId, parent, "L", some (w, h)⟩], nextId + 1)
    else
      let kindIsColumn ← gPick #[true, true, false]
      let kind : IKind := if kindIsColumn then .column else .box
      -- Only top-level containers may be exact (nested exact containers could overflow); they
      -- are always large enough for their (≤ 2 × ≤ 2 × 80×40) content.
      let exact ←
        if d == 1 then gPick #[none, none, some ((240 : Nat), (200 : Nat)), some (260, 220)]
        else pure none
      let nKids ← gPick #[1, 2, 2]
      let myId := nextId
      let mut kids : List ITree := []
      let mut specs : List IncNodeSpec :=
        [⟨myId, parent, if kindIsColumn then "C" else "B",
          exact.map fun (w, h) => (w, h)⟩]
      let mut free := nextId + 1
      for _ in List.range nKids do
        let (k, ks, f) ← genIncSubtree d myId free
        kids := kids ++ [k]
        specs := specs ++ ks
        free := f
      let exactSize : Option NSize := exact.map fun (w, h) => ⟨w, h⟩
      pure (ITree.node myId kind exactSize true none none kids, specs, free)

private def incFmtRects (rs : List (Nat × NRect)) : String :=
  String.intercalate ";" (rs.map fun (i, r) => s!"{i},{r.x},{r.y},{r.w},{r.h}")

private def genIncrementalVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  for idx in List.range 150 do
    let rootW ← gPick #[400, 480]
    let rootH ← gPick #[700, 800]
    let nTop ← gPick #[2, 3]
    let mut kids : List ITree := []
    let mut specs : List IncNodeSpec := [⟨0, 0, "C", some (rootW, rootH)⟩]
    let mut free := 1
    for _ in List.range nTop do
      let (k, ks, f) ← genIncSubtree 2 0 free
      kids := kids ++ [k]
      specs := specs ++ ks
      free := f
    let tree : ITree := .node 0 .column (some ⟨rootW, rootH⟩) true none none kids
    let editable := specs.filter fun n => n.id != 0 && n.exact.isSome
    let anyNode := specs.filter fun n => n.id != 0
    let nFrames ← gPick #[2, 3]
    let mut st : ITree.IncState := { tree := ITree.fullPass tree, queue := [] }
    let mut frameSpecs : List String := []
    let mut frameExps : List String := []
    let mut ok := true
    for _ in List.range nFrames do
      let nEdits ← gPick #[1, 2]
      let mut edits : List String := []
      for _ in List.range nEdits do
        let target ← gPick editable.toArray
        let (w, h) ←
          if target.kind == "L" then do
            let w ← gPick #[20, 30, 40, 50, 60, 70, 80]
            let h ← gPick #[10, 20, 30, 40]
            pure (w, h)
          else gPick #[((240 : Nat), (200 : Nat)), (260, 220), (300, 240)]
        st := { st with tree := ITree.setExact target.id (some ⟨w, h⟩) st.tree }
        st := ITree.invalidate target.id st
        edits := edits ++ [s!"E,{target.id},{w},{h}"]
      let extra ← gPick #[true, false]
      if extra then
        let trig ← gPick anyNode.toArray
        st := ITree.invalidate trig.id st
        edits := edits ++ [s!"I,{trig.id}"]
      let expected := ITree.layoutFull 0 0 st.tree
      -- No child may overflow its parent (the model does not specify constraint coercion).
      for n in specs do
        if n.id != 0 then
          match expected.lookup n.id, expected.lookup n.parent with
          | some r, some pr =>
            if r.x + r.w > pr.x + pr.w || r.y + r.h > pr.y + pr.h then
              panic! s!"INCREMENTAL_RELAYOUT vector {idx}: node {n.id} overflows its parent"
          | _, _ => panic! s!"INCREMENTAL_RELAYOUT vector {idx}: missing rect"
      st := ITree.partialPass st
      if ITree.presented st != expected.map (fun p => (p.1, some p.2)) then ok := false
      frameSpecs := frameSpecs ++ [String.intercalate ";" edits]
      frameExps := frameExps ++ [incFmtRects expected]
    if !ok then
      panic! s!"INCREMENTAL_RELAYOUT model unsound on vector {idx}"
    let treeSpec := String.intercalate ";" (specs.map fun n =>
      s!"{n.id},{n.parent},{n.kind},{incFmtExact n.exact}")
    out := out ++ [(s!"incremental_{idx}", s!"{treeSpec}|{String.intercalate "/" frameSpecs}",
      String.intercalate "/" frameExps)]
  pure out

/-! ### 21. `FRAME_QUIESCENCE`: frame-loop visibility & idle-frame quiescence (`RemoteLayout.Quiescence.GTree`)

100 multi-frame documents across four topologies (`CR`: `CollapsibleRowLayout`, `CC`:
`CollapsibleColumnLayout`, `FB`: `FitBoxLayout`, `GA`: `Column` → `Box(visVar)` →
`CollapsibleRow` matching the `stocks.rc` `470x284` shape). Every node with an attached
`ComponentVisibilityOperation` (including `VISIBLE` children!) is re-evaluated on every frame
through unified `GTree.paintFrameGWith`. On every frame the generator asserts both MV=5 and
MV≤4-poisoned 1-frame quiescence (`repaintNext == false`, `relayoutCount` unchanged on subsequent
idle frames) and emits the expected per-node effective visibilities. -/

private structure FQNodeSpec where
  id : Nat
  parent : Nat
  kind : String -- "C", "B", "CR", "CC", "FB"
  mainSize : Nat
  visVar : Option Nat
  deriving Inhabited

private def fqStoreFromList (assigns : List (Nat × Visibility)) : VStore := fun vid =>
  match assigns.find? (fun p => p.1 == vid) with
  | some (_, v) => v
  | none => .visible

private def mkFqNode (id : Nat) (kind : GKind) (visVar : Option Nat) (kids : List GTree) : GTree :=
  .node id kind visVar true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩ none none false kids

private def genFrameQuiescenceVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let visPool : Array Visibility := #[.visible, .visible, .invisible, .gone]
  let childSizes : Array Nat := #[30, 45, 60, 80, 110]
  let fitSizes : Array Nat := #[40, 70, 100, 140, 180]
  let crLimits : Array Nat := #[40, 80, 110, 150, 220]
  let fbLimits : Array Nat := #[30, 60, 100, 150, 220]
  let zeroVal : ValStore := fun _ => 0

  for idx in List.range 100 do
    let family : String :=
      if idx < 25 then "CR"
      else if idx < 45 then "CC"
      else if idx < 70 then "FB"
      else "GA"
    let limitsPool := if family == "FB" then fbLimits else crLimits
    let lim0 ← gPick limitsPool
    let mut specs : List FQNodeSpec := []
    let mut varIds : List Nat := []
    let mut initTree : GTree := default
    let mut resizeTargetId : Nat := 10

    if family == "GA" then
      -- Column(1) -> Box(2, visVar=10) -> CollapsibleRow(3, optional visVar=11) -> 2..3 exact boxes
      let hasCrVis := (idx % 2) == 0
      let crVis : Option Nat := if hasCrVis then some 11 else none
      let nKids ← gPick #[2, 3]
      let mut kids : List GTree := []
      let mut childSpecs : List FQNodeSpec := []
      let mut nextVar := 12
      for k in List.range nKids do
        let sz ← gPick childSizes
        let cid := 4 + k
        let vid := nextVar
        nextVar := nextVar + 1
        varIds := varIds ++ [vid]
        kids := kids ++ [mkFqNode cid (.box sz) (some vid) []]
        childSpecs := childSpecs ++ [⟨cid, 3, "B", sz, some vid⟩]
      varIds := (if hasCrVis then [10, 11] else [10]) ++ varIds
      let crNode : GTree := mkFqNode 3 (.collapsibleRow lim0) crVis kids
      let boxNode : GTree := mkFqNode 2 (.box 240) (some 10) [crNode]
      initTree := mkFqNode 1 (.column 240) none [boxNode]
      specs := [⟨1, 0, "C", 240, none⟩, ⟨2, 1, "B", 240, some 10⟩, ⟨3, 2, "CR", lim0, crVis⟩] ++
        childSpecs
      resizeTargetId := 3
    else
      -- Top-level CollapsibleRow / CollapsibleColumn / FitBox (id=10) with optional selfVisVar=10
      let hasSelfVis := (idx % 2) == 0
      let selfVis : Option Nat := if hasSelfVis then some 10 else none
      if hasSelfVis then varIds := [10]
      let nKids ← gPick #[2, 3, 4]
      let szPool := if family == "FB" then fitSizes else childSizes
      let mut kids : List GTree := []
      let mut childSpecs : List FQNodeSpec := []
      for k in List.range nKids do
        let sz ← gPick szPool
        let cid := 11 + k
        let vid := 11 + k
        varIds := varIds ++ [vid]
        kids := kids ++ [mkFqNode cid (.box sz) (some vid) []]
        childSpecs := childSpecs ++ [⟨cid, 10, "B", sz, some vid⟩]
      let kKind : GKind := if family == "FB" then .fitBox lim0 else .collapsibleRow lim0
      initTree := mkFqNode 10 kKind selfVis kids
      specs := [⟨10, 0, family, lim0, selfVis⟩] ++ childSpecs
      resizeTargetId := 10

    let nFrames ← gPick #[2, 3]
    let mut st : GTree.GFrameState :=
      { tree := initTree
        rootNeedsMeasure := true
        needsRepaintFlag := true
        repaintNext := false
        relayoutCount := 0 }
    let mut stMv4 : GTree.GFrameState := st
    let mut curLim := lim0
    let mut frameSpecs : List String := []
    let mut frameExps : List String := []

    for fi in List.range nFrames do
      let newLim ← if fi == 0 then pure lim0 else gPick limitsPool
      let mut assigns : List (Nat × Visibility) := []
      for vid in varIds do
        let v ←
          if family == "GA" && fi == 0 && vid == 10 then
            -- Force GONE outer ancestor on Frame 0 for 2/3 of GA cases (stocks.rc 470x284 shape)
            if (idx % 3) != 2 then pure Visibility.gone else gPick visPool
          else if family == "GA" && fi == 1 && vid == 10 then
            -- Recover to VISIBLE (or stay GONE) on Frame 1
            gPick #[.visible, .visible, .gone, .invisible]
          else
            gPick visPool
        assigns := assigns ++ [(vid, v)]
      let σ := fqStoreFromList assigns
      if fi > 0 && newLim != curLim then
        st := { st with
          tree := GTree.setLimit resizeTargetId newLim st.tree
          rootNeedsMeasure := true
          needsRepaintFlag := true }
        stMv4 := { stMv4 with
          tree := GTree.setLimit resizeTargetId newLim stMv4.tree
          rootNeedsMeasure := true
          needsRepaintFlag := true }
        curLim := newLim
      -- Frame step + 2 idle follow-up frames to assert quiescence in the generator itself.
      let st1 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed σ zeroVal st
      let st2 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed σ zeroVal st1
      let st3 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed σ zeroVal st2
      if st2.repaintNext || st3.repaintNext || st2.relayoutCount != st1.relayoutCount ||
          st3.relayoutCount != st1.relayoutCount then
        panic! s!"FRAME_QUIESCENCE MV=5 failed to quiesce on vector {idx} frame {fi}"
      let eff2 := GTree.effectiveVisList .visible st2.tree
      let eff3 := GTree.effectiveVisList .visible st3.tree
      if eff2 != eff3 then
        panic! s!"FRAME_QUIESCENCE MV=5 effective vis drifted on vector {idx} frame {fi}"
      -- Also verify MV≤4 poisoned layout quiesces.
      let m1 := GTree.paintFrameGWith setVisFixed GTree.layoutGLegacyPoisoned
        GTree.storeWriteFixed GTree.invFixed σ zeroVal stMv4
      let m2 := GTree.paintFrameGWith setVisFixed GTree.layoutGLegacyPoisoned
        GTree.storeWriteFixed GTree.invFixed σ zeroVal m1
      if m2.repaintNext || m2.relayoutCount != m1.relayoutCount then
        panic! s!"FRAME_QUIESCENCE MV<=4 failed to quiesce on vector {idx} frame {fi}"
      st := st2
      stMv4 := m2

      let assignStr := String.intercalate "," (assigns.map fun (vid, v) => s!"{vid}={fmtVis v}")
      frameSpecs := frameSpecs ++ [s!"{curLim}@{assignStr}"]
      let expStr := String.intercalate "," (eff2.map fun (nid, v) => s!"{nid}:{fmtVis v}")
      frameExps := frameExps ++ [expStr]

    let nodeSpecStr := String.intercalate ";" (specs.map fun n =>
      let vv := match n.visVar with | some v => s!"{v}" | none => "-"
      s!"{n.id},{n.parent},{n.kind},{n.mainSize},{vv}")
    let spec := s!"{family}|{nodeSpecStr}|{String.intercalate "/" frameSpecs}"
    let exp := String.intercalate "/" frameExps
    out := out ++ [(s!"quiesce_{family.toLower}_{idx}", spec, exp)]
  pure out

/-! ### 22. `PAINT_VAR_QUIESCENCE`: post-layout paint-phase `CoreText`/`TextMerge`/`ColorExpression` quiescence (`RemoteLayout.Incremental.GTree`)

100 multi-frame wire documents across four topologies (`CCW`: `CarControlsWidget` `Column` →
`GONE`/`VISIBLE` dynamic `CoreText`; `GAT`: `GONE`-ancestor `Box` → `Column` → dynamic
`CoreText`s; `FBT`: `FitBox` → `[Box, CoreText]` with unselected `OVERRIDE_GONE` `CoreText`s;
`CRT`: `CollapsibleRow` → `[Box, (Box), CoreText]` with both overflowed-past `OVERRIDE_GONE`
`CoreText`s and shrink-to-fit promotion). Every `CoreText` is driven by a fresh `TextMerge` and
`ColorExpression` on every paint. The generator asserts quiescence (`repaintNext == false`,
`relayoutCount` unchanged, effective visibility & measured width stable) under `storeWriteFixed` +
`invFixed`, and emits exact per-node effective visibilities and `CoreText` measured widths. -/

private structure PVNodeSpec where
  id : Nat
  parent : Nat
  kind : String -- "C", "B", "CR", "FB", "T"
  param : Nat   -- mainSize for containers/boxes, valVar id for "T"
  visVar : Option Nat
  deriving Inhabited

private def pvValStoreFromList (assigns : List (Nat × Nat)) : ValStore := fun vid =>
  match assigns.find? (fun p => p.1 == vid) with
  | some (_, v) => v
  | none => 0

private def fmtOptNat : Option Nat → String
  | some n => s!"{n}"
  | none => "-"

private def genPaintVarQuiescenceVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []
  let visPool : Array Visibility := #[.visible, .visible, .invisible, .gone]
  let textWidths : Array Nat := #[0, 24, 40, 64, 96, 128]
  let fitTextWidths : Array Nat := #[24, 40, 64]
  let fitBoxSizes : Array Nat := #[60, 100, 140]
  let fitLimits : Array Nat := #[80, 120, 160]
  let crBoxSizes : Array Nat := #[40, 60, 80]
  let crTextWidths : Array Nat := #[24, 40, 64, 96, 128]
  let crLimits : Array Nat := #[80, 120, 160, 200]

  for idx in List.range 100 do
    let family : String :=
      if idx < 30 then "CCW"
      else if idx < 55 then "GAT"
      else if idx < 80 then "FBT"
      else "CRT"
    let mut specs : List PVNodeSpec := []
    let mut visVars : List Nat := []
    let mut valVars : List Nat := []
    let mut initTree : GTree := default
    let mut resizeTargetId : Nat := 1
    let mut lim0 : Nat := 240

    if family == "CCW" then
      -- Column(1, 240) -> [Box(2, 60), CoreText(3, visVar=10, valVar=20), CoreText(4, visVar=11, valVar=21)]
      lim0 := 240
      visVars := [10, 11]
      valVars := [20, 21]
      let boxNode : GTree :=
        .node 2 (.box 60) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let t1 : GTree :=
        .node 3 (.coreText 20) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let t2 : GTree :=
        .node 4 (.coreText 21) (some 11) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      initTree :=
        .node 1 (.column 240) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [boxNode, t1, t2]
      specs := [⟨1, 0, "C", 240, none⟩, ⟨2, 1, "B", 60, none⟩,
                ⟨3, 1, "T", 20, some 10⟩, ⟨4, 1, "T", 21, some 11⟩]
      resizeTargetId := 1
    else if family == "GAT" then
      -- Column(1, 240) -> Box(2, 240, visVar=10) -> Column(3, 240) -> [CoreText(4, visVar=11, valVar=20), CoreText(5, none, valVar=21)]
      lim0 := 240
      visVars := [10, 11]
      valVars := [20, 21]
      let t1 : GTree :=
        .node 4 (.coreText 20) (some 11) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let t2 : GTree :=
        .node 5 (.coreText 21) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let innerCol : GTree :=
        .node 3 (.column 240) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [t1, t2]
      let gateBox : GTree :=
        .node 2 (.box 240) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [innerCol]
      initTree :=
        .node 1 (.column 240) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [gateBox]
      specs := [⟨1, 0, "C", 240, none⟩, ⟨2, 1, "B", 240, some 10⟩,
                ⟨3, 2, "C", 240, none⟩, ⟨4, 3, "T", 20, some 11⟩, ⟨5, 3, "T", 21, none⟩]
      resizeTargetId := 1
    else if family == "FBT" then
      -- FitBox(10, lim0) -> [Box(11, bSz, visVar=10), CoreText(12, visVar=11, valVar=20), CoreText(13, none, valVar=21)]
      lim0 ← gPick fitLimits
      let bSz ← gPick fitBoxSizes
      visVars := [10, 11]
      valVars := [20, 21]
      let bNode : GTree :=
        .node 11 (.box bSz) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let t1 : GTree :=
        .node 12 (.coreText 20) (some 11) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let t2 : GTree :=
        .node 13 (.coreText 21) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      initTree :=
        .node 10 (.fitBox lim0) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false [bNode, t1, t2]
      specs := [⟨10, 0, "FB", lim0, none⟩, ⟨11, 10, "B", bSz, some 10⟩,
                ⟨12, 10, "T", 20, some 11⟩, ⟨13, 10, "T", 21, none⟩]
      resizeTargetId := 10
    else
      -- CRT: CollapsibleRow(10, lim0) -> [Box(11, b1), (optional Box(12, b2)), CoreText(13, visVar=10, valVar=20)]
      lim0 ← gPick crLimits
      let b1 ← gPick crBoxSizes
      let hasSecondBox := (idx % 2) == 0
      visVars := [10]
      valVars := [20]
      let box1 : GTree :=
        .node 11 (.box b1) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      let tNode : GTree :=
        .node 13 (.coreText 20) (some 10) true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
          none none false []
      if hasSecondBox then
        let b2 ← gPick crBoxSizes
        let box2 : GTree :=
          .node 12 (.box b2) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
            none none false []
        initTree :=
          .node 10 (.collapsibleRow lim0) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
            none none false [box1, box2, tNode]
        specs := [⟨10, 0, "CR", lim0, none⟩, ⟨11, 10, "B", b1, none⟩,
                  ⟨12, 10, "B", b2, none⟩, ⟨13, 10, "T", 20, some 10⟩]
      else
        initTree :=
          .node 10 (.collapsibleRow lim0) none true ⟨.visible, none⟩ ⟨.visible, none⟩ ⟨.visible, none⟩
            none none false [box1, tNode]
        specs := [⟨10, 0, "CR", lim0, none⟩, ⟨11, 10, "B", b1, none⟩,
                  ⟨13, 10, "T", 20, some 10⟩]
      resizeTargetId := 10

    let nFrames ← gPick #[2, 3]
    let mut st : GTree.GFrameState :=
      { tree := initTree
        rootNeedsMeasure := true
        needsRepaintFlag := true
        repaintNext := false
        relayoutCount := 0 }
    let mut curLim := lim0
    let mut frameSpecs : List String := []
    let mut frameExps : List String := []

    for fi in List.range nFrames do
      let newLim ←
        if fi == 0 then pure lim0
        else if family == "FBT" then gPick fitLimits
        else if family == "CRT" then gPick crLimits
        else pure 240
      let mut vAssigns : List (Nat × Visibility) := []
      for vid in visVars do
        let v ←
          if (family == "CCW" || family == "GAT") && fi == 0 && vid == 10 then
            if (idx % 3) != 2 then pure Visibility.gone else gPick visPool
          else if (family == "CCW" || family == "GAT") && fi == 1 && vid == 10 then
            gPick #[.visible, .visible, .gone, .invisible]
          else if (family == "FBT" || family == "CRT") && fi == 0 then
            gPick #[.visible, .visible, .visible, .gone]
          else
            gPick visPool
        vAssigns := vAssigns ++ [(vid, v)]
      let mut tAssigns : List (Nat × Nat) := []
      for tid in valVars do
        let w ←
          if family == "FBT" then gPick fitTextWidths
          else if family == "CRT" then gPick crTextWidths
          else gPick textWidths
        tAssigns := tAssigns ++ [(tid, w)]
      let vσ := fqStoreFromList vAssigns
      let valσ := pvValStoreFromList tAssigns
      if fi > 0 && newLim != curLim then
        st := { st with
          tree := GTree.setLimit resizeTargetId newLim st.tree
          rootNeedsMeasure := true
          needsRepaintFlag := true }
        curLim := newLim
      -- Settling frames (3) + 2 idle frames; assert universal quiescence in the generator itself.
      let st1 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed vσ valσ st
      let st2 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed vσ valσ st1
      let st3 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed vσ valσ st2
      let st4 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed vσ valσ st3
      let st5 := GTree.paintFrameG GTree.storeWriteFixed GTree.invFixed vσ valσ st4
      if st4.repaintNext || st5.repaintNext || st4.relayoutCount != st3.relayoutCount ||
          st5.relayoutCount != st3.relayoutCount then
        panic! s!"PAINT_VAR_QUIESCENCE failed to quiesce on vector {idx} frame {fi}"
      let eff4 := GTree.effectiveVisList .visible st4.tree
      let eff5 := GTree.effectiveVisList .visible st5.tree
      let mw4 := GTree.coreTextMeasuredList st4.tree
      let mw5 := GTree.coreTextMeasuredList st5.tree
      if eff4 != eff5 || mw4 != mw5 then
        panic! s!"PAINT_VAR_QUIESCENCE state drifted on vector {idx} frame {fi}"
      st := st4

      let visStr := String.intercalate "," (vAssigns.map fun (vid, v) => s!"{vid}={fmtVis v}")
      let valStr := String.intercalate "," (tAssigns.map fun (tid, w) => s!"{tid}={w}")
      frameSpecs := frameSpecs ++ [s!"{curLim}@{visStr}@{valStr}"]
      let effStr := String.intercalate "," (eff4.map fun (nid, v) => s!"{nid}:{fmtVis v}")
      let mwStr := String.intercalate "," (mw4.map fun (nid, mw) => s!"{nid}:{fmtOptNat mw}")
      frameExps := frameExps ++ [s!"{effStr}@{mwStr}"]

    let nodeSpecStr := String.intercalate ";" (specs.map fun n =>
      let vv := match n.visVar with | some v => s!"{v}" | none => "-"
      s!"{n.id},{n.parent},{n.kind},{n.param},{vv}")
    let spec := s!"{family}|{nodeSpecStr}|{String.intercalate "/" frameSpecs}"
    let exp := String.intercalate "/" frameExps
    out := out ++ [(s!"paint_var_{family.toLower}_{idx}", spec, exp)]
  pure out

/-- Exact `CoreText` autosize binary search mirror (`stepSize = 1/2`) for linear height
    `h(fs) = fs * linesMult` under `maxH` (bounded or unbounded). Matches `CoreText.computeWrapSize`
    lines 736–775 bit-for-bit on dyadic rationals (`minFs`, `maxFs` integers, `stepSize = 1/2`). -/
private def simCoreTextAutosizeH (minFs maxFs linesMult : Nat) (maxH : Option Rat) : Rat :=
  let lo0 : Rat := minFs
  let hi0 : Rat := maxFs
  let step : Rat := 1 / 2
  let mult : Rat := linesMult
  let fits (fs : Rat) : Bool :=
    match maxH with
    | none => true
    | some mh => decide (fs * mult < mh)
  let rec loop (fuel : Nat) (lo hi : Rat) : Rat :=
    match fuel with
    | 0 => lo
    | fuel' + 1 =>
      if hi - lo < step then lo
      else
        let mid := (lo + hi) / 2
        if fits mid then loop fuel' mid hi else loop fuel' lo mid
  let loFinal := loop 24 lo0 hi0
  -- floor((loFinal - lo0) / step) * step + lo0
  let stepsNat : Nat := ((loFinal - lo0) * 2).floor.toNat
  let cur0 : Rat := lo0 + (stepsNat : Rat) * step
  let cur : Rat :=
    if cur0 + step < hi0 && fits (cur0 + step) then cur0 + step else cur0
  let rawH := cur * mult
  match maxH with
  | none => rawH
  | some mh => min mh rawH

/-- 23. Adaptive / Autosize Subtrees in `CollapsibleColumn` (`COLLAPSIBLE_AUTOSIZE`, 100 vectors,
        b/564054337):
        - `ERR` (30 vectors): Exact `ErrorLayout` shape (`title` + `detailsCol(prio=1, spacer +
          autosize)` + `btn(prio=2)`) across 5 resize frames (`tall`, `medium`, `tight`, `tiny`,
          `recover`), verifying Range-Widening Monotonicity against a narrower `maxFs` control.
        - `PAD` (25 vectors): Padded/spaced `Column(padV, colSp) { fixed1; fixed2; autosize }`
          across 3 budgets (`full`, `adapt`, `collapse`), verifying compositional intrinsic bounds
          and sequential Compose `Column` measurement.
        - `PRIO` (25 vectors): Multi-item `CollapsibleColumn(rootSp)` with `header(prio=none)`,
          `item1(prio=1, autosize)` (listed before `item2`), and `item2(prio=2, autosize)` across
          4 resize frames (`all_full`, `prio1_adapts`, `prio2_adapts`, `only_header`).
        - `CTL` (20 vectors): `Box(padding) { autosize }`, `Column(exactH) { autosize }`, and
          non-autosize `CoreText` overflow-collapse controls. -/
private def genCollapsibleAutosizeVectors : Gen (List (String × String × String)) := do
  let mut out : List (String × String × String) := []

  -- Part A (`ERR`, 30 vectors): ErrorLayout multi-frame resize + range-widening monotonicity
  for idx in List.range 30 do
    let titleH ← gPick #[80, 100, 140]
    let btnH ← gPick #[120, 160, 196]
    let spacerH ← gPick #[20, 28, 36]
    let minFs ← gPick #[20, 24, 28]
    let maxFs ← gPick #[80, 96, 112]
    let linesMult ← gPick #[3, 4, 5]
    let minTextH : Rat := (minFs * linesMult : Nat)
    let maxTextH : Rat := simCoreTextAutosizeH minFs maxFs linesMult none
    let minDetailsH : Rat := (spacerH : Rat) + minTextH
    let maxDetailsH : Rat := (spacerH : Rat) + maxTextH
    let fixedNeed : Rat := (titleH : Rat) + (btnH : Rat)
    let limTall : Rat := fixedNeed + maxDetailsH + 40
    let limAdapt : Rat := fixedNeed + minDetailsH + ((maxDetailsH - minDetailsH) / 3).floor.toNat
    let limTight : Rat := fixedNeed + minDetailsH - 12
    let limTiny : Rat := (titleH : Rat) + 20
    let frames : List Rat := [limTall, limAdapt, limTight, limTiny, limAdapt]
    -- Verify Lean AdaptiveNode model & Range-Widening Monotonicity in generator itself!
    let tItem : CollapsibleNode := .adaptive (.fixed 9 titleH .visible) none
    let bItem : CollapsibleNode := .adaptive (.fixed 19 btnH .visible) (some 2)
    let dWide : CollapsibleNode :=
      .adaptive (.col 13 0 0 none .visible [.fixed 15 spacerH .visible, .autosize 17 minTextH maxTextH .visible]) (some 1)
    let narrowMaxFs : Nat := minFs + 14
    let dNarrow : CollapsibleNode :=
      .adaptive (.col 13 0 0 none .visible
        [.fixed 15 spacerH .visible, .autosize 17 minTextH (simCoreTextAutosizeH minFs narrowMaxFs linesMult none) .visible])
        (some 1)
    let mut frameExps : List String := []
    for lim in frames do
      let rWide := collapsibleSelectTree .vertical lim 0 [tItem, dWide, bItem]
      let rNarrow := collapsibleSelectTree .vertical lim 0 [tItem, dNarrow, bItem]
      let isKept (r : CollapsibleTreeResult) (nid : Nat) : Bool :=
        (r.selections.find? fun s => s.id == nid).map (·.kept) == some true
      let keptT := isKept rWide 9
      let keptB := isKept rWide 19
      let keptD := isKept rWide 13
      if isKept rNarrow 13 && !keptD then
        panic! s!"COLLAPSIBLE_AUTOSIZE range-widening monotonicity violated on ERR {idx} lim={lim}"
      let expDetailsH : Rat :=
        if !keptD then 0
        else if fixedNeed + maxDetailsH ≤ lim then maxDetailsH
        else
          let remForText := lim - fixedNeed - (spacerH : Rat)
          (spacerH : Rat) + simCoreTextAutosizeH minFs maxFs linesMult (some remForText)
      frameExps := frameExps ++ [
        s!"{if keptT then 1 else 0},{if keptD then 1 else 0},{if keptB then 1 else 0},{fmtDec expDetailsH}"]
    let limStr := String.intercalate "," (frames.map fmtDec)
    let spec :=
      s!"ERR|{titleH},{btnH},{spacerH},{minFs},{maxFs},{linesMult}|{limStr}"
    let exp := String.intercalate ";" frameExps
    out := out ++ [(s!"coll_auto_err_{idx}", spec, exp)]

  -- Part B (`PAD`, 25 vectors): Padded/spaced Column { spacer1; spacer2; autosize }
  for idx in List.range 25 do
    let padV ← gPick #[0, 10, 16]
    let colSp ← gPick #[0, 8, 12]
    let spacer1H ← gPick #[20, 28, 36]
    let spacer2H ← gPick #[0, 16, 24]
    let minFs ← gPick #[18, 22, 26]
    let maxFs ← gPick #[70, 90, 110]
    let linesMult ← gPick #[3, 4]
    let minTextH : Rat := (minFs * linesMult : Nat)
    let maxTextH : Rat := simCoreTextAutosizeH minFs maxFs linesMult none
    let fixedOverhead : Rat :=
      if spacer2H > 0 then
        (2 * padV : Rat) + (spacer1H : Rat) + (colSp : Rat) + (spacer2H : Rat) + (colSp : Rat)
      else
        (2 * padV : Rat) + (spacer1H : Rat) + (colSp : Rat)
    let minColH : Rat := fixedOverhead + minTextH
    let maxColH : Rat := fixedOverhead + maxTextH
    let limFull : Rat := maxColH + 30
    let limAdapt : Rat := minColH + 60
    let limCollapse : Rat := minColH - 10
    let frames : List Rat := [limFull, limAdapt, limCollapse]
    let mut frameExps : List String := []
    for lim in frames do
      let chs : List AdaptiveNode :=
        if spacer2H > 0 then
          [.fixed 22 spacer1H .visible, .fixed 23 spacer2H .visible, .autosize 21 minTextH maxTextH .visible]
        else
          [.fixed 22 spacer1H .visible, .autosize 21 minTextH maxTextH .visible]
      let r := collapsibleSelectTree .vertical lim 0 [.adaptive (.col 20 (2 * padV) colSp none .visible chs) none]
      let kept := !r.selfHidden
      let expColH : Rat :=
        if !kept then 0
        else if maxColH ≤ lim then maxColH
        else
          let remForText := lim - fixedOverhead
          fixedOverhead + simCoreTextAutosizeH minFs maxFs linesMult (some remForText)
      frameExps := frameExps ++ [s!"{if kept then 1 else 0},{fmtDec expColH},{spacer1H}"]
    let spec :=
      s!"PAD|{padV},{colSp},{spacer1H},{spacer2H},{minFs},{maxFs},{linesMult}|" ++
      s!"{String.intercalate "," (frames.map fmtDec)}"
    let exp := String.intercalate ";" frameExps
    out := out ++ [(s!"coll_auto_pad_{idx}", spec, exp)]

  -- Part C (`PRIO`, 25 vectors): Multi-item priority cascade in CollapsibleColumn(rootSp)
  for idx in List.range 25 do
    let rootSp ← gPick #[0, 8, 12]
    let headerH ← gPick #[50, 70, 90]
    let min1 ← gPick #[18, 22, 26]
    let max1 ← gPick #[60, 80]
    let mult1 ← gPick #[2, 3]
    let min2 ← gPick #[18, 22, 26]
    let max2 ← gPick #[60, 80]
    let mult2 ← gPick #[2, 3]
    let minH1 : Rat := (min1 * mult1 : Nat)
    let maxH1 : Rat := simCoreTextAutosizeH min1 max1 mult1 none
    let minH2 : Rat := (min2 * mult2 : Nat)
    let maxH2 : Rat := simCoreTextAutosizeH min2 max2 mult2 none
    let limAllFull : Rat := (headerH : Rat) + (rootSp : Rat) + maxH2 + (rootSp : Rat) + maxH1 + 30
    let limPrio1Adapts : Rat := (headerH : Rat) + (rootSp : Rat) + maxH2 + (rootSp : Rat) + minH1 + 30
    let limPrio2Adapts : Rat := (headerH : Rat) + (rootSp : Rat) + minH2 + 30
    let limOnlyHeader : Rat := (headerH : Rat) + (rootSp : Rat) + minH2 - 10
    let frames : List Rat := [limAllFull, limPrio1Adapts, limPrio2Adapts, limOnlyHeader]
    let hItem : CollapsibleNode := .adaptive (.fixed 30 headerH .visible) none
    let i1Item : CollapsibleNode := .adaptive (.autosize 31 minH1 maxH1 .visible) (some 1)
    let i2Item : CollapsibleNode := .adaptive (.autosize 32 minH2 maxH2 .visible) (some 2)
    let mut frameExps : List String := []
    for lim in frames do
      let r := collapsibleSelectTree .vertical lim rootSp [hItem, i1Item, i2Item]
      let isKept (nid : Nat) : Bool :=
        (r.selections.find? fun s => s.id == nid).map (·.kept) == some true
      let keptH := isKept 30
      let kept2 := isKept 32
      let kept1 := isKept 31
      let expH2 : Rat :=
        if !kept2 then 0
        else if (headerH : Rat) + (rootSp : Rat) + maxH2 ≤ lim then maxH2
        else simCoreTextAutosizeH min2 max2 mult2 (some (lim - (headerH : Rat) - (rootSp : Rat)))
      let usedAfter2 : Rat := (headerH : Rat) + (rootSp : Rat) + expH2
      let expH1 : Rat :=
        if !kept1 then 0
        else if usedAfter2 + (rootSp : Rat) + maxH1 ≤ lim then maxH1
        else simCoreTextAutosizeH min1 max1 mult1 (some (lim - usedAfter2 - (rootSp : Rat)))
      frameExps := frameExps ++ [
        s!"{if keptH then 1 else 0},{if kept1 then 1 else 0},{if kept2 then 1 else 0},{fmtDec expH1},{fmtDec expH2}"]
    let spec :=
      s!"PRIO|{rootSp},{headerH},{min1},{max1},{mult1},{min2},{max2},{mult2}|" ++
      s!"{String.intercalate "," (frames.map fmtDec)}"
    let exp := String.intercalate ";" frameExps
    out := out ++ [(s!"coll_auto_prio_{idx}", spec, exp)]

  -- Part D (`CTL`, 20 vectors): Box(pad){autosize}, Column(exactH){autosize}, non-autosize CoreText
  for idx in List.range 20 do
    let mode := idx % 3
    let minFs ← gPick #[20, 24]
    let maxFs ← gPick #[72, 96]
    let mult ← gPick #[3, 4]
    let minH : Rat := (minFs * mult : Nat)
    let maxH : Rat := simCoreTextAutosizeH minFs maxFs mult none
    if mode == 0 then
      -- Box(padV) { autosize }
      let padV ← gPick #[12, 20, 30]
      let minBox : Rat := (2 * padV : Rat) + minH
      let maxBox : Rat := (2 * padV : Rat) + maxH
      let frames : List Rat := [maxBox + 20, minBox + 40, minBox - 10]
      let mut frameExps : List String := []
      for lim in frames do
        let node := AdaptiveNode.box 40 (2 * padV) none .visible [.autosize 41 minH maxH .visible]
        let r := collapsibleSelectTree .vertical lim 0 [.adaptive node none]
        let kept := !r.selfHidden
        let expH : Rat :=
          if !kept then 0
          else if maxBox ≤ lim then maxBox
          else (2 * padV : Rat) + simCoreTextAutosizeH minFs maxFs mult (some (lim - (2 * padV : Rat)))
        frameExps := frameExps ++ [s!"{if kept then 1 else 0},{fmtDec expH}"]
      let spec := s!"CTL|BOX,{padV},{minFs},{maxFs},{mult}|{String.intercalate "," (frames.map fmtDec)}"
      out := out ++ [(s!"coll_auto_ctl_box_{idx}", spec, String.intercalate ";" frameExps)]
    else if mode == 1 then
      -- Column(exactH) { autosize }: must still collapse whenever lim < exactH!
      let exactH ← gPick #[220, 260, 300]
      let frames : List Rat := [(exactH : Rat) + 30, (exactH : Rat), (exactH : Rat) - 20]
      let mut frameExps : List String := []
      for lim in frames do
        let node := AdaptiveNode.col 40 0 0 (some exactH) .visible [.autosize 41 minH maxH .visible]
        let r := collapsibleSelectTree .vertical lim 0 [.adaptive node none]
        let kept := !r.selfHidden
        let expH : Rat := if kept then (exactH : Rat) else 0
        frameExps := frameExps ++ [s!"{if kept then 1 else 0},{fmtDec expH}"]
      let spec := s!"CTL|EXACT,{exactH},{minFs},{maxFs},{mult}|{String.intercalate "," (frames.map fmtDec)}"
      out := out ++ [(s!"coll_auto_ctl_exact_{idx}", spec, String.intercalate ";" frameExps)]
    else
      -- Non-autosize CoreText(baseFs, mult): must still collapse whenever lim < baseFs * mult!
      let baseFs ← gPick #[48, 60]
      let fixedH : Rat := (baseFs * mult : Nat)
      let frames : List Rat := [fixedH + 20, fixedH, fixedH - 20]
      let mut frameExps : List String := []
      for lim in frames do
        let node := AdaptiveNode.fixed 41 fixedH .visible
        let r := collapsibleSelectTree .vertical lim 0 [.adaptive node none]
        let kept := !r.selfHidden
        let expH : Rat := if kept then fixedH else 0
        frameExps := frameExps ++ [s!"{if kept then 1 else 0},{fmtDec expH}"]
      let spec := s!"CTL|FIXED,{baseFs},{minFs},{maxFs},{mult}|{String.intercalate "," (frames.map fmtDec)}"
      out := out ++ [(s!"coll_auto_ctl_fixed_{idx}", spec, String.intercalate ";" frameExps)]
  pure out

def main : IO Unit := do
  let seed : Rng := ⟨20260606⟩
  let ((mods, lins, cfbs, anims, hits, dens, nests, boxes, flows, draws, scrolls, states, nColls, mfTrees, cVis, visHier, deepColl, intrs, fpms, incs, fqs, pvs, cas), _) :=
    (do
      let m ← genModChainVectors
      let l ← genLinearVectors
      let c ← genCollapsibleAndFitBoxVectors
      let a ← genAnimVectors
      let h ← genHitTestVectors
      let d ← genDensityVectors
      let n ← genNestedVectors
      let b ← genBoxVectors
      let f ← genFlowVectors
      let dr ← genDrawFrameVectors
      let sc ← genScrollVectors
      let st ← genStateTransitionVectors
      let nc ← genNestedCollapsibleVectors
      let mf ← genMultiFrameTreeVectors
      let cv ← genCustomVisibilityVectors
      let vh ← genVisibilityAndHierarchyVectors
      let dc ← genDeepCollapsibleAndEasingVectors
      let iv ← genIntrinsicVectors
      let fp ← genFillParentMaxVectors
      let inc ← genIncrementalVectors
      let fq ← genFrameQuiescenceVectors
      let pv ← genPaintVarQuiescenceVectors
      let ca ← genCollapsibleAutosizeVectors
      pure (m, l, c, a, h, d, n, b, f, dr, sc, st, nc, mf, cv, vh, dc, iv, fp, inc, fq, pv, ca)).run seed
  let total :=
    mods.length + lins.length + cfbs.length + anims.length + hits.length + dens.length +
    nests.length + boxes.length + flows.length + draws.length + scrolls.length + states.length +
    nColls.length + mfTrees.length + cVis.length + visHier.length + deepColl.length +
    intrs.length + fpms.length + incs.length + fqs.length + pvs.length + cas.length
  IO.println s!"// GENERATED BY LeanCompositionalTestGen.lean ({total} IdealSpec vectors)"
  let emit (tag : String) (vs : List (String × String × String)) : IO Unit := do
    IO.println s!"BEGIN {tag} {vs.length}"
    for (n, s, e) in vs do
      IO.println s!"{n} || {s} || {e}"
    IO.println s!"END {tag}"
  emit "MOD_CHAIN" mods
  emit "LINEAR" lins
  emit "COLLAPSIBLE_FITBOX" cfbs
  emit "ANIMATION" anims
  emit "HIT_TEST" hits
  emit "DENSITY" dens
  emit "NESTED" nests
  emit "BOX" boxes
  emit "FLOW" flows
  emit "DRAW_FRAMES" draws
  emit "SCROLL" scrolls
  emit "STATE_TRANSITION" states
  emit "NESTED_COLLAPSIBLE" nColls
  emit "MULTI_FRAME_TREE" mfTrees
  emit "CUSTOM_VISIBILITY" cVis
  emit "VISIBILITY_AND_HIERARCHY" visHier
  emit "DEEP_COLLAPSIBLE_AND_EASING" deepColl
  emit "INTRINSIC" intrs
  emit "FILL_PARENT_MAX" fpms
  emit "INCREMENTAL_RELAYOUT" incs
  emit "FRAME_QUIESCENCE" fqs
  emit "PAINT_VAR_QUIESCENCE" pvs
  emit "COLLAPSIBLE_AUTOSIZE" cas
