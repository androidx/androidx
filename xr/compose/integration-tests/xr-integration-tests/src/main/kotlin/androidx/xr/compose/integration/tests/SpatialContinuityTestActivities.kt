/*
 * Copyright 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package androidx.xr.compose.integration.tests

import androidx.activity.ComponentActivity

/**
 * Primary Full-Space-Managed host [ComponentActivity] used by [SpatialContinuityTest], matching the
 * `PROPERTY_XR_ACTIVITY_START_MODE = XR_ACTIVITY_START_MODE_FULL_SPACE_MANAGED` configuration of
 * `SpatialContinuityActivity` in `:xr:compose:integration-tests:testapp`.
 */
class SpatialContinuityTestActivityA : ComponentActivity()

/**
 * Secondary Full-Space-Managed host [ComponentActivity] launched during multi-Activity
 * [SpatialContinuityTest] flows (`Activity A -> Activity B`).
 */
internal class SpatialContinuityTestActivityB : ComponentActivity()

/**
 * Tertiary Full-Space-Managed host [ComponentActivity] launched during chained multi-Activity
 * [SpatialContinuityTest] flows (`Activity A -> Activity B -> Activity C`).
 */
internal class SpatialContinuityTestActivityC : ComponentActivity()
