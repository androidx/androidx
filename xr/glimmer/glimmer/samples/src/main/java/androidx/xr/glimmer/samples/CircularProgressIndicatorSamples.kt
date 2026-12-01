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

package androidx.xr.glimmer.samples

import androidx.annotation.Sampled
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.xr.glimmer.CircularProgressIndicator
import androidx.xr.glimmer.CircularWavyProgressIndicator
import androidx.xr.glimmer.GlimmerTheme

@Sampled
@Composable
fun CircularProgressIndicatorSample() {
    val progress = 0.5f

    // Animate progress changes, as the indicator doesn't animate between values.
    val animatedProgress by animateFloatAsState(targetValue = progress)
    CircularProgressIndicator(progress = { animatedProgress })
}

@Sampled
@Composable
fun IndeterminateCircularProgressIndicatorSample() {
    CircularProgressIndicator()
}

@Sampled
@Composable
fun CircularWavyProgressIndicatorSample() {
    val progress = 0.5f

    // Animate progress changes, as the indicator doesn't animate between values.
    val animatedProgress by animateFloatAsState(targetValue = progress)
    CircularWavyProgressIndicator(progress = { animatedProgress })
}

@Sampled
@Composable
fun IndeterminateCircularWavyProgressIndicatorSample() {
    CircularWavyProgressIndicator()
}

@Preview
@Composable
private fun CircularProgressIndicatorPreview() {
    GlimmerTheme { CircularProgressIndicatorSample() }
}

@Preview
@Composable
private fun IndeterminateCircularProgressIndicatorPreview() {
    GlimmerTheme { IndeterminateCircularProgressIndicatorSample() }
}

@Preview
@Composable
private fun CircularWavyProgressIndicatorPreview() {
    GlimmerTheme { CircularWavyProgressIndicatorSample() }
}

@Preview
@Composable
private fun IndeterminateCircularWavyProgressIndicatorPreview() {
    GlimmerTheme { IndeterminateCircularWavyProgressIndicatorSample() }
}
