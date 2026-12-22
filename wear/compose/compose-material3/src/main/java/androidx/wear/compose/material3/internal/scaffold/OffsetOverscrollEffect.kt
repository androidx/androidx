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

package androidx.wear.compose.material3.internal.scaffold

import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ScrollIndicator

@Composable
internal fun WrapWithOverscrollFactoryIfRequired(
    overscrollEffect: OverscrollEffect?,
    content: @Composable (() -> Unit),
) {
    val screenWidth =
        with(LocalDensity.current) { LocalConfiguration.current.screenWidthDp.dp.roundToPx() }

    val overscrollFactory =
        LocalOverscrollFactory.current?.let { factory ->
            overscrollEffect?.let { effect ->
                OffsetOverscrollFactory(factory, effect, screenWidth)
            }
        }

    if (overscrollFactory != null) {
        CompositionLocalProvider(
            LocalOverscrollFactory provides overscrollFactory,
            content = content,
        )
    } else {
        content()
    }
}

/**
 * A proxy class that wraps an [OverscrollEffect] and monitors the amount of overscroll applied.
 * This proxy does not have a visual effect, and it is not attached to the node tree hierarchy.
 */
internal class OffsetOverscrollEffect(
    private val innerOverscrollEffect: OverscrollEffect,
    private val viewportHeight: Int,
) : OverscrollEffect {

    /**
     * The fraction representing the overscroll offset. It indicates how far the content has been
     * overscrolled. A value of 0.0f signifies no overscroll. Positive or negative values indicate
     * overscroll in the respective direction. The value can be any number in the inclusive range
     * from -1.0f to 1.0f. Components such as [ScrollIndicator] use this value to adjust their
     * behavior in response to overscroll.
     */
    val overscrollFraction: Float
        get() = if (viewportHeight != 0) overscrollOffset.y / viewportHeight.toFloat() else 0f

    private var overscrollOffset by mutableStateOf(Offset.Zero)

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset,
    ): Offset =
        innerOverscrollEffect.applyToScroll(delta, source) {
            val consumed = performScroll(it)
            val remaining = delta - consumed
            if (remaining.y != 0f) {
                overscrollOffset += remaining
            }
            return@applyToScroll consumed
        }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity,
    ) {
        innerOverscrollEffect.applyToFling(velocity) {
            val consumed = performFling(it)
            overscrollOffset = Offset.Zero
            return@applyToFling consumed
        }
    }

    override val isInProgress: Boolean
        get() = innerOverscrollEffect.isInProgress

    override val node: DelegatableNode = object : Modifier.Node() {}

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OffsetOverscrollEffect) return false

        if (innerOverscrollEffect != other.innerOverscrollEffect) return false
        if (viewportHeight != other.viewportHeight) return false
        return true
    }

    override fun hashCode(): Int {
        var result = innerOverscrollEffect.hashCode()
        result = 31 * result + viewportHeight.hashCode()
        return result
    }
}

private class OffsetOverscrollFactory(
    private val overscrollFactory: OverscrollFactory,
    private val overscrollEffect: OverscrollEffect,
    viewportHeight: Int,
) : OverscrollFactory {
    val withOverscrollProxy = OffsetOverscrollEffect(overscrollEffect, viewportHeight)

    override fun createOverscrollEffect(): OverscrollEffect {
        return withOverscrollProxy
    }

    override fun hashCode(): Int {
        var result = overscrollFactory.hashCode()
        result = 31 * result + overscrollEffect.hashCode()
        return result
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OffsetOverscrollFactory) return false

        if (overscrollFactory != other.overscrollFactory) return false
        if (overscrollEffect != other.overscrollEffect) return false
        return true
    }
}
