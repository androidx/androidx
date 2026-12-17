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

@file:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
@file:OptIn(ExperimentalRemoteCreationApi::class)

package androidx.compose.remote.creation.dsl

import androidx.annotation.RestrictTo
import androidx.compose.remote.core.RemoteContext.FLOAT_ACCELERATION_X
import androidx.compose.remote.core.RemoteContext.FLOAT_ACCELERATION_Y
import androidx.compose.remote.core.RemoteContext.FLOAT_ACCELERATION_Z
import androidx.compose.remote.core.RemoteContext.FLOAT_ANIMATION_DELTA_TIME
import androidx.compose.remote.core.RemoteContext.FLOAT_CALENDAR_MONTH
import androidx.compose.remote.core.RemoteContext.FLOAT_GYRO_ROT_X
import androidx.compose.remote.core.RemoteContext.FLOAT_GYRO_ROT_Y
import androidx.compose.remote.core.RemoteContext.FLOAT_GYRO_ROT_Z
import androidx.compose.remote.core.RemoteContext.FLOAT_LIGHT
import androidx.compose.remote.core.RemoteContext.FLOAT_MAGNETIC_X
import androidx.compose.remote.core.RemoteContext.FLOAT_MAGNETIC_Y
import androidx.compose.remote.core.RemoteContext.FLOAT_MAGNETIC_Z
import androidx.compose.remote.core.RemoteContext.FLOAT_OFFSET_TO_UTC
import androidx.compose.remote.core.operations.DrawMesh2D
import androidx.compose.remote.core.operations.Utils
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation
import androidx.compose.remote.core.operations.layout.managers.Custom
import androidx.compose.remote.core.operations.layout.managers.TextInputLayout
import androidx.compose.remote.core.operations.utilities.Mesh2DGenerator
import androidx.compose.remote.core.semantics.AccessibleComponent
import androidx.compose.remote.creation.ExperimentalRemoteCreationApi
import androidx.compose.remote.creation.Rc
import androidx.compose.remote.creation.RcPaint
import androidx.compose.remote.creation.RemoteComposeWriter
import java.lang.Runnable

/** Private implementation of [RcScope]. */
internal open class RcScopeImpl(internal val writer: RemoteComposeWriter) : RcScope {

    override fun Box(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcVerticalPositioning,
        content: RcBoxScope.() -> Unit,
    ) {
        writer.startBox(modifier.toRecordingModifier(), horizontal.value, vertical.value)
        RcBoxScopeImpl(writer).content()
        writer.endBox()
    }

    override fun FitBox(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcVerticalPositioning,
        content: RcScope.() -> Unit,
    ) {
        writer.startFitBox(modifier.toRecordingModifier(), horizontal.value, vertical.value)
        RcScopeImpl(writer).content()
        writer.endFitBox()
    }

    override fun StateLayout(
        stateIndex: RcInteger,
        modifier: Modifier,
        content: RcScope.() -> Unit,
    ) {
        writer.startStateLayout(modifier.toRecordingModifier(), stateIndex.id.toInt())
        RcScopeImpl(writer).content()
        writer.endStateLayout()
    }

    override fun CustomComponent(
        config: String,
        modifier: Modifier,
        properties: List<RcCustomProperty>,
        content: RcScope.() -> Unit,
    ) {
        val corePropList: List<Custom.CustomProperty> = properties.map {
            when (it.mDataType) {
                RcCustomProperty.INT_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.INT_PROP,
                        it.mIntValue,
                    )

                RcCustomProperty.STRING_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.STRING_PROP,
                        it.mIntValue,
                    )

                RcCustomProperty.FLOAT_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.FLOAT_PROP,
                        it.mFloatValue,
                    )

