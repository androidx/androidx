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

package androidx.wear.compose.foundation.lazy

import androidx.compose.runtime.saveable.SaverScope
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState.Companion.OffsetToTriggerInitialPin
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class TransformingLazyColumnStateSaverTest {
    private val allowingScope = SaverScope { true }

    @Test
    fun saveAndRestoreState() {
        assertRoundTrip(TransformingLazyColumnState(2, 10))
    }

    @Test
    fun saveAndRestoreStateInitialState() {
        assertRoundTrip(TransformingLazyColumnState(0, 0))
    }

    @Test
    fun saveAndRestoreNegativeAnchorScrollOffset() {
        assertRoundTrip(
            TransformingLazyColumnState(
                initialAnchorItemIndex = 3,
                initialAnchorItemScrollOffset = -42,
            )
        )
    }

    @Test
    fun saveAndRestoreDefaultUnmeasuredState() {
        assertRoundTrip(TransformingLazyColumnState())
    }

    @Test
    fun saveAndRestoreState_pinnedAtStart_restoresInitialPin() {
        assertPinnedAtStartRestoresInitialPin(lastMeasuredItemHeight = 120)
    }

    @Test
    fun saveAndRestoreState_pinnedAtStartWithZeroHeightAnchor_restoresInitialPin() {
        assertPinnedAtStartRestoresInitialPin(lastMeasuredItemHeight = 0)
    }

    @Test
    fun saveAndRestoreState_scrolledPastStart_preservesAnchor() {
        val original = TransformingLazyColumnState()
        original.applyMeasureResult(
            createTestMeasureResult(
                anchorItemIndex = 3,
                anchorItemScrollOffset = 25,
                lastMeasuredItemHeight = 120,
                canScrollForward = true,
                canScrollBackward = true,
            )
        )

        assertRoundTrip(original)
    }

    @Test
    fun saveAndRestoreState_pendingRequestScrollToItemFromStart_preservesRequestedTarget() {
        val original = TransformingLazyColumnState()
        original.applyMeasureResult(
            createTestMeasureResult(
                anchorItemIndex = 1,
                anchorItemScrollOffset = 21,
                lastMeasuredItemHeight = 120,
                canScrollForward = true,
                canScrollBackward = false,
            )
        )
        original.requestScrollToItem(index = 5, scrollOffset = 12)

        assertRoundTrip(original)
    }

    private fun assertPinnedAtStartRestoresInitialPin(lastMeasuredItemHeight: Int) {
        val original = TransformingLazyColumnState()
        original.applyMeasureResult(
            createTestMeasureResult(
                anchorItemIndex = 1,
                anchorItemScrollOffset = 21,
                lastMeasuredItemHeight = lastMeasuredItemHeight,
                canScrollForward = true,
                canScrollBackward = false,
            )
        )

        val restored = saveAndRestore(original) ?: return

        assertThat(restored.anchorItemIndex).isEqualTo(0)
        assertThat(restored.anchorItemScrollOffset).isEqualTo(OffsetToTriggerInitialPin)
    }

    private fun assertRoundTrip(original: TransformingLazyColumnState) {
        val restored = saveAndRestore(original) ?: return

        assertThat(restored.anchorItemIndex).isEqualTo(original.anchorItemIndex)
        assertThat(restored.anchorItemScrollOffset).isEqualTo(original.anchorItemScrollOffset)
    }

    private fun saveAndRestore(
        original: TransformingLazyColumnState
    ): TransformingLazyColumnState? {
        val saved = with(TransformingLazyColumnState.Saver) { allowingScope.save(original) }
        if (saved == null) {
            fail("Saved state should not be null")
            return null
        }
        return TransformingLazyColumnState.Saver.restore(saved)
            ?: run {
                fail("Restored state should not be null")
                null
            }
    }
}
