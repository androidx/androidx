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

package androidx.xr.glimmer.remote

import android.content.Context
import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.operations.TextData
import androidx.compose.remote.core.operations.layout.Container
import androidx.compose.remote.core.operations.layout.LayoutComponent
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.creation.compose.capture.RemoteCreationDisplayInfo
import androidx.compose.remote.creation.compose.capture.captureSingleRemoteDocument
import androidx.compose.remote.creation.compose.layout.RemoteComposable
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.state.rs
import androidx.compose.remote.creation.compose.state.rsp
import androidx.compose.remote.creation.compose.text.RemoteFontFamily
import androidx.compose.remote.creation.compose.text.RemoteFontStyle
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteFontWeight
import androidx.compose.remote.creation.compose.text.RemoteTextAlign
import androidx.compose.remote.creation.compose.text.RemoteTextDecoration
import androidx.compose.remote.creation.compose.text.RemoteTextOverflow
import androidx.compose.remote.creation.compose.text.RemoteTextStyle
import androidx.compose.remote.serialization.yaml.YAMLSerializer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Config.TARGET_SDK])
@Suppress("RestrictedApiAndroidX")
class RemoteTextTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    // 160 dpi with fontScale 1f makes 1sp == 1px in captured CoreText operations.
    private val displayInfo =
        RemoteCreationDisplayInfo(width = 500, height = 500, densityDpi = 160, fontScale = 1f)

    private val expectedTextStyle =
        RemoteTextStyle(
            color = Color.Blue.rc,
            fontSize = 32.rsp,
            fontWeight = RemoteFontWeight.Bold,
            fontStyle = RemoteFontStyle.Italic,
            fontFamily = RemoteFontFamily.Serif,
            letterSpacing = 3.2f.rsp,
            textAlign = RemoteTextAlign.End,
            lineHeight = 48.rsp,
            textDecoration = RemoteTextDecoration.Underline,
            fontVariationSettings =
                RemoteFontVariation.Settings(
                    RemoteFontVariation.width(110f.rf),
                    RemoteFontVariation.Setting("ROND", 100f.rf),
                ),
        )

    @Test
    fun remoteGlimmerTheme_providesBodySmallAsLocalRemoteTextStyle() = runTest {
        var localTextStyle: RemoteTextStyle? = null
        captureCoreDocument { RemoteGlimmerTheme { localTextStyle = LocalRemoteTextStyle.current } }

        // RemoteTextStyle.equals compares its RC state fields (e.g. RemoteTextUnit) by reference,
        // so check that the theme provides the same instance.
        assertThat(localTextStyle).isSameInstanceAs(RemoteTypographyDefaults.BodySmall)
    }

    @Test
    fun defaultColor_isContentColor() = runTest {
        val text = captureSingleText { RemoteGlimmerTheme { RemoteText("Test".rs) } }

        assertThat(text.op.colorValue).isEqualTo(Color.White.toArgb())
    }

    @Test
    fun styleColor_overridesDefaultContentColor() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme {
                RemoteText("Test".rs, style = RemoteTextStyle(color = Color.Green.rc))
            }
        }

        assertThat(text.op.colorValue).isEqualTo(Color.Green.toArgb())
    }

    @Test
    fun usesLocalRemoteTextStyle() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme {
                CompositionLocalProvider(LocalRemoteTextStyle provides expectedTextStyle) {
                    RemoteText("Test".rs)
                }
            }
        }

        assertThat(text.op.colorValue).isEqualTo(Color.Blue.toArgb())
        assertThat(text.op.fontSize).isEqualTo(32f)
        assertThat(text.op.fontWeightValue).isEqualTo(700f)
        assertThat(text.op.fontStyle).isEqualTo(1)
        assertThat(text.fontFamily).isEqualTo("serif")
        assertThat(text.op.letterSpacing).isWithin(1e-4f).of(3.2f / 32f)
        assertThat(text.op.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_END)
        assertThat(text.op.lineHeightMultiplier).isWithin(1e-4f).of(48f / 32f)
        assertThat(text.op.underline).isTrue()
        assertThat(text.op.strikethrough).isFalse()
        assertThat(text.axes).containsExactly("wdth", 110f, "ROND", 100f)
    }

    @Test
    fun settingCustomTextStyle_overridesLocalRemoteTextStyle() = runTest {
        val customStyle =
            RemoteTextStyle(
                color = Color.Green.rc,
                fontSize = 16.rsp,
                fontWeight = RemoteFontWeight.Normal,
                fontStyle = RemoteFontStyle.Normal,
                fontFamily = RemoteFontFamily.Monospace,
                letterSpacing = 1.6f.rsp,
                textAlign = RemoteTextAlign.Center,
                lineHeight = 24.rsp,
                textDecoration = RemoteTextDecoration.LineThrough,
                fontVariationSettings =
                    RemoteFontVariation.Settings(RemoteFontVariation.weight(400.rf)),
            )

        val text = captureSingleText {
            RemoteGlimmerTheme {
                CompositionLocalProvider(LocalRemoteTextStyle provides expectedTextStyle) {
                    RemoteText("Test".rs, style = customStyle)
                }
            }
        }

        assertThat(text.op.colorValue).isEqualTo(Color.Green.toArgb())
        assertThat(text.op.fontSize).isEqualTo(16f)
        assertThat(text.op.fontWeightValue).isEqualTo(400f)
        assertThat(text.op.fontStyle).isEqualTo(0)
        assertThat(text.fontFamily).isEqualTo("monospace")
        assertThat(text.op.letterSpacing).isWithin(1e-4f).of(1.6f / 16f)
        assertThat(text.op.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_CENTER)
        assertThat(text.op.lineHeightMultiplier).isWithin(1e-4f).of(24f / 16f)
        assertThat(text.op.underline).isFalse()
        assertThat(text.op.strikethrough).isTrue()
        assertThat(text.axes).containsExactly("wght", 400f)
    }

    @Test
    fun settingParametersExplicitly_overridesLocalRemoteTextStyle() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme {
                CompositionLocalProvider(LocalRemoteTextStyle provides expectedTextStyle) {
                    RemoteText(
                        text = "Test".rs,
                        color = Color.Green.rc,
                        fontSize = 16.rsp,
                        fontStyle = RemoteFontStyle.Normal,
                        fontWeight = RemoteFontWeight.Medium,
                        fontFamily = RemoteFontFamily.Named("google:Google Sans Flex"),
                        letterSpacing = 0.8f.rsp,
                        textDecoration = RemoteTextDecoration.LineThrough,
                        textAlign = RemoteTextAlign.Center,
                        lineHeight = 24.rsp,
                        overflow = RemoteTextOverflow.Ellipsis,
                        maxLines = 2,
                        fontVariationSettings =
                            RemoteFontVariation.Settings(RemoteFontVariation.grade(50.rf)),
                    )
                }
            }
        }

        assertThat(text.op.colorValue).isEqualTo(Color.Green.toArgb())
        assertThat(text.op.fontSize).isEqualTo(16f)
        assertThat(text.op.fontStyle).isEqualTo(0)
        assertThat(text.op.fontWeightValue).isEqualTo(500f)
        assertThat(text.fontFamily).isEqualTo("google:Google Sans Flex")
        assertThat(text.op.letterSpacing).isWithin(1e-4f).of(0.8f / 16f)
        assertThat(text.op.underline).isFalse()
        assertThat(text.op.strikethrough).isTrue()
        assertThat(text.op.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_CENTER)
        assertThat(text.op.lineHeightMultiplier).isWithin(1e-4f).of(24f / 16f)
        assertThat(text.op.overflow).isEqualTo(CoreText.OVERFLOW_ELLIPSIS)
        assertThat(text.op.maxLines).isEqualTo(2)
        assertThat(text.axes).containsExactly("GRAD", 50f)
    }

    @Test
    fun settingParametersAndStyle_parametersOverrideStyle() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme {
                RemoteText(
                    text = "Test".rs,
                    color = Color.Green.rc,
                    fontSize = 16.rsp,
                    fontStyle = RemoteFontStyle.Normal,
                    fontWeight = RemoteFontWeight.Light,
                    fontFamily = RemoteFontFamily.SansSerif,
                    letterSpacing = 0.8f.rsp,
                    textDecoration = RemoteTextDecoration.None,
                    textAlign = RemoteTextAlign.Center,
                    lineHeight = 20.rsp,
                    fontVariationSettings =
                        RemoteFontVariation.Settings(RemoteFontVariation.slant((-5f).rf)),
                    style = expectedTextStyle,
                )
            }
        }

        assertThat(text.op.colorValue).isEqualTo(Color.Green.toArgb())
        assertThat(text.op.fontSize).isEqualTo(16f)
        assertThat(text.op.fontStyle).isEqualTo(0)
        assertThat(text.op.fontWeightValue).isEqualTo(300f)
        assertThat(text.fontFamily).isEqualTo("sans-serif")
        assertThat(text.op.letterSpacing).isWithin(1e-4f).of(0.8f / 16f)
        assertThat(text.op.underline).isFalse()
        assertThat(text.op.strikethrough).isFalse()
        assertThat(text.op.textAlignValue).isEqualTo(CoreText.TEXT_ALIGN_CENTER)
        assertThat(text.op.lineHeightMultiplier).isWithin(1e-4f).of(20f / 16f)
        assertThat(text.axes).containsExactly("slnt", -5f)
    }

    @Test
    fun customThemeTypography_isApplied() = runTest {
        val typography =
            RemoteTypography(
                defaultFontFamily = RemoteFontFamily.Named("google:Google Sans Flex"),
                bodySmall = RemoteTypographyDefaults.BodySmall.copy(fontSize = 22.rsp),
            )

        val text = captureSingleText {
            RemoteGlimmerTheme(typography = typography) { RemoteText("Test".rs) }
        }

        assertThat(text.fontFamily).isEqualTo("google:Google Sans Flex")
        assertThat(text.op.fontSize).isEqualTo(22f)
    }

    @Test
    fun nestedTheme_inheritsParentTypography() = runTest {
        val typography =
            RemoteTypography(
                caption = RemoteTypographyDefaults.Caption.copy(fontFamily = RemoteFontFamily.Serif)
            )

        val text = captureSingleText {
            RemoteGlimmerTheme(typography = typography) {
                RemoteGlimmerTheme {
                    RemoteText("Test".rs, style = RemoteGlimmerTheme.typography.caption)
                }
            }
        }

        assertThat(text.fontFamily).isEqualTo("serif")
    }

    @Test
    fun defaultTypography_setsWeightAsFontWeightAndWghtAxis() = runTest {
        val text = captureSingleText { RemoteGlimmerTheme { RemoteText("Test".rs) } }

        assertThat(text.op.fontWeightValue).isEqualTo(520f)
        assertThat(text.axes)
            .containsExactly(
                "GRAD",
                0f,
                "wght",
                520f,
                "slnt",
                0f,
                "wdth",
                100f,
                "opsz",
                9f,
                "ROND",
                100f,
            )
    }

    @Test
    fun explicitFontWeight_keepsWghtAxisFromStyle() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme { RemoteText("Test".rs, fontWeight = RemoteFontWeight.Bold) }
        }

        // The font weight is written, but the `wght` axis of the style, which takes precedence for
        // variable fonts, is kept.
        assertThat(text.op.fontWeightValue).isEqualTo(700f)
        assertThat(text.axes).containsEntry("wght", 520f)
    }

    @Test
    fun explicitFontVariationSettings_replaceAllAxesFromStyle() = runTest {
        val text = captureSingleText {
            RemoteGlimmerTheme {
                RemoteText(
                    "Test".rs,
                    fontVariationSettings =
                        RemoteFontVariation.Settings(RemoteFontVariation.weight(700.rf)),
                )
            }
        }

        assertThat(text.op.fontWeightValue).isEqualTo(520f)
        assertThat(text.axes).containsExactly("wght", 700f)
    }

    private suspend fun captureCoreDocument(
        content: @Composable @RemoteComposable () -> Unit
    ): CoreDocument {
        val captured = captureSingleRemoteDocument(context, displayInfo, content = content)
        return CoreDocument().apply {
            initFromBuffer(
                RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(captured.bytes))
            )
        }
    }

    private suspend fun captureSingleText(
        content: @Composable @RemoteComposable () -> Unit
    ): CapturedText = captureTexts(content).single()

    private suspend fun captureTexts(
        content: @Composable @RemoteComposable () -> Unit
    ): List<CapturedText> {
        val document = captureCoreDocument(content)
        val strings = document.findAllOperations<TextData>().associate { it.mTextId to it.mText }
        return document.findAllOperations<CoreText>().map { CapturedText(it, strings) }
    }

    private class CapturedText(val op: CoreText, strings: Map<Int, String>) {
        val text: String? = strings[op.textId]
        val fontFamily: String? = strings[op.serializedFontFamilyId()]
        val axes: Map<String, Float> = run {
            val names = op.fontAxis ?: IntArray(0)
            val values = op.fontAxisValues ?: FloatArray(0)
            names.indices.associate { index -> strings.getValue(names[index]) to values[index] }
        }
    }

    private inline fun <reified T : Operation> CoreDocument.findAllOperations(): List<T> =
        collectAllOperations().filterIsInstance<T>()

    private fun CoreDocument.collectAllOperations(): List<Operation> {
        val result = mutableListOf<Operation>()
        fun visit(op: Operation) {
            result.add(op)
            if (op is Container) {
                op.list.forEach(::visit)
            }
            if (op is LayoutComponent) {
                op.componentModifiers.list.forEach(::visit)
                op.canvasOperations?.let(::visit)
            }
        }
        operations.forEach(::visit)
        return result
    }
}

/** Reads the font family id from the serialized [CoreText], as [CoreText] has no getter for it. */
@Suppress("RestrictedApiAndroidX")
private fun CoreText.serializedFontFamilyId(): Int {
    val serializer = YAMLSerializer()
    serialize(serializer.serializeMap())
    val map = serializer.toObject() as Map<*, *>
    return (map["fontFamilyId"] as Number).toInt()
}
