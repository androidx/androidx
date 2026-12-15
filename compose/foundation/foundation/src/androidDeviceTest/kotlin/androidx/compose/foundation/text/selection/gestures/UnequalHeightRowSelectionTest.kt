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

package androidx.compose.foundation.text.selection.gestures

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.Handle
import androidx.compose.foundation.text.selection.Selection
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.SelectionState
import androidx.compose.foundation.text.selection.fetchTextLayoutResult
import androidx.compose.foundation.text.selection.gestures.util.longPress
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
internal class UnequalHeightRowSelectionTest : AbstractSelectionGesturesTest() {

    override val pointerAreaTag = "selectionContainer"
    private val line = "Test Text"
    private val leftText = List(7) { line }.joinToString("\n")

    private val state = SelectionState()

    @Composable
    override fun Content() {
        SelectionContainer(state = state, modifier = Modifier.testTag(pointerAreaTag)) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Spacer(Modifier.width(48.dp))
                    BasicText(
                        text = leftText,
                        style = TextStyle(fontFamily = fontFamily, fontSize = fontSize),
                        modifier = Modifier.width(140.dp).testTag("left"),
                    )
                    Spacer(Modifier.width(16.dp))
                    BasicText(
                        text = "one",
                        style = TextStyle(fontFamily = fontFamily, fontSize = fontSize),
                        modifier = Modifier.testTag("right"),
                    )
                }
            }
        }
    }

    @Test
    fun tallLeft_longPressAndDragLeftIntoSpacerBelowRight_doesNotCrash() {
        performTouchGesture {
            longPress(characterPosition("left", 1))
            moveTo(characterPosition("left", 47))
            moveTo(leftSpacerPosition(lineOffset = 40))
            up()
        }

        assertSelection(
            startOffset = 0,
            startSelectableId = 1L,
            endOffset = 40,
            endSelectableId = 1L,
            handlesCrossed = false,
        )
    }

    @Test
    fun tallLeft_dragStartHandleBelowEndAndLeftIntoSpacer_doesNotCrash() {
        performTouchGesture {
            longPress(characterPosition("left", 1))
            up()
        }

        withHandlePressed(Handle.SelectionEnd) { moveHandleTo(characterPosition("left", 19)) }

        assertSelection(
            startOffset = 0,
            startSelectableId = 1L,
            endOffset = 19,
            endSelectableId = 1L,
            handlesCrossed = false,
        )

        withHandlePressed(Handle.SelectionStart) { moveHandleTo(characterPosition("left", 47)) }

        assertThat(state.selection?.handlesCrossed).isTrue()

        withHandlePressed(Handle.SelectionStart) {
            moveHandleTo(leftSpacerPosition(lineOffset = 40))
        }

        assertSelection(
            startOffset = 40,
            startSelectableId = 1L,
            endOffset = 19,
            endSelectableId = 1L,
            handlesCrossed = true,
        )
    }

    @Test
    fun tallLeft_mouseDragUpInLeftSpacer_doesNotCrash() {
        performMouseGesture {
            moveTo(leftSpacerPosition(lineOffset = 40))
            press()
        }

        mouseDragTo(leftSpacerPosition(lineOffset = 20))

        assertSelection(
            startOffset = 40,
            startSelectableId = 1L,
            endOffset = 20,
            endSelectableId = 1L,
            handlesCrossed = true,
        )

        performMouseGesture { release() }
    }

    private fun characterPosition(tag: String, offset: Int): Offset {
        val pointerAreaPosition =
            rule.onNodeWithTag(pointerAreaTag).fetchSemanticsNode().positionInRoot
        val nodePosition = rule.onNodeWithTag(tag).fetchSemanticsNode().positionInRoot
        val textLayoutResult = rule.onNodeWithTag(tag).fetchTextLayoutResult()
        return textLayoutResult
            .getBoundingBox(offset)
            .translate(nodePosition - pointerAreaPosition)
            .centerLeft
            .nudge(HorizontalDirection.END)
    }

    private fun leftSpacerPosition(lineOffset: Int): Offset {
        val pointerAreaPosition =
            rule.onNodeWithTag(pointerAreaTag).fetchSemanticsNode().positionInRoot
        val leftPosition = rule.onNodeWithTag("left").fetchSemanticsNode().positionInRoot
        val leftLayoutResult = rule.onNodeWithTag("left").fetchTextLayoutResult()
        val lineBox =
            leftLayoutResult
                .getBoundingBox(lineOffset)
                .translate(leftPosition - pointerAreaPosition)
        return Offset(x = lineBox.left - 24f, y = lineBox.center.y)
    }

    private fun assertSelection(
        startOffset: Int,
        startSelectableId: Long,
        endOffset: Int,
        endSelectableId: Long,
        handlesCrossed: Boolean,
    ) {
        assertThat(state.selection)
            .isEqualTo(
                Selection(
                    start =
                        Selection.AnchorInfo(
                            direction = ResolvedTextDirection.Ltr,
                            offset = startOffset,
                            selectableId = startSelectableId,
                        ),
                    end =
                        Selection.AnchorInfo(
                            direction = ResolvedTextDirection.Ltr,
                            offset = endOffset,
                            selectableId = endSelectableId,
                        ),
                    handlesCrossed = handlesCrossed,
                )
            )
    }
}
