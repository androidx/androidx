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

package androidx.wear.compose.remote.material3

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.TypedValue
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.operations.DrawTextOnCircle
import androidx.compose.remote.core.operations.PaintData
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.paint.PaintChangeAdapter
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.modifier.RemoteModifier
import androidx.compose.remote.creation.compose.modifier.fillMaxSize
import androidx.compose.remote.creation.compose.state.RemoteFloat
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontStyle
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import androidx.compose.remote.testing.RemoteCaptureTestRule
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import androidx.wear.compose.foundation.CurvedTextStyle
import androidx.wear.compose.material3.Typography
import androidx.wear.compose.remote.material3.util.TestProfiles
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class RemoteTimeTextUnitTest {
    @get:Rule val captureRule = RemoteCaptureTestRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun defaults_matchArcMediumWithTabularNumerals() {
        val paint = captureTextPaint {
            RemoteTimeText(modifier = RemoteModifier.fillMaxSize(), time = "10:09".rs)
        }

        val expectedSizePx = spToPx(15f)
        assertThat(paint.textSize).isWithin(0.01f).of(expectedSizePx)
        assertThat(paint.fontType).isEqualTo(PaintBundle.FONT_TYPE_DEFAULT)
        assertThat(paint.fontName).isNull()
        assertThat(paint.weight).isEqualTo(599)
        assertThat(paint.italic).isFalse()
        assertThat(paint.axes).containsExactly("wght", 599f, "wdth", 100f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_inheritsArcMediumFromRemoteMaterialTheme() {
        val customTypography =
            Typography(
                arcMedium =
                    CurvedTextStyle(
                        fontFamily =
                            FontFamily(
                                Font(
                                    DeviceFontFamilyName("google-sans-flex"),
                                    weight = FontWeight(599),
                                    variationSettings =
                                        FontVariation.Settings(
                                            FontVariation.weight(599),
                                            FontVariation.width(90f),
                                            FontVariation.Setting("ROND", 100f),
                                        ),
                                )
                            ),
                        fontWeight = FontWeight(599),
                        fontSize = 15.sp,
                    )
            )
        val remoteTypography =
            RemoteTypography(
                typography = customTypography,
                defaultFontFamily = RemoteFontFamily.Named("device:google-sans-flex"),
            )

        val paint = captureTextPaint {
            RemoteMaterialTheme(typography = remoteTypography) {
                RemoteTimeText(modifier = RemoteModifier.fillMaxSize(), time = "10:09".rs)
            }
        }

        assertThat(paint.fontName).isEqualTo("device:google-sans-flex")
        assertThat(paint.weight).isEqualTo(599)
        assertThat(paint.italic).isFalse()
        assertThat(paint.axes).containsExactly("wght", 599f, "wdth", 90f, "ROND", 100f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_honorsStyleFontWeightAndFontStyle() {
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style =
                    RemoteTimeTextDefaults.timeTextStyle.copy(
                        fontFamily = RemoteFontFamily.SansSerif,
                        fontWeight = RemoteFontWeight.Bold,
                        fontStyle = RemoteFontStyle.Italic,
                    ),
            )
        }

        assertThat(paint.fontType).isEqualTo(PaintBundle.FONT_TYPE_SANS_SERIF)
        assertThat(paint.fontName).isNull()
        assertThat(paint.weight).isEqualTo(700)
        assertThat(paint.italic).isTrue()
    }

    @Test
    fun remoteTimeText_emptyStyleFallsBackTo15SpAndNormalWeight() {
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style = RemoteTextStyle(),
            )
        }

        val expectedSizePx = spToPx(15f)
        assertThat(paint.textSize).isWithin(0.01f).of(expectedSizePx)
        assertThat(paint.fontType).isEqualTo(PaintBundle.FONT_TYPE_DEFAULT)
        assertThat(paint.weight).isEqualTo(400)
        assertThat(paint.italic).isFalse()
    }

    @Test
    fun remoteTimeText_appliesTabularNumeralsOverThemeArcMediumUnlessOverridden() {
        val customTypography =
            RemoteTypography(
                arcMedium = RemoteTypographyTokens.ArcMedium.copy(fontFeatureSettings = "pnum")
            )

        val defaultPaint = captureTextPaint {
            RemoteMaterialTheme(typography = customTypography) {
                RemoteTimeText(modifier = RemoteModifier.fillMaxSize(), time = "10:09".rs)
            }
        }
        val overriddenPaint = captureTextPaint {
            RemoteMaterialTheme(typography = customTypography) {
                RemoteTimeText(
                    modifier = RemoteModifier.fillMaxSize(),
                    time = "10:09".rs,
                    fontFeatureSettings = "pnum",
                )
            }
        }

        assertThat(defaultPaint.axes).containsExactly("wght", 599f, "wdth", 100f, "tnum", 1f)
        assertThat(overriddenPaint.axes).containsExactly("wght", 599f, "wdth", 100f, "pnum", 1f)
    }

    @Test
    fun remoteTimeText_withExplicitFontVariationSettings_capturesSuccessfully() {
        val settings =
            RemoteFontVariation.Settings(
                RemoteFontVariation.weight(700.rf),
                RemoteFontVariation.width(110f.rf),
            )
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                fontVariationSettings = settings,
            )
        }

        assertThat(paint.axes).containsExactly("wght", 700f, "wdth", 110f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_withStyleFontVariationSettings_capturesSuccessfully() {
        val settings = RemoteFontVariation.Settings(RemoteFontVariation.weight(600.rf))
        val paint = captureTextPaint {
            val style = RemoteTimeTextDefaults.timeTextStyle.copy(fontVariationSettings = settings)
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style = style,
            )
        }

        assertThat(paint.axes).containsExactly("wght", 600f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_explicitFontVariationSettingsOverridesStyle_capturesSuccessfully() {
        val styleSettings = RemoteFontVariation.Settings(RemoteFontVariation.weight(500.rf))
        val explicitSettings =
            RemoteFontVariation.Settings(
                RemoteFontVariation.weight(800.rf),
                RemoteFontVariation.width(90f.rf),
            )
        val paint = captureTextPaint {
            val style =
                RemoteTimeTextDefaults.timeTextStyle.copy(fontVariationSettings = styleSettings)
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style = style,
                fontVariationSettings = explicitSettings,
            )
        }

        assertThat(paint.axes).containsExactly("wght", 800f, "wdth", 90f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_explicitFontSizeOverridesArcMedium() {
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                fontSize = 18.rsp,
            )
        }

        val expectedSizePx = spToPx(18f)
        assertThat(paint.textSize).isWithin(0.01f).of(expectedSizePx)
    }

    @Test
    fun remoteTimeText_dynamicFontWeight_forwardsWeightAxisToPaint() {
        val dynamicWeight = RemoteFloat.createNamedRemoteFloat("timeTextWeight", 650f)
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style =
                    RemoteTextStyle(
                        fontWeight = RemoteFontWeight(dynamicWeight),
                        fontVariationSettings =
                            RemoteFontVariation.Settings(RemoteFontVariation.width(110f.rf)),
                        fontFeatureSettings = RemoteTimeTextDefaults.FontFeatureSettings,
                    ),
            )
        }

        assertThat(paint.weight).isEqualTo(400)
        assertThat(paint.axes).containsExactly("wdth", 110f, "wght", 650f, "tnum", 1f)
    }

    @Test
    fun remoteTimeText_dynamicFontWeightWithoutVariationSettings_forwardsWeightAxisToPaint() {
        val dynamicWeight = RemoteFloat.createNamedRemoteFloat("timeTextWeightOnly", 720f)
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style = RemoteTextStyle(fontWeight = RemoteFontWeight(dynamicWeight)),
            )
        }

        assertThat(paint.weight).isEqualTo(400)
        assertThat(paint.axes).containsExactly("wght", 720f)
    }

    @Test
    fun remoteTimeText_dynamicFontWeight_preservesExplicitWeightAxis() {
        val dynamicWeight = RemoteFloat.createNamedRemoteFloat("timeTextWeightOverride", 650f)
        val paint = captureTextPaint {
            RemoteTimeText(
                modifier = RemoteModifier.fillMaxSize(),
                time = "10:09".rs,
                style =
                    RemoteTimeTextDefaults.timeTextStyle.copy(
                        fontWeight = RemoteFontWeight(dynamicWeight)
                    ),
            )
        }

        assertThat(paint.axes).containsExactly("wght", 599f, "wdth", 100f, "tnum", 1f)
    }

    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)

    private fun captureTextPaint(
        content: @Composable @RemoteComposable () -> Unit
    ): CapturedTextPaint {
        val document = runBlocking {
            captureRule.captureDocument(
                context = context,
                profile = TestProfiles.androidNativeProfile,
                content = content,
            )
        }
        val remoteContext =
            AndroidRemoteContext().apply {
                useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
            }
        document.initializeContext(remoteContext)

        val operations = document.operations.flatten()
        assertThat(operations.any { it is DrawTextOnCircle }).isTrue()

        val textCircleIndex = operations.indexOfFirst { it is DrawTextOnCircle }
        val paintContext = checkNotNull(remoteContext.paintContext) { "PaintContext is null" }

        val changes = TextPaintCapturingChanges()
        for (paintData in operations.subList(0, textCircleIndex).filterIsInstance<PaintData>()) {
            paintData.mPaintData.updateVariables(remoteContext)
            paintData.mPaintData.applyPaintChange(paintContext, changes)
        }

        val tags = changes.tags
        val values = changes.values
        val axes =
            if (tags != null && values != null) {
                tags.indices.associate { tags[it] to values[it] }
            } else {
                emptyMap()
            }
        return CapturedTextPaint(
            textSize = changes.capturedTextSize,
            fontType = changes.fontType,
            fontName = changes.fontName,
            weight = changes.weight,
            italic = changes.italic,
            axes = axes,
        )
    }

    private fun List<Operation>.flatten(): List<Operation> = flatMap { operation ->
        if (operation is Container) listOf(operation) + operation.list.flatten()
        else listOf(operation)
    }

    private data class CapturedTextPaint(
        val textSize: Float,
        val fontType: Int?,
        val fontName: String?,
        val weight: Int,
        val italic: Boolean,
        val axes: Map<String, Float>,
    )

    private class TextPaintCapturingChanges : PaintChangeAdapter() {
        var capturedTextSize: Float = Float.NaN
        var fontType: Int? = null
        var fontName: String? = null
        var weight: Int = 400
        var italic: Boolean = false
        var tags: Array<out String>? = null
        var values: FloatArray? = null

        override fun setTextSize(size: Float) {
            this.capturedTextSize = size
        }

        override fun setTypeFace(fontType: Int, weight: Int, italic: Boolean) {
            this.fontType = fontType
            this.fontName = null
            this.weight = weight
            this.italic = italic
        }

        override fun setTypeFace(fontType: String, weight: Int, italic: Boolean) {
            this.fontType = null
            this.fontName = fontType
            this.weight = weight
            this.italic = italic
        }

        override fun setFontVariationAxes(tags: Array<out String>, values: FloatArray) {
            this.tags = tags
            this.values = values
        }
    }
}
