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

package androidx.compose.remote.core.focus

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.RcPlatformServices
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.layout.Component
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.utilities.IntegerExpressionEvaluator
import androidx.compose.remote.core.testing.HeadlessRemoteContext
import androidx.compose.remote.core.testing.SoftwareRasterPaintContext
import androidx.compose.remote.creation.RemoteComposeWriter
import androidx.compose.remote.creation.modifiers.RecordingModifier
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlin.test.Test

class FocusManagerTest {

    @Test
    fun `moveFocus cycles through focusable components in UI tree order and wraps around`() {
        val doc = CoreDocument().useExperimental()
        val lookup1 = 50
        val lookup2 = 51
        val lookup3 = 52
        val indicatorExpr2 = 60

        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addColumnStart(1, -1, 0, 0, 0f)
                addContentStart()

                // Row 1: Box 2 (focusable) and Box 3 (non-focusable)
                addRowStart(100, -1, 0, 0, 0f)
                addContentStart()

                addBoxStart(2, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 1,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                    /* values = */ intArrayOf(FocusManager.FOCUSED_TRUE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookup1, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addBoxStart(3, -1, 0, 0)
                addContentStart()
                addContainerEnd()
                addContainerEnd()

                addContainerEnd() // row 1 content
                addContainerEnd() // row 1

                // Row 2: Box 4 (focusable) and Box 5 (focusable)
                addRowStart(101, -1, 0, 0, 0f)
                addContentStart()

                addBoxStart(4, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 2,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                    /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookup2, PropertyKeys.FOCUSED, 0)
                addIntegerExpression(
                    indicatorExpr2,
                    0b101,
                    intArrayOf(lookup2, 100, IntegerExpressionEvaluator.I_MUL),
                )
                addContainerEnd()
                addContainerEnd()

                addBoxStart(5, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 3,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                    /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookup3, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addContainerEnd() // row 2 content
                addContainerEnd() // row 2

                addContainerEnd() // column content
                addContainerEnd() // column
                addContainerEnd() // root
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        context.setDocument(doc)
        context.setAnimationEnabled(true)
        context.paintContext = SoftwareRasterPaintContext(context, 300, 300)
        context.mWidth = 300f
        context.mHeight = 300f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        val focusManager = doc.focusManager
        assertThat(focusManager.hasFocusableComponents()).isTrue()
        assertThat(context.getInteger(lookup1)).isEqualTo(1)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(0)

        // 1st TAB: Box 2 -> Box 4
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(1)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(100)

        // 2nd TAB: Box 4 -> Box 5
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(1)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(0)

        // 3rd TAB: Box 5 -> wraps around to Box 2
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(1)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
    }

    @Test
    fun `moveFocus persists across repaints and updates multiple lookups targeting same component`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        var box1SelfLookup = 0
        var box1ExternalLookup = 0
        var box2SelfLookup = 0
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize(),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                writer.box(
                    RecordingModifier()
                        .componentId(10)
                        .size(100, 100)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_TRUE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    box1SelfLookup =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                }
                writer.box(
                    RecordingModifier()
                        .componentId(20)
                        .size(100, 100)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    box2SelfLookup =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                    box1ExternalLookup =
                        (writer.addPropertyBundleLookup(
                                10,
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                }
            }
        }

        val doc =
            CoreDocument().apply {
                mProfileMask = profileMask
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(
                        ByteArrayInputStream(writer.encodeToByteArray())
                    )
                )
            }
        context.setDocument(doc)
        context.setAnimationEnabled(true)
        context.paintContext = SoftwareRasterPaintContext(context, 300, 300)
        context.mWidth = 300f
        context.mHeight = 300f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        assertThat(context.getInteger(box1SelfLookup)).isEqualTo(1)
        assertThat(context.getInteger(box1ExternalLookup)).isEqualTo(1)
        assertThat(context.getInteger(box2SelfLookup)).isEqualTo(0)

        val focusManager = doc.focusManager
        assertThat(focusManager.moveFocus(context)).isTrue()

        // Subsequent paint runs PropertyBundleLookupOperation.apply again; overrides must survive.
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(box1SelfLookup)).isEqualTo(0)
        assertThat(context.getInteger(box1ExternalLookup)).isEqualTo(0)
        assertThat(context.getInteger(box2SelfLookup)).isEqualTo(1)
    }