                RcCustomProperty.FLOAT_RETURN ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.FLOAT_RETURN,
                        it.mFloatValue,
                    )

                RcCustomProperty.TEXT_RETURN ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.TEXT_RETURN,
                        it.mIntValue,
                    )

                RcCustomProperty.INT_RETURN ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.INT_RETURN,
                        it.mIntValue,
                    )
                RcCustomProperty.COLOR_RETURN ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.COLOR_RETURN,
                        it.mIntValue,
                    )

                RcCustomProperty.COLOR_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.COLOR_PROP,
                        it.mIntValue,
                    )

                RcCustomProperty.COLOR_ID_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.COLOR_ID_PROP,
                        it.mIntValue,
                    )

                RcCustomProperty.INT_ID_PROP ->
                    Custom.CustomProperty(
                        it.mType,
                        Custom.CustomProperty.INT_ID_PROP,
                        it.mIntValue,
                    )

                else -> {
                    throw RuntimeException("UNKNOWN TYPE")
                }
            }
        }
        writer.startCustom(modifier.toRecordingModifier(), config, corePropList)
        RcScopeImpl(writer).content()
        writer.endCustom()
    }

    internal fun RcRoot(content: RcScope.() -> Unit) {
        writer.root { RcScopeImpl(writer).content() }
    }

    override fun Column(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcColumnVerticalPositioning,
        content: RcColumnScope.() -> Unit,
    ) {
        writer.startColumn(modifier.toRecordingModifier(), horizontal.value, vertical.value)
        RcColumnScopeImpl(writer).content()
        writer.endColumn()
    }

    override fun Row(
        modifier: Modifier,
        horizontal: RcRowHorizontalPositioning,
        vertical: RcVerticalPositioning,
        content: RcRowScope.() -> Unit,
    ) {
        writer.startRow(modifier.toRecordingModifier(), horizontal.value, vertical.value)
        RcRowScopeImpl(writer).content()
        writer.endRow()
    }

    override fun Flow(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcVerticalPositioning,
        maxItemsInEachRow: Int,
        maxLines: Int,
        content: RcFlowScope.() -> Unit,
    ) {
        writer.startFlow(
            modifier.toRecordingModifier(),
            horizontal.value,
            vertical.value,
            maxItemsInEachRow,
            maxLines,
        )
        RcFlowScopeImpl(writer).content()
        writer.endFlow()
    }

    override fun CollapsibleColumn(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcVerticalPositioning,
        content: RcCollapsibleColumnScope.() -> Unit,
    ) {
        writer.startCollapsibleColumn(
            modifier.toRecordingModifier(),
            horizontal.value,
            vertical.value,
        )
        RcCollapsibleColumnScopeImpl(writer).content()
        writer.endCollapsibleColumn()
    }

    override fun CollapsibleRow(
        modifier: Modifier,
        horizontal: RcHorizontalPositioning,
        vertical: RcVerticalPositioning,
        content: RcCollapsibleRowScope.() -> Unit,
    ) {
        writer.startCollapsibleRow(modifier.toRecordingModifier(), horizontal.value, vertical.value)
        RcCollapsibleRowScopeImpl(writer).content()
        writer.endCollapsibleRow()
    }

    override fun Spacer(modifier: Modifier) {
        writer.startBox(modifier.toRecordingModifier(), 0, 0)
        writer.endBox()
    }

    override fun debug(message: String, value: RcFloat) {
        writer.addDebugMessage(message, value.withWriter(writer).toFloat())
    }

    override fun RcPath.combine(path2: RcPath, op: RcPathCombineOp): RcPath {
        return RcPath(writer.pathCombine(this.id, path2.id, op.value.toByte()))
    }

    override fun performHaptic(haptic: RcHaptic) {
        writer.performHaptic(haptic.value)
    }

    override fun remoteSound(data: ByteArray): RcSound = RcSound(writer.addSound(data))

    override fun remoteSoundExpression(
        type: RcSoundType,
        frequency: Float,
        durationSeconds: Float,
        waveform: RcWaveform,
        leftVolume: Float,
        rightVolume: Float,
        rate: Float,
    ): RcSoundExpression {
        return RcSoundExpression(
            writer.addSoundExpression(
                type.value,
                frequency,
                durationSeconds,
                waveform.value,
                leftVolume,
                rightVolume,
                rate,
            )
        )
    }

    override fun playSound(sound: RcSound) {
        writer.playSound(sound.id)
    }

    override fun playSound(expression: RcSoundExpression) {
        writer.playSound(expression.id)
    }

    override fun wakeIn(seconds: Float) {
        writer.wakeIn(seconds)
    }

    override fun colorAttribute(baseColor: RcColor, attr: RcColorAttr): RcFloat {
        return RcFloat(writer, writer.getColorAttribute(baseColor.id, attr.value.toShort()))
    }

    override fun RcText.substring(start: RcFloat, length: RcFloat): RcText {
        return RcText(
            writer.textSubtext(
                this.id,
                start.withWriter(writer).toFloat(),
                length.withWriter(writer).toFloat(),
            )
        )
    }

    override fun RcText.substring(start: Float, length: Float): RcText {
        return RcText(writer.textSubtext(this.id, start, length))
    }

    override fun RcBitmapFont.measure(
        text: RcText,
        type: RcBitmapTextMeasure,
        glyphSpacing: Float,
    ): RcFloat {
        return RcFloat(writer, writer.bitmapTextMeasure(text.id, this.id, type.value, glyphSpacing))
    }

    override fun createBitmapFont(
        glyphs: List<RcBitmapFontGlyph>,
        kerningTable: Map<String, Int>,
    ): RcBitmapFont {
        val glyphArray = Array(glyphs.size) { glyphs[it].glyph }
        return if (kerningTable.isEmpty()) {
            RcBitmapFont(writer.addBitmapFont(glyphArray))
        } else {
            RcBitmapFont(
                writer.addBitmapFont(glyphArray, kerningTable.mapValues { it.value.toShort() })
            )
        }
    }

    override fun Text(
        text: String,
        modifier: Modifier,
        color: Int,
        fontSize: RcSp,
        fontStyle: RcFontStyle,
        fontWeight: RcFontWeight,
        fontFamily: String?,
        textAlign: RcTextAlign,
        overflow: RcTextOverflow,
        maxLines: Int,
        underline: Boolean,
        strikethrough: Boolean,
        style: RcTextStyle?,
    ) {
        val textId = writer.addText(text)
        Text(
            RcText(textId),
            modifier,
            color,
            fontSize,
            fontStyle,
            fontWeight,
            fontFamily,
            textAlign,
            overflow,
            maxLines,
            underline,
            strikethrough,
            style,
        )
    }

    override fun Text(
        text: RcText,
        modifier: Modifier,
        color: Int,
        fontSize: RcSp,
        fontStyle: RcFontStyle,
        fontWeight: RcFontWeight,
        fontFamily: String?,
        textAlign: RcTextAlign,
        overflow: RcTextOverflow,
        maxLines: Int,
        underline: Boolean,
        strikethrough: Boolean,
        style: RcTextStyle?,
    ) {

        textComponentInternal(
            text = text,
            modifier = modifier,
            textStyleId = style?.id ?: -1,
            colorInt = color,
            colorId = -1,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
            underline = underline,
            strikethrough = strikethrough,
        )
    }

    override fun Text(
        text: String,
        color: RcColor,
        modifier: Modifier,
        fontSize: RcSp,
        fontStyle: RcFontStyle,
        fontWeight: RcFontWeight,
        fontFamily: String?,
        textAlign: RcTextAlign,
        overflow: RcTextOverflow,
        maxLines: Int,
        underline: Boolean,
        strikethrough: Boolean,
        style: RcTextStyle?,
    ) {
        val textId = writer.addText(text)
        Text(
            text = RcText(textId),
            color = color,
            modifier = modifier,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
            underline = underline,
            strikethrough = strikethrough,
            style = style,
        )
    }

    override fun Text(
        text: RcText,
        color: RcColor,
        modifier: Modifier,
        fontSize: RcSp,
        fontStyle: RcFontStyle,
        fontWeight: RcFontWeight,
        fontFamily: String?,
        textAlign: RcTextAlign,
        overflow: RcTextOverflow,
        maxLines: Int,
        underline: Boolean,
        strikethrough: Boolean,
        style: RcTextStyle?,
    ) {
        textComponentInternal(
            text = text,
            modifier = modifier,
            textStyleId = style?.id ?: -1,
            colorInt = 0xFF000000.toInt(),
            colorId = color.id,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
            underline = underline,
            strikethrough = strikethrough,
        )
    }

    override fun TextInputLayout(
        text: RcText,
        modifier: Modifier,
        keyboardType: RcKeyboardType,
        imeAction: RcImeAction,
        singleLine: Boolean,
        commitOnEveryKeystroke: Boolean,
        maxLength: Int,
        filter: RcInputFilter,
        hint: RcText?,
        autoCorrect: Boolean,
        capitalization: RcCapitalization,
        contentType: RcContentType,
        content: RcBoxScope.() -> Unit,
    ) {
        var inputFlags = 0
        if (singleLine) inputFlags = inputFlags or TextInputLayout.FLAG_SINGLE_LINE
        if (!commitOnEveryKeystroke) inputFlags = inputFlags or TextInputLayout.FLAG_COMMIT_ON_DONE
        if (autoCorrect) inputFlags = inputFlags or TextInputLayout.FLAG_AUTO_CORRECT
        inputFlags = inputFlags or capitalization.flag
        writer.startTextInputLayout(
            modifier.toRecordingModifier(),
            text.id,
            keyboardType.value,
            imeAction.value,
            inputFlags,
            maxLength,
            filter.value,
            hint?.id ?: 0,
            contentType.value,
        )
        RcBoxScopeImpl(writer).content()
        writer.endTextInputLayout()
    }

    private fun textComponentInternal(
        text: RcText,
        modifier: Modifier,
        textStyleId: Int,
        colorInt: Int,
        colorId: Int,
        fontSize: RcSp,
        fontStyle: RcFontStyle,
        fontWeight: RcFontWeight,
        fontFamily: String?,
        textAlign: RcTextAlign,
        overflow: RcTextOverflow,
        maxLines: Int,
        underline: Boolean,
        strikethrough: Boolean,
    ) {
        writer.textComponent(
            modifier.toRecordingModifier(),
            text.id,
            textStyleId,
            colorInt, // color (default; ignored when colorId is set)
            colorId,
            fontSize.value,
            -1f, // minFontSize
            -1f, // maxFontSize
            fontStyle.value,
            fontWeight.value,
            fontFamily,
            textAlign.value,
            overflow.value,
            maxLines,
            0f, // letterSpacing
            0f, // lineHeightAdd
            1f, // lineHeightMultiplier
            0, // lineBreakStrategy
            0, // hyphenationFrequency
            0, // justificationMode
            underline,
            strikethrough,
            null, // fontAxis
            null, // fontAxisValues
            false, // autosize
            0, // flags
        ) {}
    }

    override fun Image(
        image: RcImage,
        modifier: Modifier,
        contentDescription: String?,
        contentScale: RcContentScale,
        alpha: Float,
    ) {
        val effectiveModifier =
            if (contentDescription != null) {
                modifier.semantics { contentDescription(contentDescription) }
            } else {
                modifier
            }
        writer.image(effectiveModifier.toRecordingModifier(), image.id, contentScale.value, alpha)
    }

    override fun Canvas(modifier: Modifier, content: RcCanvasScope.() -> Unit) {
        writer.startCanvas(modifier.toRecordingModifier())
        RcCanvasScopeImpl(writer).content()
        writer.endCanvas()
    }

    internal fun canvasOperations(block: RcCanvasScope.() -> Unit) {
        writer.startCanvasOperations()
        RcCanvasScopeImpl(writer).block()
        writer.endCanvasOperations()
    }

    override fun drawComponentContent() {
        writer.drawComponentContent()
    }

    override fun defineVisibilityAnimation(
        block:
            RcCanvasScope.(
                component: RcComponent,
                progress: RcFloat,
                width: RcFloat,
                height: RcFloat,
                x: RcFloat,
                y: RcFloat,
            ) -> Unit
    ): RcVisibilityAnimation {
        val args = FloatArray(6)
        val fid = writer.createFloatFunction(args)
        val scope = RcCanvasScopeImpl(writer)
        scope.block(
            RcComponent(Utils.idFromNan(args[5])),
            RcFloat(writer, args[0]),
            RcFloat(writer, args[1]),
            RcFloat(writer, args[2]),
            RcFloat(writer, args[3]),
            RcFloat(writer, args[4]),
        )
        writer.endFloatFunction()
        return RcVisibilityAnimation(fid)
    }

    override fun paint(block: RcPaintScope.() -> Unit) {
        val scope = RcPaintScopeImpl(writer, writer.rcPaint)
        scope.block()
        writer.rcPaint.commit()
    }

    override fun <T> global(block: RcScope.() -> T): T {
        writer.beginGlobal()
        val result = this.block()
        writer.endGlobal()
        return result
    }

    internal fun beginGlobal() {
        writer.beginGlobal()
    }

    internal fun endGlobal() {
        writer.endGlobal()
    }

    override fun remoteText(text: String): RcText = RcText(writer.addText(text))

    override fun remoteNamedText(name: String, text: String): RcText =
        RcText(writer.addNamedString(name, text))

    override fun remoteArrayOf(vararg strings: String): RcTextList =
        RcTextList(writer.addStringList(*strings))

    override fun textLookup(dataSetId: RcTextList, index: RcFloat): RcText {
        val arrayId: Float = dataSetId.id
        val indexVal: Float = index.withWriter(writer).toFloat()
        return RcText(writer.textLookup(arrayId, indexVal))
    }

    override fun textLookup(dataSetId: RcTextList, indexId: RcInteger): RcText =
        RcText(writer.textLookup(dataSetId.id, indexId.id.toInt()))

    override fun remoteColor(color: Int): RcColor = RcColor(writer.addColor(color))

    override fun remoteColorValue(color: Int): RcColorValue = RcColorValue(color)

    override fun remoteNamedColor(name: String, color: Int): RcColor =
        RcColor(writer.addNamedColor(name, color))

    override fun remoteThemedColor(light: Int, dark: Int): RcColor {
        val lightId = writer.addColor(light).toShort()
        val darkId = writer.addColor(dark).toShort()
        return RcColor(writer.addThemedColor(lightId, darkId).toInt())
    }

    override fun remoteThemedColor(
        light: String,
        lightDefault: Int,
        dark: String,
        darkDefault: Int,
    ): RcColor = RcColor(writer.addThemedColor(light, lightDefault, dark, darkDefault).toInt())

    override fun remoteColorExpression(
        alpha: Int,
        hue: RcFloat,
        saturation: Float,
        value: Float,
    ): RcColor =
        RcColor(
            writer
                .addColorExpression(alpha, hue.withWriter(writer).toFloat(), saturation, value)
                .toInt()
        )

    override fun remoteColorExpression(
        alpha: Int,
        hue: Float,
        saturation: Float,
        value: Float,
    ): RcColor = RcColor(writer.addColorExpression(alpha, hue, saturation, value).toInt())

    override fun remoteThemedColor(light: RcColor, dark: RcColor): RcColor =
        RcColor(writer.addThemedColor(light.id.toShort(), dark.id.toShort()).toInt())

    override fun createTextFromFloat(
        value: Float,
        whole: Int,
        decimal: Int,
        spec: RcTextFromFloatSpec,
    ): RcText =
        RcText(writer.createTextFromFloat(value, whole.toShort(), decimal.toShort(), spec.bits))

    override fun createTextFromFloat(
        value: RcFloat,
        whole: Int,
        decimal: Int,
        spec: RcTextFromFloatSpec,
    ): RcText = value.withWriter(writer).format(whole, decimal, spec)

    override fun remoteFloatArray(array: FloatArray): RcFloat =
        RcFloat(writer, writer.addFloatArray(array))

    override fun remoteNamedFloatArray(name: String, array: FloatArray): RcFloat {
        val id = RcFloat(writer, writer.addFloatArray(array))
        writer.setFloatName(Utils.idFromNan(id.toArray()[0]), name)
        return id
    }

    override fun RcFloat.named(name: String): RcFloat {
        this@RcScopeImpl.writer.setFloatName(
            Utils.idFromNan(this.withWriter(this@RcScopeImpl.writer).toFloat()),
            name,
        )
        return this
    }

    override fun RcColor.named(name: String): RcColor {
        writer.setColorName(this.id, name)
        return this
    }

    override fun RcText.named(name: String): RcText {
        writer.setStringName(this.id, name)
        return this
    }

    override operator fun RcText.plus(v: RcText): RcText = RcText(writer.textMerge(this.id, v.id))

    override fun animationTime(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.ANIMATION_TIME))

    override fun touchTime(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Touch.TOUCH_EVENT_TIME))

    override fun dayOfWeek(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.WEEK_DAY))

    override fun dayOfMonth(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.DAY_OF_MONTH))

    override fun hour(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.TIME_IN_HR))

    override fun minutes(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.TIME_IN_MIN))

    override fun seconds(): RcFloat = RcFloat(writer, floatArrayOf(Rc.Time.TIME_IN_SEC))

    override fun continuousSeconds(): RcFloat =
        RcFloat(writer, floatArrayOf(Rc.Time.CONTINUOUS_SEC))

    override fun remotePolarPath(
        expression: RcFloat,
        start: Float,
        end: Float,
        count: Int,
        centerX: RcFloat,
        centerY: RcFloat,
        type: RcPathType,
    ): RcPath =
        RcPath(
            writer.addPolarPathExpression(
                expression.withWriter(writer).toArray(),
                start,
                end,
                count.toFloat(),
                centerX.withWriter(writer).toFloat(),
                centerY.withWriter(writer).toFloat(),
                type.value,
            )
        )

    override fun remoteXyPath(
        expressionX: RcFloat,
        expressionY: RcFloat,
        start: Float,
        end: Float,
        count: Int,
        type: RcPathType,
    ): RcPath =
        RcPath(
            writer.addPathExpression(
                expressionX.withWriter(writer).toArray(),
                expressionY.withWriter(writer).toArray(),
                start,
                end,
                count.toFloat(),
                type.value,
            )
        )

    override fun remoteFunction(block: (RcFloat) -> RcFloat): RcFloat {
        val arg = RcFloat(writer, floatArrayOf(Rc.FloatExpression.VAR1))
        return block.invoke(arg)
    }

    override fun density(): RcFloat = RcFloat(writer, Rc.System.DENSITY)

    override fun fontSize(): RcFloat = RcFloat(writer, Rc.System.FONT_SIZE)

    override fun apiLevel(): RcFloat = RcFloat(writer, Rc.System.API_LEVEL)

    override fun windowWidth(): RcFloat = RcFloat(writer, Rc.System.WINDOW_WIDTH)

    override fun windowHeight(): RcFloat = RcFloat(writer, Rc.System.WINDOW_HEIGHT)

    override fun utcOffset(): RcFloat = RcFloat(writer, FLOAT_OFFSET_TO_UTC)

    override fun month(): RcFloat = RcFloat(writer, FLOAT_CALENDAR_MONTH)

    // sensors

    override fun accelerometerX(): RcFloat = RcFloat(writer, FLOAT_ACCELERATION_X)

    override fun accelerometerY(): RcFloat = RcFloat(writer, FLOAT_ACCELERATION_Y)

    override fun accelerometerZ(): RcFloat = RcFloat(writer, FLOAT_ACCELERATION_Z)

    override fun gyroscopeX(): RcFloat = RcFloat(writer, FLOAT_GYRO_ROT_X)

    override fun gyroscopeY(): RcFloat = RcFloat(writer, FLOAT_GYRO_ROT_Y)

    override fun gyroscopeZ(): RcFloat = RcFloat(writer, FLOAT_GYRO_ROT_Z)

    override fun magnetometerX(): RcFloat = RcFloat(writer, FLOAT_MAGNETIC_X)

    override fun magnetometerY(): RcFloat = RcFloat(writer, FLOAT_MAGNETIC_Y)

    override fun magnetometerZ(): RcFloat = RcFloat(writer, FLOAT_MAGNETIC_Z)

    override fun ambientLightLevel(): RcFloat = RcFloat(writer, FLOAT_LIGHT)

    // components

    override fun componentWidth(): RcFloat = RcFloat(writer, writer.addComponentWidthValue())

    override fun componentHeight(): RcFloat = RcFloat(writer, writer.addComponentHeightValue())

    internal fun remotePlatformBitmap(image: Any): RcImage = RcImage(writer.addBitmap(image))

    internal fun remoteNamedPlatformBitmap(name: String, image: Any): RcImage =
        RcImage(writer.addNamedBitmap(name, image))

    override fun remoteBitmap(width: Int, height: Int, data: ByteArray): RcImage =
        RcImage(writer.addBitmap(width, height, data))

    override fun remoteNamedBitmap(
        name: String,
        width: Int,
        height: Int,
        data: ByteArray,
    ): RcImage = RcImage(writer.addNamedBitmap(name, width, height, data))

    override fun remoteBitmapUrl(url: String): RcImage = RcImage(writer.addBitmapUrl(url))

    override fun remoteNamedBitmapUrl(name: String, url: String): RcImage =
        RcImage(writer.addNamedBitmapUrl(name, url))

    override fun remoteFont(data: ByteArray): RcFont = RcFont(writer.addFont(data))

    override fun remoteFloat(value: Float): RcFloat =
        RcFloat(writer, writer.addFloatConstant(value))

    override fun remoteNamedFloat(name: String, value: Float): RcFloat =
        RcFloat(writer, writer.addNamedFloat(name, value))

    override fun remoteInteger(value: Int): RcInteger = RcInteger(writer.addInteger(value), writer)

    override fun remoteNamedInteger(name: String, value: Int): RcInteger =
        RcInteger(writer.addNamedInt(name, value), writer)

    override fun remoteLong(value: Long): RcInteger =
        RcInteger(writer.addLong(value).toLong(), writer)

    override fun propertyListener(
        vararg propertyKeys: Int,
        component: RcComponentId?,
        onChange: RcActionScope.() -> Unit,
    ) {
        require(propertyKeys.isNotEmpty()) {
            "PropertyBundleListenerOperation requires at least one property key"
        }
        val scope = RcActionScopeImpl()
        scope.onChange()
        val actions = scope.build(writer).toTypedArray()
        writer.addPropertyBundleListener(
            component?.id ?: PropertyBundleListenerOperation.SELF_COMPONENT_ID,
            propertyKeys,
            *actions,
        )
    }

    override fun propertyValue(
        component: RcComponentId,
        propertyKey: Int,
        defaultValue: Int,
    ): RcFloat =
        RcFloat(
            writer,
            floatArrayOf(
                component.id.toFloat(),
                propertyKey.toFloat(),
                defaultValue.toFloat(),
                Rc.FloatExpression.P_DEREF,
            ),
        )

    override fun remoteBoolean(value: Boolean): RcBool = RcBool(writer.addBoolean(value).toLong())

    override fun customReturnFloat(type: Int): RcCustomProperty =
        RcCustomProperty(
            type.toShort(),
            RcCustomProperty.FLOAT_RETURN,
            writer.createFloatId(),
            writer,
        )

    override fun customReturnText(type: Int): RcCustomProperty =
        RcCustomProperty(type.toShort(), RcCustomProperty.TEXT_RETURN, writer.nextId(), writer)

    override fun customReturnInt(type: Int): RcCustomProperty =
        RcCustomProperty(type.toShort(), RcCustomProperty.INT_RETURN, writer.nextId(), writer)

    override fun customReturnColor(type: Int): RcCustomProperty =
        RcCustomProperty(type.toShort(), RcCustomProperty.COLOR_RETURN, writer.nextId(), writer)

    override fun remotePathData(path: RcPathData, fillType: RcPathFillType): RcPath =
        if (fillType == RcPathFillType.Winding) {
            RcPath(writer.addPathData(path.base))
        } else {
            val data =
                path.base.createFloatArray() ?: throw IllegalArgumentException("Invalid path data")
            RcPath(writer.addPathData(data, fillType.value))
        }

    override fun remoteTextStyle(
        color: Int?,
        fontSize: RcSp?,
        fontStyle: RcFontStyle?,
        fontWeight: RcFontWeight?,
        fontFamily: String?,
        textAlign: RcTextAlign?,
        overflow: RcTextOverflow?,
        maxLines: Int?,
        underline: Boolean?,
        strikethrough: Boolean?,
        parent: RcTextStyle?,
    ): RcTextStyle =
        addTextStyleInternal(
            color = color,
            colorId = null,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
            underline = underline,
            strikethrough = strikethrough,
            parent = parent,
        )

    override fun remoteTextStyle(
        color: RcColor,
        fontSize: RcSp?,
        fontStyle: RcFontStyle?,
        fontWeight: RcFontWeight?,
        fontFamily: String?,
        textAlign: RcTextAlign?,
        overflow: RcTextOverflow?,
        maxLines: Int?,
        underline: Boolean?,
        strikethrough: Boolean?,
        parent: RcTextStyle?,
    ): RcTextStyle =
        addTextStyleInternal(
            color = null,
            colorId = color.id,
            fontSize = fontSize,
            fontStyle = fontStyle,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign,
            overflow = overflow,
            maxLines = maxLines,
            underline = underline,
            strikethrough = strikethrough,
            parent = parent,
        )

    private fun addTextStyleInternal(
        color: Int?,
        colorId: Int?,
        fontSize: RcSp?,
        fontStyle: RcFontStyle?,
        fontWeight: RcFontWeight?,
        fontFamily: String?,
        textAlign: RcTextAlign?,
        overflow: RcTextOverflow?,
        maxLines: Int?,
        underline: Boolean?,
        strikethrough: Boolean?,
        parent: RcTextStyle?,
    ): RcTextStyle =
        RcTextStyle(
            writer.addTextStyle(
                color,
                colorId,
                fontSize?.value,
                null,
                null,
                fontStyle?.value,
                fontWeight?.value,
                fontFamily,
                textAlign?.value,
                overflow?.value,
                maxLines,
                null,
                null,
                null,
                null,
                null,
                null,
                underline,
                strikethrough,
                null,
                null,
                null,
                parent?.id ?: -1,
            )
        )

    override fun remoteDataMap(block: RcDataMapScope.() -> Unit): RcDataMap {
        val entries = ArrayList<RemoteComposeWriter.DataMap>()
        RcDataMapScopeImpl(entries).block()
        return RcDataMap(writer.addDataMap(*entries.toTypedArray()))
    }

    override fun RcDataMap.lookupText(key: String): RcText = RcText(writer.mapLookup(id, key))

    override fun RcDataMap.lookupText(key: RcText): RcText = RcText(writer.mapLookup(id, key.id))

    override fun RcDataMap.lookupFloat(key: String): RcFloat =
        RcFloat(writer, Utils.asNan(writer.mapLookup(id, key)))

    override fun RcDataMap.lookupFloat(key: RcText): RcFloat =
        RcFloat(writer, Utils.asNan(writer.mapLookup(id, key.id)))

    override fun RcDataMap.lookupInt(key: String): RcInteger =
        RcInteger(0x100000000L + writer.mapLookup(id, key).toLong(), writer)

    override fun RcDataMap.lookupInt(key: RcText): RcInteger =
        RcInteger(0x100000000L + writer.mapLookup(id, key.id).toLong(), writer)

    override fun RcDataMap.lookupBoolean(key: String): RcBool =
        RcBool(0x100000000L + writer.mapLookup(id, key).toLong())

    override fun RcDataMap.lookupBoolean(key: RcText): RcBool =
        RcBool(0x100000000L + writer.mapLookup(id, key.id).toLong())

    override fun createBitmap(width: Int, height: Int): RcImage {
        return RcImage(writer.createBitmap(width, height))
    }

    override fun createOffscreenBitmap(): RcImage {
        return RcImage(writer.createOffscreenBitmap())
    }

    override fun drawComponentToBitmap(component: RcComponent, image: RcImage) {
        writer.drawComponentToBitmap(component.id, image.id)
    }

    override fun drawComponentToBitmap(image: RcImage) {
        writer.drawComponentToBitmap(image.id)
    }

    override fun drawOnBitmap(
        image: RcImage,
        mode: RcDrawOnBitmapMode,
        color: RcColorValue,
        block: RcCanvasScope.() -> Unit,
    ) {
        writer.drawOnBitmap(image.id, mode.value, color.color)
        RcCanvasScopeImpl(writer).block()
        writer.drawOnBitmap(0)
    }

    override fun shader(shaderString: String, block: RcShaderScope.() -> Unit): RcShader {
        val shader = writer.createShader(shaderString)
        val scope = RcShaderScopeImpl(shader)
        scope.block()
        return RcShader(shader.commit())
    }

    override val RcText.length: RcFloat
        get() = RcFloat(writer, writer.textLength(this.id))

    override fun defineMacro(
        name: String,
        parameters: List<String>,
        content: RcScope.(Map<String, RcMacroArg>) -> Unit,
    ): RcMacro {
        val paramIds = parameters.map { writer.definePatternParameter(it) }.toIntArray()
        val macroId = writer.definePattern(name, paramIds)
        val argMap =
            parameters
                .mapIndexed { index, paramName -> paramName to RcMacroArg(paramIds[index]) }
                .toMap()

        content(argMap)
        writer.endPatternDefine()
        return RcMacro(macroId, parameters, paramIds)
    }

    override fun RcMacro.inflate(block: RcMacroArgsScope.() -> Unit) {
        val argsScope = RcMacroArgsScopeImpl(this@RcScopeImpl.writer).apply(block)
        val argIds =
            IntArray(this.parameters.size) { index ->
                val paramName = this.parameters[index]
                argsScope.argIdByName[paramName]
                    ?: if (paramName in argsScope.blocksByName) {
                        this.paramIds[index]
                    } else {
                        throw IllegalArgumentException(
                            "Missing macro argument for parameter '$paramName'"
                        )
                    }
            }
        if (argsScope.blocksByName.isEmpty()) {
            this@RcScopeImpl.writer.addPatternInflation(this.id, argIds)
        } else {
            this@RcScopeImpl.writer.patternInflation(this.id, argIds)
            this.parameters.forEachIndexed { index, paramName ->
                val blockContent = argsScope.blocksByName[paramName]
                if (blockContent != null) {
                    this@RcScopeImpl.writer.addPatternBlock(this.paramIds[index])
                    RcScopeImpl(this@RcScopeImpl.writer).blockContent()
                    this@RcScopeImpl.writer.endPatternBlock()
                }
            }
            this@RcScopeImpl.writer.endPatternInflation()
        }
    }

    override fun RcMacroArg.insertArgument() {
        writer.addPatternArgument(this.paramId)
    }

    override val Int.rf: RcFloat
        get() = RcFloat(writer, this.toFloat())

    override val Float.rf: RcFloat
        get() = RcFloat(writer, this)

    override val Int.ri: RcInteger
        get() = RcInteger(writer.addInteger(this), writer)

    override val Boolean.rb: RcBool
        get() = RcBool(writer.addBoolean(this).toLong())

    override fun RcPath.tween(path2: RcPath, tween: Float): RcPath {
        return RcPath(writer.pathTween(this.id, path2.id, tween))
    }

    override fun RcPath.tween(path2: RcPath, tween: RcFloat): RcPath {
        return RcPath(writer.pathTween(this.id, path2.id, tween.withWriter(writer).toFloat()))
    }

    override fun RcText.transform(
        start: RcFloat,
        length: RcFloat,
        operation: RcTextTransformOp,
    ): RcText {
        return RcText(
            writer.textTransform(
                this.id,
                start.withWriter(writer).toFloat(),
                length.withWriter(writer).toFloat(),
                operation.value,
            )
        )
    }

    override fun RcText.transform(
        start: Float,
        length: Float,
        operation: RcTextTransformOp,
    ): RcText {
        return RcText(writer.textTransform(this.id, start, length, operation.value))
    }

    override fun textMeasure(text: RcText, mode: RcTextMeasureMode): RcFloat {
        return RcFloat(writer, writer.textMeasure(text.id, mode.value))
    }

    override fun timeAttribute(variable: RcInteger, attr: RcTimeAttr): RcFloat {
        return RcFloat(writer, writer.timeAttribute(variable.toRawInt(), attr.value.toShort()))
    }

    override fun timeAttribute(
        variable: RcInteger,
        attr: RcTimeAttr,
        referenceTime: RcInteger,
    ): RcFloat {
        return RcFloat(
            writer,
            writer.timeAttribute(
                variable.toRawInt(),
                attr.value.toShort(),
                referenceTime.toRawInt(),
            ),
        )
    }

    /**
     * An unset channel stays null all the way to the wire, where a zero-length group is what
     * distinguishes "the layout decides" from "the author asked for zero".
     *
     * The writer is qualified because `RcFloat` has a nullable `writer` of its own that would
     * otherwise shadow the scope's.
     */
    private fun RcFloat?.toExpression(): FloatArray? =
        this?.withWriter(this@RcScopeImpl.writer)?.toArray()

    override fun remoteMesh2D(
        layout: RcMeshLayout,
        uCount: Int,
        vCount: Int,
        path: RcPath?,
        block: RcMesh2DScope.() -> Unit,
    ): RcMesh {
        val scope = RcMesh2DScope(writer).apply(block)
        return RcMesh(
            writer.addMesh2D(
                layout.value,
                uCount,
                vCount,
                scope.x.toExpression(),
                scope.y.toExpression(),
                scope.texU.toExpression(),
                scope.texV.toExpression(),
                scope.alpha.toExpression(),
                scope.red.toExpression(),
                scope.green.toExpression(),
                scope.blue.toExpression(),
                scope.width.toExpression(),
                0,
                path?.id ?: 0,
            )
        )
    }

    override fun remoteMesh2DValues(
        verts: FloatArray,
        indices: IntArray?,
        uv: FloatArray?,
        colors: IntArray?,
        halfFloat: Boolean,
        layout: RcMeshLayout,
        uCount: Int,
        vCount: Int,
    ): RcMesh =
        RcMesh(
            writer.addMesh2DValues(
                indices ?: IntArray(verts.size / 2) { it },
                verts,
                uv,
                colors,
                halfFloat,
                layout.value,
                uCount,
                vCount,
            )
        )

    override fun remoteMesh2DAntialias(
        layout: RcMeshLayout,
        uCount: Int,
        vCount: Int,
        antialiasWidth: RcFloat,
        path: RcPath?,
        block: RcMesh2DAntialiasScope.() -> RcMeshColor,
    ): RcMesh {
        val scope = RcMesh2DAntialiasScope(writer)
        val color = scope.block()
        return RcMesh(
            writer.addMesh2DAntialias(
                layout.value,
                uCount,
                vCount,
                scope.x.toExpression(),
                scope.y.toExpression(),
                scope.texU.toExpression(),
                scope.texV.toExpression(),
                color.alpha.toExpression(),
                color.red.toExpression(),
                color.green.toExpression(),
                color.blue.toExpression(),
                scope.width.toExpression(),
                // One wire float: a literal, or the NaN id of a variable the mesh listens to.
                antialiasWidth.withWriter(writer).toFloat(),
                path?.id ?: 0,
            )
        )
    }

    override fun remoteMesh2DValuesAntialias(
        verts: FloatArray,
        colors: IntArray,
        layout: RcMeshLayout,
        uCount: Int,
        vCount: Int,
        antialiasWidth: RcFloat,
        indices: IntArray?,
        uv: FloatArray?,
        halfFloat: Boolean,
    ): RcMesh =
        RcMesh(
            writer.addMesh2DValuesAntialias(
                // The layout has to describe the vertices for the skirt anyway, so it can wire
                // them too.
                indices
                    ?: IntArray(Mesh2DGenerator.indexCount(layout.value, uCount, vCount)).also {
                        Mesh2DGenerator.generateIndices(layout.value, uCount, vCount, it)
                    },
                verts,
                uv,
                colors,
                halfFloat,
                layout.value,
                uCount,
                vCount,
                antialiasWidth.withWriter(writer).toFloat(),
            )
        )

    override fun remoteMesh2DPathStrip(
        path: RcPath,
        segments: Int,
        widths: FloatArray,
        positions: FloatArray?,
    ): RcMesh = RcMesh(writer.addMesh2DPathStrip(path.id, segments, widths, positions))

    override fun remoteMesh2DPathStrip(
        path: RcPath,
        segments: Int,
        widths: List<RcFloat>,
        positions: List<RcFloat>?,
    ): RcMesh =
        RcMesh(
            writer.addMesh2DPathStrip(
                path.id,
                segments,
                // Each control point collapses to one wire float: a literal, or the NaN id of a
                // variable the mesh then listens to.
                FloatArray(widths.size) { widths[it].withWriter(writer).toFloat() },
                positions?.let { p -> FloatArray(p.size) { p[it].withWriter(writer).toFloat() } },
            )
        )

    override fun remoteMesh2DRoundStrip(
        path: RcPath,
        segments: Int,
        widths: FloatArray,
        positions: FloatArray?,
    ): RcMesh = RcMesh(writer.addMesh2DRoundStrip(path.id, segments, widths, positions))

    override fun remoteMesh2DRoundStrip(
        path: RcPath,
        segments: Int,
        widths: List<RcFloat>,
        positions: List<RcFloat>?,
    ): RcMesh =
        RcMesh(
            writer.addMesh2DRoundStrip(
                path.id,
                segments,
                FloatArray(widths.size) { widths[it].withWriter(writer).toFloat() },
                positions?.let { p -> FloatArray(p.size) { p[it].withWriter(writer).toFloat() } },
            )
        )

    internal fun <S : RcScope> runConditionalOperations(
        scope: S,
        op: RcConditionOp,
        a: RcFloat,
        b: RcFloat,
        content: S.() -> Unit,
    ) {
        writer.conditionalOperations(
            op.value.toByte(),
            a.withWriter(writer).toFloat(),
            b.withWriter(writer).toFloat(),
        )
        scope.content()
        writer.endConditionalOperations()
    }

    override fun <S : RcScope> S.ifTrue(condition: RcCondition, block: S.() -> Unit) {
        this@RcScopeImpl.runConditionalOperations(
            this,
            condition.op,
            condition.a,
            condition.b,
            block,
        )
    }

    override fun createParticles(
        variables: FloatArray,
        initialExpressions: List<RcFloat>,
        particleCount: Int,
    ): RcFloat {
        val initialExprArrays = Array(initialExpressions.size) { initialExpressions[it].toArray() }
        return RcFloat(writer, writer.createParticles(variables, initialExprArrays, particleCount))
    }

    override fun particlesLoop(
        id: RcFloat,
        restart: RcFloat?,
        expressions: List<RcFloat>,
        block: RcCanvasScope.() -> Unit,
    ) {
        val restartArray = restart?.toArray()
        val exprArrays = Array(expressions.size) { expressions[it].toArray() }
        writer.particlesLoop(
            id.withWriter(writer).toFloat(),
            restartArray,
            exprArrays,
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            },
        )
    }

    override fun particlesLoopVec(
        id: RcFloat,
        restart: RcFloat?,
        entries: List<RcParticleValue>,
        block: RcCanvasScope.() -> Unit,
    ) {
        val restartArray = restart?.toArray()
        val dims = IntArray(entries.size)
        val exprArrays = particleValueArrays(entries, dims)
        writer.particlesLoop(
            id.withWriter(writer).toFloat(),
            restartArray,
            exprArrays,
            dims,
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            },
        )
    }

    /** The RPN of each particle value, with its dimensionality written to [dims]. */
    private fun particleValueArrays(
        values: List<RcParticleValue>,
        dims: IntArray,
    ): Array<FloatArray> =
        Array(values.size) { i ->
            when (val v = values[i]) {
                is RcVec -> {
                    dims[i] = v.dim
                    v.toArray()
                }
                is RcFloat -> {
                    dims[i] = 1
                    v.toArray()
                }
            }
        }

    override fun particlesComparison(
        id: RcFloat,
        min: RcFloat,
        max: RcFloat,
        condition: (RcParticleComparisonScope.() -> RcFloat)?,
        then1: (RcParticleComparisonScope.() -> List<RcFloat>)?,
        then2: (RcParticleComparisonScope.() -> List<RcFloat>)?,
        flags: RcParticleComparisonFlags,
        block: RcCanvasScope.() -> Unit,
    ) {
        val minVal = min.withWriter(writer).toFloat()
        val maxVal = max.withWriter(writer).toFloat()
        val condArray = condition?.invoke(RcParticleComparisonScopeImpl)?.toArray()
        val then1Arrays =
            then1?.invoke(RcParticleComparisonScopeImpl)?.let { list ->
                Array(list.size) { list[it].toArray() }
            }
        val then2Arrays =
            then2?.invoke(RcParticleComparisonScopeImpl)?.let { list ->
                Array(list.size) { list[it].toArray() }
            }
        writer.particlesComparison(
            id.withWriter(writer).toFloat(),
            flags.value.toShort(),
            minVal,
            maxVal,
            condArray,
            then1Arrays,
            then2Arrays,
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            },
        )
    }

    override fun particlesComparisonVec(
        id: RcFloat,
        min: RcFloat,
        max: RcFloat,
        condition: (RcParticleComparisonScope.() -> RcFloat)?,
        thenFirstParticle: (RcParticleComparisonScope.() -> List<RcParticleValue>)?,
        thenSecondParticle: (RcParticleComparisonScope.() -> List<RcParticleValue>)?,
        flags: RcParticleComparisonFlags,
        block: RcCanvasScope.() -> Unit,
    ) {
        val minVal = min.withWriter(writer).toFloat()
        val maxVal = max.withWriter(writer).toFloat()
        val condArray = condition?.invoke(RcParticleComparisonScopeImpl)?.toArray()
        val then1Values = thenFirstParticle?.invoke(RcParticleComparisonScopeImpl) ?: emptyList()
        val then2Values = thenSecondParticle?.invoke(RcParticleComparisonScopeImpl) ?: emptyList()
        val dims1 = IntArray(then1Values.size)
        val dims2 = IntArray(then2Values.size)
        val then1Arrays = particleValueArrays(then1Values, dims1)
        val then2Arrays = particleValueArrays(then2Values, dims2)
        writer.particlesComparison(
            id.withWriter(writer).toFloat(),
            flags.value.toShort(),
            minVal,
            maxVal,
            condArray,
            then1Arrays,
            then2Arrays,
            dims1,
            dims2,
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            },
        )
    }

    override fun particlesComparison(
        id: RcFloat,
        min: RcFloat,
        max: RcFloat,
        condition: RcFloat?,
        then: List<RcFloat>?,
        flags: RcParticleComparisonFlags,
        block: RcCanvasScope.() -> Unit,
    ) {
        val minVal = min.withWriter(writer).toFloat()
        val maxVal = max.withWriter(writer).toFloat()
        val condArray = condition?.toArray()
        val thenArrays = then?.let { list -> Array(list.size) { list[it].toArray() } }
        writer.particlesComparison(
            id.withWriter(writer).toFloat(),
            flags.value.toShort(),
            minVal,
            maxVal,
            condArray,
            thenArrays,
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            },
        )
    }

    override fun impulse(duration: RcFloat, start: RcFloat, block: RcImpulseScope.() -> Unit) {
        writer.impulse(
            duration.withWriter(writer).toFloat(),
            start.withWriter(writer).toFloat(),
            object : Runnable {
                override fun run() {
                    RcImpulseScopeImpl(writer).block()
                }
            },
        )
    }

    override fun impulseProcess(block: RcImpulseScope.() -> Unit) {
        writer.impulseProcess(
            object : Runnable {
                override fun run() {
                    RcImpulseScopeImpl(writer).block()
                }
            }
        )
    }

    override fun runAction(block: RcRunActionScope.() -> Unit) {
        writer.startRunActions()
        val scope = RcActionScopeImpl()
        scope.block()
        val actions = scope.build(writer)
        actions.forEach { writer.addAction(it) }
        writer.endRunActions()
    }

    override fun <S : RcScope> S.skip(kind: RcSkipKind, value: Int, block: S.() -> Unit) {
        val offset = this@RcScopeImpl.writer.beginSkip(kind.value.toShort(), value)
        this.block()
        this@RcScopeImpl.writer.endSkip(offset)
    }

    override fun <S : RcScope> S.loop(
        start: RcFloat,
        step: Float,
        end: RcFloat,
        block: S.(RcFloat) -> Unit,
    ) {
        val w = this@RcScopeImpl.writer
        val indexId = w.textCreateId("index")
        val from: Float = start.withWriter(w).toFloat()
        val until: Float = end.withWriter(w).toFloat()
        w.loop(indexId, from, step, until) {
            val v = androidx.compose.remote.creation.RFloat(w, floatArrayOf(Utils.asNan(indexId)))
            this.block(RcFloat(w, v.array))
        }
    }

    override fun <S : RcScope> S.loop(
        start: RcFloat,
        step: RcFloat,
        end: RcFloat,
        block: S.(RcFloat) -> Unit,
    ) {
        val w = this@RcScopeImpl.writer
        val indexId = w.textCreateId("index")
        val from: Float = start.withWriter(w).toFloat()
        val stepF: Float = step.withWriter(w).toFloat()
        val until: Float = end.withWriter(w).toFloat()
        w.loop(indexId, from, stepF, until) {
            val v = androidx.compose.remote.creation.RFloat(w, floatArrayOf(Utils.asNan(indexId)))
            this.block(RcFloat(w, v.array))
        }
    }

    override fun deltaTime(): RcFloat = RcFloat(writer, floatArrayOf(FLOAT_ANIMATION_DELTA_TIME))

    override fun remotePath(x: Float, y: Float): RcDynamicPath =
        RcDynamicPath(writer.pathCreate(x, y))

    override fun particleIndex(): RcFloat = writer.index()

    override fun RcDynamicPath.lineTo(x: Float, y: Float) {
        writer.pathAppendLineTo(id, x, y)
    }

    override fun RcDynamicPath.moveTo(x: Float, y: Float) {
        writer.pathAppendMoveTo(id, x, y)
    }

    override fun RcDynamicPath.quadTo(x1: Float, y1: Float, x2: Float, y2: Float) {
        writer.pathAppendQuadTo(id, x1, y1, x2, y2)
    }

    override fun RcDynamicPath.cubicTo(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        x3: Float,
        y3: Float,
    ) {
        writer.pathAppendCubicTo(id, x1, y1, x2, y2, x3, y3)
    }

    override fun RcDynamicPath.arcTo(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startAngle: Float,
        sweepAngle: Float,
        forceMoveTo: Boolean,
    ) {
        val rx = kotlin.math.abs(right - left) / 2.0f
        val ry = kotlin.math.abs(bottom - top) / 2.0f
        if (rx == 0f || ry == 0f || sweepAngle == 0f) {
            return
        }
        val cx = (left + right) / 2.0f
        val cy = (top + bottom) / 2.0f
        val startRad = Math.toRadians(startAngle.toDouble())
        val sweepRad = Math.toRadians(sweepAngle.toDouble())

        val startX = cx + rx * kotlin.math.cos(startRad)
        val startY = cy + ry * kotlin.math.sin(startRad)

        if (forceMoveTo) {
            moveTo(startX.toFloat(), startY.toFloat())
        } else {
            lineTo(startX.toFloat(), startY.toFloat())
        }

        val segments =
            kotlin.math.max(
                1,
                kotlin.math.ceil(kotlin.math.abs(sweepRad) / (Math.PI / 2.0)).toInt(),
            )
        for (i in 0 until segments) {
            val s1 = startRad + i * sweepRad / segments
            val s2 = startRad + (i + 1) * sweepRad / segments

            val t = 4.0 / 3.0 * kotlin.math.tan((s2 - s1) / 4.0)

            val xstart = cx + rx * kotlin.math.cos(s1)
            val ystart = cy + ry * kotlin.math.sin(s1)

            val xend = cx + rx * kotlin.math.cos(s2)
            val yend = cy + ry * kotlin.math.sin(s2)

            val cp1x = xstart - t * rx * kotlin.math.sin(s1)
            val cp1y = ystart + t * ry * kotlin.math.cos(s1)

            val cp2x = xend + t * rx * kotlin.math.sin(s2)
            val cp2y = yend - t * ry * kotlin.math.cos(s2)

            cubicTo(
                cp1x.toFloat(),
                cp1y.toFloat(),
                cp2x.toFloat(),
                cp2y.toFloat(),
                xend.toFloat(),
                yend.toFloat(),
            )
        }
    }

    override fun RcDynamicPath.arcTo(
        x0: Float,
        y0: Float,
        rx: Float,
        ry: Float,
        angle: Float,
        largeArc: Boolean,
        sweep: Boolean,
        x1: Float,
        y1: Float,
    ) {
        if (rx == 0f || ry == 0f) {
            lineTo(x1, y1)
            return
        }
        val alpha = Math.toRadians(angle.toDouble())
        val cosAlpha = kotlin.math.cos(alpha)
        val sinAlpha = kotlin.math.sin(alpha)

        val dx = (x0 - x1).toDouble() / 2.0
        val dy = (y0 - y1).toDouble() / 2.0
        val x1_ = cosAlpha * dx + sinAlpha * dy
        val y1_ = -sinAlpha * dx + cosAlpha * dy

        var rx_ = kotlin.math.abs(rx.toDouble())
        var ry_ = kotlin.math.abs(ry.toDouble())
        val check = (x1_ * x1_) / (rx_ * rx_) + (y1_ * y1_) / (ry_ * ry_)
        if (check > 1.0) {
            val s = kotlin.math.sqrt(check)
            rx_ *= s
            ry_ *= s
        }

        val sign = if (largeArc == sweep) -1.0 else 1.0
        val numerator = (rx_ * rx_ * ry_ * ry_) - (rx_ * rx_ * y1_ * y1_) - (ry_ * ry_ * x1_ * x1_)
        val denominator = (rx_ * rx_ * y1_ * y1_) + (ry_ * ry_ * x1_ * x1_)
        val root = kotlin.math.sqrt(kotlin.math.max(0.0, numerator / denominator))
        val cx_ = sign * root * rx_ * y1_ / ry_
        val cy_ = -sign * root * ry_ * x1_ / rx_

        val cx = cosAlpha * cx_ - sinAlpha * cy_ + (x0 + x1) / 2.0
        val cy = sinAlpha * cx_ + cosAlpha * cy_ + (y0 + y1) / 2.0

        val theta1 = kotlin.math.atan2((y1_ - cy_) / ry_, (x1_ - cx_) / rx_)
        var dTheta = kotlin.math.atan2((-y1_ - cy_) / ry_, (-x1_ - cx_) / rx_) - theta1

        if (sweep && dTheta < 0) {
            dTheta += 2 * Math.PI
        } else if (!sweep && dTheta > 0) {
            dTheta -= 2 * Math.PI
        }

        val segments =
            kotlin.math.max(1, kotlin.math.ceil(kotlin.math.abs(dTheta) / (Math.PI / 2.0)).toInt())
        for (i in 0 until segments) {
            val s1 = theta1 + i * dTheta / segments
            val s2 = theta1 + (i + 1) * dTheta / segments

            val t = 4.0 / 3.0 * kotlin.math.tan((s2 - s1) / 4.0)

            val xstart =
                cosAlpha * rx_ * kotlin.math.cos(s1) - sinAlpha * ry_ * kotlin.math.sin(s1) + cx
            val ystart =
                sinAlpha * rx_ * kotlin.math.cos(s1) + cosAlpha * ry_ * kotlin.math.sin(s1) + cy

            val xend =
                cosAlpha * rx_ * kotlin.math.cos(s2) - sinAlpha * ry_ * kotlin.math.sin(s2) + cx
            val yend =
                sinAlpha * rx_ * kotlin.math.cos(s2) + cosAlpha * ry_ * kotlin.math.sin(s2) + cy

            val cp1x =
                xstart +
                    t *
                        (-cosAlpha * rx_ * kotlin.math.sin(s1) -
                            sinAlpha * ry_ * kotlin.math.cos(s1))
            val cp1y =
                ystart +
                    t *
                        (-sinAlpha * rx_ * kotlin.math.sin(s1) +
                            cosAlpha * ry_ * kotlin.math.cos(s1))

            val cp2x =
                xend -
                    t *
                        (-cosAlpha * rx_ * kotlin.math.sin(s2) -
                            sinAlpha * ry_ * kotlin.math.cos(s2))
            val cp2y =
                yend -
                    t *
                        (-sinAlpha * rx_ * kotlin.math.sin(s2) +
                            cosAlpha * ry_ * kotlin.math.cos(s2))

            cubicTo(
                cp1x.toFloat(),
                cp1y.toFloat(),
                cp2x.toFloat(),
                cp2y.toFloat(),
                xend.toFloat(),
                yend.toFloat(),
            )
        }
    }

    override fun RcDynamicPath.arcTo(
        rx: Float,
        ry: Float,
        angle: Float,
        largeArc: Boolean,
        sweep: Boolean,
        x: Float,
        y: Float,
    ) {
        arcTo(0f, 0f, rx, ry, angle, largeArc, sweep, x, y)
    }

    override fun RcDynamicPath.toPath(): RcPath {
        return RcPath(id)
    }

    override fun RcDynamicPath.close() {
        writer.pathAppendClose(id)
    }

    override fun RcDynamicPath.reset() {
        writer.pathAppendReset(id)
    }

    override fun remoteIntArray(array: IntArray): RcFloat = RcFloat(writer, writer.addList(array))

    override fun remoteDynamicFloatArray(size: Float): RcFloat =
        RcFloat(writer, writer.addDynamicFloatArray(size))

    override fun remoteFloatList(values: FloatArray): RcFloat =
        RcFloat(writer, writer.addFloatList(values))

    override fun remoteFloatMap(keys: List<String>, values: FloatArray): RcFloat =
        RcFloat(writer, writer.addFloatMap(keys.toTypedArray(), values))

    override fun setArrayValue(array: RcFloat, index: RcFloat, value: RcFloat) {
        val arrayId = Utils.idFromNan(array.id)
        val indexVal = index.withWriter(writer).toFloat()
        val valueVal = value.withWriter(writer).toFloat()
        writer.setArrayValue(arrayId, indexVal, valueVal)
    }

    override fun componentContentWidth(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentContentWidthValue())
    }

    override fun componentContentHeight(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentContentHeightValue())
    }

    override fun componentX(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentXValue())
    }

    override fun componentY(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentYValue())
    }

    override fun componentRootX(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentRootXValue())
    }

    override fun componentRootY(): RcFloat {
        return RcFloat(this.writer, this.writer.addComponentRootYValue())
    }

    override fun rand(): RcFloat {
        return RcFloat(this.writer, Rc.FloatExpression.RAND)
    }

    override fun index(): RcFloat {
        return RcFloat(this.writer, Rc.FloatExpression.VAR1)
    }

    override fun scene3D(block: RcScene3DScope.() -> Unit) {
        RcScene3DScopeImpl(writer).block()
    }
}

