/*
 * Copyright 2025 The Android Open Source Project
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

@file:OptIn(androidx.compose.remote.creation.compose.ExperimentalRemoteCreationComposeApi::class)

package androidx.compose.remote.creation.compose

import android.content.Context
import androidx.compose.remote.creation.compose.capture.LocalRemoteComposeCreationState
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.RemoteWriterEvents
import androidx.compose.remote.creation.compose.capture.captureRemoteDocument
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteAllStatesLayout
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleColumn
import androidx.compose.remote.creation.compose.layout.RemoteCollapsibleRow
import androidx.compose.remote.creation.compose.layout.RemoteColumn
import androidx.compose.remote.creation.compose.layout.RemoteFitBox
import androidx.compose.remote.creation.compose.layout.RemoteRow
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.MutableRemoteEnum
import androidx.compose.remote.creation.compose.state.MutableRemoteInt
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.runtime.remember
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
class RemoteComposeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun testCaptureDocument() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteBox { RemoteText(text = "Hello V2".rs) }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testComplexComposition() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteColumn {
                    RemoteText(text = "Item 1".rs)
                    RemoteRow { RemoteText(text = "Nested Item".rs) }
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testScopeAndSpacer() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteRow {
                    RemoteBox(modifier = RemoteModifier.weight(1f.rf))
                    RemoteText(text = "End".rs)
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testV1toV2Switching() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                // Using V1 components inside V2 capture
                RemoteBox {
                    RemoteColumn {
                        RemoteText(text = "V1 Text".rs)
                        RemoteRow { RemoteText(text = "Nested V1 Text".rs) }
                    }
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testRemoteCanvasV2() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteCanvas(RemoteModifier) {
                    drawRect(paint = RemotePaint { color = RemoteColor.Red })
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testRemoteFitBoxV2() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteFitBox { RemoteText(text = "Fit Content".rs) }
            }
        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testCollapsibleLayoutsV2() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                RemoteCollapsibleColumn {
                    RemoteText(text = "Fixed".rs)
                    RemoteCollapsibleRow(modifier = RemoteModifier.weight(1f.rf)) {
                        RemoteText(text = "Weighted Row Content".rs)
                    }
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testStateLayoutV2() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                val checked = remember { MutableRemoteEnum(ToggleState.On) }
                RemoteAllStatesLayout(currentState = checked) { state ->
                    RemoteText(text = "State $state".rs)
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
    }

    @Test
    fun testAllStatesLayoutInt() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        val emittedStates = mutableListOf<Int>()
        val document =
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                val stateIndex = remember { MutableRemoteInt(1) }
                RemoteAllStatesLayout(currentState = stateIndex, stateCount = 3) { state ->
                    emittedStates.add(state)
                    RemoteText(text = "State $state".rs)
                }
            }

        assertNotNull(document)
        assertTrue(document.bytes.isNotEmpty())
        assertTrue(emittedStates == listOf(0, 1, 2))
    }

    @Test
    fun testAllStatesLayoutIntRejectsNonPositiveStateCount() = runTest {
        val displayInfo = RemoteCreationDisplayInfo(500, 500, 1, 1.0f)
        var thrown: IllegalArgumentException? = null
        try {
            captureSingleRemoteDocument(creationDisplayInfo = displayInfo, context = context) {
                val stateIndex = remember { MutableRemoteInt(0) }
                RemoteAllStatesLayout(currentState = stateIndex, stateCount = 0) { state ->
                    RemoteText(text = "State $state".rs)
                }
            }
        } catch (e: IllegalArgumentException) {
            thrown = e
        }

        assertNotNull(thrown)
    }

    private enum class ToggleState {
        Off,
        On,
    }

    @Test
    fun captureDocumentFailsIfWritesDuringComposition() = runTest {
        RemoteComposeCreationComposeFlags.isEnforceCleanRecompositionEnabled = true
        try {
            captureSingleRemoteDocument(context) {
                val state = LocalRemoteComposeCreationState.current
                state.document.addHostAction(0) // This should fail!
                RemoteBox(modifier = RemoteModifier.fillMaxSize())
            }
            fail("Expected IllegalStateException to be thrown")
        } catch (e: IllegalStateException) {
            assertTrue(e.message != null)
        } finally {
            RemoteComposeCreationComposeFlags.isEnforceCleanRecompositionEnabled = false
        }
    }

    @Test
    fun flowFormFailsIfFlagIsFalse() = runTest {
        RemoteComposeCreationComposeFlags.isEnforceCleanRecompositionEnabled = false
        try {
            val flow =
                captureRemoteDocument(
                    creationDisplayInfo = RemoteCreationDisplayInfo(100, 100, 160, 1.0f),
                    writerEvents = RemoteWriterEvents(),
                    context = context,
                    content = { RemoteBox(modifier = RemoteModifier.fillMaxSize()) },
                )
            flow.first()
            fail("Expected IllegalStateException to be thrown")
        } catch (e: IllegalArgumentException) {
            assertTrue(
                e.message!!.contains(
                    "captureRemoteDocument requires isEnforceCleanRecompositionEnabled to be true"
                )
            )
        } finally {
            RemoteComposeCreationComposeFlags.isEnforceCleanRecompositionEnabled = false
        }
    }
}
