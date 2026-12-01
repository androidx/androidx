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
  Core AST and geometric types for the RemoteCompose layout engine (`remote-core`).
  Pass 1 + Pass 2: Box, Row, Column, Leaf Component, ordered Modifier chain
  (Padding, Width/Height, WidthIn/HeightIn, RequiredWidthIn/RequiredHeightIn,
  Decorator, ClickHandler, TouchHandler), Alignment, Arrangement, spacedBy,
  and Visibility.
  All coordinates and dimensions use exact rationals (`Rat`) to eliminate floating-point noise.
-/

namespace RemoteLayout

/-- Visibility states from `Component.Visibility` (`Component.java`). -/
inductive Visibility where
  | visible
  | invisible
  | gone
deriving Repr, DecidableEq, Inhabited

def Visibility.isGone : Visibility → Bool
  | .visible => false
  | .invisible => false
  | .gone => true

/-- Four-sided padding (`PaddingModifierOperation`). -/
structure Padding where
  left : Rat
  top : Rat
  right : Rat
  bottom : Rat
deriving Repr, DecidableEq, Inhabited

def Padding.zero : Padding := ⟨0, 0, 0, 0⟩
def Padding.horiz (p : Padding) : Rat := p.left + p.right
def Padding.vert (p : Padding) : Rat := p.top + p.bottom
def Padding.add (a b : Padding) : Padding :=
  ⟨a.left + b.left, a.top + b.top, a.right + b.right, a.bottom + b.bottom⟩
def Padding.nonNeg (p : Padding) : Prop :=
  0 ≤ p.left ∧ 0 ≤ p.top ∧ 0 ≤ p.right ∧ 0 ≤ p.bottom

/-- Dimension modifier types (`DimensionModifierOperation.Type`, core v1).
    - `wrap` : `WRAP` (default when no width/height modifier is present)
    - `exact v` : `EXACT` (pixel value `v`)
    - `fill none` : `FILL` with `NaN` fraction (fill 100% of max)
    - `fill (some f)` : `FILL` with explicit fraction `f` (e.g. `fillMaxWidth(0.5)`) -/
inductive DimMod where
  | wrap
  | exact (value : Rat)
  | fill (fraction : Option Rat := none)
deriving Repr, DecidableEq, Inhabited

def DimMod.isWrap : DimMod → Bool
  | .wrap => true
  | _ => false

/-- Min/max dimension constraint (`WidthInModifierOperation`, `HeightInModifierOperation`,
    and `DimensionConstraintsModifierOperation`).
    - `minVal = none` / `maxVal = none` represents an omitted bound (wire sentinel `-1` in Java,
      per `WidthInModifierOperation.java:86-87` and `DimensionConstraintsModifierOperation.java:116-120`).
    - `required = false`: non-required constraint (`widthIn`, `heightIn`, `HORIZONTAL_CONSTRAINTS`,
      `VERTICAL_CONSTRAINTS`).
    - `required = true`: required constraint (`requiredWidthIn`, `requiredHeightIn`,
      `REQUIRED_HORIZONTAL_CONSTRAINTS`, `REQUIRED_VERTICAL_CONSTRAINTS`). -/
structure DimConstraint where
  minVal : Option Rat := none
  maxVal : Option Rat := none
  required : Bool := false
deriving Repr, DecidableEq, Inhabited

/-- Raw wire value read by Java (`-1` when the bound is not applied). -/
def DimConstraint.javaRawMin (dc : DimConstraint) : Rat := dc.minVal.getD (-1)
def DimConstraint.javaRawMax (dc : DimConstraint) : Rat := dc.maxVal.getD (-1)

/-- Ordered modifier operations attached to a `LayoutComponent` (`ComponentModifiers`).
    Order matters:
    - Paddings before the first width/height modifier expand the outer size; paddings after
      shrink only the inner content box (`LayoutComponent.java:659-784`).
    - Paddings before a `decorator` shrink its laid-out bounds and translate its paint origin
      (`ComponentModifiers.java:146-205`).
    - Paddings before a `clickHandler`/`touchHandler` are subtracted from dispatched gesture
      coordinates (`ComponentModifiers.java:227-400`).
    - Dimension constraints (`widthIn`, `heightIn`) constrain min/max bounds (`BaseModernMeasurePolicy.java:70-79`). -/
inductive LayoutMod where
  | padding (p : Padding)
  | width (d : DimMod)
  | height (d : DimMod)
  | widthIn (c : DimConstraint)
  | heightIn (c : DimConstraint)
  | decorator (tag : Nat)
  | clickHandler (tag : Nat)
  | touchHandler (tag : Nat)
deriving Repr, DecidableEq

/-- Horizontal alignment (used by `BoxLayout` and cross-axis of `ColumnLayout`). -/
inductive HAlign where
  | start
  | center
  | end_
