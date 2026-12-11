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

package androidx.compose.ui.graphics

import android.os.Build
import androidx.annotation.VisibleForTesting

// LayoutLib (Android Studio Preview / Paparazzi) and Robolectric back HWUI with SkiaCpuPipeline,
// where RecordingCanvas.isHardwareAccelerated() returns true even though SkBitmapDevice::drawMesh
// is an unimplemented no-op (and MeshSpecification.make fails in Robolectric). Use the drawVertices
// renderer in these environments so MeshGradientPainter renders in previews and host tests
// (b/551296617).
@VisibleForTesting
internal val isLayoutLibOrRobolectric: Boolean
    get() = Build.DEVICE == "layoutlib" || Build.FINGERPRINT == "robolectric"

internal actual fun MeshGradientRenderer(): MeshGradientRenderer =
    if (
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !isLayoutLibOrRobolectric
    ) {
        MeshGradientRendererV34Impl()
    } else {
        MeshGradientRendererImpl()
    }