private class RcDataMapScopeImpl(private val entries: MutableList<RemoteComposeWriter.DataMap>) :
    RcDataMapScope {
    override fun string(key: String, value: String) {
        entries.add(RemoteComposeWriter.map(key, value))
    }

    override fun int(key: String, value: Int) {
        entries.add(RemoteComposeWriter.map(key, value))
    }

    override fun long(key: String, value: Long) {
        entries.add(RemoteComposeWriter.map(key, value))
    }

    override fun float(key: String, value: Float) {
        entries.add(RemoteComposeWriter.map(key, value))
    }

    override fun boolean(key: String, value: Boolean) {
        entries.add(RemoteComposeWriter.map(key, value))
    }
}

private class RcMacroArgsScopeImpl(private val writer: RemoteComposeWriter) : RcMacroArgsScope {
    val argIdByName: MutableMap<String, Int> = LinkedHashMap()
    val blocksByName: MutableMap<String, RcScope.() -> Unit> = LinkedHashMap()

    override fun text(name: String, value: RcText) {
        argIdByName[name] = value.id
    }

    override fun text(name: String, value: String) {
        argIdByName[name] = writer.addText(value)
    }

    override fun float(name: String, value: RcFloat) {
        val f = value.withWriter(writer).toFloat()
        argIdByName[name] =
            if (f.isNaN()) Utils.idFromNan(f) else Utils.idFromNan(writer.addFloatConstant(f))
    }

