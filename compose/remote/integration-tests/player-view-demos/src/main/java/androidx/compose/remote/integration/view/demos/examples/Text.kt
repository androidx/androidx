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

package androidx.compose.remote.integration.view.demos.examples

import android.graphics.Color
import androidx.compose.remote.core.RcProfiles
import androidx.compose.remote.core.operations.Header
import androidx.compose.remote.core.operations.layout.managers.BoxLayout
import androidx.compose.remote.core.operations.layout.managers.ColumnLayout
import androidx.compose.remote.core.operations.layout.managers.CoreText
import androidx.compose.remote.core.operations.layout.managers.RowLayout
import androidx.compose.remote.core.operations.layout.managers.TextStyle
import androidx.compose.remote.creation.RemoteComposeContext
import androidx.compose.remote.creation.RemoteComposeContextAndroid
import androidx.compose.remote.creation.RemoteComposeWriter.hTag
import androidx.compose.remote.creation.modifiers.RecordingModifier
import androidx.compose.remote.creation.platform.AndroidxRcPlatformServices
import androidx.compose.remote.creation.sin
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo8(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        AndroidxRcPlatformServices(),
        7,
        hTag(Header.DOC_WIDTH, 600),
        hTag(Header.DOC_HEIGHT, 600),
        hTag(Header.FEATURE_PAINT_MEASURE, 0),
        hTag(Header.DOC_CONTENT_DESCRIPTION, "Demo"),
        hTag(Header.DOC_PROFILES, RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL),
    ) {
        root {
            row(
                Modifier.background(Color.GREEN).padding(8).fillMaxWidth(),
                vertical = RowLayout.CENTER,
            ) {
                column(Modifier.horizontalWeight(1f).background(Color.YELLOW)) {
                    advancedText(
                        "New Arsenal Game",
                        maxLines = 1,
                        overflow = CoreText.OVERFLOW_ELLIPSIS,
                    )
                    advancedText(
                        "Arsenal vs Bayern Munich",
                        fontSize = 64f,
                        maxLines = 3,
                        overflow = CoreText.OVERFLOW_ELLIPSIS,
                    )
                    advancedText(
                        "UEFA Champions League Group Stage",
                        maxLines = 2,
                        overflow = CoreText.OVERFLOW_ELLIPSIS,
                    )
                    advancedText(
                        "Wednesday 26th November",
                        maxLines = 1,
                        overflow = CoreText.OVERFLOW_ELLIPSIS,
                    )
                }
                column(
                    Modifier.size(130).background(Color.CYAN).padding(8),
                    ColumnLayout.CENTER,
                    ColumnLayout.CENTER,
                ) {
                    box(
                        Modifier.size(100).background(Color.YELLOW),
                        BoxLayout.CENTER,
                        BoxLayout.CENTER,
                    ) {
                        advancedText("IMG")
                    }
                }
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo7(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.background(Color.YELLOW).fillMaxSize()) {
                val content = "The quick brown Fox "
                val tween = (sin(ContinuousSec() % 3600f) + 1f) * 500f
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontWeight = tween.toFloat(),
                )
                text(
                    content + ": default",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "default",
                )
                text(
                    content + ": sans-serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "sans-serif",
                )
                text(
                    content + ": serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "serif",
                )
                text(
                    content + ": monospace",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "monospace",
                )
                text(
                    content + ": default",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "default",
                    fontStyle = 1,
                )
                text(
                    content + ": sans-serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "sans-serif",
                    fontStyle = 1,
                )
                text(
                    content + ": serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "serif",
                    fontStyle = 1,
                )
                text(
                    content + ": monospace",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "monospace",
                    fontStyle = 1,
                )
                text(
                    content + ": default",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "default",
                    underline = true,
                )
                text(
                    content + ": default",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "default",
                    strikethrough = true,
                )
                text(
                    content + ": default",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "default",
                    fontWeight = 800f,
                    fontStyle = 1,
                )
                text(
                    content + ": sans-serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "sans-serif",
                    fontWeight = 800f,
                    fontStyle = 1,
                )
                text(
                    content + ": serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "serif",
                    fontWeight = 800f,
                    fontStyle = 1,
                )
                text(
                    content + ": monospace",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "monospace",
                    fontWeight = 800f,
                    fontStyle = 1,
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo9(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.background(Color.YELLOW).fillMaxSize()) {
                val content = "The quick brown Fox "
                text(
                    content + ": serif",
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = "serif",
                    fontSize = 30f,
                    color = Color.BLUE,
                )
                val textStyle1 =
                    addTextStyle(fontFamily = "serif", fontSize = 30f, color = Color.BLUE)
                val textStyle2 =
                    addTextStyle(fontFamily = "serif", fontSize = 60f, color = Color.RED)
                val textStyle3 = addTextStyle(parentId = textStyle2, fontStyle = 1)
                text(
                    content + " (1) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle1,
                )
                text(
                    content + " (2) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle2,
                )
                text(
                    content + " (1) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle1,
                )
                text(
                    content + " (1+color) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle1,
                    color = Color.GREEN,
                )
                text(
                    content + " (1+size) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle1,
                    fontSize = 60f,
                )
                text(
                    content + " (3->1) ",
                    RecordingModifier().background(Color.LTGRAY),
                    textStyleId = textStyle3,
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo6(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.background(Color.YELLOW).fillMaxSize()) {
                val content = "The quick brown Fox"
                val tween = (sin(ContinuousSec() % 3600f) + 1f) * 100f + 16f
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontSize = tween.toFloat(),
                    fontAxis = listOf("wght" to 1000f),
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo5(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        val tween = (sin(ContinuousSec()) + 1f / 2f).toFloat()
        root {
            column(Modifier.background(Color.YELLOW).fillMaxSize()) {
                val fontName = "DancingScript-Regular"
                val content2 = "The quick brown fox jumps over the lazy dog"
                val c1 = 0xFFFF0000.toInt()
                val c2 = 0xFF0000FF.toInt()
                val color = addColorExpression(c1, c2, tween)
                text(
                    content2,
                    RecordingModifier().background(Color.LTGRAY).fillMaxWidth(),
                    fontFamily = fontName,
                    colorId = color.toInt(),
                    fontSize = 80f,
                    overflow = CoreText.OVERFLOW_ELLIPSIS,
                    maxLines = 1,
                )
                text(
                    content2,
                    RecordingModifier().background(Color.LTGRAY).fillMaxWidth(),
                    fontFamily = fontName,
                    fontSize = 80f,
                    overflow = CoreText.OVERFLOW_MIDDLE_ELLIPSIS,
                    maxLines = 1,
                )
                text(
                    content2,
                    RecordingModifier().background(Color.LTGRAY).fillMaxWidth(),
                    fontFamily = fontName,
                    fontSize = 80f,
                    overflow = CoreText.OVERFLOW_START_ELLIPSIS,
                    maxLines = 1,
                )
                val textId = createTextFromFloat(tween, 3, 3, 0)
                text(
                    textId,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName,
                    fontSize = 0f,
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo4(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.background(Color.YELLOW).fillMaxSize()) {
                val content = "The quick brown Fox"
                val fontName2 = "RobotoFlex-Regular"
                val fontName = "DancingScript-Regular"
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName2,
                    fontSize = 80f,
                )
                text(content, RecordingModifier().background(Color.LTGRAY), fontSize = 80f)
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName,
                    fontSize = 80f,
                    fontAxis = listOf("wght" to 10f),
                )
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName,
                    fontSize = 80f,
                    fontAxis = listOf("wght" to 600f),
                )
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName2,
                    fontSize = 80f,
                )
                text(
                    content,
                    RecordingModifier().background(Color.LTGRAY),
                    fontFamily = fontName,
                    fontSize = 80f,
                    fontAxis = listOf("wght" to 1000f),
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo3(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column {
                row {
                    val content =
                        "Lorem ipsum dolor sit amet, consectetur" +
                            " adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna" +
                            " aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris" +
                            " nisi ut aliquip ex ea commodo consequat."
                    column(Modifier.fillMaxSize().background(Color.YELLOW).horizontalWeight(1f)) {
                        text(content, autosize = false)
                    }
                    column(Modifier.fillMaxSize().background(Color.CYAN).horizontalWeight(1f)) {
                        text(
                            content,
                            underline = true,
                            letterSpacing = 0.1f,
                            lineHeightMultiplier = 1.2f,
                            autosize = true,
                        )
                    }
                }
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo3b(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.padding(8)) {
                val content =
                    "Lorem ipsum dolor sit amet, consectetur" +
                        " adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna" +
                        " aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris" +
                        " nisi ut aliquip ex ea commodo consequat."
                row(Modifier.background(Color.BLACK).padding(8)) {
                    text("Left Alignment", Modifier.horizontalWeight(1f), color = Color.WHITE)
                    text("Basic Justification", Modifier.horizontalWeight(1f), color = Color.WHITE)
                }
                row(Modifier.padding(8)) {
                    column(Modifier.background(Color.YELLOW).horizontalWeight(1f)) { text(content) }
                    box(Modifier.size(16))
                    column(Modifier.background(Color.CYAN).horizontalWeight(1f)) {
                        text(content, textAlign = CoreText.TEXT_ALIGN_JUSTIFY)
                    }
                }
                row(Modifier.background(Color.BLACK).padding(8)) {
                    text("Center Alignment", Modifier.horizontalWeight(1f), color = Color.WHITE)
                    text(
                        "Line Break & Justification",
                        Modifier.horizontalWeight(1f),
                        color = Color.WHITE,
                    )
                }
                row(Modifier.padding(8)) {
                    column(Modifier.background(Color.YELLOW).horizontalWeight(1f)) {
                        text(content, textAlign = CoreText.TEXT_ALIGN_CENTER)
                    }
                    box(Modifier.size(16))
                    column(Modifier.background(Color.CYAN).horizontalWeight(1f)) {
                        text(
                            content,
                            textAlign = CoreText.TEXT_ALIGN_JUSTIFY,
                            lineBreakStrategy = CoreText.BREAK_STRATEGY_HIGH_QUALITY,
                            justificationMode = CoreText.JUSTIFICATION_MODE_INTER_CHARACTER,
                        )
                    }
                }
                row(Modifier.background(Color.BLACK).padding(8)) {
                    text("Right Alignment", Modifier.horizontalWeight(1f), color = Color.WHITE)
                    text(
                        "Line Break & Hyphenation",
                        Modifier.horizontalWeight(1f),
                        color = Color.WHITE,
                    )
                }
                row(Modifier.padding(8)) {
                    column(Modifier.background(Color.YELLOW).horizontalWeight(1f)) {
                        text(content, textAlign = CoreText.TEXT_ALIGN_RIGHT)
                    }
                    box(Modifier.size(16))
                    column(Modifier.background(Color.CYAN).horizontalWeight(1f)) {
                        text(
                            content,
                            textAlign = CoreText.TEXT_ALIGN_JUSTIFY,
                            hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_FULL,
                            lineBreakStrategy = CoreText.BREAK_STRATEGY_HIGH_QUALITY,
                            justificationMode = CoreText.JUSTIFICATION_MODE_INTER_CHARACTER,
                        )
                    }
                }
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo3c(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column {
                row {
                    val content =
                        "Lorem ipsum dolor sit amet, consectetur" +
                            " adipiscing elit, sed do eiusmod tempor incididunt ut labore et dolore magna" +
                            " aliqua. Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris" +
                            " nisi ut aliquip ex ea commodo consequat."
                    column(Modifier.fillMaxSize().background(Color.CYAN).horizontalWeight(1f)) {
                        text(content, maxLines = 5, overflow = CoreText.OVERFLOW_ELLIPSIS)
                    }
                }
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo2(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.fillMaxSize().background(Color.YELLOW)) {
                text("Title with fixed size")
                text(
                    "Resizable Hello World!",
                    modifier = Modifier.verticalWeight(1f).fillMaxWidth().background(Color.GREEN),
                    autosize = true,
                    hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_NONE,
                )
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo2b(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            column(Modifier.fillMaxSize().background(Color.YELLOW)) {
                text("Joke of the day")
                text(
                    "Why don't scientists trust atoms? Because they make up everything!",
                    modifier = Modifier.verticalWeight(1f).fillMaxWidth().background(Color.GREEN),
                    autosize = true,
                    minFontSize = 48f,
                    maxFontSize = 200f,
                    overflow = CoreText.OVERFLOW_ELLIPSIS,
                    hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_NONE,
                )
                text("This is a joke")
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextDemo(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        600,
        600,
        "Demo",
        7,
        RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL,
        AndroidxRcPlatformServices(),
    ) {
        root {
            box(Modifier.fillMaxSize().background(Color.YELLOW)) {
                row(
                    Modifier.fillMaxSize(),
                    horizontal = RowLayout.SPACE_EVENLY,
                    vertical = RowLayout.TOP,
                ) {
                    text("Hello", modifier = Modifier.alignByBaseline())
                    text("World", modifier = Modifier.alignByBaseline(), fontSize = 100f)
                    text("the", modifier = Modifier.alignByBaseline(), fontSize = 12f)
                    text("quick", modifier = Modifier.alignByBaseline(), fontSize = 64f)
                    text("brown", modifier = Modifier.alignByBaseline(), fontSize = 72f)
                    text("fox", modifier = Modifier.alignByBaseline())
                }
                row(
                    Modifier.fillMaxSize(),
                    horizontal = RowLayout.SPACE_EVENLY,
                    vertical = RowLayout.CENTER,
                ) {
                    text("Hello", modifier = Modifier.alignByBaseline())
                    text("World", modifier = Modifier.alignByBaseline(), fontSize = 100f)
                    text("the", modifier = Modifier.alignByBaseline(), fontSize = 12f)
                    text("quick", modifier = Modifier.alignByBaseline(), fontSize = 64f)
                    text("brown", modifier = Modifier.alignByBaseline(), fontSize = 72f)
                    text("fox", modifier = Modifier.alignByBaseline())
                }
                row(
                    Modifier.fillMaxSize(),
                    horizontal = RowLayout.SPACE_EVENLY,
                    vertical = RowLayout.BOTTOM,
                ) {
                    text("Hello", modifier = Modifier.alignByBaseline())
                    text("World", modifier = Modifier.alignByBaseline(), fontSize = 100f)
                    text("the", modifier = Modifier.alignByBaseline(), fontSize = 12f)
                    text("quick", modifier = Modifier.alignByBaseline(), fontSize = 64f)
                    text("brown", modifier = Modifier.alignByBaseline(), fontSize = 72f)
                    text("fox", modifier = Modifier.alignByBaseline())
                }
            }
        }
    }
}

@Suppress("RestrictedApiAndroidX")
fun RcTextAlignmentDemo(): RemoteComposeContext {
    return RemoteComposeContextAndroid(
        AndroidxRcPlatformServices(),
        7,
        hTag(Header.DOC_WIDTH, 600),
        hTag(Header.DOC_HEIGHT, 1150),
        hTag(Header.FEATURE_PAINT_MEASURE, 0),
        hTag(Header.DOC_CONTENT_DESCRIPTION, "Text Alignment Demo"),
        hTag(Header.DOC_PROFILES, RcProfiles.PROFILE_ANDROIDX or RcProfiles.PROFILE_EXPERIMENTAL),
    ) {
        root {
            column(Modifier.fillMaxSize().background(0xFFF0F2F5.toInt()).padding(16)) {
                // Section 1: Fixed Size Single-Line Text
                row(Modifier.fillMaxWidth().background(0xFF1E293B.toInt()).padding(8)) {
                    text(
                        "1. Fixed Size Text (Single Line)",
                        Modifier.fillMaxWidth(),
                        color = Color.WHITE,
                        fontWeight = 700f,
                        fontSize = 16f,
                    )
                }
                box(Modifier.height(6))
                column(Modifier.fillMaxWidth().background(Color.WHITE).padding(10)) {
                    text(
                        "Left Aligned",
                        Modifier.fillMaxWidth().background(0xFFE2E8F0.toInt()).padding(4),
                        fontSize = 16f,
                        textAlign = CoreText.TEXT_ALIGN_LEFT,
                    )
                    box(Modifier.height(6))
                    text(
                        "Center Aligned",
                        Modifier.fillMaxWidth().background(0xFFFEF3C7.toInt()).padding(4),
                        fontSize = 16f,
                        textAlign = CoreText.TEXT_ALIGN_CENTER,
                    )
                    box(Modifier.height(6))
                    text(
                        "Right Aligned",
                        Modifier.fillMaxWidth().background(0xFFD1FAE5.toInt()).padding(4),
                        fontSize = 16f,
                        textAlign = CoreText.TEXT_ALIGN_RIGHT,
                    )
                }

                box(Modifier.height(14))

                // Section 2: Autosize Single-Line Text
                row(Modifier.fillMaxWidth().background(0xFF1E293B.toInt()).padding(8)) {
                    text(
                        "2. Autosize Text (Single Line)",
                        Modifier.fillMaxWidth(),
                        color = Color.WHITE,
                        fontWeight = 700f,
                        fontSize = 16f,
                    )
                }
                box(Modifier.height(6))
                column(Modifier.fillMaxWidth().background(Color.WHITE).padding(10)) {
                    box(Modifier.fillMaxWidth().height(64).background(0xFFE2E8F0.toInt())) {
                        text(
                            "Autosize Left",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 14f,
                            maxFontSize = 48f,
                            textAlign = CoreText.TEXT_ALIGN_LEFT,
                            hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_NONE,
                        )
                    }
                    box(Modifier.height(6))
                    box(Modifier.fillMaxWidth().height(64).background(0xFFFEF3C7.toInt())) {
                        text(
                            "Autosize Center",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 14f,
                            maxFontSize = 48f,
                            textAlign = CoreText.TEXT_ALIGN_CENTER,
                            hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_NONE,
                        )
                    }
                    box(Modifier.height(6))
                    box(Modifier.fillMaxWidth().height(64).background(0xFFD1FAE5.toInt())) {
                        text(
                            "Autosize Right",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 14f,
                            maxFontSize = 48f,
                            textAlign = CoreText.TEXT_ALIGN_RIGHT,
                            hyphenationFrequency = CoreText.HYPHENATION_FREQUENCY_NONE,
                        )
                    }
                }

                box(Modifier.height(14))

                // Section 3: Fixed Size Multi-Line Text
                row(Modifier.fillMaxWidth().background(0xFF1E293B.toInt()).padding(8)) {
                    text(
                        "3. Fixed Size Text (Multi-Line)",
                        Modifier.fillMaxWidth(),
                        color = Color.WHITE,
                        fontWeight = 700f,
                        fontSize = 16f,
                    )
                }
                box(Modifier.height(6))
                row(Modifier.fillMaxWidth()) {
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(105)
                            .background(0xFFE2E8F0.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Multiline Left",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "The quick brown fox\njumps over\nthe lazy dog.",
                            Modifier.fillMaxSize().padding(2),
                            fontSize = 13f,
                            textAlign = CoreText.TEXT_ALIGN_LEFT,
                        )
                    }
                    box(Modifier.size(6))
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(105)
                            .background(0xFFFEF3C7.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Multiline Center",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "The quick brown fox\njumps over\nthe lazy dog.",
                            Modifier.fillMaxSize().padding(2),
                            fontSize = 13f,
                            textAlign = CoreText.TEXT_ALIGN_CENTER,
                        )
                    }
                    box(Modifier.size(6))
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(105)
                            .background(0xFFD1FAE5.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Multiline Right",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "The quick brown fox\njumps over\nthe lazy dog.",
                            Modifier.fillMaxSize().padding(2),
                            fontSize = 13f,
                            textAlign = CoreText.TEXT_ALIGN_RIGHT,
                        )
                    }
                }

                box(Modifier.height(14))

                // Section 4: Autosize Multi-Line Text
                row(Modifier.fillMaxWidth().background(0xFF1E293B.toInt()).padding(8)) {
                    text(
                        "4. Autosize Text (Multi-Line)",
                        Modifier.fillMaxWidth(),
                        color = Color.WHITE,
                        fontWeight = 700f,
                        fontSize = 16f,
                    )
                }
                box(Modifier.height(6))
                row(Modifier.fillMaxWidth()) {
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(115)
                            .background(0xFFE2E8F0.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Autosize Multi Left",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "Autosized Left\nMulti Line\nParagraph",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 10f,
                            maxFontSize = 22f,
                            maxLines = 3,
                            textAlign = CoreText.TEXT_ALIGN_LEFT,
                        )
                    }
                    box(Modifier.size(6))
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(115)
                            .background(0xFFFEF3C7.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Autosize Multi Center",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "Autosized Center\nMulti Line\nParagraph",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 10f,
                            maxFontSize = 22f,
                            maxLines = 3,
                            textAlign = CoreText.TEXT_ALIGN_CENTER,
                        )
                    }
                    box(Modifier.size(6))
                    column(
                        Modifier.horizontalWeight(1f)
                            .height(115)
                            .background(0xFFD1FAE5.toInt())
                            .padding(6)
                    ) {
                        text(
                            "Autosize Multi Right",
                            fontSize = 11f,
                            color = Color.DKGRAY,
                            fontWeight = 700f,
                        )
                        text(
                            "Autosized Right\nMulti Line\nParagraph",
                            Modifier.fillMaxSize().padding(2),
                            autosize = true,
                            minFontSize = 10f,
                            maxFontSize = 22f,
                            maxLines = 3,
                            textAlign = CoreText.TEXT_ALIGN_RIGHT,
                        )
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun RcTextAlignmentDemoPreview() = RemoteDocumentPreview(RcTextAlignmentDemo())

@Preview @Composable private fun RcCardAutosizePreview() = RemoteDocumentPreview(RcTextDemo2b())

@Preview @Composable private fun RcTextDemoPreview() = RemoteDocumentPreview(RcTextDemo())

@Preview @Composable private fun RcTextDemo2Preview() = RemoteDocumentPreview(RcTextDemo2())

@Preview @Composable private fun RcTextDemo3Preview() = RemoteDocumentPreview(RcTextDemo3())

@Preview(group = "alignment")
@Composable
private fun RcTextDemo3bPreview() = RemoteDocumentPreview(RcTextDemo3b())

@Preview @Composable private fun RcTextDemo4Preview() = RemoteDocumentPreview(RcTextDemo4())

@Preview @Composable private fun RcTextDemo5Preview() = RemoteDocumentPreview(RcTextDemo5())

@Preview @Composable private fun RcTextDemo6Preview() = RemoteDocumentPreview(RcTextDemo6())

@Preview @Composable private fun RcTextDemo7Preview() = RemoteDocumentPreview(RcTextDemo7())

@Preview @Composable private fun RcTextDemo8Preview() = RemoteDocumentPreview(RcTextDemo8())

@Preview @Composable private fun RcTextDemo9Preview() = RemoteDocumentPreview(RcTextDemo9())

@Suppress("RestrictedApiAndroidX")
private fun RemoteComposeContext.advancedText(
    text: String,
    fontSize: Float = TextStyle.DEFAULT_FONT_SIZE,
    maxLines: Int = Integer.MAX_VALUE,
    overflow: Int = 1,
) {
    mRemoteWriter.startTextComponent(
        RecordingModifier(),
        mRemoteWriter.addText(text),
        -1, // textStyleId
        0xFF000000.toInt(),
        -1, // colorId
        fontSize,
        -1f,
        -1f,
        0,
        400f,
        null,
        5, // textAlign (start)
        overflow,
        maxLines,
        0f,
        Float.NaN,
        Float.NaN,
        0,
        0,
        0,
        false,
        false,
        null,
        null,
        false,
        0,
    )
    mRemoteWriter.endTextComponent()
}
