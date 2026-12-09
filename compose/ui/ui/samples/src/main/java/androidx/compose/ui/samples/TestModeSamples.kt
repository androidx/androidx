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

package androidx.compose.ui.samples

import androidx.annotation.Sampled
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.TestMode
import androidx.compose.ui.unit.dp
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

@Sampled
@Composable
fun TestModeSample() {
    // Nudges the card a few times to show that it can be swiped. Tests don't need the hint, so
    // skip it.
    val offsetX = remember { Animatable(0f) }
    if (!TestMode.isInTestMode()) {
        LaunchedEffect(Unit) {
            repeat(3) {
                offsetX.animateTo(40f, tween(durationMillis = 300))
                offsetX.animateTo(0f, tween(durationMillis = 300))
            }
        }
    }
    Box(Modifier.size(48.dp).graphicsLayer { translationX = offsetX.value }.background(Color.Gray))
}

private class CarouselTestMode(val isAutoAdvanceDisabled: Boolean = false) :
    AbstractCoroutineContextElement(Key), TestMode.Element {
    companion object Key : CoroutineContext.Key<CarouselTestMode>
}

@Sampled
@Composable
fun TestModeExtensionSample() {
    // The carousel's test flags, declared at top level:
    // class CarouselTestMode(val isAutoAdvanceDisabled: Boolean = false) :
    //     AbstractCoroutineContextElement(Key), TestMode.Element {
    //     companion object Key : CoroutineContext.Key<CarouselTestMode>
    // }
    // A test passes CarouselTestMode(isAutoAdvanceDisabled = true) in effectContext, combining it
    // with other elements.
    val isAutoAdvanceDisabled = TestMode.current(CarouselTestMode)?.isAutoAdvanceDisabled == true
    var page by remember { mutableIntStateOf(0) }
    if (!isAutoAdvanceDisabled) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(3_000.milliseconds)
                page = (page + 1) % 3
            }
        }
    }
    BasicText("Page ${page + 1} of 3")
}