    override fun float(name: String, value: Float) {
        argIdByName[name] = Utils.idFromNan(writer.addFloatConstant(value))
    }

    override fun int(name: String, value: RcInteger) {
        argIdByName[name] = value.toRawInt()
    }

    override fun int(name: String, value: Int) {
        argIdByName[name] = (writer.addInteger(value) % 0x100000000L).toInt()
    }

    override fun color(name: String, value: RcColor) {
        argIdByName[name] = value.id
    }

    override fun color(name: String, value: RcColorValue) {
        argIdByName[name] = writer.addColor(value.color)
    }

    override fun image(name: String, value: RcImage) {
        argIdByName[name] = value.id
    }

    override fun block(name: String, content: RcScope.() -> Unit) {
        blocksByName[name] = content
    }
}

private class RcImpulseScopeImpl(writer: RemoteComposeWriter) :
    RcCanvasScopeImpl(writer), RcImpulseScope {
    override fun process(block: RcCanvasScope.() -> Unit) {
        writer.impulseProcess(
            object : Runnable {
                override fun run() {
                    RcCanvasScopeImpl(writer).block()
                }
            }
        )
    }
}

private class RcBoxScopeImpl(writer: RemoteComposeWriter) : RcScopeImpl(writer), RcBoxScope

private class RcColumnScopeImpl(writer: RemoteComposeWriter) : RcScopeImpl(writer), RcColumnScope {
    override fun Modifier.weight(weight: Float): Modifier =
        then(WeightModifier(weight, vertical = true))
}

