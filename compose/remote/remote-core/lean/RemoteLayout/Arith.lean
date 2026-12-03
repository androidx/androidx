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
  Exact rational arithmetic helper lemmas for the RemoteCompose compositional layout spec.
  Built strictly on Lean 4's core `Std` / `Init` with zero external dependencies.
-/
import Std

namespace RemoteLayout

/-- Clamp `x` to `[lo, hi]` (`min hi (max lo x)`). -/
def clamp (lo hi x : Rat) : Rat :=
  min hi (max lo x)

theorem clamp_ge_lo {lo hi x : Rat} (h : lo ≤ hi) :
    lo ≤ clamp lo hi x := by
  unfold clamp
  grind

theorem clamp_le_hi (lo hi x : Rat) :
    clamp lo hi x ≤ hi := by
  unfold clamp
  grind

theorem clamp_of_bounds {lo hi x : Rat} (hlo : lo ≤ x) (hhi : x ≤ hi) :
    clamp lo hi x = x := by
  unfold clamp
  grind

theorem natCast_rat_nonneg (n : Nat) : (0 : Rat) ≤ (n : Rat) := by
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

theorem rat_div_nonneg {a b : Rat} (ha : 0 ≤ a) (hb : 0 ≤ b) : 0 ≤ a / b := by
  rw [Rat.div_def]
  exact Rat.mul_nonneg ha (rat_inv_nonneg hb)

/-- Exact rational linear interpolation `a * (1 - p) + b * p`. -/
def ratLerp (a b p : Rat) : Rat :=
  a * (1 - p) + b * p

theorem ratLerp_zero (a b : Rat) : ratLerp a b 0 = a := by
  unfold ratLerp; grind

theorem ratLerp_one (a b : Rat) : ratLerp a b 1 = b := by
  unfold ratLerp; grind

end RemoteLayout
