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
package androidx.compose.remote.creation.compose.state

import androidx.compose.remote.core.CoreDocument
import androidx.compose.remote.core.operations.Theme
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.LoopOperation
import androidx.compose.remote.creation.compose.state.RemoteColor.Companion.createNamedRemoteColor
import androidx.compose.remote.creation.compose.state.RemoteColor.Companion.createThemedRemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFloat.Companion.createNamedRemoteFloat
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

private val referenceColor =
    RemoteColor.rgb(red = 0.25f.rf, green = 0.5f.rf, blue = 0.75f.rf, alpha = 0.1f.rf)

private val referenceHsvColor =
    RemoteColor.hsv(hue = 0.75f.rf, saturation = 0.5f.rf, value = 0.25f.rf)

private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
    (alpha shl 24) or (red shl 16) or (green shl 8) or blue

private const val COLOR_RED = 0xFFFF0000.toInt()
private const val COLOR_GREEN = 0xFF00FF00.toInt()
private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
private const val COLOR_BLACK = 0xFF000000.toInt()
private const val COLOR_TRANSPARENT = 0x00000000

@RunWith(JUnit4::class)
class RemoteColorTest {
    val context = TestRemoteContext()
    val creationState = testCreationState()

    @Test
    fun fromHSV_constant() {
        val h = 0.75f.rf
        val s = 0.5f.rf
        val v = 0.25f.rf
        val result = RemoteColor.hsv(hue = h, saturation = s, value = v)
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        val expectedColorInt = argb(255, 48, 32, 64)
        assertThat(context.getColor(resultId)).isEqualTo(expectedColorInt)
        assertThat(result.alpha.constantValue).isWithin(1f / 255f).of(1f)
        assertThat(result.red.constantValue).isWithin(1f / 255f).of(48f / 255f)
        assertThat(result.green.constantValue).isWithin(1f / 255f).of(32f / 255f)
        assertThat(result.blue.constantValue).isWithin(1f / 255f).of(64f / 255f)
    }

    @Test
    fun fromHSV_references() {
        val h = 0.75f.rf.createReference()
        val s = 0.5f.rf.createReference()
        val v = 0.25f.rf.createReference()
        val result = RemoteColor.hsv(hue = h, saturation = s, value = v)
        val resultId = creationState.getId(result)

        val alphaId = creationState.getId(result.alpha)
        val redId = creationState.getId(result.red)
        val greenId = creationState.getId(result.green)
        val blueId = creationState.getId(result.blue)

        makeAndPaintCoreDocument()

        val expectedColorInt = argb(255, 48, 32, 64)
        assertThat(context.getColor(resultId)).isEqualTo(expectedColorInt)
        assertThat(context.getFloat(alphaId)).isWithin(1f / 255f).of(1f)
        assertThat(context.getFloat(redId)).isWithin(1f / 255f).of(48f / 255f)
        assertThat(context.getFloat(greenId)).isWithin(1f / 255f).of(32f / 255f)
        assertThat(context.getFloat(blueId)).isWithin(1f / 255f).of(64f / 255f)
    }

    @Test
    fun fromAHSV() {
        val h = 0.75f.rf
        val s = 0.5f.rf
        val v = 0.25f.rf
        val result = RemoteColor.fromAHSV(alpha = 127, hue = h, saturation = s, value = v)
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        val expectedColorInt = argb(127, 48, 32, 64)
        assertThat(context.getColor(resultId)).isEqualTo(expectedColorInt)
        assertThat(result.alpha.constantValue).isWithin(1f / 255f).of(127f / 255f)
        assertThat(result.red.constantValue).isWithin(1f / 255f).of(48f / 255f)
        assertThat(result.green.constantValue).isWithin(1f / 255f).of(32f / 255f)
        assertThat(result.blue.constantValue).isWithin(1f / 255f).of(64f / 255f)
    }