private class RcRowScopeImpl(writer: RemoteComposeWriter) : RcScopeImpl(writer), RcRowScope {
    override fun Modifier.weight(weight: Float): Modifier =
        then(WeightModifier(weight, vertical = false))
}

private class RcFlowScopeImpl(writer: RemoteComposeWriter) : RcScopeImpl(writer), RcFlowScope {
    override fun Modifier.weight(weight: Float): Modifier =
        then(WeightModifier(weight, vertical = false))
}

private class RcCollapsibleColumnScopeImpl(writer: RemoteComposeWriter) :
    RcScopeImpl(writer), RcCollapsibleColumnScope {
    override fun Modifier.weight(weight: Float): Modifier =
        then(WeightModifier(weight, vertical = true))
}

private class RcCollapsibleRowScopeImpl(writer: RemoteComposeWriter) :
    RcScopeImpl(writer), RcCollapsibleRowScope {
    override fun Modifier.weight(weight: Float): Modifier =
        then(WeightModifier(weight, vertical = false))
}

internal open class RcCanvasScopeImpl(writer: RemoteComposeWriter) :
    RcScopeImpl(writer), RcCanvasScope {
    override val width: RcFloat
        get() = RcFloat(writer, writer.addComponentWidthValue())

    override val height: RcFloat
        get() = RcFloat(writer, writer.addComponentHeightValue())

    internal val paint: RcPaint
        get() = writer.rcPaint

    override fun save() {
        writer.save()
    }

    override fun restore() {
        writer.restore()
    }

    override fun save(block: RcCanvasScope.() -> Unit) {
        writer.save()
        this.block()
        writer.restore()
    }

    override fun scale(scaleX: Float, scaleY: Float) {
        writer.scale(scaleX, scaleY)
    }

    override fun scale(scaleX: Float, scaleY: Float, centerX: Float, centerY: Float) {
        writer.scale(scaleX, scaleY, centerX, centerY)
    }

    override fun scale(scaleX: RcFloat, scaleY: RcFloat) {
        writer.scale(scaleX.withWriter(writer).toFloat(), scaleY.withWriter(writer).toFloat())
    }

    override fun scale(scaleX: RcFloat, scaleY: RcFloat, centerX: RcFloat, centerY: RcFloat) {
        writer.scale(
            scaleX.withWriter(writer).toFloat(),
            scaleY.withWriter(writer).toFloat(),
            centerX.withWriter(writer).toFloat(),
            centerY.withWriter(writer).toFloat(),
        )
    }

    override fun skew(skewX: Float, skewY: Float) {
        writer.skew(skewX, skewY)
    }

    override fun matrixFromPath(
        path: RcPath,
        fraction: Float,
        vOffset: Float,
        flags: RcMatrixFromPathFlags,
    ) {
        writer.matrixFromPath(path.id, fraction, vOffset, flags.bits)
    }

    override fun matrixFromPath(
        path: RcPath,
        fraction: RcFloat,
        vOffset: RcFloat,
        flags: RcMatrixFromPathFlags,
    ) {
        writer.matrixFromPath(
            path.id,
            fraction.withWriter(writer).toFloat(),
            vOffset.withWriter(writer).toFloat(),
            flags.bits,
        )
    }

    override fun drawRect(left: Float, top: Float, right: Float, bottom: Float) {
        writer.drawRect(left, top, right, bottom)
    }

    override fun drawRect(left: RcFloat, top: RcFloat, right: RcFloat, bottom: RcFloat) {
        writer.drawRect(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
        )
    }

    override fun drawCircle(centerX: Float, centerY: Float, radius: Float) {
        writer.drawCircle(centerX, centerY, radius)
    }

    override fun drawCircle(centerX: RcFloat, centerY: RcFloat, radius: RcFloat) {
        writer.drawCircle(
            centerX.withWriter(writer).toFloat(),
            centerY.withWriter(writer).toFloat(),
            radius.withWriter(writer).toFloat(),
        )
    }

    override fun drawLine(x1: Float, y1: Float, x2: Float, y2: Float) {
        writer.drawLine(x1, y1, x2, y2)
    }

    override fun drawLine(x1: RcFloat, y1: RcFloat, x2: RcFloat, y2: RcFloat) {
        writer.drawLine(
            x1.withWriter(writer).toFloat(),
            y1.withWriter(writer).toFloat(),
            x2.withWriter(writer).toFloat(),
            y2.withWriter(writer).toFloat(),
        )
    }

    override fun drawArc(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startAngle: Float,
        sweepAngle: Float,
    ) {
        writer.drawArc(left, top, right, bottom, startAngle, sweepAngle)
    }

    override fun drawArc(
        left: RcFloat,
        top: RcFloat,
        right: RcFloat,
        bottom: RcFloat,
        startAngle: RcFloat,
        sweepAngle: RcFloat,
    ) {
        writer.drawArc(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
            startAngle.withWriter(writer).toFloat(),
            sweepAngle.withWriter(writer).toFloat(),
        )
    }

    override fun drawSector(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startAngle: Float,
        sweepAngle: Float,
    ) {
        writer.drawSector(left, top, right, bottom, startAngle, sweepAngle)
    }

    override fun drawSector(
        left: RcFloat,
        top: RcFloat,
        right: RcFloat,
        bottom: RcFloat,
        startAngle: RcFloat,
        sweepAngle: RcFloat,
    ) {
        writer.drawSector(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
            startAngle.withWriter(writer).toFloat(),
            sweepAngle.withWriter(writer).toFloat(),
        )
    }

    override fun drawOval(left: Float, top: Float, right: Float, bottom: Float) {
        writer.drawOval(left, top, right, bottom)
    }

    override fun drawOval(left: RcFloat, top: RcFloat, right: RcFloat, bottom: RcFloat) {
        writer.drawOval(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
        )
    }

    override fun drawRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radiusX: Float,
        radiusY: Float,
    ) {
        writer.drawRoundRect(left, top, right, bottom, radiusX, radiusY)
    }

    override fun drawRoundRect(
        left: RcFloat,
        top: RcFloat,
        right: RcFloat,
        bottom: RcFloat,
        radiusX: RcFloat,
        radiusY: RcFloat,
    ) {
        writer.drawRoundRect(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
            radiusX.withWriter(writer).toFloat(),
            radiusY.withWriter(writer).toFloat(),
        )
    }

    override fun drawPath(path: RcPath) {
        writer.drawPath(path.id)
    }

    override fun drawTweenPath(
        path1: RcPath,
        path2: RcPath,
        tween: Float,
        start: Float,
        stop: Float,
    ) {
        writer.drawTweenPath(path1.id, path2.id, tween, start, stop)
    }

    override fun drawTweenPath(
        path1: RcPath,
        path2: RcPath,
        tween: RcFloat,
        start: RcFloat,
        stop: RcFloat,
    ) {
        writer.drawTweenPath(
            path1.id,
            path2.id,
            tween.withWriter(writer).toFloat(),
            start.withWriter(writer).toFloat(),
            stop.withWriter(writer).toFloat(),
        )
    }

    override fun drawTextAnchored(
        text: RcText,
        x: Float,
        y: Float,
        panX: Float,
        panY: Float,
        flags: RcTextAnchorFlags,
    ) {
        writer.drawTextAnchored(text.id, x, y, panX, panY, flags.bits)
    }

    override fun drawTextAnchored(
        text: RcText,
        x: RcFloat,
        y: RcFloat,
        panX: RcFloat,
        panY: RcFloat,
        flags: RcTextAnchorFlags,
    ) {
        writer.drawTextAnchored(
            text.id,
            x.withWriter(writer).toFloat(),
            y.withWriter(writer).toFloat(),
            panX.withWriter(writer).toFloat(),
            panY.withWriter(writer).toFloat(),
            flags.bits,
        )
    }

    override fun drawTextOnPath(text: RcText, path: RcPath, hOffset: Float, vOffset: Float) {
        writer.drawTextOnPath(text.id, path.id, hOffset, vOffset)
    }

    override fun drawTextOnPath(text: RcText, path: RcPath, hOffset: RcFloat, vOffset: RcFloat) {
        writer.drawTextOnPath(
            text.id,
            path.id,
            hOffset.withWriter(writer).toFloat(),
            vOffset.withWriter(writer).toFloat(),
        )
    }

    override fun drawTextOnCircle(
        text: RcText,
        centerX: Float,
        centerY: Float,
        radius: Float,
        startAngle: Float,
        warpRadiusOffset: Float,
        alignment: RcCircleTextAlignment,
        placement: RcCircleTextPlacement,
    ) {
        writer.drawTextOnCircle(
            text.id,
            centerX,
            centerY,
            radius,
            startAngle,
            warpRadiusOffset,
            alignment.toCore(),
            placement.toCore(),
        )
    }

    override fun drawTextOnCircle(
        text: RcText,
        centerX: RcFloat,
        centerY: RcFloat,
        radius: RcFloat,
        startAngle: RcFloat,
        warpRadiusOffset: RcFloat,
        alignment: RcCircleTextAlignment,
        placement: RcCircleTextPlacement,
    ) {
        writer.drawTextOnCircle(
            text.id,
            centerX.withWriter(writer).toFloat(),
            centerY.withWriter(writer).toFloat(),
            radius.withWriter(writer).toFloat(),
            startAngle.withWriter(writer).toFloat(),
            warpRadiusOffset.withWriter(writer).toFloat(),
            alignment.toCore(),
            placement.toCore(),
        )
    }

    override fun drawText(
        text: RcText,
        font: RcBitmapFont,
        start: Int,
        end: Int,
        x: Float,
        y: Float,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapFontTextRun(text.id, font.id, start, end, x, y, glyphSpacing)
    }

    override fun drawText(
        text: RcText,
        font: RcBitmapFont,
        start: Int,
        end: Int,
        x: RcFloat,
        y: RcFloat,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapFontTextRun(
            text.id,
            font.id,
            start,
            end,
            x.withWriter(writer).toFloat(),
            y.withWriter(writer).toFloat(),
            glyphSpacing,
        )
    }

    override fun drawTextOnPath(
        text: RcText,
        font: RcBitmapFont,
        path: RcPath,
        start: Int,
        end: Int,
        yOffset: Float,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapFontTextRunOnPath(
            text.id,
            font.id,
            path.id,
            start,
            end,
            yOffset,
            glyphSpacing,
        )
    }

    override fun drawTextOnPath(
        text: RcText,
        font: RcBitmapFont,
        path: RcPath,
        start: Int,
        end: Int,
        yOffset: RcFloat,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapFontTextRunOnPath(
            text.id,
            font.id,
            path.id,
            start,
            end,
            yOffset.withWriter(writer).toFloat(),
            glyphSpacing,
        )
    }

    override fun drawTextAnchored(
        text: RcText,
        font: RcBitmapFont,
        start: Float,
        end: Float,
        x: Float,
        y: Float,
        panX: Float,
        panY: Float,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapTextAnchored(text.id, font.id, start, end, x, y, panX, panY, glyphSpacing)
    }

    override fun drawTextAnchored(
        text: RcText,
        font: RcBitmapFont,
        start: RcFloat,
        end: RcFloat,
        x: RcFloat,
        y: RcFloat,
        panX: RcFloat,
        panY: RcFloat,
        glyphSpacing: Float,
    ) {
        writer.drawBitmapTextAnchored(
            text.id,
            font.id,
            start.withWriter(writer).toFloat(),
            end.withWriter(writer).toFloat(),
            x.withWriter(writer).toFloat(),
            y.withWriter(writer).toFloat(),
            panX.withWriter(writer).toFloat(),
            panY.withWriter(writer).toFloat(),
            glyphSpacing,
        )
    }

    override fun drawBitmap(image: RcImage, left: Float, top: Float, right: Float, bottom: Float) {
        writer.drawBitmap(image.id, left, top, right, bottom, null)
    }

    override fun drawBitmap(image: RcImage, left: Float, top: Float) {
        writer.drawBitmap(image.id, left, top, null)
    }

    override fun drawBitmap(
        image: RcImage,
        left: RcFloat,
        top: RcFloat,
        right: RcFloat,
        bottom: RcFloat,
    ) {
        writer.drawBitmap(
            image.id,
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
            null,
        )
    }

    override fun drawScaledBitmap(
        image: RcImage,
        srcLeft: Float,
        srcTop: Float,
        srcRight: Float,
        srcBottom: Float,
        dstLeft: Float,
        dstTop: Float,
        dstRight: Float,
        dstBottom: Float,
        scaleType: RcContentScale,
        scaleFactor: Float,
        contentDescription: String?,
    ) {
        writer.drawScaledBitmap(
            image.id,
            srcLeft,
            srcTop,
            srcRight,
            srcBottom,
            dstLeft,
            dstTop,
            dstRight,
            dstBottom,
            scaleType.value,
            scaleFactor,
            contentDescription,
        )
    }

    override fun drawScaledBitmap(
        image: RcImage,
        srcLeft: RcFloat,
        srcTop: RcFloat,
        srcRight: RcFloat,
        srcBottom: RcFloat,
        dstLeft: RcFloat,
        dstTop: RcFloat,
        dstRight: RcFloat,
        dstBottom: RcFloat,
        scaleType: RcContentScale,
        scaleFactor: RcFloat,
        contentDescription: String?,
    ) {
        writer.drawScaledBitmap(
            image.id,
            srcLeft.withWriter(writer).toFloat(),
            srcTop.withWriter(writer).toFloat(),
            srcRight.withWriter(writer).toFloat(),
            srcBottom.withWriter(writer).toFloat(),
            dstLeft.withWriter(writer).toFloat(),
            dstTop.withWriter(writer).toFloat(),
            dstRight.withWriter(writer).toFloat(),
            dstBottom.withWriter(writer).toFloat(),
            scaleType.value,
            scaleFactor.withWriter(writer).toFloat(),
            contentDescription,
        )
    }

    override fun drawMesh2D(mesh: RcMesh, image: RcImage?, blend: RcMeshBlend?) {
        // Untextured meshes have only their vertex colours; textured ones modulate by default,
        // which is what makes a tinted bitmap the no-argument case.
        val resolved = blend ?: if (image == null) RcMeshBlend.ColorsOnly else RcMeshBlend.Modulate
        writer.drawMesh2D(mesh.id, resolved.value, image?.id ?: DrawMesh2D.NO_IMAGE)
    }

    override fun matrixFromMesh2D(mesh: RcMesh, u: Float, v: Float, apply: RcMeshMatrix) {
        writer.matrixFromMesh2D(mesh.id, u, v, apply.value)
    }

    override fun matrixFromMesh2D(mesh: RcMesh, u: RcFloat, v: RcFloat, apply: RcMeshMatrix) {
        writer.matrixFromMesh2D(
            mesh.id,
            u.withWriter(writer).toFloat(),
            v.withWriter(writer).toFloat(),
            apply.value,
        )
    }

    override fun clipRect(left: Float, top: Float, right: Float, bottom: Float) {
        writer.clipRect(left, top, right, bottom)
    }

    override fun clipRect(left: RcFloat, top: RcFloat, right: RcFloat, bottom: RcFloat) {
        writer.clipRect(
            left.withWriter(writer).toFloat(),
            top.withWriter(writer).toFloat(),
            right.withWriter(writer).toFloat(),
            bottom.withWriter(writer).toFloat(),
        )
    }

    override fun rotate(angle: Float) {
        writer.rotate(angle)
    }

    override fun rotate(angle: RcFloat) {
        writer.rotate(angle.withWriter(writer).toFloat())
    }

    override fun rotate(angle: Float, centerX: Float, centerY: Float) {
        writer.rotate(angle, centerX, centerY)
    }

    override fun rotate(angle: RcFloat, centerX: RcFloat, centerY: RcFloat) {
        writer.rotate(
            angle.withWriter(writer).toFloat(),
            centerX.withWriter(writer).toFloat(),
            centerY.withWriter(writer).toFloat(),
        )
    }

    override fun translate(x: Float, y: Float) {
        writer.translate(x, y)
    }

    override fun translate(x: RcFloat, y: RcFloat) {
        writer.translate(x.withWriter(writer).toFloat(), y.withWriter(writer).toFloat())
    }

    override fun clipPath(path: RcPath) {
        writer.addClipPath(path.id)
    }

    override fun addTouch(
        defaultValue: RcFloat,
        min: RcFloat,
        max: RcFloat,
        expression: RcFloat,
        stopMode: RcTouchStopMode,
        velocity: RcFloat,
        notchHaptic: RcHaptic,
        notches: FloatArray?,
        easing: FloatArray?,
    ): RcFloat {
        return RcFloat(
            writer,
            writer.addTouch(
                defaultValue.withWriter(writer).toFloat(),
                min.withWriter(writer).toFloat(),
                max.withWriter(writer).toFloat(),
                stopMode.value,
                velocity.withWriter(writer).toFloat(),
                notchHaptic.value,
                notches,
                easing,
                *expression.withWriter(writer).toArray(),
            ),
        )
    }
}

