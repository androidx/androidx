/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.ui.graphics.vector.compat

import android.content.res.Resources
import android.content.res.TypedArray
import android.graphics.Color as AndroidColor
import android.util.AttributeSet
import android.util.TypedValue
import androidx.annotation.StyleableRes
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.DefaultPivotX
import androidx.compose.ui.graphics.vector.DefaultPivotY
import androidx.compose.ui.graphics.vector.DefaultRotation
import androidx.compose.ui.graphics.vector.DefaultScaleX
import androidx.compose.ui.graphics.vector.DefaultScaleY
import androidx.compose.ui.graphics.vector.DefaultTranslationX
import androidx.compose.ui.graphics.vector.DefaultTranslationY
import androidx.compose.ui.graphics.vector.EmptyPath
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ColorStateListInflaterCompat
import androidx.core.content.res.ComplexColorCompat
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

private const val LINECAP_BUTT = 0
private const val LINECAP_ROUND = 1
private const val LINECAP_SQUARE = 2

private const val LINEJOIN_MITER = 0
private const val LINEJOIN_ROUND = 1
private const val LINEJOIN_BEVEL = 2

private val FILL_TYPE_WINDING = 0

private const val SHAPE_CLIP_PATH = "clip-path"
private const val SHAPE_GROUP = "group"
private const val SHAPE_PATH = "path"

private fun getStrokeLineCap(id: Int, defValue: StrokeCap = StrokeCap.Butt): StrokeCap =
    when (id) {
        LINECAP_BUTT -> StrokeCap.Butt
        LINECAP_ROUND -> StrokeCap.Round
        LINECAP_SQUARE -> StrokeCap.Square
        else -> defValue
    }

private fun getStrokeLineJoin(id: Int, defValue: StrokeJoin = StrokeJoin.Miter): StrokeJoin =
    when (id) {
        LINEJOIN_MITER -> StrokeJoin.Miter
        LINEJOIN_ROUND -> StrokeJoin.Round
        LINEJOIN_BEVEL -> StrokeJoin.Bevel
        else -> defValue
    }

internal fun XmlPullParser.isAtEnd(): Boolean =
    eventType == XmlPullParser.END_DOCUMENT || (depth < 1 && eventType == XmlPullParser.END_TAG)

/**
 * @param nestedGroups The number of additionally nested VectorGroups to represent clip paths.
 * @return The number of nested VectorGroups that are not `<group>` in XML, but represented as
 *   VectorGroup in the [builder]. These are also popped when this function sees `</group>`.
 */
internal fun AndroidVectorParser.parseCurrentVectorNode(
    res: Resources,
    attrs: AttributeSet,
    theme: Resources.Theme? = null,
    builder: ImageVector.Builder,
    nestedGroups: Int,
): Int {
    when (xmlParser.eventType) {
        XmlPullParser.START_TAG -> {
            when (xmlParser.name) {
                SHAPE_PATH -> {
                    parsePath(res, theme, attrs, builder)
                }
                SHAPE_CLIP_PATH -> {
                    parseClipPath(res, theme, attrs, builder)
                    return nestedGroups + 1
                }
                SHAPE_GROUP -> {
                    parseGroup(res, theme, attrs, builder)
                    pushGroup(nestedGroups)
                    return 0
                }
            }
        }
        XmlPullParser.END_TAG -> {
            if (SHAPE_GROUP == xmlParser.name) {
                repeat(nestedGroups + 1) { builder.clearGroup() }
                return popGroup()
            }
        }
    }
    return nestedGroups
}

/** Helper method to seek to the first tag within the VectorDrawable xml asset */
@Throws(XmlPullParserException::class)
internal fun XmlPullParser.seekToStartTag(): XmlPullParser {
    var type = next()
    while (type != XmlPullParser.START_TAG && type != XmlPullParser.END_DOCUMENT) {
        // Empty loop
        type = next()
    }
    if (type != XmlPullParser.START_TAG) {
        throw XmlPullParserException("No start tag found")
    }
    return this
}

