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

package androidx.compose.remote.creation.compose.layout

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.state.RemoteTextUnit
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.player.core.RemoteDocument
import androidx.compose.remote.player.view.RemoteComposePlayer
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@SdkSuppress(minSdkVersion = 29)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK], qualifiers = "xhdpi")
class RemoteTextLineHeightTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val creationDisplayInfo = RemoteCreationDisplayInfo(1000, 1000, DENSITY_DPI)

    @Test
    fun lineHeight_isDistanceBetweenBaselines() {
        assertThat(linePitchPx(fontSize = 16.rsp, lineHeight = 18.rsp)).isEqualTo(36f)
    }

    @Test
    fun lineHeight_equalToFontSize_isDistanceBetweenBaselines() {
        assertThat(linePitchPx(fontSize = 16.rsp, lineHeight = 16.rsp)).isEqualTo(32f)
    }

    @Test
    fun lineHeight_largeText_matchesPlayerRounding() {
        assertThat(linePitchPx(fontSize = 24.rsp, lineHeight = 32.rsp)).isEqualTo(64f)
    }

    @Test
    fun singleLine_keepsNaturalFontHeight() {
        assertThat(singleLineHeightPx(fontSize = 16.rsp, lineHeight = 24.rsp))
            .isEqualTo(singleLineHeightPx(fontSize = 16.rsp, lineHeight = null))
    }

    @Test
    fun noLineHeight_keepsNaturalLinePitch() {
        assertThat(linePitchPx(fontSize = 16.rsp))
            .isEqualTo(singleLineHeightPx(fontSize = 16.rsp, lineHeight = null))
    }

    @Test
    fun alternateFontFamily_preservesTargetLineHeight() {
        assertThat(
                linePitchPx(
                    fontSize = 16.rsp,
                    lineHeight = 18.rsp,
                    fontFamily = RemoteFontFamily.Serif,
                )
            )
            .isEqualTo(36f)
    }

    /**
     * Plays two texts with the given style, one with 2 lines and one with 3, and returns the
     * difference in their heights.
     */
    private fun linePitchPx(
        fontSize: RemoteTextUnit,
        lineHeight: RemoteTextUnit? = null,
        fontFamily: RemoteFontFamily? = null,
    ): Float =
        measureLinePitch(
            createPlayer(
                texts = arrayOf("A\nB", "A\nB\nC"),
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontFamily = fontFamily,
            )
        )

    private fun singleLineHeightPx(fontSize: RemoteTextUnit, lineHeight: RemoteTextUnit?): Float =
        measureHeights(
                createPlayer(
                    texts = arrayOf("A"),
                    fontSize = fontSize,
                    lineHeight = lineHeight,
                )
            )
            .single()

    private fun createPlayer(
        texts: Array<String>,
        fontSize: RemoteTextUnit,
        lineHeight: RemoteTextUnit? = null,
        fontFamily: RemoteFontFamily? = null,
    ): RemoteComposePlayer {
        val documentBytes = runBlocking {
            captureSingleRemoteDocument(
                    context = context,
                    creationDisplayInfo = creationDisplayInfo,
                    content = {
                        val style =
                            RemoteTextStyle.Default.copy(
                                fontSize = fontSize,
                                lineHeight = lineHeight,
                            )
                        RemoteColumn {
                            for (text in texts) {
                                RemoteText(
                                    text = text.rs,
                                    fontFamily = fontFamily,
                                    style = style,
                                )
                            }
                        }
                    },
                )
                .bytes
        }

        val player = RemoteComposePlayer(context)
        player.setDocument(RemoteDocument(documentBytes))
        return player
    }

    private fun measureLinePitch(player: RemoteComposePlayer): Float {
        val (twoLines, threeLines) = measureHeights(player)
        return threeLines - twoLines
    }

    private fun measureHeights(player: RemoteComposePlayer): List<Float> {
        val root = player.document.document.rootLayoutComponent!!
        val column = root.list.first { it is LayoutComponent } as LayoutComponent
        val texts = column.childrenComponents.map { it as CoreText }

        val width = creationDisplayInfo.width
        val height = creationDisplayInfo.height
        val canvas =
            android.graphics.Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
        val widthSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        player.measure(widthSpec, heightSpec)
        player.layout(0, 0, width, height)
        player.draw(canvas)

        return texts.map { it.height }
    }

    private companion object {
        const val DENSITY_DPI = 320
    }
}