internal class RcScene3DScopeImpl(private val writer: RemoteComposeWriter) : RcScene3DScope {

    private val writer3D = writer.rc3DWriter

    // Lights accumulate and are flushed as one SetLights3D op on the next drawMesh (so the
    // public
    // directionalLight/pointLight/clearLights API stays per-light while the wire uses a single
    // op).
    private val lightTypes = mutableListOf<Int>()
    private val lightColors = mutableListOf<Int>()
    private val lightParams = mutableListOf<Float>()
    private var lightsDirty = false

    private fun flushLights() {
        if (!lightsDirty) return
        writer3D.setLights3D(
            lightTypes.toIntArray(),
            lightColors.toIntArray(),
            lightParams.toFloatArray(),
        )
        lightsDirty = false
    }

    override fun defineMesh(
        id: Int,
        indices: IntArray,
        verts: FloatArray,
        normals: FloatArray?,
        uv: FloatArray?,
    ): RcMesh {
        writer3D.defineMesh3D(id, indices, verts, normals, uv)
        return RcMesh(id)
    }

    override fun perspectiveCamera(
        fovYRad: Float,
        aspect: Float,
        near: Float,
        far: Float,
        eye: FloatArray,
        center: FloatArray,
        up: FloatArray,
    ) {
        require(eye.size == 3) { "eye must be 3 floats" }
        require(center.size == 3) { "center must be 3 floats" }
        require(up.size == 3) { "up must be 3 floats" }
        writer3D.setCamera3D(
            androidx.compose.remote.core.Paint3DContext.PROJECTION_PERSPECTIVE,
            floatArrayOf(fovYRad, aspect, near, far),
            floatArrayOf(
                eye[0],
                eye[1],
                eye[2],
                center[0],
                center[1],
                center[2],
                up[0],
                up[1],
                up[2],
            ),
        )
    }

