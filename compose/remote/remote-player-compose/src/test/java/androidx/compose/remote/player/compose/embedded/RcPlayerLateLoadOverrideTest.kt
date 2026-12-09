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

package androidx.compose.remote.player.compose.embedded

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.VariableSupport
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.background
import androidx.compose.remote.creation.compose.modifier.size
import androidx.compose.remote.creation.compose.state.RemoteBoolean.Companion.createNamedRemoteBoolean
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteDp
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import androidx.compose.remote.creation.compose.state.RemoteInt.Companion.createNamedRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteString.Companion.createNamedRemoteString
import androidx.compose.remote.creation.compose.state.rdp
import androidx.compose.remote.player.compose.embedded.doc.EmbeddedAndroidRemoteContext
import androidx.compose.remote.player.compose.embedded.doc.SnapshotRemoteComposeState
import androidx.compose.remote.player.compose.embedded.doc.StoreBackedRemoteContext
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RcPlayerLateLoadOverrideTest {

    private lateinit var context: EmbeddedAndroidRemoteContext
    private val applicationContext = ApplicationProvider.getApplicationContext<Context>()
    private val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)

    @Before
    fun setUp() {
        context =
            EmbeddedAndroidRemoteContext().apply {
                useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
            }
    }

    private fun makeAndUpdateCoreDocument(bytes: ByteArray): CoreDocument =
        CoreDocument().apply {
            val buffer = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(bytes))
            buffer.buffer.index = 0
            initFromBuffer(buffer)
            setRemoteComposeState(SnapshotRemoteComposeState())
            initializeContext(context)
            for (op in operations) {
                if (op is VariableSupport) {
                    op.updateVariables(context)
                }
                op.apply(context)
            }
        }

    @Test
    fun embeddedAndroidRemoteContext_floatOverride_loadedLate() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myFloat = remember { createNamedRemoteFloat("myFloat", 5f) }
                RemoteBox(modifier = RemoteModifier.size(RemoteDp(myFloat)))
            }

        context.setNamedFloatOverride("USER:myFloat", 20f)
        makeAndUpdateCoreDocument(document.bytes)

        val floatId = context.getVariableId("USER:myFloat")
        assertThat(context.getFloat(floatId)).isEqualTo(20f)
    }

    @Test
    fun embeddedAndroidRemoteContext_colorOverride_loadedLate() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myColor = remember {
                    RemoteColor.createNamedRemoteColor("myColor", RemoteColor.Red)
                }
                RemoteBox(modifier = RemoteModifier.size(10.rdp).background(myColor))
            }

        val overrideColor = Color.Green.toArgb()
        context.setNamedColorOverride("USER:myColor", overrideColor)
        makeAndUpdateCoreDocument(document.bytes)

        val colorId = context.getVariableId("USER:myColor")
        assertThat(context.getColor(colorId)).isEqualTo(overrideColor)
    }

    @Test
    fun embeddedAndroidRemoteContext_integerOverride_loadedLate() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myInt = remember { createNamedRemoteInt("myInt", 42) }
                RemoteBox(modifier = RemoteModifier.size(RemoteDp(myInt.toRemoteFloat())))
            }

        context.setNamedIntegerOverride("USER:myInt", 100)
        makeAndUpdateCoreDocument(document.bytes)

        val intId = context.getVariableId("USER:myInt")
        assertThat(context.getInteger(intId)).isEqualTo(100)
    }

    @Test
    fun embeddedAndroidRemoteContext_booleanOverride_loadedLate() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myBool = remember { createNamedRemoteBoolean("myBool", false) }
                RemoteBox(
                    modifier = RemoteModifier.size(RemoteDp(myBool.toRemoteInt().toRemoteFloat()))
                )
            }

        context.setNamedBooleanOverride("USER:myBool", true)
        makeAndUpdateCoreDocument(document.bytes)

        val boolId = context.getVariableId("USER:myBool")
        assertThat(context.getInteger(boolId)).isEqualTo(1)
    }

    @Test
    fun embeddedAndroidRemoteContext_stringOverride_loadedLate() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myString = remember { createNamedRemoteString("myString", "hello") }
                RemoteText(myString)
            }

        context.setNamedStringOverride("USER:myString", "world")
        makeAndUpdateCoreDocument(document.bytes)

        val stringId = context.getVariableId("USER:myString")
        assertThat(context.getText(stringId)).isEqualTo("world")
    }

    @Test
    fun embeddedAndroidRemoteContext_overrideToZero_notClobberedByLateLoad() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myFloat = remember { createNamedRemoteFloat("myFloat", 5f) }
                val myInt = remember { createNamedRemoteInt("myInt", 42) }
                RemoteBox(
                    modifier =
                        RemoteModifier.size(RemoteDp(myFloat), RemoteDp(myInt.toRemoteFloat()))
                )
            }

        context.setNamedFloatOverride("USER:myFloat", 0f)
        context.setNamedIntegerOverride("USER:myInt", 0)
        makeAndUpdateCoreDocument(document.bytes)

        val floatId = context.getVariableId("USER:myFloat")
        val intId = context.getVariableId("USER:myInt")
        assertThat(context.getFloat(floatId)).isEqualTo(0f)
        assertThat(context.getInteger(intId)).isEqualTo(0)
    }

    @Test
    fun embeddedAndroidRemoteContext_clearOverrideBeforeLoad_usesDocumentValue() = runTest {
        val floatDoc =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myFloat = remember { createNamedRemoteFloat("myFloat", 5f) }
                RemoteBox(modifier = RemoteModifier.size(RemoteDp(myFloat)))
            }

        context.setNamedFloatOverride("USER:myFloat", 20f)
        context.clearNamedFloatOverride("USER:myFloat")
        makeAndUpdateCoreDocument(floatDoc.bytes)
        assertThat(context.getFloat(context.getVariableId("USER:myFloat"))).isEqualTo(5f)

        val stringDoc =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                val myString = remember { createNamedRemoteString("myString", "hello") }
                RemoteText(myString)
            }

        context.setNamedStringOverride("USER:myString", "world")
        context.clearNamedStringOverride("USER:myString")
        makeAndUpdateCoreDocument(stringDoc.bytes)
        assertThat(context.getText(context.getVariableId("USER:myString"))).isEqualTo("hello")
    }

    @Test
    fun embeddedAndroidRemoteContext_overridesPersistAcrossClearVariables() {
        val state = SnapshotRemoteComposeState()
        context.mRemoteComposeState = state

        context.setNamedFloatOverride("USER:f", 99f)
        context.clearVariables()
        context.loadVariableName("USER:f", 42, NamedVariable.FLOAT_TYPE)
        context.loadFloat(42, 1f)

        assertThat(context.getFloat(42)).isEqualTo(99f)
    }

    @Test
    fun rcPlayerState_lateLoadedVariable_receivesPriorOverride() = runTest {
        val document =
            captureSingleRemoteDocument(
                creationDisplayInfo = displayInfo,
                context = applicationContext,
            ) {
                RemoteBox(modifier = RemoteModifier.size(10.rdp))
            }
        val coreDoc =
            CoreDocument(RemoteClock.SYSTEM).apply {
                ByteArrayInputStream(document.bytes).use {
                    initFromBuffer(RemoteComposeBuffer.fromInputStream(it))
                }
            }

        val playerState = RcPlayerState(coreDoc)
        val lateFloat = playerState.floatState("lateFloat")
        val lateString = playerState.stringState("lateString")

        // Set overrides before the variables are registered in the context
        lateFloat.value = 123f
        lateString.value = "override"

        // Simulate late variable registration followed by document default load
        val rc = playerState.inspectableRemoteContext
        rc.loadVariableName("USER:lateFloat", 100, NamedVariable.FLOAT_TYPE)
        rc.loadFloat(100, 1f)
        rc.loadVariableName("USER:lateString", 101, NamedVariable.STRING_TYPE)
        rc.loadText(101, "default")

        assertThat(lateFloat.value).isEqualTo(123f)
        assertThat(lateString.value).isEqualTo("override")
    }

    @Test
    fun storeBackedRemoteContext_lateLoadOverrides_allTypes() {
        val storeContext = StoreBackedRemoteContext(RemoteClock.SYSTEM)
        storeContext.mRemoteComposeState = SnapshotRemoteComposeState()

        storeContext.setNamedFloatOverride("USER:f", 20f)
        storeContext.setNamedIntegerOverride("USER:i", 100)
        storeContext.setNamedBooleanOverride("USER:b", true)
        storeContext.setNamedStringOverride("USER:s", "world")
        val overrideColor = Color.Green.toArgb()
        storeContext.setNamedColorOverride("USER:c", overrideColor)
        storeContext.setNamedFloatOverride("USER:cleared", 50f)
        storeContext.clearNamedFloatOverride("USER:cleared")

        storeContext.clearVariables()

        storeContext.loadVariableName("USER:f", 42, NamedVariable.FLOAT_TYPE)
        storeContext.loadFloat(42, 5f)
        storeContext.loadVariableName("USER:i", 43, NamedVariable.INT_TYPE)
        storeContext.loadInteger(43, 1)
        storeContext.loadVariableName("USER:b", 44, NamedVariable.INT_TYPE)
        storeContext.loadInteger(44, 0)
        storeContext.loadVariableName("USER:s", 45, NamedVariable.STRING_TYPE)
        storeContext.loadText(45, "hello")
        storeContext.loadVariableName("USER:c", 46, NamedVariable.COLOR_TYPE)
        storeContext.loadColor(46, Color.Red.toArgb())
        storeContext.loadVariableName("USER:cleared", 47, NamedVariable.FLOAT_TYPE)
        storeContext.loadFloat(47, 7f)

        assertThat(storeContext.getFloat(42)).isEqualTo(20f)
        assertThat(storeContext.getInteger(43)).isEqualTo(100)
        assertThat(storeContext.getInteger(44)).isEqualTo(1)
        assertThat(storeContext.getText(45)).isEqualTo("world")
        assertThat(storeContext.getColor(46)).isEqualTo(overrideColor)
        assertThat(storeContext.getFloat(47)).isEqualTo(7f)
    }
}
