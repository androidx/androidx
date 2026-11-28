/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.semantics

import android.graphics.Region
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi

internal val EmptyRegionRects = IntArray(0)

/** Wrapper around platform-specific [android.graphics.Region] class */
private class SemanticRegionImpl : SemanticsRegion {
    val region = Region()

    private val boundsRect = android.graphics.Rect()

    override fun set(left: Int, top: Int, right: Int, bottom: Int) {
        region.set(left, top, right, bottom)
    }

    override fun updateBounds() {
        region.getBounds(boundsRect)
    }

    override val boundsLeft: Int
        get() = boundsRect.left

    override val boundsTop: Int
        get() = boundsRect.top

    override val boundsRight: Int
        get() = boundsRect.right

    override val boundsBottom: Int
        get() = boundsRect.bottom

    override val isEmpty: Boolean
        get() = region.isEmpty

    override fun intersect(region: SemanticsRegion): Boolean {
        return this.region.op((region as SemanticRegionImpl).region, Region.Op.INTERSECT)
    }

    override fun difference(left: Int, top: Int, right: Int, bottom: Int): Boolean {
        return region.op(left, top, right, bottom, Region.Op.DIFFERENCE)
    }
}

/** Builder that creates a [SemanticsRegion] instance. */
@OptIn(ExperimentalComposeUiApi::class)
internal actual fun SemanticsRegion(): SemanticsRegion =
    if (AndroidComposeUiFlags.isPureKotlinSemanticsRegionEnabled) {
        BandedSemanticsRegion()
    } else {
        SemanticRegionImpl()
    }