internal fun AndroidVectorParser.createVectorImageBuilder(
    res: Resources,
    theme: Resources.Theme?,
    attrs: AttributeSet,
): ImageVector.Builder {
    val vectorAttrs =
        obtainAttributes(
            res,
            theme,
            attrs,
            AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_TYPE_ARRAY,
        )

    try {
        val autoMirror =
            vectorAttrs.getBoolean(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_AUTO_MIRRORED,
                false,
            )

        val viewportWidth =
            vectorAttrs.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_VIEWPORT_WIDTH,
                0.0f,
            )

        val viewportHeight =
            vectorAttrs.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_VIEWPORT_HEIGHT,
                0.0f,
            )

        if (viewportWidth <= 0) {
            throw XmlPullParserException(
                vectorAttrs.positionDescription + "<VectorGraphic> tag requires viewportWidth > 0"
            )
        } else if (viewportHeight <= 0) {
            throw XmlPullParserException(
                vectorAttrs.positionDescription + "<VectorGraphic> tag requires viewportHeight > 0"
            )
        }

        val defaultWidth =
            vectorAttrs.getDimension(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_WIDTH, 0.0f)
        val defaultHeight =
            vectorAttrs.getDimension(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_HEIGHT, 0.0f)

        val tintColor =
            when (vectorAttrs.getType(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_TINT)) {
                TypedValue.TYPE_NULL,
                // Unable to parse theme attributes outside of the framework here.
                // This is a similar limitation to VectorDrawableCompat's parsing logic within
                // updateStateFromTypedArray as TypedArray#extractThemeAttrs is not a public API
                // ignore tint colors provided from the theme itself.
                TypedValue.TYPE_ATTRIBUTE -> Color.Unspecified
                in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT ->
                    Color(
                        vectorAttrs.getColor(
                            AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_TINT,
                            0,
                        )
                    )
                else -> {
                    val tintResId =
                        vectorAttrs.getResourceId(
                            AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_TINT,
                            0,
                        )
                    val tintColorStateList =
                        if (tintResId != 0) {
                            ColorStateListInflaterCompat.inflate(
                                vectorAttrs.resources,
                                tintResId,
                                theme,
                            )
                        } else {
                            null
                        }
                    if (tintColorStateList != null) {
                        Color(tintColorStateList.defaultColor)
                    } else {
                        Color.Unspecified
                    }
                }
            }

        val blendModeValue =
            vectorAttrs.getInt(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_TINT_MODE, -1)

        val tintBlendMode =
            if (blendModeValue != -1) {
                when (blendModeValue) {
                    3 -> BlendMode.SrcOver
                    5 -> BlendMode.SrcIn
                    9 -> BlendMode.SrcAtop
                    // b/73224934 PorterDuff Multiply maps to Skia Modulate so actually
                    // return BlendMode.MODULATE here
                    14 -> BlendMode.Modulate
                    15 -> BlendMode.Screen
                    16 -> BlendMode.Plus
                    else -> BlendMode.SrcIn
                }
            } else {
                BlendMode.SrcIn
            }

        val defaultWidthDp = (defaultWidth / res.displayMetrics.density).dp
        val defaultHeightDp = (defaultHeight / res.displayMetrics.density).dp

        return ImageVector.Builder(
            defaultWidth = defaultWidthDp,
            defaultHeight = defaultHeightDp,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight,
            tintColor = tintColor,
            tintBlendMode = tintBlendMode,
            autoMirror = autoMirror,
        )
    } finally {
        vectorAttrs.recycle()
    }
}

