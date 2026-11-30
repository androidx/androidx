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
  Exact rational arithmetic helper lemmas for the RemoteCompose layout model.
  Built strictly on Lean 4's core `Std` / `Init` with zero external dependencies.
-/
import Std

namespace RemoteLayout

/-- Clamp `x` to `[lo, hi]` using Java's `Math.min(hi, Math.max(lo, x))` order. -/
def clamp (lo hi x : Rat) : Rat :=
  min hi (max lo x)

/-- Clamp `x` to `[lo, hi]` using `Math.min(Math.max(x, lo), hi)` order
    (used in `BaseModernMeasurePolicy`: `max` then `min`). -/
def clampMaxMin (lo hi x : Rat) : Rat :=
  min (max x lo) hi

/-- Clamp `x` to `[lo, hi]` using `Math.max(lo, Math.min(x, hi))` order
    (used in `DimensionConstraintsModifierOperation.applyWidthConstraint/applyHeightConstraint`).
    Agrees with `clamp` whenever `lo ≤ hi`, but yields `lo` (instead of `hi`) on inverted
    intervals `lo > hi` such as the `-1` unbounded sentinel! -/
def clampMinMax (lo hi x : Rat) : Rat :=
  max lo (min x hi)

theorem clamp_eq_clampMaxMin (lo hi x : Rat) :
    clamp lo hi x = clampMaxMin lo hi x := by
  unfold clamp clampMaxMin
  grind

theorem clampMinMax_eq_clamp_of_le {lo hi : Rat} (h : lo ≤ hi) (x : Rat) :
    clampMinMax lo hi x = clamp lo hi x := by
  unfold clampMinMax clamp
  grind

theorem clamp_ge_lo {lo hi x : Rat} (h : lo ≤ hi) :
    lo ≤ clamp lo hi x := by
  unfold clamp
  grind

theorem clamp_le_hi (lo hi x : Rat) :
    clamp lo hi x ≤ hi := by
  unfold clamp
  grind

theorem clampMaxMin_ge_lo {lo hi x : Rat} (h : lo ≤ hi) :
    lo ≤ clampMaxMin lo hi x := by
  unfold clampMaxMin
  grind

theorem clampMaxMin_le_hi (lo hi x : Rat) :
    clampMaxMin lo hi x ≤ hi := by
  unfold clampMaxMin
  grind

theorem clamp_of_bounds {lo hi x : Rat} (hlo : lo ≤ x) (hhi : x ≤ hi) :
    clamp lo hi x = x := by
  unfold clamp
  grind

theorem clampMaxMin_of_bounds {lo hi x : Rat} (hlo : lo ≤ x) (hhi : x ≤ hi) :
    clampMaxMin lo hi x = x := by
  unfold clampMaxMin
  grind

theorem natCast_rat_nonneg (n : Nat) : (0 : Rat) ≤ (n : Rat) := by
  grind

theorem natCast_rat_pos {n : Nat} (h : 0 < n) : (0 : Rat) < (n : Rat) := by
  have h1 : (1 : Rat) ≤ (n : Rat) := by
    have : (1 : Int) ≤ (n : Int) := by omega
    exact Rat.intCast_le_intCast.mpr this
  grind

theorem natCast_rat_ne_zero {n : Nat} (h : 0 < n) : (n : Rat) ≠ 0 := by
  have hpos := natCast_rat_pos h
  grind

theorem rat_inv_nonneg {a : Rat} (ha : 0 ≤ a) : (0 : Rat) ≤ a⁻¹ := by
  by_cases h0 : a = 0
  · subst h0; simp
  · by_cases hlt : 0 ≤ a⁻¹
    · exact hlt
    · exfalso
      have hneg : 0 ≤ -a⁻¹ := by grind
      have hprod : 0 ≤ a * (-a⁻¹) := Rat.mul_nonneg ha hneg
      have hinv : a * a⁻¹ = 1 := by grind
      grind

theorem rat_mul_nonneg {a b : Rat} (ha : 0 ≤ a) (hb : 0 ≤ b) : 0 ≤ a * b :=
  Rat.mul_nonneg ha hb

theorem rat_div_nonneg {a b : Rat} (ha : 0 ≤ a) (hb : 0 ≤ b) : 0 ≤ a / b := by
  rw [Rat.div_def]
  exact Rat.mul_nonneg ha (rat_inv_nonneg hb)

theorem rat_mul_div_cancel {a b : Rat} (hb : b ≠ 0) : b * (a / b) = a := by
  grind

theorem rat_div_mul_cancel {a b : Rat} (hb : b ≠ 0) : (a / b) * b = a := by
  grind

theorem rat_div_le_self {a b : Rat} (ha : 0 ≤ a) (hb : 1 ≤ b) : a / b ≤ a := by
  have hb_pos : 0 < b := by grind
  have hb_ne : b ≠ 0 := by grind
  have h1 : 0 ≤ a * (b - 1) := Rat.mul_nonneg ha (by grind)
  have h2 : 0 ≤ (a * (b - 1)) / b := rat_div_nonneg h1 (by grind)
  have h3 : (a * (b - 1)) / b = a - a / b := by grind
  grind

end RemoteLayout