deriving Repr, DecidableEq, Inhabited

/-- Vertical alignment (used by `BoxLayout` and cross-axis of `RowLayout`). -/
inductive VAlign where
  | top
  | center
  | bottom
deriving Repr, DecidableEq, Inhabited

/-- Horizontal main-axis arrangement (used by `RowLayout`). -/
inductive HArrange where
  | start
  | center
  | end_
  | spaceBetween
  | spaceEvenly
  | spaceAround
deriving Repr, DecidableEq, Inhabited

/-- Vertical main-axis arrangement (used by `ColumnLayout`). -/
inductive VArrange where
  | top
  | center
  | bottom
  | spaceBetween
  | spaceEvenly
  | spaceAround
deriving Repr, DecidableEq, Inhabited

/-- Measurement constraints `(minW, maxW, minH, maxH)` passed top-down to `measure`. -/
structure Constraints where
  minW : Rat
  maxW : Rat
  minH : Rat
  maxH : Rat
deriving Repr, DecidableEq, Inhabited

def Constraints.valid (c : Constraints) : Prop :=
  0 ≤ c.minW ∧ c.minW ≤ c.maxW ∧ 0 ≤ c.minH ∧ c.minH ≤ c.maxH

/-- Component tree AST (Pass 1 + Pass 2). -/
inductive Node where
  | leaf (id : Nat) (w h : Rat) (vis : Visibility)
  | box (id : Nat) (mods : List LayoutMod) (hAlign : HAlign) (vAlign : VAlign)
      (vis : Visibility) (children : List Node)
  | row (id : Nat) (mods : List LayoutMod) (hArrange : HArrange) (vAlign : VAlign)
      (spacedBy : Rat) (vis : Visibility) (children : List Node)
  | column (id : Nat) (mods : List LayoutMod) (hAlign : HAlign) (vArrange : VArrange)
      (spacedBy : Rat) (vis : Visibility) (children : List Node)
deriving Repr

def Node.id : Node → Nat
  | .leaf i _ _ _ => i
  | .box i _ _ _ _ _ => i
  | .row i _ _ _ _ _ _ => i
  | .column i _ _ _ _ _ _ => i

def Node.vis : Node → Visibility
  | .leaf _ _ _ v => v
  | .box _ _ _ _ v _ => v
  | .row _ _ _ _ _ v _ => v
  | .column _ _ _ _ _ v _ => v

def Node.mods : Node → List LayoutMod
  | .leaf _ _ _ _ => []
  | .box _ ms _ _ _ _ => ms
  | .row _ ms _ _ _ _ _ => ms
  | .column _ ms _ _ _ _ _ => ms

def Node.isLayoutManager : Node → Bool
  | .leaf _ _ _ _ => false
  | _ => true