    @Test
    fun fromARGB() {
        val a = 1f.rf
        val r = 0.75f.rf
        val g = 0.5f.rf
        val b = 0.25f.rf
        val result = RemoteColor.rgb(red = r, green = g, blue = b, alpha = a)
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(255, 191, 128, 64))
        assertThat(result.alpha.constantValue).isWithin(1f / 255f).of(1f)
        assertThat(result.red.constantValue).isWithin(1f / 255f).of(0.75f)
        assertThat(result.green.constantValue).isWithin(1f / 255f).of(0.5f)
        assertThat(result.blue.constantValue).isWithin(1f / 255f).of(0.25f)
    }

    @Test
    fun red() {
        val result = referenceColor.red
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.25f)
    }

    @Test
    fun green() {
        val result = referenceColor.green
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.5f)
    }

    @Test
    fun blue() {
        val result = referenceColor.blue
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.75f)
    }

    @Test
    fun alpha() {
        val result = referenceColor.alpha
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.1f)
    }

    @Test
    fun hue() {
        val result = referenceHsvColor.hue
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.75f)
    }

    @Test
    fun saturation() {
        val result = referenceHsvColor.saturation
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.5f)
    }

    @Test
    fun brightness() {
        val result = referenceHsvColor.brightness
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getFloat(resultId)).isWithin(1f / 255f).of(0.25f)
    }

    @Test
    fun tween0() {
        val red = RemoteColor(COLOR_RED)
        val green = RemoteColor(COLOR_GREEN)
        val result = lerp(red, green, RemoteFloat(0f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(COLOR_RED)
    }

    @Test
    fun tweenTwice() {
        var redCreated = 0

        val color = COLOR_RED
        val red =
            RemoteColor(cacheKey = RemoteStateInstanceKey()) { creationState ->
                // This should only be created once
                redCreated++
                creationState.document.addNamedColor("USER:OnPrimaryColor", color).id
            }
        val green = RemoteColor(COLOR_GREEN)

        val result0 = lerp(green, red, RemoteFloat(0.26f))
        creationState.getId(result0)

        val result = lerp(red, green, RemoteFloat(0.25f))
        val resultId = creationState.getId(result)

        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(255, 223, 135, 0))
        assertThat(redCreated).isEqualTo(1)
    }

    @Test
    fun tween0_25() {
        val red = RemoteColor(COLOR_RED)
        val green = RemoteColor(COLOR_GREEN)
        val result = lerp(red, green, RemoteFloat(0.25f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(255, 223, 135, 0))
    }

    @Test
    fun tween0_75() {
        val red = RemoteColor(COLOR_RED)
        val green = RemoteColor(COLOR_GREEN)
        val result = lerp(red, green, RemoteFloat(0.75f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(255, 135, 223, 0))
    }

    @Test
    fun tween1() {
        val red = RemoteColor(COLOR_RED)
        val green = RemoteColor(COLOR_GREEN)
        val result = lerp(red, green, RemoteFloat(1f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(COLOR_GREEN)
    }

    @Test
    fun tweenColorInt() {
        val result = lerp(COLOR_RED, COLOR_GREEN, RemoteFloat(0.25f))
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(255, 223, 135, 0))
    }

    @Test
    fun multiply() {
        val a =
            RemoteColor.rgb(
                red = RemoteFloat(0.8f),
                green = RemoteFloat(0.8f),
                blue = RemoteFloat(0.5f),
                alpha = RemoteFloat(1f),
            )
        val b =
            RemoteColor.rgb(
                red = RemoteFloat(0.75f),
                green = RemoteFloat(0.5f),
                blue = RemoteFloat(0.4f),
                alpha = RemoteFloat(0.8f),
            )
        val result = a * b
        val resultId = creationState.getId(result)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultId)).isEqualTo(argb(204, 153, 102, 51))
        assertThat(result.alpha.constantValue).isWithin(1f / 255f).of(0.8f)
        assertThat(result.red.constantValue).isWithin(1f / 255f).of(0.6f)
        assertThat(result.green.constantValue).isWithin(1f / 255f).of(0.4f)
        assertThat(result.blue.constantValue).isWithin(1f / 255f).of(0.2f)
    }

    @Test
    fun copy() {
        val a = RemoteColor.rgb(red = 1f.rf, green = 1f.rf, blue = 1f.rf, alpha = 1f.rf)
        val aAlpha = a.copy(alpha = 0f.rf)
        val aRed = a.copy(red = 0f.rf)
        val aGreen = a.copy(green = 0f.rf)
        val aBlue = a.copy(blue = 0f.rf)
        val resultIdAlpha = creationState.getId(aAlpha)
        val resultIdRed = creationState.getId(aRed)
        val resultIdGreen = creationState.getId(aGreen)
        val resultIdBlue = creationState.getId(aBlue)
        makeAndPaintCoreDocument()

        assertThat(context.getColor(resultIdAlpha)).isEqualTo(argb(0, 255, 255, 255))
        assertThat(context.getColor(resultIdRed)).isEqualTo(argb(255, 0, 255, 255))
        assertThat(context.getColor(resultIdGreen)).isEqualTo(argb(255, 255, 0, 255))
        assertThat(context.getColor(resultIdBlue)).isEqualTo(argb(255, 255, 255, 0))
    }

    @Test
    fun constantValue_rgb_constant() {
        val r = RemoteFloat(1.0f)
        val g = RemoteFloat(0.5f)
        val b = RemoteFloat(0.0f)
        val a = RemoteFloat(1.0f)
        val color = RemoteColor.rgb(red = r, green = g, blue = b, alpha = a)

        assertThat(color.hasConstantValue).isTrue()
        assertThat(color.constantValue).isEqualTo(argb(255, 255, 128, 0))
    }

    @Test
    fun constantValue_rgb_notConstant() {
        val r = RemoteTimeVariables.continuousSeconds
        val g = RemoteFloat(0.5f)
        val b = RemoteFloat(0.0f)
        val a = RemoteFloat(1.0f)
        val color = RemoteColor.rgb(red = r, green = g, blue = b, alpha = a)

        assertThat(color.hasConstantValue).isFalse()
    }

    @Test
    fun constantValue_hsv_constant() {
        val h = RemoteFloat(0.0f) // Red
        val s = RemoteFloat(1.0f)
        val v = RemoteFloat(1.0f)
        val color = RemoteColor.hsv(hue = h, saturation = s, value = v)

        assertThat(color.hasConstantValue).isTrue()
        assertThat(color.constantValue).isEqualTo(COLOR_RED)
    }

    @Test
    fun constantValue_hsv_notConstant() {
        val h = RemoteTimeVariables.continuousSeconds
        val s = RemoteFloat(1.0f)
        val v = RemoteFloat(1.0f)
        val color = RemoteColor.hsv(hue = h, saturation = s, value = v)

        assertThat(color.hasConstantValue).isFalse()
    }

    @Test
    fun constantValue_fromAHSV_constant() {
        val h = RemoteFloat(0.0f)
        val s = RemoteFloat(1.0f)
        val v = RemoteFloat(1.0f)
        val color = RemoteColor.fromAHSV(alpha = 255, hue = h, saturation = s, value = v)

        assertThat(color.hasConstantValue).isTrue()
        assertThat(color.constantValue).isEqualTo(COLOR_RED)
    }

    @Test
    fun constantValue_fromAHSV_notConstant() {
        val h = RemoteTimeVariables.continuousSeconds
        val s = RemoteFloat(1.0f)
        val v = RemoteFloat(1.0f)
        val color = RemoteColor.fromAHSV(alpha = 255, hue = h, saturation = s, value = v)

        assertThat(color.hasConstantValue).isFalse()
    }

    @Test
    fun components_constantPropagation() {
        val colorInt = argb(102, 26, 51, 77)
        val remote = RemoteColor(colorInt)

        assertThat(remote.red.constantValue).isWithin(0.01f).of(0.1f)
        assertThat(remote.green.constantValue).isWithin(0.01f).of(0.2f)
        assertThat(remote.blue.constantValue).isWithin(0.01f).of(0.3f)
        assertThat(remote.alpha.constantValue).isWithin(0.01f).of(0.4f)
        assertThat(remote.hue.constantValue).isWithin(0.001f).of(Utils.getHue(colorInt))
        assertThat(remote.saturation.constantValue)
            .isWithin(0.001f)
            .of(Utils.getSaturation(colorInt))
        assertThat(remote.brightness.constantValue)
            .isWithin(0.001f)
            .of(Utils.getBrightness(colorInt))
    }

    @Test
    fun constantValue_constant() {
        val a =
            RemoteColor.rgb(
                red = RemoteFloat(0.8f),
                green = RemoteFloat(0.8f),
                blue = RemoteFloat(0.5f),
                alpha = RemoteFloat(1f),
            )
        val b =
            RemoteColor.rgb(
                red = RemoteFloat(0.75f),
                green = RemoteFloat(0.5f),
                blue = RemoteFloat(0.4f),
                alpha = RemoteFloat(0.8f),
            )
        val result = a * b

        assertThat(result.constantValue).isEqualTo(argb(204, 153, 102, 51))
    }

    @Test
    fun constantValue_constant2() {
        val a = RemoteFloat(0.5f)
        val b = RemoteColor(a, RemoteFloat(1f), RemoteFloat(1f), RemoteFloat(1f))

        assertThat(b.hasConstantValue).isTrue()
    }

    @Test
    fun constantValue_notConstant() {
        val a =
            RemoteColor.rgb(
                red = RemoteFloat(0.8f),
                green = RemoteFloat(0.8f),
                blue = RemoteFloat(0.5f),
                alpha = RemoteFloat(1f),
            )
        val b =
            RemoteColor.rgb(
                red = RemoteTimeVariables.continuousSeconds,
                green = RemoteFloat(0.5f),
                blue = RemoteFloat(0.4f),
                alpha = RemoteFloat(0.8f),
            )
        val result = a * b

        assertThat(result.constantValueOrNull).isNull()
    }

    @Test
    fun remoteColorIsCached() {
        val red = createNamedRemoteColor("red", COLOR_RED)
        val red2 = createNamedRemoteColor("red", COLOR_RED)
        val green = createNamedRemoteColor("green", COLOR_GREEN)

        val redId = creationState.getId(red)
        val red2Id = creationState.getId(red2)
        val greenId = creationState.getId(green)

        assertThat(redId).isEqualTo(red2Id)
        assertThat(redId).isNotEqualTo(greenId)
    }

    @Test
    fun cacheKeys() {
        val constant = RemoteColor(COLOR_RED)
        assertThat(constant.cacheKey).isEqualTo(RemoteColorConstantCacheKey(COLOR_RED))
    }

    @Test
    fun colorConstantCacheKeyDoesNotCollideWithInt() {
        val red = COLOR_RED
        val color = RemoteColor(red)
        val intVal = RemoteInt(red)
        assertThat(color.cacheKey).isNotEqualTo(intVal.cacheKey)
        assertThat(color.cacheKey).isInstanceOf(RemoteColorConstantCacheKey::class.java)
        assertThat(intVal.cacheKey).isInstanceOf(RemoteConstantCacheKey::class.java)
    }

    @Test
    fun toString_variable() {
        val c = createNamedRemoteColor("col", COLOR_RED)
        assertThat(c.toString()).isEqualTo("user:col")
    }

    @Test
    fun toString_fromHSV() {
        val x = createNamedRemoteFloat("h", 0.5f)
        val y = createNamedRemoteFloat("s", 0.2f)
        val z = createNamedRemoteFloat("v", 0.1f)
        val hsv = RemoteColor.hsv(hue = x, saturation = y, value = z)
        assertThat(hsv.toString()).isEqualTo("fromHSV(user:h, user:s, user:v)")
    }

    @Test
    fun toString_contextVariable() {
        val continuousSecFloat = RemoteTimeVariables.continuousSeconds
        val colorExpr = RemoteColor.hsv(continuousSecFloat, 1f.rf, 1f.rf)
        assertThat(colorExpr.toString()).isEqualTo("fromHSV(context:continuous_sec, 1.0, 1.0)")
    }

    @Test
    fun toString_constant() {
        val color = RemoteColor(COLOR_RED)
        assertThat(color.toString()).isEqualTo("FFFF0000")
    }

    @Test
    fun times_white_elided() {
        val color = createNamedRemoteColor("color", COLOR_RED)
        val white = RemoteColor(COLOR_WHITE)

        assertThat(color * white).isSameInstanceAs(color)
        assertThat(white * color).isSameInstanceAs(color)
    }

    @Test
    fun times_transparent_elided() {
        val color = createNamedRemoteColor("color", COLOR_RED)
        val transparent = RemoteColor(COLOR_TRANSPARENT)

        assertThat(color * transparent).isSameInstanceAs(transparent)
        assertThat(transparent * color).isSameInstanceAs(transparent)
    }

    @Test
    fun times_black_opaque_elided() {
        val opaqueColor =
            RemoteColor.rgb(red = 0.5f.rf, green = 0.5f.rf, blue = 0.5f.rf, alpha = 1f.rf)
        val black = RemoteColor(COLOR_BLACK)

        assertThat(opaqueColor * black).isSameInstanceAs(black)
        assertThat(black * opaqueColor).isSameInstanceAs(black)
    }

    @Test
    fun times_black_transparent_not_elided() {
        val dynamicAlpha = createNamedRemoteFloat("alpha", 0.5f)
        val transparentColor =
            RemoteColor.rgb(red = 0.5f.rf, green = 0.5f.rf, blue = 0.5f.rf, alpha = dynamicAlpha)
        val black = RemoteColor(COLOR_BLACK)

        val result = transparentColor * black
        assertThat(result).isNotSameInstanceAs(black)
        assertThat(result.alpha).isSameInstanceAs(dynamicAlpha)
        assertThat(result.red.constantValueOrNull).isEqualTo(0f)
        assertThat(result.green.constantValueOrNull).isEqualTo(0f)
        assertThat(result.blue.constantValueOrNull).isEqualTo(0f)
    }

    @Test
    fun tween_same_from_to_elided() {
        val color = createNamedRemoteColor("color", COLOR_RED)
        val tweenFactor = 0.5f.rf

        val tweened = lerp(color, color, tweenFactor)
        assertThat(tweened).isSameInstanceAs(color)
    }

    @Test
    fun tweenInt_same_from_to_elided() {
        val colorInt = COLOR_RED
        val tweenFactor = 0.5f.rf

        val tweened = lerp(colorInt, colorInt, tweenFactor)
        assertThat(tweened.constantValueOrNull).isEqualTo(COLOR_RED)
    }

    @Test
    fun hsv_constantNonOpaqueAlpha_preservesAlphaAndDistinctCacheKey() {
        val dynH = createNamedRemoteFloat("h", 0f)
        val halfAlpha =
            RemoteColor.hsv(hue = dynH, saturation = 1f.rf, value = 1f.rf, alpha = 0.5f.rf)
        val opaque = RemoteColor.hsv(hue = dynH, saturation = 1f.rf, value = 1f.rf, alpha = 1f.rf)

        assertThat(halfAlpha.cacheKey).isNotEqualTo(opaque.cacheKey)
        assertThat(halfAlpha).isNotEqualTo(opaque)
        val halfId = creationState.getId(halfAlpha)
        val opaqueId = creationState.getId(opaque)
        assertThat(halfId).isNotEqualTo(opaqueId)
        makeAndPaintCoreDocument()
        assertThat((context.getColor(halfId) ushr 24) and 0xFF).isEqualTo(128)
        assertThat((context.getColor(opaqueId) ushr 24) and 0xFF).isEqualTo(255)
    }

    @Test
    fun createThemedRemoteColor_lightDark_evaluatesConstantAndNamedInLightAndDark() {
        val constantThemed =
            createThemedRemoteColor(
                light = RemoteColor(COLOR_WHITE),
                dark = RemoteColor(COLOR_BLACK),
            )
        val namedLight = createNamedRemoteColor("bg_light", COLOR_RED)
        val namedDark = createNamedRemoteColor("bg_dark", COLOR_GREEN)
        val namedThemed = createThemedRemoteColor(light = namedLight, dark = namedDark)

        val constantId = creationState.getId(constantThemed)
        val namedId = creationState.getId(namedThemed)

        val doc =
            CoreDocument().apply {
                val buffer = creationState.document.buffer
                buffer.buffer.index = 0
                initFromBuffer(buffer)
            }

        doc.paint(context, Theme.LIGHT)
        assertThat(context.getColor(constantId)).isEqualTo(COLOR_WHITE)
        assertThat(context.getColor(namedId)).isEqualTo(COLOR_RED)

        doc.paint(context, Theme.DARK)
        assertThat(context.getColor(constantId)).isEqualTo(COLOR_BLACK)
        assertThat(context.getColor(namedId)).isEqualTo(COLOR_GREEN)

        // Overriding a named color propagates through the themed color on repaint.
        val overrideColor = argb(255, 10, 20, 30)
        context.setNamedColorOverride("USER:bg_dark", overrideColor)
        doc.paint(context, Theme.DARK)
        assertThat(context.getColor(namedId)).isEqualTo(overrideColor)
    }

    @Test
    fun createThemedRemoteColor_lightDark_deduplicatesByCacheKey() {
        val themed1 =
            createThemedRemoteColor(
                light = RemoteColor(COLOR_WHITE),
                dark = RemoteColor(COLOR_BLACK),
            )
        val themed2 =
            createThemedRemoteColor(
                light = RemoteColor(COLOR_WHITE),
                dark = RemoteColor(COLOR_BLACK),
            )
        val different =
            createThemedRemoteColor(light = RemoteColor(COLOR_RED), dark = RemoteColor(COLOR_BLACK))

        assertThat(themed1).isEqualTo(themed2)
        assertThat(themed1).isNotEqualTo(different)

        val id1 = creationState.getId(themed1)
        val id2 = creationState.getId(themed2)
        val diffId = creationState.getId(different)
        assertThat(id1).isEqualTo(id2)
        assertThat(diffId).isNotEqualTo(id1)

        val doc = makeAndPaintCoreDocument()
        // Two distinct themed colors -> two Theme.DARK/Theme.LIGHT loop pairs (4 loops total).
        assertThat(doc.operations.filterIsInstance<LoopOperation>()).hasSize(4)
    }

    @Test
    fun createThemedRemoteColor_lightDark_sameColorShortCircuits() {
        val named = createNamedRemoteColor("same", COLOR_RED)
        assertThat(createThemedRemoteColor(named, named)).isSameInstanceAs(named)

        val constantLight = RemoteColor(COLOR_RED)
        val constantDark = RemoteColor(COLOR_RED)
        val result = createThemedRemoteColor(constantLight, constantDark)
        assertThat(result).isSameInstanceAs(constantLight)

        creationState.getId(result)
        val doc = makeAndPaintCoreDocument()
        assertThat(doc.operations.filterIsInstance<Theme>()).isEmpty()
    }

    private fun makeAndPaintCoreDocument() =
        CoreDocument().apply {
            val buffer = creationState.document.buffer
            buffer.buffer.index = 0
            initFromBuffer(buffer)
            paint(context, 0)
        }
}