@Throws(IllegalArgumentException::class)
internal fun AndroidVectorParser.parsePath(
    res: Resources,
    theme: Resources.Theme?,
    attrs: AttributeSet,
    builder: ImageVector.Builder,
) {
    val a =
        obtainAttributes(res, theme, attrs, AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH)

    try {
        // If there is no pathData in the VPath tag, then this is an empty VPath,
        // nothing need to be drawn.
        val pathStr =
            a.getString(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_PATH_DATA)
                ?: throw IllegalArgumentException("No path data available")

        val name = a.getString(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_NAME) ?: ""

        val pathData = pathParser.pathStringToNodes(pathStr)

        val fillBrush =
            obtainBrushFromTypedArray(
                a,
                theme,
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_FILL_COLOR,
            )
        val fillAlpha =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_FILL_ALPHA, 1.0f)
        val lineCap =
            a.getInt(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_LINE_CAP, -1)
        val strokeLineCap = getStrokeLineCap(lineCap, StrokeCap.Butt)
        val lineJoin =
            a.getInt(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_LINE_JOIN, -1)
        val strokeLineJoin = getStrokeLineJoin(lineJoin, StrokeJoin.Miter)
        val strokeMiterLimit =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_MITER_LIMIT,
                4.0f,
            )
        val strokeBrush =
            obtainBrushFromTypedArray(
                a,
                theme,
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_COLOR,
            )
        val strokeAlpha =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_ALPHA, 1.0f)
        val strokeLineWidth =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_STROKE_WIDTH, 1.0f)

        val trimPathEnd =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_TRIM_PATH_END, 1.0f)
        val trimPathOffset =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_TRIM_PATH_OFFSET, 0.0f)
        val trimPathStart =
            a.getFloat(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_TRIM_PATH_START, 0.0f)

        val fillRule =
            a.getInt(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_PATH_TRIM_PATH_FILLTYPE,
                FILL_TYPE_WINDING,
            )
        val fillPathType = if (fillRule == 0) PathFillType.NonZero else PathFillType.EvenOdd

        builder.addPath(
            pathData,
            fillPathType,
            name,
            fillBrush,
            fillAlpha,
            strokeBrush,
            strokeAlpha,
            strokeLineWidth,
            strokeLineCap,
            strokeLineJoin,
            strokeMiterLimit,
            trimPathStart,
            trimPathEnd,
            trimPathOffset,
        )
    } finally {
        a.recycle()
    }
}

private fun obtainBrushFromTypedArray(
    typedArray: TypedArray,
    theme: Resources.Theme?,
    @StyleableRes index: Int,
): Brush? {
    return when (typedArray.getType(index)) {
        TypedValue.TYPE_NULL,
        TypedValue.TYPE_ATTRIBUTE -> null
        in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT -> {
            val color = typedArray.getColor(index, 0)
            if (color != AndroidColor.TRANSPARENT) {
                SolidColor(Color(color))
            } else {
                null
            }
        }
        else -> {
            val resourceId = typedArray.getResourceId(index, 0)
            if (resourceId == 0) {
                null
            } else {
                val complexColor =
                    ComplexColorCompat.inflate(typedArray.resources, resourceId, theme)
                if (complexColor != null && complexColor.willDraw()) {
                    val shader = complexColor.shader
                    if (shader != null) {
                        ShaderBrush(shader)
                    } else {
                        SolidColor(Color(complexColor.color))
                    }
                } else {
                    null
                }
            }
        }
    }
}

internal fun AndroidVectorParser.parseClipPath(
    res: Resources,
    theme: Resources.Theme?,
    attrs: AttributeSet,
    builder: ImageVector.Builder,
) {
    val a =
        obtainAttributes(
            res,
            theme,
            attrs,
            AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_CLIP_PATH,
        )

    try {
        val name =
            a.getString(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_CLIP_PATH_NAME) ?: ""
        val pathStr =
            a.getString(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_CLIP_PATH_PATH_DATA)
        val pathData = if (pathStr == null) EmptyPath else pathParser.pathStringToNodes(pathStr)

        // <clip-path> is parsed out as an additional VectorGroup.
        // This allows us to replicate the behavior of VectorDrawable where <clip-path> only affects
        // <path> that comes after it in <group>.
        builder.addGroup(name = name, clipPathData = pathData)
    } finally {
        a.recycle()
    }
}