    @Test
    fun `moveFocus tracks components without lookup operations via fallback state`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addColumnStart(1, -1, 0, 0, 0f)
                addContentStart()

                addBoxStart(2, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    1,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_TRUE),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()

                addBoxStart(3, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    2,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)
        setBounds(doc.getComponent(2)!!, 0f, 0f, 100f, 50f)
        setBounds(doc.getComponent(3)!!, 0f, 60f, 100f, 50f)

        val focusManager = doc.focusManager
        val bounds = FloatArray(4)
        assertThat(focusManager.getFocusedBounds(context, bounds)).isTrue()
        assertThat(bounds[1]).isEqualTo(0f)

        assertThat(focusManager.moveFocus(context)).isTrue()
        assertThat(focusManager.getFocusedBounds(context, bounds)).isTrue()
        assertThat(bounds[1]).isEqualTo(60f)
    }

    @Test
    fun `moveFocus focuses first component when none initially focused and skips hidden components`() {
        val doc = CoreDocument().useExperimental()
        val lookup1 = 50
        val lookupHidden = 51
        val lookup2 = 52
        val hiddenVisibilityVar = 53

        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addInteger(hiddenVisibilityVar, Component.Visibility.GONE)

                addRootStart()
                addColumnStart(1, -1, 0, 0, 0f)
                addContentStart()

                addBoxStart(2, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    1,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookup1, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                // Hidden box should be skipped
                addBoxStart(3, -1, 0, 0)
                addComponentVisibilityOperation(hiddenVisibilityVar)
                addPropertyBundleModifierOperation(
                    2,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookupHidden, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addBoxStart(4, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    3,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookup2, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)
        // Evaluate LayoutCompute so ComponentVisibilityOperation applies GONE to
        // mScheduledVisibility
        doc.getComponent(3)!!.mScheduledVisibility = Component.Visibility.GONE

        val focusManager = doc.focusManager
        assertThat(focusManager.moveFocus(context)).isTrue()
        assertThat(context.getInteger(lookup1)).isEqualTo(1)
        assertThat(context.getInteger(lookupHidden)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)

        assertThat(focusManager.moveFocus(context)).isTrue()
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookupHidden)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(1)
    }

    @Test
    fun `moveFocus returns false when document has no focusable components`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addBoxStart(1, -1, 0, 0)
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)

        val focusManager = doc.focusManager
        assertThat(focusManager.hasFocusableComponents()).isFalse()
        assertThat(focusManager.moveFocus(context)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isFalse()
    }

    @Test
    fun `moveFocus previous cycles backward in UI tree order and wraps around`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        // Unsupported direction returns false and leaves focus unchanged.
        assertThat(focusManager.moveFocus(context, /* direction= */ -1)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 0 -> wraps to 3 -> 2 -> 1 -> 0
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `moveFocus previous focuses last component when none initially focused`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
    }

    @Test
    fun `hasFocusedComponent and clearFocus track and clear focus state`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertThat(focusManager.clearFocus(context)).isFalse()

        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_NEXT)).isTrue()
        assertThat(focusManager.hasFocusedComponent(context)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(focusManager.clearFocus(context)).isTrue()
        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = -1)

        // Clearing persists across repaints.
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = -1)
        assertThat(focusManager.clearFocus(context)).isFalse()
    }

    @Test
    fun `moveFocus without wrapAround stops at ends and preserves focus`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 1, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        // Entering when nothing is focused selects first (FOCUS_NEXT).
        assertThat(
                focusManager.moveFocus(context, FocusManager.FOCUS_NEXT, /* wrapAround= */ false)
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // FOCUS_PREVIOUS at first component returns false without wrapping.
        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusManager.FOCUS_PREVIOUS,
                    /* wrapAround= */ false,
                )
            )
            .isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // FOCUS_NEXT advances 0 -> 1, then returns false at last component without wrapping.
        assertThat(
                focusManager.moveFocus(context, FocusManager.FOCUS_NEXT, /* wrapAround= */ false)
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(
                focusManager.moveFocus(context, FocusManager.FOCUS_NEXT, /* wrapAround= */ false)
            )
            .isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `shortCircuits without traversing when hasPropertyBundles flag is false`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 1, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        assertThat(focusManager.hasFocusableComponents()).isTrue()
        assertThat(focusManager.hasFocusedComponent(context)).isTrue()

        // Disabling the property-bundle presence flag must short-circuit all operations without
        // traversing or mutating focus state.
        focusManager.setHasPropertyBundles(false)
        assertThat(focusManager.hasFocusableComponents()).isFalse()
        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertThat(focusManager.getFocusedBounds(context, FloatArray(4))).isFalse()
        assertThat(focusManager.moveFocus(context)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusManager.FOCUS_PREVIOUS)).isFalse()
        assertThat(focusManager.clearFocus(context)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    private fun createGridDocument(
        context: HeadlessRemoteContext,
        rows: Int,
        cols: Int,
        initialFocusedIndex: Int,
    ): Pair<CoreDocument, IntArray> {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 600),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(rows * cols)
        var itemIndex = 0
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize().padding(20).spacedBy(16f),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                for (r in 0 until rows) {
                    writer.row(
                        RecordingModifier().fillMaxWidth().spacedBy(16f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        for (c in 0 until cols) {
                            val index = itemIndex++
                            val initial =
                                if (index == initialFocusedIndex) {
                                    FocusManager.FOCUSED_TRUE
                                } else {
                                    FocusManager.FOCUSED_FALSE
                                }
                            writer.box(
                                RecordingModifier()
                                    .componentId(100 + index)
                                    .horizontalWeight(1f)
                                    .height(100)
                                    .propertyBundle(
                                        index + 1,
                                        0,
                                        intArrayOf(PropertyKeys.FOCUSED),
                                        intArrayOf(initial),
                                    ),
                                BoxLayout.START,
                                BoxLayout.TOP,
                            ) {
                                lookups[index] =
                                    (writer.addPropertyBundleLookup(
                                            PropertyKeys.FOCUSED,
                                            FocusManager.FOCUSED_FALSE,
                                        ) - 0x100000000L)
                                        .toInt()
                            }
                        }
                    }
                }
            }
        }

        val doc =
            CoreDocument().apply {
                mProfileMask = profileMask
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(
                        ByteArrayInputStream(writer.encodeToByteArray())
                    )
                )
            }
        context.setDocument(doc)
        context.setAnimationEnabled(true)
        context.paintContext = SoftwareRasterPaintContext(context, 400, 600)
        context.mWidth = 400f
        context.mHeight = 600f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        return doc to lookups
    }

    private fun assertFocusedOnly(
        context: HeadlessRemoteContext,
        lookups: IntArray,
        expectedIndex: Int,
    ) {
        for (i in lookups.indices) {
            val expected = if (i == expectedIndex) 1 else 0
            assertThat(context.getInteger(lookups[i])).isEqualTo(expected)
        }
    }

    private fun setBounds(component: Component, x: Float, y: Float, width: Float, height: Float) {
        component.setX(x)
        component.setY(y)
        component.setWidth(width)
        component.setHeight(height)
    }

    private fun RemoteComposeBuffer.useExperimental(): RemoteComposeBuffer = apply {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val map = Operations.getOperations(CoreDocument.DOCUMENT_API_LEVEL, profileMask)!!
        setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, map.keySet())
        setVersion(CoreDocument.DOCUMENT_API_LEVEL, profileMask, map)
    }

    private fun CoreDocument.useExperimental(): CoreDocument = apply {
        mProfileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
    }
}
