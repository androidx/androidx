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

package androidx.navigation3.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.MutableContentTransform
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.lerp

private fun <T> FiniteAnimationSpec<T>?.extractEasing(): Easing {
    return (this as? TweenSpec<T>)?.easing ?: LinearEasing
}

internal fun ContentTransform.toMutableTransform(progress: () -> Float): MutableContentTransform {
    val enterConfig = this.targetContentEnter.config
    val exitConfig = this.initialContentExit.config

    return MutableContentTransform(
        initialVeilMatchParentSize = exitConfig.veil?.matchParentSize ?: false,
        targetVeilMatchParentSize = enterConfig.veil?.matchParentSize ?: false,
    ) {
        sharedElementProgress(progress)

        targetContentTransform { fullSize ->
            val fadeConfig = enterConfig.fade
            if (fadeConfig != null) {
                val easedProgress = fadeConfig.animationSpec.extractEasing().transform(progress())
                this.alpha = lerp(fadeConfig.alpha, 1f, easedProgress)
            }

            val scaleConfig = enterConfig.scale
            if (scaleConfig != null) {
                val easedProgress = scaleConfig.animationSpec.extractEasing().transform(progress())
                this.scale = lerp(scaleConfig.scale, 1f, easedProgress)
                this.transformOrigin = scaleConfig.transformOrigin
            }

            val slideConfig = enterConfig.slide
            if (slideConfig != null) {
                val easedProgress = slideConfig.animationSpec.extractEasing().transform(progress())
                val initialOffset = slideConfig.slideOffset.invoke(fullSize)
                this.offset =
                    IntOffset(
                        lerp(initialOffset.x, 0, easedProgress),
                        lerp(initialOffset.y, 0, easedProgress),
                    )
            }

            val veilConfig = enterConfig.veil
            if (veilConfig != null) {
                val easedProgress = veilConfig.animationSpec.extractEasing().transform(progress())
                this.veil = lerp(veilConfig.initialColor, veilConfig.targetColor, easedProgress)
            }
        }

        initialContentTransform { fullSize ->
            val fadeConfig = exitConfig.fade
            if (fadeConfig != null) {
                val easedProgress = fadeConfig.animationSpec.extractEasing().transform(progress())
                this.alpha = lerp(1f, fadeConfig.alpha, easedProgress)
            }

            val scaleConfig = exitConfig.scale
            if (scaleConfig != null) {
                val easedProgress = scaleConfig.animationSpec.extractEasing().transform(progress())
                this.scale = lerp(1f, scaleConfig.scale, easedProgress)
                this.transformOrigin = scaleConfig.transformOrigin
            }

            val slideConfig = exitConfig.slide
            if (slideConfig != null) {
                val easedProgress = slideConfig.animationSpec.extractEasing().transform(progress())
                val targetOffset = slideConfig.slideOffset.invoke(fullSize)
                this.offset =
                    IntOffset(
                        lerp(0, targetOffset.x, easedProgress),
                        lerp(0, targetOffset.y, easedProgress),
                    )
            }

            val veilConfig = exitConfig.veil
            if (veilConfig != null) {
                val easedProgress = veilConfig.animationSpec.extractEasing().transform(progress())
                this.veil = lerp(veilConfig.initialColor, veilConfig.targetColor, easedProgress)
            }
        }
    }
}
