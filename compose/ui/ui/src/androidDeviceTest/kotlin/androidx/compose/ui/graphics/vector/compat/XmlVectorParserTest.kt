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

import android.content.pm.ActivityInfo
import android.content.res.Resources
import android.util.TypedValue
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.res.ImageVectorCache
import androidx.compose.ui.res.loadVectorResourceIntoCache
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.tests.R
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class XmlVectorParserTest {

    @Test
    fun testParseXml() {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val asset = ImageVector.vectorResource(null, res, R.drawable.test_compose_vector)
        val expectedSize = 24.dp
        assertEquals(expectedSize, asset.defaultWidth)
        assertEquals(expectedSize, asset.defaultHeight)
        assertEquals(24.0f, asset.viewportWidth)
        assertEquals(24.0f, asset.viewportHeight)
        assertEquals(1, asset.root.size)

        val node = asset.root.iterator().next() as VectorPath
        assertEquals(Color(0xFFFF0000), (node.fill as SolidColor).value)

        val delta = 0.001f
        assertEquals(0.2f, node.trimPathStart, delta)
        assertEquals(0.8f, node.trimPathEnd, delta)
        assertEquals(0.1f, node.trimPathOffset, delta)

        val path = node.pathData
        assertEquals(5, path.size)

        val moveTo = path[0].assertType<PathNode.MoveTo>()
        assertEquals(20.0f, moveTo.x)
        assertEquals(10.0f, moveTo.y)

        val relativeLineTo1 = path[1].assertType<PathNode.RelativeLineTo>()
        assertEquals(10.0f, relativeLineTo1.dx)
        assertEquals(0.0f, relativeLineTo1.dy)

        val relativeLineTo2 = path[2].assertType<PathNode.RelativeLineTo>()
        assertEquals(0.0f, relativeLineTo2.dx)
        assertEquals(10.0f, relativeLineTo2.dy)

        val relativeLineTo3 = path[3].assertType<PathNode.RelativeLineTo>()
        assertEquals(-10.0f, relativeLineTo3.dx)
        assertEquals(0.0f, relativeLineTo3.dy)

        path[4].assertType<PathNode.Close>()
    }

    @Test
    fun testImplicitLineTo() {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val asset = ImageVector.vectorResource(null, res, R.drawable.test_compose_vector2)

        val node = asset.root.iterator().next() as VectorPath
        val path = node.pathData

        assertEquals(3, path.size)

        val moveTo = path[0].assertType<PathNode.MoveTo>()
        assertEquals(20.0f, moveTo.x)
        assertEquals(10.0f, moveTo.y)

        val lineTo = path[1].assertType<PathNode.LineTo>()
        assertEquals(10.0f, lineTo.x)
        assertEquals(0.0f, lineTo.y)

        path[2].assertType<PathNode.Close>()
    }

    @Test
    fun testGroupParsing() {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val asset = ImageVector.vectorResource(null, res, R.drawable.test_compose_vector3)

        val root = asset.root
        assertEquals(1, root.size)

        val delta = 0.001f
        val group = root[0].assertType<VectorGroup>()
        assertEquals(1, group.size)
        assertEquals(1f, group.pivotX, delta)
        assertEquals(2f, group.pivotY, delta)
        assertEquals(3f, group.rotation, delta)
        assertEquals(4f, group.scaleX, delta)
        assertEquals(5f, group.scaleY, delta)
        assertEquals(6f, group.translationX, delta)
        assertEquals(7f, group.translationY, delta)

        val clipPathGroup = group[0].assertType<VectorGroup>()
        val clipPath = clipPathGroup.clipPathData
        assertEquals(3, clipPath.size)

        clipPath[0].assertType<PathNode.MoveTo>().let { moveTo ->
            assertEquals(1.0f, moveTo.x, delta)
            assertEquals(2.0f, moveTo.y, delta)
        }
        clipPath[1].assertType<PathNode.LineTo>().let { lineTo ->
            assertEquals(3.0f, lineTo.x, delta)
            assertEquals(4.0f, lineTo.y, delta)
        }
        clipPath[2].assertType<PathNode.Close>()

        val path = clipPathGroup[0].assertType<VectorPath>().pathData
        assertEquals(3, path.size)

        path[0].assertType<PathNode.MoveTo>().let { moveTo ->
            assertEquals(5.0f, moveTo.x)
            assertEquals(6.0f, moveTo.y)
        }

        path[1].assertType<PathNode.LineTo>().let { lineTo ->
            assertEquals(7.0f, lineTo.x)
            assertEquals(8.0f, lineTo.y)
        }

        path[2].assertType<PathNode.Close>()
    }

    @Test
    fun testNestedGroupsWithClipPaths() {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        val asset =
            ImageVector.vectorResource(
                null,
                res,
                R.drawable.test_compose_vector_nested_groups_clip_path,
            )

        val root = asset.root
        assertEquals(1, root.size)

        val delta = 0.001f
        val parentGroup = root[0].assertType<VectorGroup>()
        assertEquals(1, parentGroup.size)
        assertEquals("parentGroup", parentGroup.name)

        val parentClipPathGroup = parentGroup[0].assertType<VectorGroup>()
        assertEquals("parentClipPath", parentClipPathGroup.name)
        assertEquals(2, parentClipPathGroup.size)
        val parentClipPath = parentClipPathGroup.clipPathData
        assertEquals(3, parentClipPath.size)
        parentClipPath[0].assertType<PathNode.MoveTo>().let { moveTo ->
            assertEquals(1.0f, moveTo.x, delta)
            assertEquals(2.0f, moveTo.y, delta)
        }

        // Under parentClipPathGroup, we should have:
        // 1. childGroup (as index 0)
        // 2. parentPath (as index 1)
        val childGroup = parentClipPathGroup[0].assertType<VectorGroup>()
        assertEquals("childGroup", childGroup.name)
        assertEquals(1, childGroup.size)

        val childClipPathGroup = childGroup[0].assertType<VectorGroup>()
        assertEquals("childClipPath", childClipPathGroup.name)
        assertEquals(1, childClipPathGroup.size)
        val childClipPath = childClipPathGroup.clipPathData
        assertEquals(3, childClipPath.size)
        childClipPath[0].assertType<PathNode.MoveTo>().let { moveTo ->
            assertEquals(5.0f, moveTo.x, delta)
            assertEquals(6.0f, moveTo.y, delta)
        }

        val redPath = childClipPathGroup[0].assertType<VectorPath>()
        assertEquals(Color(0xFFFF0000), (redPath.fill as SolidColor).value)

        val greenPath = parentClipPathGroup[1].assertType<VectorPath>()
        assertEquals(Color(0xFF00FF00), (greenPath.fill as SolidColor).value)
    }

    @Test
    fun testParsePlus() {
        val asset = loadVector(R.drawable.ic_triangle_plus)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.Plus, asset.tintBlendMode)
    }

    @Test
    fun testParseScreen() {
        val asset = loadVector(R.drawable.ic_triangle_screen)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.Screen, asset.tintBlendMode)
    }

    @Test
    fun testParseSrcAtop() {
        val asset = loadVector(R.drawable.ic_triangle_src_atop)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.SrcAtop, asset.tintBlendMode)
    }

    @Test
    fun testParseSrcIn() {
        val asset = loadVector(R.drawable.ic_triangle_src_in)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testParseModulate() {
        val asset = loadVector(R.drawable.ic_triangle_modulate)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.Modulate, asset.tintBlendMode)
    }

    @Test
    fun testParseSrcOver() {
        val asset = loadVector(R.drawable.ic_triangle_src_over)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.SrcOver, asset.tintBlendMode)
    }

    @Test
    fun testTintFromColorStateList() {
        val asset = loadVector(R.drawable.ic_triangle_csl_tint)
        assertEquals(Color.Blue, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testTintFromColorStateListTheme() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val theme = context.resources.newTheme()
        theme.applyStyle(R.style.VectorTestTheme, true)

        val asset = loadVector(R.drawable.ic_triangle_csl_tint_theme, theme)
        assertEquals(Color.Green, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testTintColorFromAndroidResources() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val theme = context.resources.newTheme()
        theme.applyStyle(R.style.VectorTestTheme, true)
        val asset = loadVector(R.drawable.ic_triangle_color_resource_tint, theme)
        assertEquals(Color.Black, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testTintColorFromThemeParsed() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val theme = context.resources.newTheme()
        theme.applyStyle(R.style.VectorTestTheme, true)

        val asset = loadVector(R.drawable.ic_triangle_color_theme_tint, theme)
        assertEquals(Color.Green, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testTintColorFromThemeIgnored() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext

        val theme = context.resources.newTheme()
        val asset = loadVector(R.drawable.ic_triangle_color_theme_tint, theme)
        assertEquals(Color.Unspecified, asset.tintColor)
        assertEquals(BlendMode.SrcIn, asset.tintBlendMode)
    }

    @Test
    fun testPathDefaults() {
        val asset = loadVector(R.drawable.ic_triangle_plus)
        val path = asset.root[0].assertType<VectorPath>()

        assertEquals(StrokeJoin.Miter, path.strokeLineJoin)
        assertEquals(4.0f, path.strokeLineMiter, 0.0f)
        assertEquals(1.0f, path.strokeAlpha, 0.0f)
        assertEquals(1.0f, path.fillAlpha, 0.0f)
        assertEquals(StrokeCap.Butt, path.strokeLineCap)
    }

    @Test
    fun testComplexPathAttributesAndBrushes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val themed =
            context.resources.newTheme().apply { applyStyle(R.style.VectorTestTheme, true) }

        val themedAsset = loadVector(R.drawable.test_compose_vector_complex_attrs, themed)
        assertTrue(themedAsset.autoMirror)
        assertEquals(3, themedAsset.root.size)

        val gradientPath = themedAsset.root[0].assertType<VectorPath>()
        assertEquals("gradientAndCslPath", gradientPath.name)
        assertTrue(gradientPath.fill is ShaderBrush)
        assertEquals(Color.Blue, (gradientPath.stroke as SolidColor).value)
        assertEquals(PathFillType.EvenOdd, gradientPath.pathFillType)
        assertEquals(0.75f, gradientPath.fillAlpha, 0.001f)
        assertEquals(0.5f, gradientPath.strokeAlpha, 0.001f)
        assertEquals(3.0f, gradientPath.strokeLineWidth, 0.001f)
        assertEquals(StrokeCap.Round, gradientPath.strokeLineCap)
        assertEquals(StrokeJoin.Bevel, gradientPath.strokeLineJoin)
        assertEquals(8.0f, gradientPath.strokeLineMiter, 0.001f)

        val transparentPath = themedAsset.root[1].assertType<VectorPath>()
        assertEquals("transparentPath", transparentPath.name)
        assertNull(transparentPath.fill)
        assertNull(transparentPath.stroke)

        val themedFillPath = themedAsset.root[2].assertType<VectorPath>()
        assertEquals("themeFillPath", themedFillPath.name)
        assertEquals(Color.Green, (themedFillPath.fill as SolidColor).value)

        // Without theme providing android:colorAccent, unresolved TYPE_ATTRIBUTE resolves to null.
        val unthemedAsset = loadVector(R.drawable.test_compose_vector_complex_attrs, null)
        val unthemedFillPath = unthemedAsset.root[2].assertType<VectorPath>()
        assertNull(unthemedFillPath.fill)
    }

    @Test
    fun testMissingPathDataThrows() {
        assertThrows(IllegalArgumentException::class.java) {
            loadVector(R.xml.test_compose_vector_missing_path_data)
        }
    }

    @Test
    fun testChangingConfigurationsTracked() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val res = context.resources
        val value = TypedValue()
        res.getValue(R.drawable.ic_triangle_config, value, true)
        assertEquals(0, value.changingConfigurations and ActivityInfo.CONFIG_ORIENTATION)
        val cache = ImageVectorCache()
        val key = ImageVectorCache.Key(context.theme, R.drawable.ic_triangle_config)
        val vector =
            res.getXml(R.drawable.ic_triangle_config).use { parser ->
                parser.seekToStartTag()
                loadVectorResourceIntoCache(res, parser, value.changingConfigurations, cache, key)
            }
        cache.prune(ActivityInfo.CONFIG_LOCALE)
        assertSame(vector, cache[key])
        cache.prune(ActivityInfo.CONFIG_ORIENTATION)
        assertNull(cache[key])
    }

    private fun loadVector(id: Int, theme: Resources.Theme? = null): ImageVector {
        val res = InstrumentationRegistry.getInstrumentation().targetContext.resources
        return ImageVector.vectorResource(theme, res, id)
    }

    /** Asserts that [this] is the expected type [T], and then returns [this] cast to [T]. */
    private inline fun <reified T : PathNode> PathNode.assertType(): T {
        assertTrue(
            "Expected type ${T::class.java.simpleName} but was actually " +
                this::class.java.simpleName,
            this is T,
        )
        return this as T
    }

    /** Asserts that [this] is the expected type [T], and then returns [this] cast to [T]. */
    private inline fun <reified T : VectorNode> VectorNode.assertType(): T {
        assertTrue(
            "Expected type ${T::class.java.simpleName} but was actually " +
                this::class.java.simpleName,
            this is T,
        )
        return this as T
    }
}