    override fun orthoCamera(
        left: Float,
        right: Float,
        bottom: Float,
        top: Float,
        near: Float,
        far: Float,
        eye: FloatArray,
        center: FloatArray,
        up: FloatArray,
    ) {
        require(eye.size == 3) { "eye must be 3 floats" }
        require(center.size == 3) { "center must be 3 floats" }
        require(up.size == 3) { "up must be 3 floats" }
        writer3D.setCamera3D(
            androidx.compose.remote.core.Paint3DContext.PROJECTION_ORTHO,
            floatArrayOf(left, right, bottom, top, near, far),
            floatArrayOf(
                eye[0],
                eye[1],
                eye[2],
                center[0],
                center[1],
                center[2],
                up[0],
                up[1],
                up[2],
            ),
        )
    }

    override fun perspectiveCamera(
        fovYRad: RcFloat,
        aspect: Float,
        near: Float,
        far: Float,
        eye: Array<RcFloat>,
        center: Array<RcFloat>,
        up: FloatArray,
    ) {
        require(eye.size == 3) { "eye must be 3 RcFloats" }
        require(center.size == 3) { "center must be 3 RcFloats" }
        require(up.size == 3) { "up must be 3 floats" }
        writer3D.setCamera3D(
            androidx.compose.remote.core.Paint3DContext.PROJECTION_PERSPECTIVE,
            floatArrayOf(fovYRad.withWriter(writer).toFloat(), aspect, near, far),
            floatArrayOf(
                eye[0].withWriter(writer).toFloat(),
                eye[1].withWriter(writer).toFloat(),
                eye[2].withWriter(writer).toFloat(),
                center[0].withWriter(writer).toFloat(),
                center[1].withWriter(writer).toFloat(),
                center[2].withWriter(writer).toFloat(),
                up[0],
                up[1],
                up[2],
            ),
        )
    }

