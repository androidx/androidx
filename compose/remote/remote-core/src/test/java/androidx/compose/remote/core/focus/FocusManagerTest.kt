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
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.PropertyKeys
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection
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
                    /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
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
        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(0)

        // 1st TAB: unfocused -> Box 2
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(1)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(0)

        // 2nd TAB: Box 2 -> Box 4
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(1)
        assertThat(context.getInteger(lookup3)).isEqualTo(0)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(100)

        // 3rd TAB: Box 4 -> Box 5
        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(lookup1)).isEqualTo(0)
        assertThat(context.getInteger(lookup2)).isEqualTo(0)
        assertThat(context.getInteger(lookup3)).isEqualTo(1)
        assertThat(context.getInteger(indicatorExpr2)).isEqualTo(0)

        // 4th TAB: Box 5 -> wraps around to Box 2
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
                            intArrayOf(FocusManager.FOCUSED_FALSE),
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

        val focusManager = doc.focusManager
        assertThat(context.getInteger(box1SelfLookup)).isEqualTo(0)
        assertThat(context.getInteger(box1ExternalLookup)).isEqualTo(0)
        assertThat(context.getInteger(box2SelfLookup)).isEqualTo(0)

        assertThat(focusManager.moveFocus(context)).isTrue()
        doc.paint(context, Theme.UNSPECIFIED)
        assertThat(context.getInteger(box1SelfLookup)).isEqualTo(1)
        assertThat(context.getInteger(box1ExternalLookup)).isEqualTo(1)
        assertThat(context.getInteger(box2SelfLookup)).isEqualTo(0)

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
                    intArrayOf(FocusManager.FOCUSED_FALSE),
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
        assertThat(focusManager.getFocusedBounds(context, bounds)).isFalse()

        assertThat(focusManager.moveFocus(context)).isTrue()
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
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isFalse()
    }

    @Test
    fun `property listener without FOCUSED preserves FocusManager hasFocusableContent fast-path`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addBoxStart(1, -1, 0, 0)
                addPropertyBundleListenerOperation(PropertyKeys.PROPERTY_PRESSED)
                addContainerEnd()
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)

        // The listener lazily attached an empty bundle to component 1, but because no bundle has
        // PropertyKeys.FOCUSED, FocusManager keeps its O(1) fast-path disabled.
        assertThat(doc.getComponent(1)!!.propertyBundle).isNotNull()
        assertThat(doc.focusManager.hasFocusableContent()).isFalse()
        assertThat(doc.focusManager.hasFocusableComponents()).isFalse()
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
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `moveFocus previous focuses last component when none initially focused`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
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

        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT)).isTrue()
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
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false))
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // FOCUS_PREVIOUS at first component returns false without wrapping.
        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusDirection.PREVIOUS,
                    /* wrapAround= */ false,
                )
            )
            .isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // FOCUS_NEXT advances 0 -> 1, then returns false at last component without wrapping.
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false))
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false))
            .isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `shortCircuits without traversing when hasFocusableContent flag is false`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 1, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        assertThat(focusManager.hasFocusableComponents()).isTrue()
        assertThat(focusManager.hasFocusedComponent(context)).isTrue()

        // Disabling the focusable-content presence flag must short-circuit all operations without
        // traversing or mutating focus state.
        focusManager.setHasFocusableContent(false)
        assertThat(focusManager.hasFocusableComponents()).isFalse()
        assertThat(focusManager.hasFocusedComponent(context)).isFalse()
        assertThat(focusManager.getFocusedBounds(context, FloatArray(4))).isFalse()
        assertThat(focusManager.moveFocus(context)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.PREVIOUS)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isFalse()
        assertThat(focusManager.clearFocus(context)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `property bundle without FOCUSED keeps hasFocusableContent false`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addBoxStart(1, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 1,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.PROPERTY_PRESSED),
                    /* values = */ intArrayOf(0),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)

        assertThat(doc.getComponent(1)!!.propertyBundle).isNotNull()
        assertThat(doc.focusManager.hasFocusableContent()).isFalse()
        assertThat(doc.focusManager.hasFocusableComponents()).isFalse()
        assertThat(doc.focusManager.moveFocus(context)).isFalse()
    }

    @Test
    fun `overwritten FOCUSED property bundle keeps hasFocusableContent false`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addBoxStart(1, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 1,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                    /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 2,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.PROPERTY_PRESSED),
                    /* values = */ intArrayOf(0),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)

        assertThat(doc.getComponent(1)!!.propertyBundle).isNotNull()
        assertThat(doc.focusManager.hasFocusableContent()).isFalse()
        assertThat(doc.focusManager.hasFocusableComponents()).isFalse()
        assertThat(doc.focusManager.moveFocus(context)).isFalse()
    }

    @Test
    fun `property bundle with FOCUSED enables hasFocusableContent`() {
        val doc = CoreDocument().useExperimental()
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addColumnStart(1, -1, 0, 0, 0f)
                addContentStart()
                addBoxStart(2, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 1,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.PROPERTY_PRESSED),
                    /* values = */ intArrayOf(0),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addBoxStart(3, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    /* bundleId = */ 2,
                    /* parentBundleId = */ 0,
                    /* propertyIds = */ intArrayOf(PropertyKeys.FOCUSED),
                    /* values = */ intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)

        assertThat(doc.getComponent(2)!!.propertyBundle).isNotNull()
        assertThat(doc.getComponent(3)!!.propertyBundle).isNotNull()
        assertThat(doc.focusManager.hasFocusableContent()).isTrue()
        assertThat(doc.focusManager.hasFocusableComponents()).isTrue()
    }

    @Test
    fun `moveFocus directional navigates 2D grid and stops at edges without wrapping`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 3, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        // Grid indices:
        // [0] [1]
        // [2] [3]
        // [4] [5]
        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.UP)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 0 -> right -> 1 (then stops at right edge)
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // 1 -> down -> 3 -> down -> 5 (then stops at bottom edge)
        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 5)
        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 5)

        // 5 -> left -> 4 (then stops at left edge)
        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 4)
        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 4)

        // 4 -> up -> 2 -> up -> 0 (then stops at top edge)
        assertThat(focusManager.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(focusManager.moveFocus(context, FocusDirection.UP)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `moveFocus directional enters at corner or aligned with sourceBounds when none focused`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        // Default directional entry without sourceBounds selects top-left (right/down) or
        // bottom-right (left/up).
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(focusManager.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.clearFocus(context)).isTrue()

        // Directional entry with sourceBounds selects the aligned edge component.
        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusDirection.UP,
                    floatArrayOf(20f, 350f, 180f, 400f),
                )
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusDirection.DOWN,
                    floatArrayOf(220f, -50f, 380f, 0f),
                )
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusDirection.LEFT,
                    floatArrayOf(400f, 20f, 450f, 120f),
                )
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.clearFocus(context)).isTrue()

        assertThat(
                focusManager.moveFocus(
                    context,
                    FocusDirection.RIGHT,
                    floatArrayOf(-50f, 136f, 0f, 236f),
                )
            )
            .isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
    }

    @Test
    fun `moveFocus horizontal prefers in-beam candidate across gap over closer off-row candidate`() {
        val doc = CoreDocument().useExperimental()
        val lookupTopRight = 50
        val lookupBottomLeft = 51
        val lookupBottomFarRight = 52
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
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookupTopRight, PropertyKeys.FOCUSED, 0)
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
                addPropertyBundleLookupOperation(lookupBottomLeft, PropertyKeys.FOCUSED, 0)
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
                addPropertyBundleLookupOperation(lookupBottomFarRight, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)
        // Box 2 (Row 0, x=120..220) is horizontally closer than Box 4 (Row 1, x=260..360),
        // but Box 4 is exclusively in Box 3's horizontal beam.
        setBounds(doc.getComponent(2)!!, 120f, 0f, 100f, 100f)
        setBounds(doc.getComponent(3)!!, 0f, 120f, 100f, 100f)
        setBounds(doc.getComponent(4)!!, 260f, 120f, 100f, 100f)

        val focusManager = doc.focusManager
        assertThat(focusManager.requestFocus(context, 3)).isTrue()
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertThat(context.getInteger(lookupTopRight)).isEqualTo(0)
        assertThat(context.getInteger(lookupBottomLeft)).isEqualTo(0)
        assertThat(context.getInteger(lookupBottomFarRight)).isEqualTo(1)
    }

    @Test
    fun `moveFocus vertical picks completely closer off-beam candidate over distant in-beam one`() {
        val doc = CoreDocument().useExperimental()
        val lookupTop = 50
        val lookupNearOffBeam = 51
        val lookupFarInBeam = 52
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
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(lookupTop, PropertyKeys.FOCUSED, 0)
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
                addPropertyBundleLookupOperation(lookupNearOffBeam, PropertyKeys.FOCUSED, 0)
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
                addPropertyBundleLookupOperation(lookupFarInBeam, PropertyKeys.FOCUSED, 0)
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }

        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext()
        doc.initializeContext(context)
        // Box 3 (y=120..220) finishes above Box 4's top (y=300), so Box 4 does not beat Box 3 by
        // beam and weighted distance picks Box 3.
        setBounds(doc.getComponent(2)!!, 120f, 0f, 100f, 100f)
        setBounds(doc.getComponent(3)!!, 0f, 120f, 100f, 100f)
        setBounds(doc.getComponent(4)!!, 120f, 300f, 100f, 100f)

        val focusManager = doc.focusManager
        assertThat(focusManager.requestFocus(context, 2)).isTrue()
        assertThat(focusManager.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertThat(context.getInteger(lookupTop)).isEqualTo(0)
        assertThat(context.getInteger(lookupNearOffBeam)).isEqualTo(1)
        assertThat(context.getInteger(lookupFarInBeam)).isEqualTo(0)
    }

    @Test
    fun `moveFocus enter and exit navigates nested containers and scopes 2D search to siblings`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 440),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 240),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // 0: Outer1, 1: Child1A, 2: Child1B, 3: Outer2
        val lookups = IntArray(4)
        writer.root {
            writer.row(
                RecordingModifier().fillMaxSize().spacedBy(20f),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                // Outer1 (200x200) containing a Row of Child1A (80x80) and Child1B (80x80)
                writer.box(
                    RecordingModifier()
                        .size(200, 200)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[0] =
                        (writer.addPropertyBundleLookup(
                                PropertyKeys.FOCUSED,
                                FocusManager.FOCUSED_FALSE,
                            ) - 0x100000000L)
                            .toInt()
                    writer.row(
                        RecordingModifier().padding(10).spacedBy(10f),
                        RowLayout.START,
                        RowLayout.TOP,
                    ) {
                        writer.box(
                            RecordingModifier()
                                .size(80, 80)
                                .propertyBundle(
                                    2,
                                    0,
                                    intArrayOf(PropertyKeys.FOCUSED),
                                    intArrayOf(FocusManager.FOCUSED_FALSE),
                                ),
                            BoxLayout.START,
                            BoxLayout.TOP,
                        ) {
                            lookups[1] =
                                (writer.addPropertyBundleLookup(
                                        PropertyKeys.FOCUSED,
                                        FocusManager.FOCUSED_FALSE,
                                    ) - 0x100000000L)
                                    .toInt()
                        }
                        writer.box(
                            RecordingModifier()
                                .size(80, 80)
                                .propertyBundle(
                                    3,
                                    0,
                                    intArrayOf(PropertyKeys.FOCUSED),
                                    intArrayOf(FocusManager.FOCUSED_FALSE),
                                ),
                            BoxLayout.START,
                            BoxLayout.TOP,
                        ) {
                            lookups[2] =
                                (writer.addPropertyBundleLookup(
                                        PropertyKeys.FOCUSED,
                                        FocusManager.FOCUSED_FALSE,
                                    ) - 0x100000000L)
                                    .toInt()
                        }
                    }
                }

                // Outer2 (200x200)
                writer.box(
                    RecordingModifier()
                        .size(200, 200)
                        .propertyBundle(
                            4,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[3] =
                        (writer.addPropertyBundleLookup(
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
        context.paintContext = SoftwareRasterPaintContext(context, 440, 240)
        context.mWidth = 440f
        context.mHeight = 240f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        val focusManager = doc.focusManager

        // Unfocused: EXIT returns false; ENTER focuses top-left top-level container (Outer1).
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = -1)

        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 2D RIGHT from Outer1 moves to sibling Outer2, NOT into Child1A/Child1B.
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // 2D LEFT from Outer2 moves back to sibling Outer1, NOT into Child1B.
        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // EXIT on top-level Outer1 returns false and preserves focus.
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // ENTER enters Outer1 -> focuses top-left direct child (Child1A).
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // ENTER on leaf Child1A returns false and preserves focus.
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // 2D RIGHT inside Outer1 moves Child1A -> sibling Child1B.
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)

        // 2D RIGHT from Child1B has no sibling inside Outer1, so steps up and moves to Outer2.
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // Move back to Outer1 -> ENTER Child1A -> EXIT back to Outer1.
        assertThat(focusManager.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `moveFocus enter and exit steps through multi-level nested containers`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // 0: Level1 -> 1: Level2 -> 2: Level3 -> [3: LeafA, 4: LeafB]
        val lookups = IntArray(5)
        fun lookup(index: Int) {
            lookups[index] =
                (writer.addPropertyBundleLookup(PropertyKeys.FOCUSED, FocusManager.FOCUSED_FALSE) -
                        0x100000000L)
                    .toInt()
        }
        writer.root {
            writer.box(
                RecordingModifier()
                    .size(260, 180)
                    .padding(10)
                    .propertyBundle(
                        1,
                        0,
                        intArrayOf(PropertyKeys.FOCUSED),
                        intArrayOf(FocusManager.FOCUSED_FALSE),
                    ),
                BoxLayout.START,
                BoxLayout.TOP,
            ) {
                lookup(0)
                writer.box(
                    RecordingModifier()
                        .size(240, 160)
                        .padding(10)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookup(1)
                    writer.box(
                        RecordingModifier()
                            .size(220, 140)
                            .padding(10)
                            .propertyBundle(
                                3,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookup(2)
                        writer.row(
                            RecordingModifier().spacedBy(10f),
                            RowLayout.START,
                            RowLayout.TOP,
                        ) {
                            writer.box(
                                RecordingModifier()
                                    .size(60, 60)
                                    .propertyBundle(
                                        4,
                                        0,
                                        intArrayOf(PropertyKeys.FOCUSED),
                                        intArrayOf(FocusManager.FOCUSED_FALSE),
                                    ),
                                BoxLayout.START,
                                BoxLayout.TOP,
                            ) {
                                lookup(3)
                            }
                            writer.box(
                                RecordingModifier()
                                    .size(60, 60)
                                    .propertyBundle(
                                        5,
                                        0,
                                        intArrayOf(PropertyKeys.FOCUSED),
                                        intArrayOf(FocusManager.FOCUSED_FALSE),
                                    ),
                                BoxLayout.START,
                                BoxLayout.TOP,
                            ) {
                                lookup(4)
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
        context.paintContext = SoftwareRasterPaintContext(context, 300, 200)
        context.mWidth = 300f
        context.mHeight = 200f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        val focusManager = doc.focusManager
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // Step down Level1 -> Level2 -> Level3 -> LeafA
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(focusManager.moveFocus(context, FocusDirection.ENTER)).isFalse()

        // Navigate LeafA -> LeafB with RIGHT
        assertThat(focusManager.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 4)

        // Step out LeafB -> Level3 -> Level2 -> Level1, then stop at Level1
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(focusManager.moveFocus(context, FocusDirection.EXIT)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `canFocus false disables target in hasFocusableComponents, 1D, and 2D search`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

        // Document whose only focus target has CAN_FOCUS = 0 has no focusable components.
        val disabledOnlyWriter =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 100),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        disabledOnlyWriter.root {
            disabledOnlyWriter.box(
                RecordingModifier()
                    .size(80, 80)
                    .propertyBundle(
                        1,
                        0,
                        intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                        intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                    ),
                BoxLayout.START,
                BoxLayout.TOP,
            ) {}
        }
        val disabledCtx = HeadlessRemoteContext()
        val disabledDoc = initAndPaintDoc(disabledOnlyWriter, disabledCtx, profileMask, 200, 100)
        assertThat(disabledDoc.focusManager.hasFocusableComponents()).isFalse()
        assertThat(disabledDoc.focusManager.moveFocus(disabledCtx, FocusDirection.NEXT)).isFalse()
        assertThat(disabledDoc.focusManager.moveFocus(disabledCtx, FocusDirection.RIGHT)).isFalse()

        // Row with [Box 0 (default), Box 1 (CAN_FOCUS = 0), Box 2 (CAN_FOCUS = 1)].
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 320),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 120),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(3)
        writer.root {
            writer.row(
                RecordingModifier().fillMaxSize().spacedBy(10f),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[0] = addFocusedLookup(writer)
                }
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[1] = addFocusedLookup(writer)
                }
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            3,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_TRUE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[2] = addFocusedLookup(writer)
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 320, 120)
        val fm = doc.focusManager
        assertThat(fm.hasFocusableComponents()).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 1D skips disabled Box 1.
        assertThat(fm.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(fm.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS, /* wrapAround= */ false)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 2D skips disabled Box 1.
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `canFocus false container acts as focus group for 1D, 2D, and enter exit`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 320),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 240),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // 0: LeftTop, 1: LeftBottom, 2: RightTop, 3: RightBottom
        val lookups = IntArray(4)
        writer.root {
            writer.row(RecordingModifier().fillMaxSize(), RowLayout.START, RowLayout.TOP) {
                // Left focus group (CAN_FOCUS = 0 with FOCUSED)
                writer.column(
                    RecordingModifier()
                        .size(100, 200)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                        ),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(50, 50)
                            .propertyBundle(
                                2,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[0] = addFocusedLookup(writer)
                    }
                    writer.box(
                        RecordingModifier()
                            .size(50, 50)
                            .propertyBundle(
                                3,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[1] = addFocusedLookup(writer)
                    }
                }
                // Empty focus group (CAN_FOCUS = 0 only) - must be skipped
                writer.column(
                    RecordingModifier()
                        .size(20, 200)
                        .propertyBundle(
                            4,
                            0,
                            intArrayOf(PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                        ),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {}
                // Right focus group (CAN_FOCUS = 0 only)
                writer.column(
                    RecordingModifier()
                        .size(100, 200)
                        .propertyBundle(
                            5,
                            0,
                            intArrayOf(PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                        ),
                    ColumnLayout.START,
                    ColumnLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(50, 50)
                            .propertyBundle(
                                6,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[2] = addFocusedLookup(writer)
                    }
                    writer.box(
                        RecordingModifier()
                            .size(50, 50)
                            .propertyBundle(
                                7,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[3] = addFocusedLookup(writer)
                    }
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 320, 240)
        val fm = doc.focusManager

        // 1D skips all focus groups and empty group: 0 -> 1 -> 2 -> 3
        for (expected in 0..3) {
            assertThat(fm.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false)).isTrue()
            assertFocusedOnly(context, lookups, expectedIndex = expected)
        }
        assertThat(fm.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ false)).isFalse()

        // 1D backward: 3 -> 2 -> 1 -> 0
        for (expected in 2 downTo 0) {
            assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS, /* wrapAround= */ false))
                .isTrue()
            assertFocusedOnly(context, lookups, expectedIndex = expected)
        }
        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS, /* wrapAround= */ false))
            .isFalse()

        // 2D scopes inside LeftGroup, crosses into RightGroup at matching vertical level.
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // Nested: Outer (canFocus=1) -> DeactivatedMiddle (canFocus=0) -> [InnerA, InnerB]
        val nestedWriter =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 240),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 240),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val nestedLookups = IntArray(3)
        nestedWriter.root {
            nestedWriter.box(
                RecordingModifier()
                    .size(200, 200)
                    .propertyBundle(
                        1,
                        0,
                        intArrayOf(PropertyKeys.FOCUSED),
                        intArrayOf(FocusManager.FOCUSED_FALSE),
                    ),
                BoxLayout.START,
                BoxLayout.TOP,
            ) {
                nestedLookups[0] = addFocusedLookup(nestedWriter)
                nestedWriter.row(
                    RecordingModifier()
                        .size(200, 200)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                        ),
                    RowLayout.START,
                    RowLayout.TOP,
                ) {
                    nestedWriter.box(
                        RecordingModifier()
                            .size(80, 80)
                            .propertyBundle(
                                3,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        nestedLookups[1] = addFocusedLookup(nestedWriter)
                    }
                    nestedWriter.box(
                        RecordingModifier()
                            .size(80, 80)
                            .propertyBundle(
                                4,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        nestedLookups[2] = addFocusedLookup(nestedWriter)
                    }
                }
            }
        }
        val nestedCtx = HeadlessRemoteContext()
        val nestedDoc = initAndPaintDoc(nestedWriter, nestedCtx, profileMask, 240, 240)
        val nestedFm = nestedDoc.focusManager
        assertThat(nestedFm.moveFocus(nestedCtx, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(nestedCtx, nestedLookups, expectedIndex = 0)

        // ENTER skips deactivated middle group -> focuses InnerA.
        assertThat(nestedFm.moveFocus(nestedCtx, FocusDirection.ENTER)).isTrue()
        assertFocusedOnly(nestedCtx, nestedLookups, expectedIndex = 1)
        assertThat(nestedFm.moveFocus(nestedCtx, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(nestedCtx, nestedLookups, expectedIndex = 2)
        // EXIT skips deactivated middle group -> focuses Outer.
        assertThat(nestedFm.moveFocus(nestedCtx, FocusDirection.EXIT)).isTrue()
        assertFocusedOnly(nestedCtx, nestedLookups, expectedIndex = 0)
    }

    @Test
    fun `custom focus order properties override 1D and 2D traversal`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 300),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 300),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // 2x2 grid with explicit component IDs:
        // [0: id=10] [1: id=20]
        // [2: id=30] [3: id=40]
        val lookups = IntArray(4)
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize().spacedBy(10f),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                writer.row(
                    RecordingModifier().fillMaxWidth().spacedBy(10f),
                    RowLayout.START,
                    RowLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .componentId(10)
                            .size(100, 100)
                            .propertyBundle(
                                1,
                                0,
                                intArrayOf(
                                    PropertyKeys.FOCUSED,
                                    PropertyKeys.FOCUS_NEXT_ID,
                                    PropertyKeys.FOCUS_RIGHT_ID,
                                    PropertyKeys.FOCUS_DOWN_ID,
                                ),
                                intArrayOf(FocusManager.FOCUSED_FALSE, 30, 40, 20),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[0] = addFocusedLookup(writer)
                    }
                    writer.box(
                        RecordingModifier()
                            .componentId(20)
                            .size(100, 100)
                            .propertyBundle(
                                2,
                                0,
                                intArrayOf(
                                    PropertyKeys.FOCUSED,
                                    PropertyKeys.FOCUS_PREVIOUS_ID,
                                    PropertyKeys.FOCUS_UP_ID,
                                ),
                                intArrayOf(FocusManager.FOCUSED_FALSE, 10, 30),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[1] = addFocusedLookup(writer)
                    }
                }
                writer.row(
                    RecordingModifier().fillMaxWidth().spacedBy(10f),
                    RowLayout.START,
                    RowLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .componentId(30)
                            .size(100, 100)
                            .propertyBundle(
                                3,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.FOCUS_NEXT_ID),
                                intArrayOf(FocusManager.FOCUSED_FALSE, 20),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[2] = addFocusedLookup(writer)
                    }
                    writer.box(
                        RecordingModifier()
                            .componentId(40)
                            .size(100, 100)
                            .propertyBundle(
                                4,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.FOCUS_LEFT_ID),
                                intArrayOf(FocusManager.FOCUSED_FALSE, 10),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[3] = addFocusedLookup(writer)
                    }
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 300, 300)
        val fm = doc.focusManager
        assertThat(fm.requestFocus(context, 10)).isTrue()

        // 1D overrides: 10 --next--> 30 --next--> 20 --previous--> 10
        assertThat(fm.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
        assertThat(fm.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // 2D overrides: 10 --right--> 40 --left--> 10 --down--> 20 --up--> 30
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
    }

    @Test
    fun `custom focus target pointing to focus group enters aligned child`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 320),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // 0: Source (id=10), 1: GroupChildLeft, 2: GroupChildRight inside Group (id=200)
        val lookups = IntArray(3)
        writer.root {
            writer.column(
                RecordingModifier().fillMaxSize().spacedBy(20f),
                ColumnLayout.START,
                ColumnLayout.TOP,
            ) {
                writer.box(
                    RecordingModifier()
                        .componentId(10)
                        .size(80, 60)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(
                                PropertyKeys.FOCUSED,
                                PropertyKeys.FOCUS_RIGHT_ID,
                                PropertyKeys.FOCUS_LEFT_ID,
                            ),
                            intArrayOf(FocusManager.FOCUSED_FALSE, 200, 200),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[0] = addFocusedLookup(writer)
                }
                writer.row(
                    RecordingModifier()
                        .componentId(200)
                        .size(200, 80)
                        .spacedBy(20f)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                        ),
                    RowLayout.START,
                    RowLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(80, 80)
                            .propertyBundle(
                                3,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.FOCUS_UP_ID),
                                intArrayOf(FocusManager.FOCUSED_FALSE, 10),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[1] = addFocusedLookup(writer)
                    }
                    writer.box(
                        RecordingModifier()
                            .size(80, 80)
                            .propertyBundle(
                                4,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[2] = addFocusedLookup(writer)
                    }
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 320, 200)
        val fm = doc.focusManager
        assertThat(fm.requestFocus(context, 10)).isTrue()

        // Entering Group via FOCUS_RIGHT picks leftmost child (index 1).
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // Return to Source via FOCUS_UP_ID = 10, then enter Group via FOCUS_LEFT -> rightmost (2).
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)
    }

    @Test
    fun `invalid, disabled, or hidden custom focus target returns false without fallback`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 320),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 240),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(4)
        writer.root {
            writer.row(
                RecordingModifier().fillMaxSize().spacedBy(10f),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                writer.box(
                    RecordingModifier()
                        .componentId(10)
                        .size(60, 60)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(
                                PropertyKeys.FOCUSED,
                                PropertyKeys.FOCUS_NEXT_ID,
                                PropertyKeys.FOCUS_RIGHT_ID,
                                PropertyKeys.FOCUS_LEFT_ID,
                                PropertyKeys.FOCUS_DOWN_ID,
                            ),
                            intArrayOf(FocusManager.FOCUSED_FALSE, 999, 999, 20, 30),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[0] = addFocusedLookup(writer)
                }
                // Neighbor Box (would be picked by fallback if overrides fell through)
                writer.box(
                    RecordingModifier()
                        .componentId(15)
                        .size(60, 60)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[1] = addFocusedLookup(writer)
                }
                // Disabled leaf (CAN_FOCUS = 0)
                writer.box(
                    RecordingModifier()
                        .componentId(20)
                        .size(60, 60)
                        .propertyBundle(
                            3,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[2] = addFocusedLookup(writer)
                }
                // Hidden ancestor wrapping an otherwise focusable box (id = 30)
                writer.box(
                    RecordingModifier().componentId(29).size(60, 60),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .componentId(30)
                            .size(60, 60)
                            .propertyBundle(
                                4,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[3] = addFocusedLookup(writer)
                    }
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 320, 240)
        doc.getComponent(29)!!.mScheduledVisibility = Component.Visibility.GONE
        val fm = doc.focusManager
        assertThat(fm.requestFocus(context, 10)).isTrue()

        // Missing ID returns false without falling back to neighbor or wrapping.
        assertThat(fm.moveFocus(context, FocusDirection.NEXT, /* wrapAround= */ true)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isFalse()
        // Disabled leaf returns false.
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isFalse()
        // Target under GONE ancestor returns false.
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `disabled component is skipped and not reported focused`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 200),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 100),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(2)
        writer.root {
            writer.row(RecordingModifier().fillMaxSize(), RowLayout.START, RowLayout.TOP) {
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[0] = addFocusedLookup(writer)
                }
                writer.box(
                    RecordingModifier()
                        .size(80, 80)
                        .propertyBundle(
                            2,
                            0,
                            intArrayOf(PropertyKeys.FOCUSED),
                            intArrayOf(FocusManager.FOCUSED_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    lookups[1] = addFocusedLookup(writer)
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 200, 100)
        val fm = doc.focusManager

        assertThat(fm.hasFocusedComponent(context)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `initial 2D focus entry enters oversized and padded focus groups in all directions`() {
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 240),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 220),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        // LeftGroup [0,0,100,200] with child A [10,10,50,100]
        // RightGroup [120,0,220,200] with child B [130,10,170,100]
        val lookups = IntArray(2)
        writer.root {
            writer.row(
                RecordingModifier().fillMaxSize().spacedBy(20f),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                writer.box(
                    RecordingModifier()
                        .size(100, 200)
                        .padding(10, 10, 0, 0)
                        .propertyBundle(
                            1,
                            0,
                            intArrayOf(PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(40, 90)
                            .propertyBundle(
                                2,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[0] = addFocusedLookup(writer)
                    }
                }
                writer.box(
                    RecordingModifier()
                        .size(100, 200)
                        .padding(10, 10, 0, 0)
                        .propertyBundle(
                            3,
                            0,
                            intArrayOf(PropertyKeys.CAN_FOCUS),
                            intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                        ),
                    BoxLayout.START,
                    BoxLayout.TOP,
                ) {
                    writer.box(
                        RecordingModifier()
                            .size(40, 90)
                            .propertyBundle(
                                4,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[1] = addFocusedLookup(writer)
                    }
                }
            }
        }
        val context = HeadlessRemoteContext()
        val doc = initAndPaintDoc(writer, context, profileMask, 240, 220)
        val fm = doc.focusManager

        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(fm.clearFocus(context)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(fm.clearFocus(context)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        assertThat(fm.clearFocus(context)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `focus enter into unmeasured container picks nearest child across oversized focus groups`() {
        val doc = CoreDocument().useExperimental()
        val lookupLeft = 50
        val lookupRight = 51
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addBoxStart(1, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    1,
                    0,
                    intArrayOf(PropertyKeys.CAN_FOCUS),
                    intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                )
                addContentStart()

                // LeftGroup [0,0,100,200] containing child [0,0,50,100]
                addBoxStart(10, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    2,
                    0,
                    intArrayOf(PropertyKeys.CAN_FOCUS),
                    intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                )
                addContentStart()
                addBoxStart(11, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    3,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupLeft,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()

                // RightGroup [120,0,220,200] containing child [120,0,170,100]
                addBoxStart(20, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    4,
                    0,
                    intArrayOf(PropertyKeys.CAN_FOCUS),
                    intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                )
                addContentStart()
                addBoxStart(21, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    5,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupRight,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }
        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext().apply { setDocument(doc) }
        doc.initializeContext(context)

        // Outer container (id=1) intentionally left unmeasured (0x0).
        setBounds(doc.getComponent(10)!!, 0f, 0f, 100f, 200f)
        setBounds(doc.getComponent(11)!!, 0f, 0f, 50f, 100f)
        setBounds(doc.getComponent(20)!!, 120f, 0f, 100f, 200f)
        setBounds(doc.getComponent(21)!!, 0f, 0f, 50f, 100f)

        val outer = doc.getComponent(1)!!
        val enteredLeft =
            TwoDimensionalFocusSearch.findChildForFocusEnter(
                context,
                outer,
                FocusDirection.LEFT,
            )
        assertThat(enteredLeft).isSameInstanceAs(doc.getComponent(21))

        val enteredUp =
            TwoDimensionalFocusSearch.findChildForFocusEnter(context, outer, FocusDirection.UP)
        assertThat(enteredUp).isSameInstanceAs(doc.getComponent(21))
    }

    @Test
    fun `custom focus target rejects animationId, minus one, plain container, and removed child`() {
        val doc = CoreDocument().useExperimental()
        val lookupSource = 50
        val lookupAnim = 51
        val lookupPlainChild = 52
        val lookupStale = 53
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addRowStart(5, -1, 0, 0, 0f)
                addContentStart()

                // Source (id=10, focused) with overrides targeting:
                // RIGHT -> 77 (animationId only), LEFT -> -1 (unset sentinel),
                // UP -> 60 (plain container without CAN_FOCUS=0), DOWN -> 30 (removed child)
                addBoxStart(10, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    1,
                    0,
                    intArrayOf(
                        PropertyKeys.FOCUSED,
                        PropertyKeys.FOCUS_RIGHT_ID,
                        PropertyKeys.FOCUS_LEFT_ID,
                        PropertyKeys.FOCUS_UP_ID,
                        PropertyKeys.FOCUS_DOWN_ID,
                    ),
                    intArrayOf(FocusManager.FOCUSED_FALSE, 77, -1, 60, 30),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupSource,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()

                // Box with componentId=20, animationId=77
                addBoxStart(20, 77, 0, 0)
                addPropertyBundleModifierOperation(
                    2,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupAnim,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()

                // Plain container (id=60, no property bundle) holding a focusable child
                addBoxStart(60, -1, 0, 0)
                addContentStart()
                addBoxStart(61, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    3,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupPlainChild,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()

                // Box (id=30) that will be removed from row's childrenComponents while staying
                // in row's mList (matching StateLayout.collapsePaintedComponents()).
                addBoxStart(30, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    4,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupStale,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()

                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }
        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext().apply { setDocument(doc) }
        doc.initializeContext(context)
        doc.rootLayoutComponent!!.setAnimationId(999)

        val row = doc.getComponent(5) as LayoutComponent
        val stale = doc.getComponent(30)!!
        row.childrenComponents.remove(stale)

        val lookups = intArrayOf(lookupSource, lookupAnim, lookupPlainChild, lookupStale)
        val fm = doc.focusManager
        assertThat(fm.requestFocus(context, 10)).isTrue()

        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)
    }

    @Test
    fun `2D ancestor climb stops at focus-node root without re-selecting current component`() {
        val doc = CoreDocument().useExperimental()
        val lookupOnly = 50
        val buffer =
            RemoteComposeBuffer().useExperimental().apply {
                addRootStart()
                addPropertyBundleModifierOperation(
                    1,
                    0,
                    intArrayOf(PropertyKeys.CAN_FOCUS),
                    intArrayOf(FocusManager.CAN_FOCUS_FALSE),
                )
                addBoxStart(10, -1, 0, 0)
                addPropertyBundleModifierOperation(
                    2,
                    0,
                    intArrayOf(PropertyKeys.FOCUSED),
                    intArrayOf(FocusManager.FOCUSED_FALSE),
                )
                addContentStart()
                addPropertyBundleLookupOperation(
                    lookupOnly,
                    PropertyKeys.FOCUSED,
                    FocusManager.FOCUSED_FALSE,
                )
                addContainerEnd()
                addContainerEnd()
                addContainerEnd()
            }
        doc.initFromBuffer(buffer)
        val context = HeadlessRemoteContext().apply { setDocument(doc) }
        doc.initializeContext(context)

        val root = doc.rootLayoutComponent!!
        setBounds(root, 0f, 0f, 300f, 100f)
        setBounds(doc.getComponent(10)!!, 100f, 0f, 50f, 50f)

        val fm = doc.focusManager
        assertThat(fm.requestFocus(context, 10)).isTrue()
        // sourceBounds is strictly to the left of the focused box; a redundant second pass over
        // root without excluding the focused box would incorrectly re-select it and return true.
        assertThat(
                fm.moveFocus(
                    context,
                    FocusDirection.RIGHT,
                    floatArrayOf(0f, 0f, 50f, 50f),
                )
            )
            .isFalse()
        assertThat(context.getInteger(lookupOnly)).isEqualTo(FocusManager.FOCUSED_TRUE)
    }

    private fun addFocusedLookup(writer: RemoteComposeWriter): Int =
        (writer.addPropertyBundleLookup(PropertyKeys.FOCUSED, FocusManager.FOCUSED_FALSE) -
                0x100000000L)
            .toInt()

    private fun initAndPaintDoc(
        writer: RemoteComposeWriter,
        context: HeadlessRemoteContext,
        profileMask: Int,
        width: Int,
        height: Int,
    ): CoreDocument {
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
        context.paintContext = SoftwareRasterPaintContext(context, width, height)
        context.mWidth = width.toFloat()
        context.mHeight = height.toFloat()
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)
        return doc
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
                            writer.box(
                                RecordingModifier()
                                    .componentId(100 + index)
                                    .horizontalWeight(1f)
                                    .height(100)
                                    .propertyBundle(
                                        index + 1,
                                        0,
                                        intArrayOf(PropertyKeys.FOCUSED),
                                        intArrayOf(FocusManager.FOCUSED_FALSE),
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
        if (initialFocusedIndex >= 0) {
            assertThat(doc.focusManager.requestFocus(context, 100 + initialFocusedIndex)).isTrue()
            doc.paint(context, Theme.UNSPECIFIED)
        }
        return doc to lookups
    }

    @Test
    fun `focusDirection constants match wire format values and helpers`() {
        assertThat(FocusDirection.NEXT).isEqualTo(0)
        assertThat(FocusDirection.PREVIOUS).isEqualTo(1)
        assertThat(FocusDirection.DOWN).isEqualTo(2)
        assertThat(FocusDirection.LEFT).isEqualTo(3)
        assertThat(FocusDirection.RIGHT).isEqualTo(4)
        assertThat(FocusDirection.UP).isEqualTo(5)
        assertThat(FocusDirection.ENTER).isEqualTo(6)
        assertThat(FocusDirection.EXIT).isEqualTo(7)

        for (dir in 0..7) {
            assertThat(FocusDirection.isValid(dir)).isTrue()
        }
        assertThat(FocusDirection.isValid(-1)).isFalse()
        assertThat(FocusDirection.isValid(8)).isFalse()

        assertThat(FocusDirection.isOneDimensional(FocusDirection.NEXT)).isTrue()
        assertThat(FocusDirection.isOneDimensional(FocusDirection.PREVIOUS)).isTrue()
        assertThat(FocusDirection.isOneDimensional(FocusDirection.DOWN)).isFalse()

        assertThat(FocusDirection.isTwoDimensional(FocusDirection.DOWN)).isTrue()
        assertThat(FocusDirection.isTwoDimensional(FocusDirection.LEFT)).isTrue()
        assertThat(FocusDirection.isTwoDimensional(FocusDirection.RIGHT)).isTrue()
        assertThat(FocusDirection.isTwoDimensional(FocusDirection.UP)).isTrue()
        assertThat(FocusDirection.isTwoDimensional(FocusDirection.ENTER)).isFalse()

        assertThat(FocusDirection.toString(FocusDirection.NEXT)).isEqualTo("Next")
        assertThat(FocusDirection.toString(FocusDirection.PREVIOUS)).isEqualTo("Previous")
        assertThat(FocusDirection.toString(FocusDirection.DOWN)).isEqualTo("Down")
        assertThat(FocusDirection.toString(FocusDirection.LEFT)).isEqualTo("Left")
        assertThat(FocusDirection.toString(FocusDirection.RIGHT)).isEqualTo("Right")
        assertThat(FocusDirection.toString(FocusDirection.UP)).isEqualTo("Up")
        assertThat(FocusDirection.toString(FocusDirection.ENTER)).isEqualTo("Enter")
        assertThat(FocusDirection.toString(FocusDirection.EXIT)).isEqualTo("Exit")
        assertThat(FocusDirection.toString(99)).isEqualTo("Invalid(99)")
    }

    @Test
    fun `requestFocus focuses target component directly and clears previous`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(focusManager.requestFocus(context, 102)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 2)

        assertThat(focusManager.requestFocus(context, 103, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // Requesting focus on the already-focused target succeeds and preserves state.
        assertThat(focusManager.requestFocus(context, 103)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // Missing ID or invalid direction returns false without modifying focus.
        assertThat(focusManager.requestFocus(context, 999)).isFalse()
        assertThat(focusManager.requestFocus(context, -1)).isFalse()
        assertThat(focusManager.requestFocus(context, 100, 99)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // Short-circuits when focusable content flag is disabled.
        focusManager.setHasFocusableContent(false)
        assertThat(focusManager.requestFocus(context, 100)).isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 3)
    }

    @Test
    fun `requestFocus on deactivated focus group selects child based on direction`() {
        val context = HeadlessRemoteContext()
        val profileMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL
        val writer =
            RemoteComposeWriter(
                RcPlatformServices.None,
                CoreDocument.DOCUMENT_API_LEVEL,
                RemoteComposeWriter.hTag(Header.DOC_WIDTH, 400),
                RemoteComposeWriter.hTag(Header.DOC_HEIGHT, 200),
                RemoteComposeWriter.hTag(Header.DOC_PROFILES, profileMask),
            )
        val lookups = IntArray(2)
        writer.root {
            writer.row(
                RecordingModifier()
                    .componentId(500)
                    .size(400, 120)
                    .propertyBundle(
                        1,
                        0,
                        intArrayOf(PropertyKeys.FOCUSED, PropertyKeys.CAN_FOCUS),
                        intArrayOf(FocusManager.FOCUSED_FALSE, FocusManager.CAN_FOCUS_FALSE),
                    ),
                RowLayout.START,
                RowLayout.TOP,
            ) {
                for (i in 0 until 2) {
                    writer.box(
                        RecordingModifier()
                            .componentId(501 + i)
                            .size(180, 100)
                            .propertyBundle(
                                i + 2,
                                0,
                                intArrayOf(PropertyKeys.FOCUSED),
                                intArrayOf(FocusManager.FOCUSED_FALSE),
                            ),
                        BoxLayout.START,
                        BoxLayout.TOP,
                    ) {
                        lookups[i] =
                            (writer.addPropertyBundleLookup(
                                    PropertyKeys.FOCUSED,
                                    FocusManager.FOCUSED_FALSE,
                                ) - 0x100000000L)
                                .toInt()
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
        context.paintContext = SoftwareRasterPaintContext(context, 400, 200)
        context.mWidth = 400f
        context.mHeight = 200f
        doc.initializeContext(context)
        doc.paint(context, Theme.UNSPECIFIED)

        val focusManager = doc.focusManager
        assertThat(focusManager.requestFocus(context, 500, FocusDirection.RIGHT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(focusManager.requestFocus(context, 500, FocusDirection.LEFT)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 1)
    }

    @Test
    fun `ownerFocusCallback synchronizes request, change, and clear events`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = -1)
        val focusManager = doc.focusManager

        var allowOwnerFocus = true
        var requestOwnerCount = 0
        var clearOwnerCount = 0
        val componentChanges = ArrayList<Pair<Int, Int>>()

        val callback =
            object : FocusManager.OwnerFocusCallback {
                override fun onRequestOwnerFocus(): Boolean {
                    requestOwnerCount++
                    return allowOwnerFocus
                }

                override fun onClearOwnerFocus() {
                    clearOwnerCount++
                }

                override fun onFocusedComponentChanged(
                    previousComponentId: Int,
                    currentComponentId: Int,
                ) {
                    componentChanges.add(previousComponentId to currentComponentId)
                }
            }

        focusManager.ownerFocusCallback = callback
        assertThat(focusManager.ownerFocusCallback).isSameInstanceAs(callback)

        // When onRequestOwnerFocus returns false, requestFocus and moveFocus abort without changes.
        allowOwnerFocus = false
        assertThat(focusManager.requestFocus(context, 101)).isFalse()
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT)).isFalse()
        assertThat(requestOwnerCount).isEqualTo(2)
        assertThat(componentChanges).isEmpty()
        assertFocusedOnly(context, lookups, expectedIndex = -1)

        // When allowed, requestFocus grants focus and reports -1 -> 101.
        allowOwnerFocus = true
        assertThat(focusManager.requestFocus(context, 101)).isTrue()
        assertThat(requestOwnerCount).isEqualTo(3)
        assertThat(componentChanges).containsExactly(-1 to 101)
        assertFocusedOnly(context, lookups, expectedIndex = 1)

        // Requesting focus on the same target does not emit a duplicate component change.
        assertThat(focusManager.requestFocus(context, 101)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 101)

        // Moving focus reports 101 -> 102.
        assertThat(focusManager.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 101, 101 to 102).inOrder()
        assertFocusedOnly(context, lookups, expectedIndex = 2)

        // clearFocus with clearOwnerFocus=false clears component focus without calling
        // onClearOwnerFocus.
        assertThat(
                focusManager.clearFocus(context, /* forced= */ true, /* clearOwnerFocus= */ false)
            )
            .isTrue()
        assertThat(clearOwnerCount).isEqualTo(0)
        assertThat(componentChanges).containsExactly(-1 to 101, 101 to 102, 102 to -1).inOrder()
        assertFocusedOnly(context, lookups, expectedIndex = -1)

        // clearFocus(context, forced) with clearOwnerFocus=true invokes onClearOwnerFocus.
        assertThat(focusManager.requestFocus(context, 100)).isTrue()
        assertThat(focusManager.clearFocus(context, /* forced= */ false)).isTrue()
        assertThat(clearOwnerCount).isEqualTo(1)
        assertThat(componentChanges)
            .containsExactly(-1 to 101, 101 to 102, 102 to -1, -1 to 100, 100 to -1)
            .inOrder()

        // clearFocus when nothing is focused still notifies onClearOwnerFocus and returns false.
        assertThat(focusManager.clearFocus(context, /* forced= */ true)).isFalse()
        assertThat(clearOwnerCount).isEqualTo(2)

        // reset() preserves the registered OwnerFocusCallback.
        focusManager.reset()
        assertThat(focusManager.ownerFocusCallback).isSameInstanceAs(callback)
    }

    @Test
    fun `requestFocus on already-focused component skips repaint and syncs unnotified initial focus`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = 0)
        val focusManager = doc.focusManager

        assertThat(focusManager.getFocusedComponentId(context)).isEqualTo(100)
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        val componentChanges = ArrayList<Pair<Int, Int>>()
        focusManager.ownerFocusCallback =
            object : FocusManager.OwnerFocusCallback {
                override fun onRequestOwnerFocus(): Boolean = true

                override fun onClearOwnerFocus() {}

                override fun onFocusedComponentChanged(
                    previousComponentId: Int,
                    currentComponentId: Int,
                ) {
                    componentChanges.add(previousComponentId to currentComponentId)
                }
            }

        // First requestFocus on the initially focused component notifies the new callback
        // (-1 -> 100) without triggering a redundant repaint since property state did not change.
        context.paintContext!!.clearNeedsRepaint()
        assertThat(focusManager.requestFocus(context, 100)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 100)
        assertThat(context.paintContext!!.doesNeedsRepaint()).isFalse()

        // Second requestFocus on the same already-focused component neither notifies nor repaints.
        context.paintContext!!.clearNeedsRepaint()
        assertThat(focusManager.requestFocus(context, 100)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 100)
        assertThat(context.paintContext!!.doesNeedsRepaint()).isFalse()

        // Moving to another component both notifies and requests a repaint.
        context.paintContext!!.clearNeedsRepaint()
        assertThat(focusManager.requestFocus(context, 101)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 100, 100 to 101).inOrder()
        assertThat(context.paintContext!!.doesNeedsRepaint()).isTrue()
        assertThat(focusManager.getFocusedComponentId(context)).isEqualTo(101)
    }

    @Test
    fun `clearFocus cleans up tracked focus and callback notification when all focus targets are GONE`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 1, cols = 2, initialFocusedIndex = -1)
        val fm = doc.focusManager
        val componentChanges = ArrayList<Pair<Int, Int>>()
        var clearOwnerCount = 0
        fm.ownerFocusCallback =
            object : FocusManager.OwnerFocusCallback {
                override fun onRequestOwnerFocus(): Boolean = true

                override fun onClearOwnerFocus() {
                    clearOwnerCount++
                }

                override fun onFocusedComponentChanged(
                    previousComponentId: Int,
                    currentComponentId: Int,
                ) {
                    componentChanges.add(previousComponentId to currentComponentId)
                }
            }

        assertThat(fm.requestFocus(context, 100)).isTrue()
        assertThat(componentChanges).containsExactly(-1 to 100)
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // Hide all focus targets so collectFocusTargetComponents() is empty.
        doc.getComponent(100)!!.mScheduledVisibility = Component.Visibility.GONE
        doc.getComponent(101)!!.mScheduledVisibility = Component.Visibility.GONE

        assertThat(fm.clearFocus(context)).isFalse()
        assertThat(clearOwnerCount).isEqualTo(1)
        assertThat(componentChanges).containsExactly(-1 to 100, 100 to -1).inOrder()
        assertThat(context.getInteger(lookups[0])).isEqualTo(0)

        // Restoring visibility must not resurrect stale focus on component 100.
        doc.getComponent(100)!!.mScheduledVisibility = Component.Visibility.VISIBLE
        doc.getComponent(101)!!.mScheduledVisibility = Component.Visibility.VISIBLE
        assertThat(fm.hasFocusedComponent(context)).isFalse()
        assertThat(fm.getFocusedComponentId(context)).isEqualTo(-1)
        assertFocusedOnly(context, lookups, expectedIndex = -1)
    }

    @Test
    fun `moveFocus delegates to onMoveOwnerFocus at boundaries before wrapping`() {
        val context = HeadlessRemoteContext()
        val (doc, lookups) =
            createGridDocument(context, rows = 2, cols = 2, initialFocusedIndex = 0)
        val fm = doc.focusManager

        val externalMoves = ArrayList<Int>()
        var handleExternalMove = true
        fm.ownerFocusCallback =
            object : FocusManager.OwnerFocusCallback {
                override fun onRequestOwnerFocus(): Boolean = true

                override fun onClearOwnerFocus() {}

                override fun onMoveOwnerFocus(direction: Int): Boolean {
                    externalMoves.add(direction)
                    return handleExternalMove
                }
            }

        // At first box (0): PREVIOUS, UP, LEFT hand off externally and do not wrap internally.
        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.UP)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isTrue()
        assertThat(externalMoves)
            .containsExactly(FocusDirection.PREVIOUS, FocusDirection.UP, FocusDirection.LEFT)
            .inOrder()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        // ENTER and EXIT do not invoke onMoveOwnerFocus.
        externalMoves.clear()
        assertThat(fm.moveFocus(context, FocusDirection.ENTER)).isFalse()
        assertThat(fm.moveFocus(context, FocusDirection.EXIT)).isFalse()
        assertThat(externalMoves).isEmpty()

        // When onMoveOwnerFocus returns false, 1D wraps internally (when wrapAround=true)
        // and 2D returns false at the edge.
        handleExternalMove = false
        assertThat(fm.moveFocus(context, FocusDirection.LEFT)).isFalse()
        assertThat(externalMoves).containsExactly(FocusDirection.LEFT)
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS, /* wrapAround= */ false))
            .isFalse()
        assertFocusedOnly(context, lookups, expectedIndex = 0)

        assertThat(fm.moveFocus(context, FocusDirection.PREVIOUS, /* wrapAround= */ true)).isTrue()
        assertFocusedOnly(context, lookups, expectedIndex = 3)

        // At last box (3): NEXT, DOWN, RIGHT hand off externally when callback returns true.
        externalMoves.clear()
        handleExternalMove = true
        assertThat(fm.moveFocus(context, FocusDirection.NEXT)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.DOWN)).isTrue()
        assertThat(fm.moveFocus(context, FocusDirection.RIGHT)).isTrue()
        assertThat(externalMoves)
            .containsExactly(FocusDirection.NEXT, FocusDirection.DOWN, FocusDirection.RIGHT)
            .inOrder()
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
