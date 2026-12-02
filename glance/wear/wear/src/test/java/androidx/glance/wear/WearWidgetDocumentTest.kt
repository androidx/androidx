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

package androidx.glance.wear

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.creation.compose.action.rememberPendingIntentAction
import androidx.compose.remote.creation.compose.capture.toCoreProfile
import androidx.compose.remote.creation.compose.layout.RemoteBox
import androidx.compose.remote.creation.compose.layout.RemoteText
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.clickable
import androidx.compose.remote.creation.compose.state.rs
import androidx.glance.wear.core.ContainerInfo
import androidx.glance.wear.core.RendererVersion
import androidx.glance.wear.core.WearWidgetParams
import androidx.glance.wear.core.WidgetInstanceId
import androidx.glance.wear.parcel.WearWidgetCapture
import androidx.test.core.app.ApplicationProvider.getApplicationContext
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearWidgetDocumentTest {

    @Test
    fun captureRawContent_inInspectionMode_emptyPendingIntents() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 0f,
                verticalPaddingDp = 0f,
                cornerRadiusDp = 0f,
            )
        val document = WearWidgetDocument {
            // This should return CombinedAction() in inspection mode
            RemoteBox(
                modifier =
                    RemoteModifier.clickable(
                        rememberPendingIntentAction { context ->
                            PendingIntent.getActivity(
                                context,
                                0,
                                Intent(),
                                PendingIntent.FLAG_IMMUTABLE,
                            )
                        }
                    )
            )
        }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = true)

        val pendingIntentsBundle = rawContent.extras.getBundle(WearWidgetCapture.PENDING_INTENT_KEY)
        assertThat(pendingIntentsBundle).isNotNull()
        assertThat(pendingIntentsBundle!!.isEmpty).isTrue()
    }

    @Test
    fun captureRawContent_notInInspectionMode_hasPendingIntents() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 0f,
                verticalPaddingDp = 0f,
                cornerRadiusDp = 0f,
            )
        val document = WearWidgetDocument {
            // This should return PendingIntentAction in normal mode
            RemoteBox(
                modifier =
                    RemoteModifier.clickable(
                        rememberPendingIntentAction { context ->
                            PendingIntent.getActivity(
                                context,
                                0,
                                Intent(),
                                PendingIntent.FLAG_IMMUTABLE,
                            )
                        }
                    )
            )
        }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = false)

        val pendingIntentsBundle = rawContent.extras.getBundle(WearWidgetCapture.PENDING_INTENT_KEY)
        assertThat(pendingIntentsBundle).isNotNull()
        assertThat(pendingIntentsBundle!!.isEmpty).isFalse()
    }

    @Test
    fun captureRawContent_withMaxRendererVersion_inflatesWithoutError() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 0f,
                verticalPaddingDp = 0f,
                cornerRadiusDp = 0f,
                rendererVersion = RendererVersion.MAX_RENDERER_VERSION,
            )
        val document = WearWidgetDocument {
            RemoteBox { RemoteText(text = "Hello Wear Widget".rs) }
        }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = true)
        val profile =
            GlanceWearProfiles.createWearWidgetsProfileFromOperations(
                    params.rendererVersion.supportedOperations
                )
                .toCoreProfile()
        val coreDoc =
            CoreDocument().apply {
                val buffer =
                    RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rawContent.rcDocument))
                buffer.setVersion(
                    profile.apiLevel,
                    profile.operationsProfiles,
                    profile.supportedOperations,
                )
                initFromBuffer(buffer)
            }
        assertThat(coreDoc.getProfileMask()).isEqualTo(RcProfiles.PROFILE_WEAR_WIDGETS)
    }

    @Test
    fun captureRawContent_nullBackground_appliesDefaultBackgroundModifier() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 0f,
                verticalPaddingDp = 0f,
                cornerRadiusDp = 0f,
            )
        val document = WearWidgetDocument(background = null) { RemoteText("Content".rs) }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = false)
        val coreDoc =
            CoreDocument().apply {
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rawContent.rcDocument))
                )
            }

        assertThat(coreDoc.displayHierarchy()).contains("BACKGROUND =")
    }

    @Test
    fun captureRawContent_nonNullBackground_rendersBackgroundWithoutDefaultModifier() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 0f,
                verticalPaddingDp = 0f,
                cornerRadiusDp = 0f,
            )
        val document =
            WearWidgetDocument(background = { RemoteText("Bg".rs) }) {
                RemoteText("Content".rs)
            }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = false)
        val coreDoc =
            CoreDocument().apply {
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rawContent.rcDocument))
                )
            }

        val hierarchy = coreDoc.displayHierarchy()
        assertThat(hierarchy).doesNotContain("BACKGROUND =")
        assertThat(hierarchy).contains("\"Bg\"")
        assertThat(hierarchy).contains("\"Content\"")
    }

    @Test
    fun captureRawContent_edgeToEdgeFalse_appliesPadding() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 8f,
                verticalPaddingDp = 12f,
                cornerRadiusDp = 16f,
            )
        val document = WearWidgetDocument(edgeToEdge = false) { RemoteText("Content".rs) }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = false)
        val coreDoc =
            CoreDocument().apply {
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rawContent.rcDocument))
                )
            }

        val density = context.resources.displayMetrics.density
        val hPx = 8f * density
        val vPx = 12f * density
        val hierarchy = coreDoc.displayHierarchy()
        assertThat(hierarchy).contains("PADDING = [$hPx, $vPx, $hPx, $vPx]")
        assertThat(hierarchy.lines().count { it.trimStart().startsWith("BOX ") }).isEqualTo(2)
    }

    @Test
    fun captureRawContent_edgeToEdgeTrue_removesPaddingAndDefaultBackground() = runTest {
        val context = getApplicationContext<Context>()
        val params =
            WearWidgetParams(
                WidgetInstanceId("ns", 1),
                ContainerInfo.CONTAINER_TYPE_SMALL,
                widthDp = 100f,
                heightDp = 100f,
                horizontalPaddingDp = 8f,
                verticalPaddingDp = 12f,
                cornerRadiusDp = 16f,
            )
        val document = WearWidgetDocument(edgeToEdge = true) { RemoteText("Content".rs) }

        val rawContent = document.captureRawContent(context, params, isInspectionMode = false)
        val coreDoc =
            CoreDocument().apply {
                initFromBuffer(
                    RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(rawContent.rcDocument))
                )
            }

        val hierarchy = coreDoc.displayHierarchy()
        assertThat(hierarchy).doesNotContain("PADDING =")
        assertThat(hierarchy).doesNotContain("BACKGROUND =")
        assertThat(hierarchy.lines().count { it.trimStart().startsWith("BOX ") }).isEqualTo(1)
        assertThat(hierarchy).contains("ROUNDED_CLIP_RECT =")
        assertThat(hierarchy).contains("\"Content\"")
    }
}