    override fun identity() {
        writer3D.matrix3DOp(RcMatrix3D.IDENTITY, FloatArray(0))
    }

    override fun translate(x: Float, y: Float, z: Float) {
        writer3D.matrix3DOp(RcMatrix3D.TRANSLATE, floatArrayOf(x, y, z))
    }

    override fun translate(x: RcFloat, y: RcFloat, z: RcFloat) {
        writer3D.matrix3DOp(
            RcMatrix3D.TRANSLATE,
            floatArrayOf(
                x.withWriter(writer).toFloat(),
                y.withWriter(writer).toFloat(),
                z.withWriter(writer).toFloat(),
            ),
        )
    }

    override fun scale(x: Float, y: Float, z: Float) {
        writer3D.matrix3DOp(RcMatrix3D.SCALE, floatArrayOf(x, y, z))
    }

    override fun scale(s: RcFloat) {
        val v = s.withWriter(writer).toFloat()
        writer3D.matrix3DOp(RcMatrix3D.SCALE, floatArrayOf(v, v, v))
    }

    override fun scale(x: RcFloat, y: RcFloat, z: RcFloat) {
        writer3D.matrix3DOp(
            RcMatrix3D.SCALE,
            floatArrayOf(
                x.withWriter(writer).toFloat(),
                y.withWriter(writer).toFloat(),
                z.withWriter(writer).toFloat(),
            ),
        )
    }

    override fun rotate(angleRad: Float, ax: Float, ay: Float, az: Float) {
        writer3D.matrix3DOp(RcMatrix3D.ROTATE_AXIS, floatArrayOf(angleRad, ax, ay, az))
    }

    override fun rotate(angleRad: RcFloat, ax: Float, ay: Float, az: Float) {
        writer3D.matrix3DOp(
            RcMatrix3D.ROTATE_AXIS,
            floatArrayOf(angleRad.withWriter(writer).toFloat(), ax, ay, az),
        )
    }

    override fun rotate(angleRad: RcFloat, ax: RcFloat, ay: RcFloat, az: RcFloat) {
        writer3D.matrix3DOp(
            RcMatrix3D.ROTATE_AXIS,
            floatArrayOf(
                angleRad.withWriter(writer).toFloat(),
                ax.withWriter(writer).toFloat(),
                ay.withWriter(writer).toFloat(),
                az.withWriter(writer).toFloat(),
            ),
        )
    }

    override fun loop(
        start: Float,
        step: Float,
        end: Float,
        block: RcScene3DScope.(RcFloat) -> Unit,
    ) {
        val indexId = writer.textCreateId("index3d")
        writer.loop(indexId, start, step, end) {
            val v =
                androidx.compose.remote.creation.RFloat(
                    writer,
                    floatArrayOf(Utils.asNan(indexId)),
                )
            this@RcScene3DScopeImpl.block(RcFloat(writer, v.array))
        }
    }

    override fun multiply(matrix4: FloatArray) {
        require(matrix4.size == 16) { "matrix4 must be 16 floats" }
        writer3D.matrix3DOp(RcMatrix3D.MULTIPLY, matrix4)
    }

    override fun pushMatrix() {
        writer3D.matrix3DPush()
    }

    override fun popMatrix() {
        writer3D.matrix3DPop()
    }

    override fun drawMesh(mesh: RcMesh, mode: RcMeshMode) {
        flushLights() // emit any pending light changes as a single SetLights3D before this draw
        writer3D.drawMesh3D(mesh.id, mode.value)
    }

    override fun clearDepth() {
        writer3D.clearDepth3D()
    }

    override fun color(argb: Int) {
        writer.rcPaint.setColor(argb)
        writer.rcPaint.commit()
    }

    override fun color(color: RcColor) {
        writer.rcPaint.setColorId(color.id) // -> setColorId: resolved per frame on the player
        writer.rcPaint.commit()
    }

    override fun color(color: RcColorValue) {
        writer.rcPaint.setColor(color.color)
        writer.rcPaint.commit()
    }

    override fun directionalLight(direction: FloatArray, color: Int, intensity: Float) {
        require(direction.size == 3) { "direction must be 3 floats" }
        lightTypes.add(RcLight3D.DIRECTIONAL)
        lightColors.add(color)
        lightParams.add(direction[0])
        lightParams.add(direction[1])
        lightParams.add(direction[2])
        lightParams.add(intensity)
        lightsDirty = true
    }

    override fun pointLight(position: FloatArray, color: Int, intensity: Float) {
        require(position.size == 3) { "position must be 3 floats" }
        lightTypes.add(RcLight3D.POINT)
        lightColors.add(color)
        lightParams.add(position[0])
        lightParams.add(position[1])
        lightParams.add(position[2])
        lightParams.add(intensity)
        lightsDirty = true
    }

    override fun directionalLight(direction: Array<RcFloat>, color: Int, intensity: RcFloat) {
        require(direction.size == 3) { "direction must be 3 RcFloats" }
        lightTypes.add(RcLight3D.DIRECTIONAL)
        lightColors.add(color)
        lightParams.add(direction[0].withWriter(writer).toFloat())
        lightParams.add(direction[1].withWriter(writer).toFloat())
        lightParams.add(direction[2].withWriter(writer).toFloat())
        lightParams.add(intensity.withWriter(writer).toFloat())
        lightsDirty = true
    }

    override fun pointLight(position: Array<RcFloat>, color: Int, intensity: RcFloat) {
        require(position.size == 3) { "position must be 3 RcFloats" }
        lightTypes.add(RcLight3D.POINT)
        lightColors.add(color)
        lightParams.add(position[0].withWriter(writer).toFloat())
        lightParams.add(position[1].withWriter(writer).toFloat())
        lightParams.add(position[2].withWriter(writer).toFloat())
        lightParams.add(intensity.withWriter(writer).toFloat())
        lightsDirty = true
    }

    override fun ambientLight(color: Int, intensity: Float) {
        addAmbientLight(color, intensity)
    }

    override fun ambientLight(color: Int, intensity: RcFloat) {
        addAmbientLight(color, intensity.withWriter(writer).toFloat())
    }

    private fun addAmbientLight(color: Int, intensity: Float) {
        lightTypes.add(RcLight3D.AMBIENT)
        lightColors.add(color)
        // An ambient light has no direction or position: its first three params are unused.
        lightParams.add(0f)
        lightParams.add(0f)
        lightParams.add(0f)
        lightParams.add(intensity)
        lightsDirty = true
    }

    override fun clearLights() {
        lightTypes.clear()
        lightColors.clear()
        lightParams.clear()
        lightsDirty = true
    }

    override fun texture(image: RcImage?) {
        writer3D.setTexture3D(image?.id ?: 0)
    }

    override fun material(specStrength: Float, shininess: Float) {
        writer3D.setMaterial3D(specStrength, shininess)
    }

    override fun material(specStrength: RcFloat, shininess: RcFloat) {
        writer3D.setMaterial3D(
            specStrength.withWriter(writer).toFloat(),
            shininess.withWriter(writer).toFloat(),
        )
    }

    override fun depthBias(constant: Float, slope: Float) {
        writer3D.setDepthBias3D(constant, slope)
    }

    override fun depthBias(constant: RcFloat, slope: RcFloat) {
        writer3D.setDepthBias3D(
            constant.withWriter(writer).toFloat(),
            slope.withWriter(writer).toFloat(),
        )
    }

    override fun meshExpression(
        id: Int,
        type: Int,
        flags: Int,
        params: FloatArray,
        pos: Array<FloatArray>,
        normal: Array<FloatArray>,
        uv: Array<FloatArray>,
    ): RcMesh {
        writer3D.meshExpression(id, type, flags, params, pos, normal, uv)
        return RcMesh(id)
    }

    override fun meshPrimitive(
        id: Int,
        type: Int,
        segments: Float,
        flags: Int,
        params: FloatArray,
    ): RcMesh {
        writer3D.meshPrimitive(id, type, segments, flags, params)
        return RcMesh(id)
    }

    override fun meshPrimitive(
        id: Int,
        type: Int,
        segments: Float,
        flags: Int,
        channels: Array<FloatArray>,
    ): RcMesh {
        writer3D.meshPrimitive(id, type, segments, flags, channels)
        return RcMesh(id)
    }
}

internal class RcSemanticsScopeImpl(val writer: RemoteComposeWriter) : RcSemanticsScope {
    private var contentDescriptionId: Int = 0
    private var roleOrdinal: Byte = -1
    private var textId: Int = 0
    private var stateDescriptionId: Int = 0
    private var modeOrdinal: Int = 0
    private var enabledVal: Boolean = true
    private var clickableVal: Boolean = false

    override fun contentDescription(text: String) {
        contentDescriptionId = writer.textCreateId(text)
    }

    override fun contentDescription(text: RcText) {
        contentDescriptionId = text.id
    }

    override fun role(role: RcRole) {
        roleOrdinal = role.value.toByte()
    }

    override fun text(text: String) {
        textId = writer.textCreateId(text)
    }

    override fun text(text: RcText) {
        textId = text.id
    }

    override fun stateDescription(text: String) {
        stateDescriptionId = writer.textCreateId(text)
    }

    override fun stateDescription(text: RcText) {
        stateDescriptionId = text.id
    }

    override fun mode(mode: RcSemanticsMode) {
        modeOrdinal = mode.value
    }

    override fun enabled(value: Boolean) {
        enabledVal = value
    }

    override fun clickable(value: Boolean) {
        clickableVal = value
    }

    fun build(): androidx.compose.remote.core.semantics.CoreSemantics {
        val semantics = androidx.compose.remote.core.semantics.CoreSemantics()
        semantics.mContentDescriptionId = contentDescriptionId
        semantics.mRole =
            if (roleOrdinal >= 0) AccessibleComponent.Role.fromInt(roleOrdinal.toInt()) else null
        semantics.mTextId = textId
        semantics.mStateDescriptionId = stateDescriptionId
        semantics.mEnabled = enabledVal
        semantics.mMode = AccessibleComponent.Mode.values()[modeOrdinal]
        semantics.mClickable = clickableVal
        return semantics
    }
}

internal class RcLayoutScopeImpl(
    val changes: androidx.compose.remote.creation.modifiers.ComponentLayoutChanges,
    val writer: RemoteComposeWriter,
) : RcLayoutScope {

    private fun toRcFloat(num: Number): RcFloat {
        val rFloat = num as androidx.compose.remote.creation.RFloat
        return RcFloat(writer, rFloat.array)
    }

    private fun toRFloat(rcFloat: RcFloat): androidx.compose.remote.creation.RFloat {
        return androidx.compose.remote.creation.RFloat(writer, rcFloat.toArray())
    }

    override var x: RcFloat
        get() = toRcFloat(changes.getX())
        set(value) {
            changes.setX(toRFloat(value))
        }

    override var y: RcFloat
        get() = toRcFloat(changes.getY())
        set(value) {
            changes.setY(toRFloat(value))
        }

    override var width: RcFloat
        get() = toRcFloat(changes.getWidth())
        set(value) {
            changes.setWidth(toRFloat(value))
        }

    override var height: RcFloat
        get() = toRcFloat(changes.getHeight())
        set(value) {
            changes.setHeight(toRFloat(value))
        }

    override val parentWidth: RcFloat
        get() = toRcFloat(changes.getParentWidth())

    override val parentHeight: RcFloat
        get() = toRcFloat(changes.getParentHeight())
}