internal fun AndroidVectorParser.parseGroup(
    res: Resources,
    theme: Resources.Theme?,
    attrs: AttributeSet,
    builder: ImageVector.Builder,
) {
    val a =
        obtainAttributes(res, theme, attrs, AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP)

    try {
        val rotate =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_ROTATION,
                DefaultRotation,
            )
        val pivotX =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_PIVOT_X,
                DefaultPivotX,
            )
        val pivotY =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_PIVOT_Y,
                DefaultPivotY,
            )
        val scaleX =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_SCALE_X,
                DefaultScaleX,
            )
        val scaleY =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_SCALE_Y,
                DefaultScaleY,
            )
        val translateX =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_TRANSLATE_X,
                DefaultTranslationX,
            )
        val translateY =
            a.getFloat(
                AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_TRANSLATE_Y,
                DefaultTranslationY,
            )
        val name = a.getString(AndroidVectorResources.STYLEABLE_VECTOR_DRAWABLE_GROUP_NAME) ?: ""

        builder.addGroup(
            name,
            rotate,
            pivotX,
            pivotY,
            scaleX,
            scaleY,
            translateX,
            translateY,
            EmptyPath,
        )
    } finally {
        a.recycle()
    }
}

/**
 * Class responsible for parsing vector graphics attributes and keeping track of which attributes
 * depend on a configuration parameter. This is used to determine which cached vector graphics
 * objects can be pruned during a configuration change as the vector graphic would need to be
 * reloaded if a corresponding configuration parameter changed.
 *
 * For example, if the fill color for a path was dependent on the orientation of the device the
 * config flag would include the value [android.content.pm.ActivityInfo.CONFIG_ORIENTATION]
 */
internal class AndroidVectorParser(val xmlParser: XmlPullParser, var config: Int = 0) {
    // Stack to keep track of parent `nestedGroups` counts when traversing nested group tags.
    //
    // In Vector XML, `<clip-path>` is a self-closing tag, whereas in Compose, clip paths
    // are represented by wrapping subsequent sibling nodes inside an implicit child group.
    //
    // This primitive-backed stack is used to save the parent's clip-group count when entering a new
    // nested `<group>` and restore it when that group ends. This ensures that parent-level
    // clip paths continue to clip their sibling elements correctly after a child group closes,
    // without generating object allocation overhead during parsing.
    private var nestedGroupsStack: IntArray? = null
    private var stackPointer = 0

    fun pushGroup(nestedGroups: Int) {
        var stack = nestedGroupsStack
        if (stack == null) {
            stack = IntArray(4)
            nestedGroupsStack = stack
        } else if (stackPointer >= stack.size) {
            stack = stack.copyOf(stack.size * 2)
            nestedGroupsStack = stack
        }
        stack[stackPointer++] = nestedGroups
    }

    fun popGroup(): Int {
        val stack = nestedGroupsStack
        if (stack == null || stackPointer == 0) {
            return 0
        }
        return stack[--stackPointer]
    }

    @JvmField internal val pathParser = PathParser()

    private fun updateConfig(resConfig: Int) {
        config = config or resConfig
    }

    /**
     * Helper method to parse the attribute set and update the configuration flags that these
     * attributes may depend on.
     */
    fun obtainAttributes(
        res: Resources,
        theme: Resources.Theme?,
        set: AttributeSet,
        attrs: IntArray,
    ): TypedArray {
        val typedArray =
            theme?.obtainStyledAttributes(set, attrs, 0, 0) ?: res.obtainAttributes(set, attrs)
        updateConfig(typedArray.changingConfigurations)
        return typedArray
    }
}
