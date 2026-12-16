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
  Umbrella re-export for RemoteCompose's compositional layout & animation specification
  (`LayoutManager.COMPOSITIONAL_MEASURE`).

  Submodules:
    - `RemoteLayout.Arith`      — exact rational clamping, division, and lerp lemmas
    - `RemoteLayout.Types`      — `Visibility`, `Length`, `Axis`, `Vec2`, `Rect`, `AxisBounds`,
                                  `IdealConstraints`, and `EffectiveVis` semilattice
    - `RemoteLayout.ModChain`   — `IdealMod` (including `fillParentMax` & `intrinsic`),
                                  `evalModChainWithIntrinsic`, `evalIntrinsicChain`
    - `RemoteLayout.Linear`     — `Align`, `Arrange`, `measureLinear`, `computeLinearIntrinsic`,
                                  `alignBy`, and linear relayout-boundary soundness
    - `RemoteLayout.Containers` — `Collapsible` (including adaptive/autosize subtrees,
                                  b/564054337), `FitBox`, `Box`, `Flow`, `State`, `zOrderHitTest`
    - `RemoteLayout.Animation`  — `EasingFn` (`bounceEasing`, `overshootEasing`), `Track`,
                                  `PresenceTrack`, `IdealComponent`, `StateLayoutDriver`, `IdealTree`
    - `RemoteLayout.Incremental` — dynamic partial relayout protocol (`mNeedsMeasure`, cache
                                  guard, dirty-boundary queue, escalation) and producer ordering
    - `RemoteLayout.Quiescence`  — unified frame-loop visibility & paint-phase `VariableSupport`
                                  quiescence (`GTree.paintFrameG`, MV=5 + MV≤4, stably-`GONE`
                                  isolation, b/596730091 & b/597263636)
    - `RemoteLayout.Regressions` — concrete regression refutations & liveness witnesses across
                                  b/594293995, b/594295306, b/596730091, b/597263636, b/564054337
-/
import RemoteLayout.Arith
import RemoteLayout.Types
import RemoteLayout.ModChain
import RemoteLayout.Linear
import RemoteLayout.Containers
import RemoteLayout.Animation
import RemoteLayout.Incremental
import RemoteLayout.Quiescence
import RemoteLayout.Regressions