/-- Measured position (relative to parent's padded content origin) and size of one node. -/
structure MeasuredBox where
  id : Nat
  x : Rat
  y : Rat
  w : Rat
  h : Rat
  vis : Visibility
deriving Repr, DecidableEq, Inhabited

/-- Complete layout output tree mirroring the input `Node` structure. -/
inductive LayoutTree where
  | mk (box : MeasuredBox) (children : List LayoutTree)
deriving Repr

def LayoutTree.box : LayoutTree → MeasuredBox
  | .mk b _ => b

def LayoutTree.children : LayoutTree → List LayoutTree
  | .mk _ cs => cs

def LayoutTree.withPos (t : LayoutTree) (nx ny : Rat) : LayoutTree :=
  match t with
  | .mk b cs => .mk { b with x := nx, y := ny } cs

mutual
private def LayoutTree.decEq : (a b : LayoutTree) → Decidable (a = b)
  | .mk ba ca, .mk bb cb =>
    match _root_.decEq ba bb, LayoutTree.decEqList ca cb with
    | isTrue hb, isTrue hc => isTrue (by subst hb; subst hc; rfl)
    | isFalse hb, _ => isFalse (by intro h; cases h; exact hb rfl)
    | _, isFalse hc => isFalse (by intro h; cases h; exact hc rfl)

private def LayoutTree.decEqList : (a b : List LayoutTree) → Decidable (a = b)
  | [], [] => isTrue rfl
  | [], _ :: _ => isFalse (by intro h; cases h)
  | _ :: _, [] => isFalse (by intro h; cases h)
  | a :: as, b :: bs =>
    match LayoutTree.decEq a b, LayoutTree.decEqList as bs with
    | isTrue hab, isTrue habs => isTrue (by subst hab; subst habs; rfl)
    | isFalse hab, _ => isFalse (by intro h; cases h; exact hab rfl)
    | _, isFalse habs => isFalse (by intro h; cases h; exact habs rfl)
end

instance : DecidableEq LayoutTree := LayoutTree.decEq

/-! ## Modifier-list extraction helpers (`LayoutComponent.inflate` & `computeModifierDefined*`) -/

/-- Sum of all `Padding` modifiers in the list (`LayoutComponent.java:380-391`). -/
def totalPadding : List LayoutMod → Padding
  | [] => Padding.zero
  | .padding p :: rest => Padding.add p (totalPadding rest)
  | _ :: rest => totalPadding rest

/-- First `Width` modifier in the list, defaulting to `.wrap` (`LayoutComponent.java:392, 427`). -/
def firstWidthMod : List LayoutMod → DimMod
  | [] => .wrap
  | .width d :: _ => d
  | _ :: rest => firstWidthMod rest

/-- First `Height` modifier in the list, defaulting to `.wrap` (`LayoutComponent.java:394, 430`). -/
def firstHeightMod : List LayoutMod → DimMod
  | [] => .wrap
  | .height d :: _ => d
  | _ :: rest => firstHeightMod rest

/-- Last horizontal dimension constraint in the list (`LayoutComponent.java:396-409`). -/
def lastWidthInAux (acc : Option DimConstraint) : List LayoutMod → Option DimConstraint
  | [] => acc
  | .widthIn dc :: rest => lastWidthInAux (some dc) rest
  | _ :: rest => lastWidthInAux acc rest

def lastWidthIn (mods : List LayoutMod) : Option DimConstraint :=
  lastWidthInAux none mods

/-- Last vertical dimension constraint in the list (`LayoutComponent.java:398-409`). -/
def lastHeightInAux (acc : Option DimConstraint) : List LayoutMod → Option DimConstraint
  | [] => acc
  | .heightIn dc :: rest => lastHeightInAux (some dc) rest
  | _ :: rest => lastHeightInAux acc rest

def lastHeightIn (mods : List LayoutMod) : Option DimConstraint :=
  lastHeightInAux none mods

/-- Predicate: does the modifier list contain any horizontal dimension constraint? -/
def hasWidthIn : List LayoutMod → Bool
  | [] => false
  | .widthIn _ :: _ => true
  | _ :: rest => hasWidthIn rest

/-- Predicate: does the modifier list contain any vertical dimension constraint? -/
def hasHeightIn : List LayoutMod → Bool
  | [] => false
  | .heightIn _ :: _ => true
  | _ :: rest => hasHeightIn rest

/-- Predicate: does the modifier list contain any `required` horizontal dimension constraint? -/
def hasRequiredWidthIn : List LayoutMod → Bool
  | [] => false
  | .widthIn dc :: rest => dc.required || hasRequiredWidthIn rest
  | _ :: rest => hasRequiredWidthIn rest

/-- Predicate: does the modifier list contain any `required` vertical dimension constraint? -/
def hasRequiredHeightIn : List LayoutMod → Bool
  | [] => false
  | .heightIn dc :: rest => dc.required || hasRequiredHeightIn rest
  | _ :: rest => hasRequiredHeightIn rest

/-- Clean outer width defined by padding preceding the first `Width` modifier
    (without `widthIn` injection inside the dimension loop). -/
def modifierDefinedWidth (maxW : Rat) : List LayoutMod → Rat
  | [] => 0
  | .padding p :: rest => p.horiz + modifierDefinedWidth maxW rest
  | .width (.exact v) :: _ => v
  | .width (.fill _) :: _ => maxW
  | .width .wrap :: _ => 0
  | _ :: rest => modifierDefinedWidth maxW rest

/-- Clean outer height defined by padding preceding the first `Height` modifier. -/
def modifierDefinedHeight (maxH : Rat) : List LayoutMod → Rat
  | [] => 0
  | .padding p :: rest => p.vert + modifierDefinedHeight maxH rest
  | .height (.exact v) :: _ => v
  | .height (.fill _) :: _ => maxH
  | .height .wrap :: _ => 0
  | _ :: rest => modifierDefinedHeight maxH rest

/-- Faithful Java `LayoutComponent.computeModifierDefinedWidth` (`LayoutComponent.java:659-695`):
    accumulates horizontal padding before the first `WidthModifierOperation`; when it hits an
    explicit `WidthModifierOperation`, applies `w = max(w, widthIn.getMin())` if `widthIn != null`
    and breaks. If no explicit `WidthModifierOperation` exists in the list, `widthIn` is NOT
    applied here (matching `LayoutComponent.java:427-438, 670-683`). -/
def modifierDefinedWidthJavaAux (maxW : Rat) (wIn : Option DimConstraint) : List LayoutMod → Rat
  | [] => 0
  | .padding p :: rest => p.horiz + modifierDefinedWidthJavaAux maxW wIn rest
  | .width d :: _ =>
    let w0 := match d with
      | .exact v => v
      | .fill _ => maxW
      | .wrap => 0
    match wIn with
    | none => w0
    | some dc => max w0 dc.javaRawMin
  | _ :: rest => modifierDefinedWidthJavaAux maxW wIn rest

def modifierDefinedWidthJava (maxW : Rat) (mods : List LayoutMod) : Rat :=
  modifierDefinedWidthJavaAux maxW (lastWidthIn mods) mods

/-- Faithful Java `LayoutComponent.computeModifierDefinedHeight` (`LayoutComponent.java:748-784`). -/
def modifierDefinedHeightJavaAux (maxH : Rat) (hIn : Option DimConstraint) : List LayoutMod → Rat
  | [] => 0
  | .padding p :: rest => p.vert + modifierDefinedHeightJavaAux maxH hIn rest
  | .height d :: _ =>
    let h0 := match d with
      | .exact v => v
      | .fill _ => maxH
      | .wrap => 0
    match hIn with
    | none => h0
    | some dc => max h0 dc.javaRawMin
  | _ :: rest => modifierDefinedHeightJavaAux maxH hIn rest

def modifierDefinedHeightJava (maxH : Rat) (mods : List LayoutMod) : Rat :=
  modifierDefinedHeightJavaAux maxH (lastHeightIn mods) mods

/-! ## Visibility aggregation helpers on measured children -/

def countVisible : List LayoutTree → Nat
  | [] => 0
  | t :: ts => (if t.box.vis.isGone then 0 else 1) + countVisible ts

def sumVisibleWidth : List LayoutTree → Rat
  | [] => 0
  | t :: ts => (if t.box.vis.isGone then 0 else t.box.w) + sumVisibleWidth ts

def sumVisibleHeight : List LayoutTree → Rat
  | [] => 0
  | t :: ts => (if t.box.vis.isGone then 0 else t.box.h) + sumVisibleHeight ts

def maxVisibleWidth : List LayoutTree → Rat
  | [] => 0
  | t :: ts =>
    if t.box.vis.isGone then maxVisibleWidth ts
    else max t.box.w (maxVisibleWidth ts)

def maxVisibleHeight : List LayoutTree → Rat
  | [] => 0
  | t :: ts =>
    if t.box.vis.isGone then maxVisibleHeight ts
    else max t.box.h (maxVisibleHeight ts)

/-! ## Axis transposition (`Row` ↔ `Column` duality) -/

def transposePadding (p : Padding) : Padding := ⟨p.top, p.left, p.bottom, p.right⟩

def transposeMod : LayoutMod → LayoutMod
  | .padding p => .padding (transposePadding p)
  | .width d => .height d
  | .height d => .width d
  | .widthIn c => .heightIn c
  | .heightIn c => .widthIn c
  | .decorator tag => .decorator tag
  | .clickHandler tag => .clickHandler tag
  | .touchHandler tag => .touchHandler tag

def transposeHAlign : HAlign → VAlign
  | .start => .top
  | .center => .center
  | .end_ => .bottom

def transposeVAlign : VAlign → HAlign
  | .top => .start
  | .center => .center
  | .bottom => .end_

def transposeHArrange : HArrange → VArrange
  | .start => .top
  | .center => .center
  | .end_ => .bottom
  | .spaceBetween => .spaceBetween
  | .spaceEvenly => .spaceEvenly
  | .spaceAround => .spaceAround

def transposeVArrange : VArrange → HArrange
  | .top => .start
  | .center => .center
  | .bottom => .end_
  | .spaceBetween => .spaceBetween
  | .spaceEvenly => .spaceEvenly
  | .spaceAround => .spaceAround

def transposeConstraints (c : Constraints) : Constraints :=
  ⟨c.minH, c.maxH, c.minW, c.maxW⟩

def transposeBox (b : MeasuredBox) : MeasuredBox :=
  ⟨b.id, b.y, b.x, b.h, b.w, b.vis⟩

def transposeNode : Node → Node
  | .leaf i w h v => .leaf i h w v
  | .box i ms ha va v cs =>
    .box i (ms.map transposeMod) (transposeVAlign va) (transposeHAlign ha) v (cs.map transposeNode)
  | .row i ms ha va sp v cs =>
    .column i (ms.map transposeMod) (transposeVAlign va) (transposeHArrange ha) sp v (cs.map transposeNode)
  | .column i ms ha va sp v cs =>
    .row i (ms.map transposeMod) (transposeVArrange va) (transposeHAlign ha) sp v (cs.map transposeNode)

def transposeTree : LayoutTree → LayoutTree
  | .mk b cs => .mk (transposeBox b) (cs.map transposeTree)

end RemoteLayout
