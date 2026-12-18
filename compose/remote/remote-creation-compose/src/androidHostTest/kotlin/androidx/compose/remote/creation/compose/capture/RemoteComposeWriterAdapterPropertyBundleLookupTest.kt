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

package androidx.compose.remote.creation.compose.capture

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.SystemInfo
import androidx.compose.remote.core.operations.layout.PropertyBundleLookupOperation
import androidx.compose.remote.core.operations.layout.RootLayoutComponent
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RemoteComposeWriterAndroid
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.componentId
import androidx.compose.remote.creation.compose.modifier.prepareModifiers
import androidx.compose.remote.creation.compose.modifier.propertyBundle
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.profile.Profile
import androidx.compose.remote.document.RemoteDocumentWriter
import androidx.compose.remote.document.RemoteIntId
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeWriterAdapterPropertyBundleLookupTest {

    private val experimentalMask = RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL

    private fun createExperimentalCreationState(): RemoteComposeCaptureState {
        val profile =
            Profile(
                CoreDocument.DOCUMENT_API_LEVEL,
                experimentalMask,
                AndroidxRcPlatformServices(),
            ) { info, prof, callback ->
                RemoteComposeWriterAndroid(info, null, prof, callback)
            }
        return RemoteComposeCaptureState(
            creationDisplayInfo = RemoteCreationDisplayInfo(450, 450, 320, 1f),
            contentDescription = null,
            profile = profile,
        )
    }

    private fun parseDocument(writer: RemoteDocumentWriter): CoreDocument {
        val bytes = writer.toByteArray()
        val readBuffer = RemoteComposeBuffer()
        readBuffer.buffer.setSystemInfo(
            SystemInfo(CoreDocument.DOCUMENT_API_LEVEL, experimentalMask)
        )
        readBuffer.buffer.reset(bytes.size)
        for (b in bytes) {
            readBuffer.buffer.writeByte(b.toInt())
        }
        readBuffer.buffer.setIndex(0)
        return CoreDocument().apply { initFromBuffer(readBuffer) }
    }

    private fun createPlaybackContext(): AndroidRemoteContext =
        AndroidRemoteContext().apply {
            useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        }

    @Test
    fun addPropertyBundleLookup_enclosingComponent_resolvesAndFeedsIntegerExpression() {
        val state = createExperimentalCreationState()
        val writer: RemoteDocumentWriter = state.document
        var presentId = RemoteIntId(0)
        var missingId = RemoteIntId(0)
        var sumExprId = RemoteIntId(0)

        writer.root {
            val writeModifiers =
                state.prepareModifiers(
                    RemoteModifier.propertyBundle(
                        propertyIds = intArrayOf(15, 20),
                        values = intArrayOf(30, 12),
                    )
                )
            writer.box(
                BoxLayout.START,
                BoxLayout.TOP,
                writeModifiers.componentId,
                modifiers = { writeModifiers(writer) },
            ) {
                presentId = writer.addPropertyBundleLookup(propertyId = 15, defaultValue = 0)
                missingId = writer.addPropertyBundleLookup(propertyId = 99, defaultValue = -5)
                sumExprId =
                    writer.addIntegerExpression(
                        presentId.toLongEncodedId(),
                        12L,
                        Rc.IntegerExpression.L_ADD,
                    )
            }
        }

        val doc = parseDocument(writer)
        val root = doc.operations.filterIsInstance<RootLayoutComponent>().single()
        val box = root.list.filterIsInstance<BoxLayout>().single()
        val lookups = box.list.filterIsInstance<PropertyBundleLookupOperation>()
        assertThat(lookups).hasSize(2)
        assertThat(lookups[0].valueId).isEqualTo(presentId.id)
        assertThat(lookups[0].componentId).isEqualTo(box.componentId)
        assertThat(lookups[1].valueId).isEqualTo(missingId.id)
        assertThat(lookups[1].componentId).isEqualTo(box.componentId)

        val context = createPlaybackContext()
        doc.initializeContext(context)
        assertThat(context.getInteger(presentId.id)).isEqualTo(30)
        assertThat(context.getInteger(missingId.id)).isEqualTo(-5)
        assertThat(context.getInteger(sumExprId.id)).isEqualTo(42)
    }

    @Test
    fun addPropertyBundleLookup_andOperation_explicitComponentId_resolveTargetComponent() {
        val state = createExperimentalCreationState()
        val writer: RemoteDocumentWriter = state.document
        val parentComponentId = 101
        val explicitValueId = RemoteIntId(writer.allocateId())
        var parentLookupId = RemoteIntId(0)

        writer.root {
            val parentModifiers =
                state.prepareModifiers(
                    RemoteModifier.componentId(parentComponentId)
                        .propertyBundle(propertyIds = intArrayOf(77), values = intArrayOf(555))
                )
            writer.box(
                BoxLayout.START,
                BoxLayout.TOP,
                parentModifiers.componentId,
                modifiers = { parentModifiers(writer) },
            ) {
                val childModifiers =
                    state.prepareModifiers(
                        RemoteModifier.propertyBundle(
                            propertyIds = intArrayOf(77),
                            values = intArrayOf(111),
                        )
                    )
                writer.box(
                    BoxLayout.START,
                    BoxLayout.TOP,
                    childModifiers.componentId,
                    modifiers = { childModifiers(writer) },
                ) {
                    parentLookupId =
                        writer.addPropertyBundleLookup(
                            componentId = parentComponentId,
                            propertyId = 77,
                            defaultValue = -1,
                        )
                    writer.addPropertyBundleLookupOperation(
                        valueId = explicitValueId,
                        componentId = parentComponentId,
                        propertyId = 888,
                        defaultValue = -42,
                    )
                }
            }
        }

        val doc = parseDocument(writer)
        val root = doc.operations.filterIsInstance<RootLayoutComponent>().single()
        val parentBox = root.list.filterIsInstance<BoxLayout>().single()
        val childBox = parentBox.list.filterIsInstance<BoxLayout>().single()
        val lookups = childBox.list.filterIsInstance<PropertyBundleLookupOperation>()
        assertThat(lookups).hasSize(2)
        assertThat(lookups[0].valueId).isEqualTo(parentLookupId.id)
        assertThat(lookups[0].componentId).isEqualTo(parentComponentId)
        assertThat(lookups[1].valueId).isEqualTo(explicitValueId.id)
        assertThat(lookups[1].componentId).isEqualTo(parentComponentId)

        val context = createPlaybackContext()
        doc.initializeContext(context)
        assertThat(context.getInteger(parentLookupId.id)).isEqualTo(555)
        assertThat(context.getInteger(explicitValueId.id)).isEqualTo(-42)
    }

    @Test
    fun addPropertyBundleLookupOperation_enclosingComponent_andPostChildLookup_bindCorrectly() {
        val state = createExperimentalCreationState()
        val writer: RemoteDocumentWriter = state.document
        val selfValueId = RemoteIntId(writer.allocateId())
        var postChildLookupId = RemoteIntId(0)

        writer.root {
            val parentModifiers =
                state.prepareModifiers(
                    RemoteModifier.propertyBundle(
                        propertyIds = intArrayOf(1),
                        values = intArrayOf(320),
                    )
                )
            writer.box(
                BoxLayout.START,
                BoxLayout.TOP,
                parentModifiers.componentId,
                modifiers = { parentModifiers(writer) },
            ) {
                val childModifiers =
                    state.prepareModifiers(
                        RemoteModifier.propertyBundle(
                            propertyIds = intArrayOf(2),
                            values = intArrayOf(180),
                        )
                    )
                writer.box(
                    BoxLayout.START,
                    BoxLayout.TOP,
                    childModifiers.componentId,
                    modifiers = { childModifiers(writer) },
                ) {
                    writer.addPropertyBundleLookupOperation(
                        valueId = selfValueId,
                        propertyId = 2,
                        defaultValue = 50,
                    )
                }

                postChildLookupId =
                    writer.addPropertyBundleLookup(propertyId = 1, defaultValue = -1)
            }
        }

        val doc = parseDocument(writer)
        val root = doc.operations.filterIsInstance<RootLayoutComponent>().single()
        val parentBox = root.list.filterIsInstance<BoxLayout>().single()
        val childBox = parentBox.list.filterIsInstance<BoxLayout>().single()
        val childLookup = childBox.list.filterIsInstance<PropertyBundleLookupOperation>().single()
        val parentLookup = parentBox.list.filterIsInstance<PropertyBundleLookupOperation>().single()
        assertThat(childLookup.valueId).isEqualTo(selfValueId.id)
        assertThat(childLookup.componentId).isEqualTo(childBox.componentId)
        assertThat(parentLookup.valueId).isEqualTo(postChildLookupId.id)
        assertThat(parentLookup.componentId).isEqualTo(parentBox.componentId)

        val context = createPlaybackContext()
        doc.initializeContext(context)
        assertThat(context.getInteger(selfValueId.id)).isEqualTo(180)
        assertThat(context.getInteger(postChildLookupId.id)).isEqualTo(320)
    }
}
