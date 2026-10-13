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

package androidx.compose.ui.graphics

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalProvidableLocaleList
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.addText
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@MediumTest
@RunWith(AndroidJUnit4::class)
class TextureAtlasHelperTest {

    @get:Rule val rule = createComposeRule()

    @Test
    fun rememberTextureAtlas_rendersSprites() {
        lateinit var atlas: TextureAtlas

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                atlas = rememberTextureAtlas {
                    addSprite(size = DpSize(64.dp, 64.dp)) { drawRect(Color.Red) }
                    addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(Color.Green) }
                }
            }
        }

        rule.runOnIdle {
            assertEquals(2, atlas.spriteCount)
            val pixelMap = atlas.image.toPixelMap()
            val firstOffset = atlas.getSpriteOffset(0)
            val secondOffset = atlas.getSpriteOffset(1)
            assertEquals(Color.Red, pixelMap[firstOffset.x + 32, firstOffset.y + 32])
            assertEquals(Color.Green, pixelMap[secondOffset.x + 16, secondOffset.y + 16])
        }
    }

    @Test
    fun recomposition_withoutKeyChange_retainsSameAtlas() {
        lateinit var atlas: TextureAtlas
        var spriteColor by mutableStateOf(Color.Red)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                val color = spriteColor
                atlas = rememberTextureAtlas {
                    addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(color) }
                }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }

        spriteColor = Color.Green
        rule.runOnIdle { assertSame(initialAtlas, atlas) }
    }

    @Test
    fun keyChange_rebuildsAtlas() {
        lateinit var atlas: TextureAtlas
        var spriteColor by mutableStateOf(Color.Red)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                atlas =
                    rememberTextureAtlas(spriteColor) {
                        addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(spriteColor) }
                    }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }
        assertEquals(Color.Red, initialAtlas.image.toPixelMap()[16, 16])

        spriteColor = Color.Green
        rule.runOnIdle {
            assertNotSame(initialAtlas, atlas)
            assertEquals(Color.Green, atlas.image.toPixelMap()[16, 16])
        }
    }

    @Test
    fun multipleKeys_keyChange_rebuildsAtlas() {
        lateinit var atlas: TextureAtlas
        var firstColor by mutableStateOf(Color.Red)
        var secondColor by mutableStateOf(Color.Blue)

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                atlas =
                    rememberTextureAtlas(firstColor, secondColor) {
                        addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(firstColor) }
                        addSprite(size = DpSize(32.dp, 32.dp)) { drawRect(secondColor) }
                    }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }
        val initialSecondOffset = initialAtlas.getSpriteOffset(1)
        assertEquals(
            Color.Blue,
            initialAtlas.image.toPixelMap()[initialSecondOffset.x + 16, initialSecondOffset.y + 16],
        )

        secondColor = Color.Green
        rule.runOnIdle {
            assertNotSame(initialAtlas, atlas)
            val updatedSecondOffset = atlas.getSpriteOffset(1)
            assertEquals(
                Color.Green,
                atlas.image.toPixelMap()[updatedSecondOffset.x + 16, updatedSecondOffset.y + 16],
            )
        }
    }

    @Test
    fun densityChange_rebuildsWithScaledDimensions() {
        lateinit var atlas: TextureAtlas
        var density by mutableStateOf(Density(1f))

        rule.setContent {
            CompositionLocalProvider(LocalDensity provides density) {
                atlas = rememberTextureAtlas {
                    addSprite(size = DpSize(64.dp, 64.dp)) { drawRect(Color.Red) }
                }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }
        assertEquals(66, initialAtlas.image.width)
        assertEquals(66, initialAtlas.image.height)
        assertEquals(65, initialAtlas.getSpriteRight(0))

        density = Density(2f)
        rule.runOnIdle {
            assertNotSame(initialAtlas, atlas)
            // At 2f density, 64.dp = 128px + 2px spacing = 130x130px
            assertEquals(130, atlas.image.width)
            assertEquals(130, atlas.image.height)
            assertEquals(1, atlas.getSpriteLeft(0))
            assertEquals(1, atlas.getSpriteTop(0))
            assertEquals(129, atlas.getSpriteRight(0))
            assertEquals(129, atlas.getSpriteBottom(0))
        }
    }

    @Test
    fun layoutDirectionChange_rebuildsWithNewLayoutDirection() {
        lateinit var atlas: TextureAtlas
        var observedLayoutDirection: LayoutDirection? = null
        var layoutDirection by mutableStateOf(LayoutDirection.Ltr)

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalLayoutDirection provides layoutDirection,
            ) {
                atlas = rememberTextureAtlas {
                    addSprite(size = DpSize(32.dp, 32.dp)) {
                        observedLayoutDirection = this.layoutDirection
                    }
                }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }
        assertEquals(LayoutDirection.Ltr, observedLayoutDirection)

        layoutDirection = LayoutDirection.Rtl
        rule.runOnIdle {
            assertNotSame(initialAtlas, atlas)
            assertEquals(LayoutDirection.Rtl, observedLayoutDirection)
        }
    }

    @Test
    fun localeChange_withTextMeasurerKey_rebuildsAtlas() {
        lateinit var atlas: TextureAtlas
        var localeList by mutableStateOf(LocaleList("en-US"))

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalProvidableLocaleList provides localeList,
            ) {
                val textMeasurer = rememberTextMeasurer()
                atlas = rememberTextureAtlas(textMeasurer) { addText(textMeasurer, "A") }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }

        localeList = LocaleList("ja-JP")
        rule.runOnIdle { assertNotSame(initialAtlas, atlas) }
    }

    @Test
    fun localeChange_withoutTextMeasurerKey_retainsSameAtlas() {
        lateinit var atlas: TextureAtlas
        var localeList by mutableStateOf(LocaleList("en-US"))

        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(1f),
                LocalProvidableLocaleList provides localeList,
            ) {
                val textMeasurer = rememberTextMeasurer()
                atlas = rememberTextureAtlas { addText(textMeasurer, "A") }
            }
        }

        val initialAtlas = rule.runOnIdle { atlas }

        localeList = LocaleList("ja-JP")
        rule.runOnIdle { assertSame(initialAtlas, atlas) }
    }

    @Test
    fun rememberTextureAtlas_emptySprites_throws() {
        assertThrows(IllegalArgumentException::class.java) {
            rule.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    rememberTextureAtlas {}
                }
            }
        }
    }
}
