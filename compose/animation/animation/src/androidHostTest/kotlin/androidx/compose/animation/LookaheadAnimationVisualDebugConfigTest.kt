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

package androidx.compose.animation

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class LookaheadAnimationVisualDebugConfigTest {

    @Test
    fun defaultValues() {
        val config = LookaheadAnimationVisualDebugConfig()
        assertFalse(config.showKeyLabels)
        assertEquals(Color.Unspecified, config.activeElementColor)
    }

    @Test
    fun copyPreservesUnspecifiedFieldsAndInternalColors() {
        val original =
            createLookaheadAnimationVisualDebugConfig(
                showKeyLabels = true,
                activeElementColor = Color.Red,
                overlayColor = Color.Cyan,
                multipleMatchesColor = Color.Magenta,
                unmatchedElementColor = Color.Yellow,
                inactiveElementColor = Color.Gray,
                showActiveElementVisualizations = false,
            )

        val colorOnlyCopy = original.copy(activeElementColor = Color.Blue)
        assertTrue(colorOnlyCopy.showKeyLabels)
        assertEquals(Color.Blue, colorOnlyCopy.activeElementColor)
        assertEquals(Color.Cyan, colorOnlyCopy.overlayColor)
        assertEquals(Color.Magenta, colorOnlyCopy.multipleMatchesColor)
        assertEquals(Color.Yellow, colorOnlyCopy.unmatchedElementColor)
        assertEquals(Color.Gray, colorOnlyCopy.inactiveElementColor)
        assertFalse(colorOnlyCopy.showActiveElementVisualizations)

        val labelOnlyCopy = original.copy(showKeyLabels = false)
        assertFalse(labelOnlyCopy.showKeyLabels)
        assertEquals(Color.Red, labelOnlyCopy.activeElementColor)
    }

    @Test
    fun equalsHashCodeAndToString() {
        val a =
            LookaheadAnimationVisualDebugConfig(
                showKeyLabels = true,
                activeElementColor = Color.Blue,
            )
        val b =
            LookaheadAnimationVisualDebugConfig(
                showKeyLabels = true,
                activeElementColor = Color.Blue,
            )
        val differentLabels = a.copy(showKeyLabels = false)
        val differentColor = a.copy(activeElementColor = Color.Red)
        val differentInternal =
            createLookaheadAnimationVisualDebugConfig(
                showKeyLabels = true,
                activeElementColor = Color.Blue,
                overlayColor = Color.Transparent,
            )

        assertEquals(a, b)
        assertEquals(a.hashCode(), b.hashCode())
        assertNotEquals(a, differentLabels)
        assertNotEquals(a, differentColor)
        assertNotEquals(a, differentInternal)
        assertEquals(
            "LookaheadAnimationVisualDebugConfig(showKeyLabels=true, " +
                "activeElementColor=${Color.Blue})",
            a.toString(),
        )
    }
}
