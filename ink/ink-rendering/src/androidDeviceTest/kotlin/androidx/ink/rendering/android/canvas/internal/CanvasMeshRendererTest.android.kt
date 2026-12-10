/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.rendering.android.canvas.internal

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.Picture
import android.os.Build
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushCoat
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushPaint
import androidx.ink.brush.BrushPaint.StampingTexture
import androidx.ink.brush.BrushPaint.TilingTexture
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.InputToolType
import androidx.ink.brush.SelfOverlap
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.color.Color
import androidx.ink.brush.color.toArgb
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.strokes.ImmutableStrokeInputBatch
import androidx.ink.strokes.InProgressStroke
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.testing.buildStrokeInputBatchFromPoints
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import androidx.test.filters.SdkSuppress
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Emulator-based logic test of [CanvasMeshRenderer].
 *
 * TODO(b/293163827) Move this to a Robolectric test once a shadow exists for
 *   [android.graphics.MeshSpecification].
 */
@RunWith(AndroidJUnit4::class)
@MediumTest
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
@OptIn(InkInternalOnlyApi::class, ExperimentalInkAnimationApi::class)
class CanvasMeshRendererTest {

    private val simplePaint = BrushPaint()
    private val simpleBrush =
        Brush(family = BrushFamily(paint = simplePaint), size = 10f, epsilon = 0.1f)

    private val simpleInputs =
        MutableStrokeInputBatch()
            .add(InputToolType.UNKNOWN, x = 10F, y = 10F, elapsedTimeMillis = 100)
            .toImmutable()

    private val simpleStroke = Stroke(brush = simpleBrush, inputs = simpleInputs)

    private val clock = FakeClock()

    private val renderer = CanvasMeshRenderer(getDurationTimeMillis = clock::currentTimeMillis)

    @Test
    fun canDraw_withEmptyStroke_returnsTrue() {
        val emptyStroke = Stroke(simpleBrush, ImmutableStrokeInputBatch.EMPTY)

        assertTrue(
            renderer.canDraw(
                canvas = createCanvas(),
                stroke = emptyStroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun canDraw_withSoftwareCanvas_returnsFalse() {
        val softwareCanvas = Canvas(Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888))

        assertFalse(
            renderer.canDraw(
                canvas = softwareCanvas,
                stroke = simpleStroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun canDraw_withSelfOverlapDiscard_returnsFalse() {
        val selfOverlapDiscardPaint = BrushPaint(selfOverlap = SelfOverlap.DISCARD)
        val selfOverlapDiscardBrush =
            Brush(
                family =
                    BrushFamily(
                        coats =
                            listOf(BrushCoat(paintPreferences = listOf(selfOverlapDiscardPaint)))
                    ),
                size = 10F,
                epsilon = 0.1F,
            )
        val stroke = Stroke(selfOverlapDiscardBrush, simpleInputs)

        assertFalse(
            renderer.canDraw(
                canvas = createCanvas(),
                stroke = stroke,
                coatIndex = 0,
                paintPreferenceIndex = 0,
            )
        )
    }

    @Test
    fun obtainShaderMetadata_whenCalledTwiceWithSamePackedInstance_returnsCachedValue() {
        assertEquals(1, simpleStroke.shape.getRenderGroupCount())
        val meshFormat = checkNotNull(simpleStroke.shape.renderGroupFormat(0))

        assertSame(
            renderer.obtainShaderMetadata(meshFormat, isPacked = true),
            renderer.obtainShaderMetadata(meshFormat, isPacked = true),
        )
    }

    @Test
    fun obtainShaderMetadata_whenCalledTwiceWithEquivalentPackedFormat_returnsCachedValue() {
        val anotherStroke =
            Stroke(
                brush = simpleBrush,
                inputs =
                    MutableStrokeInputBatch()
                        .add(InputToolType.UNKNOWN, x = 99F, y = 99F, elapsedTimeMillis = 100)
                        .toImmutable(),
            )

        assertEquals(1, simpleStroke.shape.getRenderGroupCount())
        val strokeFormat = checkNotNull(simpleStroke.shape.renderGroupFormat(0))
        assertEquals(1, anotherStroke.shape.getRenderGroupCount())
        val anotherStrokeFormat = checkNotNull(anotherStroke.shape.renderGroupFormat(0))

        assertSame(
            renderer.obtainShaderMetadata(strokeFormat, isPacked = true),
            renderer.obtainShaderMetadata(anotherStrokeFormat, isPacked = true),
        )
    }

    @Test
    fun createAndroidMesh_fromInProgressStroke_returnsMesh() {
        val inProgressStroke =
            InProgressStroke().apply {
                start(Brush.createWithColorIntArgb(StockBrushes.marker(), 0x44112233, 10f, 0.25f))
                enqueueInputs(
                    buildStrokeInputBatchFromPoints(
                        floatArrayOf(10f, 20f, 100f, 120f),
                        startTime = 0L,
                    ),
                    MutableStrokeInputBatch(),
                )
                updateShape(3L)
            }
        assertNotNull(renderer.createAndroidMesh(inProgressStroke, coatIndex = 0, meshIndex = 0))
    }

    @Test
    fun obtainShaderMetadata_whenCalledTwiceWithSameUnpackedInstance_returnsCachedValue() {
        val inProgressStroke = InProgressStroke()
        inProgressStroke.start(simpleBrush)
        assertEquals(1, inProgressStroke.getBrushCoatCount())
        assertEquals(1, inProgressStroke.getMeshPartitionCount(0))
        val meshFormat = inProgressStroke.getMeshFormat(0)

        assertSame(
            renderer.obtainShaderMetadata(meshFormat, isPacked = false),
            renderer.obtainShaderMetadata(meshFormat, isPacked = false),
        )
    }

    @Test
    fun obtainShaderMetadata_whenCalledTwiceWithEquivalentUnpackedFormat_returnsCachedValue() {
        val inProgressStroke = InProgressStroke()
        inProgressStroke.start(simpleBrush)
        assertEquals(1, inProgressStroke.getBrushCoatCount())
        assertEquals(1, inProgressStroke.getMeshPartitionCount(0))

        val anotherInProgressStroke = InProgressStroke()
        anotherInProgressStroke.start(simpleBrush)
        assertEquals(1, anotherInProgressStroke.getBrushCoatCount())
        assertEquals(1, anotherInProgressStroke.getMeshPartitionCount(0))

        assertSame(
            renderer.obtainShaderMetadata(
                anotherInProgressStroke.getMeshFormat(0),
                isPacked = false,
            ),
            renderer.obtainShaderMetadata(inProgressStroke.getMeshFormat(0), isPacked = false),
        )
    }

    @Test
    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    )
    fun drawStroke_whenAndroidU_shouldSaveRecentlyDrawnMesh() {
        val canvas = createCanvas()
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())

        // New uniform value for transform scale, new mesh is created and drawn.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(2, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Same uniform value for transform scale, same mesh is drawn again.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(2, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Transform is the same but color is different, new mesh is created and drawn.
        val strokeNewColor =
            simpleStroke.copy(
                simpleStroke.brush.copyWithColorIntArgb(colorIntArgb = Color.White.toArgb())
            )
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(3, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Move forward just a little bit of time, the same meshes should be saved.
        clock.currentTimeMillis += 3500
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(3, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Entirely different Ink mesh, so a new Android mesh is created and drawn.
        val strokeNewMesh = simpleStroke.copy(brush = simpleStroke.brush.copy(size = 33F))
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewMesh,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(4, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Move forward enough time that older meshes would be cleaned up, but not enough time to
        // actually trigger a cleanup. This confirms that cleanup isn't attempted on every draw
        // call,
        // which would significantly degrade performance.
        clock.currentTimeMillis += 1999
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewMesh,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(4, renderer.getRecentlyDrawnAndroidMeshesCount())

        // The next draw after enough time has passed should clean up the (no longer) recently drawn
        // meshes.
        clock.currentTimeMillis += 1
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(2, renderer.getRecentlyDrawnAndroidMeshesCount())
    }

    /**
     * Same set of steps as [drawStroke_whenAndroidU_shouldSaveRecentlyDrawnMesh], but there should
     * never be any saved meshes.
     */
    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun drawStroke_whenAndroidVPlus_shouldNotSaveRecentlyDrawnMeshes() {
        val canvas = createCanvas()
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        val strokeNewColor =
            simpleStroke.copy(
                simpleStroke.brush.copyWithColorIntArgb(colorIntArgb = Color.White.toArgb())
            )
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        clock.currentTimeMillis += 2500
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        val strokeNewMesh = simpleStroke.copy(brush = simpleStroke.brush.copy(size = 33F))
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewMesh,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        clock.currentTimeMillis += 3000
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())
    }

    @Test
    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    )
    fun drawStroke_whenAndroidU_withPaintAnimation_shouldSaveRecentlyDrawnMesh() {
        // Create a stroke with brush paint animation.
        val texture =
            StampingTexture(
                clientTextureId = "test",
                animationFrames = 8,
                animationRows = 3,
                animationColumns = 3,
            )
        val paint = BrushPaint(listOf(texture))
        val family = BrushFamily(paint = paint)
        val brush = Brush(family = family, size = 10f, epsilon = 0.1f)
        val stroke =
            Stroke(
                brush = brush,
                inputs =
                    MutableStrokeInputBatch()
                        .add(InputToolType.UNKNOWN, x = 10F, y = 10F, elapsedTimeMillis = 100)
                        .toImmutable(),
            )

        val canvas = createCanvas()
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw the stroke at texture progress = 10%.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.1f,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw again, this time at 20% progress. Should use a new mesh.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(2, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw at 20% progress again. The mesh should be reused.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(2, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw at 30% progress. Should use a new mesh.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.3f,
        )
        assertEquals(3, renderer.getRecentlyDrawnAndroidMeshesCount())
    }

    /**
     * Same set of steps as
     * [drawStroke_whenAndroidU_withPaintAnimation_shouldSaveRecentlyDrawnMesh], but without a brush
     * paint animation, so changing animation progress should not cause a new mesh to be created.
     */
    @Test
    @SdkSuppress(
        minSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
        maxSdkVersion = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
    )
    fun drawStroke_whenAndroidU_withoutPaintAnimation_shouldIgnoreTextureProgressForMeshReuse() {
        // Create a stroke without a brush paint animation.
        val texture = TilingTexture(clientTextureId = "test", sizeX = 10f, sizeY = 10f)
        val family = BrushFamily(paint = BrushPaint(listOf(texture)))
        val brush = Brush(family = family, size = 10f, epsilon = 0.1f)
        val stroke =
            Stroke(
                brush = brush,
                inputs =
                    MutableStrokeInputBatch()
                        .add(InputToolType.UNKNOWN, x = 10F, y = 10F, elapsedTimeMillis = 100)
                        .toImmutable(),
            )

        val canvas = createCanvas()
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw the stroke at texture progress = 10%.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.1f,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw again, this time at 20% progress. Since the stroke has no brush paint animation, the
        // mesh should be reused.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw at 20% progress again. Should still reuse the same mesh.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())

        // Draw at 30% progress. Should still reuse the same mesh.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.3f,
        )
        assertEquals(1, renderer.getRecentlyDrawnAndroidMeshesCount())
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun drawStroke_whenAndroidVPlus_skipsUniformUpdatesWhenUnchangedAndUpdatesInPlaceWhenChanged() {
        val canvas = createCanvas()
        val inkMesh = simpleStroke.shape.renderGroupMeshes(0).single()
        assertEquals(0, renderer.getStrokeUniformUpdateCount())

        // Initial draw creates the AndroidMesh and uploads uniforms once.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        val cachedMesh = assertNotNull(renderer.getCachedAndroidMesh(inkMesh))

        // Warm redraw with identical uniforms skips uniform updates completely.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Translation-only transform keeps the same 2x2 linear component, so no uniform update
        // runs.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setTranslate(25F, 40F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Scale change updates uniforms in place without recreating the AndroidMesh.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(2, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Redrawing at the same updated scale hits the cache again.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix().apply { setScale(3F, 4F) },
            paintAnimationProgress = 0F,
        )
        assertEquals(2, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Returning to the original scale (A -> B -> A) must re-upload the A uniforms in place.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(3, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Color change on the same InkMesh updates uniforms in place without recreating
        // AndroidMesh.
        val strokeNewColor =
            simpleStroke.copy(
                simpleStroke.brush.copyWithColorIntArgb(colorIntArgb = Color.White.toArgb())
            )
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(4, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Redrawing with the new color hits the cache again.
        renderer.draw(
            canvas = canvas,
            stroke = strokeNewColor,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(4, renderer.getStrokeUniformUpdateCount())

        // Returning to the original color updates uniforms in place again.
        renderer.draw(
            canvas = canvas,
            stroke = simpleStroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0F,
        )
        assertEquals(5, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))
        assertEquals(0, renderer.getRecentlyDrawnAndroidMeshesCount())
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun drawStroke_whenAndroidVPlus_withPaintAnimation_updatesUniformsInPlaceOnProgressChange() {
        val texture =
            StampingTexture(
                clientTextureId = "test",
                animationFrames = 8,
                animationRows = 3,
                animationColumns = 3,
            )
        val stroke =
            Stroke(
                brush =
                    Brush(
                        family = BrushFamily(paint = BrushPaint(listOf(texture))),
                        size = 10f,
                        epsilon = 0.1f,
                    ),
                inputs = simpleInputs,
            )
        val inkMesh = stroke.shape.renderGroupMeshes(0).single()
        val canvas = createCanvas()

        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.1f,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        val cachedMesh = assertNotNull(renderer.getCachedAndroidMesh(inkMesh))

        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(2, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Repeating the same animation progress skips uniform updates.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(2, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        // Returning to an earlier animation progress updates uniforms in place.
        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.1f,
        )
        assertEquals(3, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun drawStroke_whenAndroidVPlus_withoutPaintAnimation_ignoresTextureProgressChanges() {
        val texture = TilingTexture(clientTextureId = "test", sizeX = 10f, sizeY = 10f)
        val stroke =
            Stroke(
                brush =
                    Brush(
                        family = BrushFamily(paint = BrushPaint(listOf(texture))),
                        size = 10f,
                        epsilon = 0.1f,
                    ),
                inputs = simpleInputs,
            )
        val inkMesh = stroke.shape.renderGroupMeshes(0).single()
        val canvas = createCanvas()

        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.1f,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        val cachedMesh = assertNotNull(renderer.getCachedAndroidMesh(inkMesh))

        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.2f,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))

        renderer.draw(
            canvas = canvas,
            stroke = stroke,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            strokeToScreenTransform = Matrix(),
            paintAnimationProgress = 0.3f,
        )
        assertEquals(1, renderer.getStrokeUniformUpdateCount())
        assertSame(cachedMesh, renderer.getCachedAndroidMesh(inkMesh))
    }

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.VANILLA_ICE_CREAM)
    fun drawStroke_whenAndroidVPlus_rendersDistinctColorsForSameInkMeshAcrossDrawsAndRoundTrips() {
        val strokeRed =
            Stroke(
                brush =
                    Brush.createWithColorIntArgb(
                        family = BrushFamily(paint = simplePaint),
                        colorIntArgb = AndroidColor.RED,
                        size = 16f,
                        epsilon = 0.1f,
                    ),
                inputs = simpleInputs,
            )
        val strokeBlue =
            strokeRed.copy(
                brush = strokeRed.brush.copyWithColorIntArgb(colorIntArgb = AndroidColor.BLUE)
            )
        assertSame(
            strokeRed.shape.renderGroupMeshes(0).single(),
            strokeBlue.shape.renderGroupMeshes(0).single(),
        )

        // Frame 1: draw red at (10, 10) and blue at (50, 10) using the same InkMesh in one frame.
        val frame1 =
            renderToBitmap(width = 80, height = 30) { canvas ->
                renderer.draw(
                    canvas,
                    strokeRed,
                    coatIndex = 0,
                    paintPreferenceIndex = 0,
                    Matrix(),
                    0F,
                )
                val shiftedTransform = Matrix().apply { setTranslate(40F, 0F) }
                canvas.save()
                canvas.concat(shiftedTransform)
                renderer.draw(
                    canvas,
                    strokeBlue,
                    coatIndex = 0,
                    paintPreferenceIndex = 0,
                    shiftedTransform,
                    0F,
                )
                canvas.restore()
            }
        assertPixelMostlyRed(frame1.getPixel(10, 10))
        assertPixelMostlyBlue(frame1.getPixel(50, 10))
        assertEquals(2, renderer.getStrokeUniformUpdateCount())

        // Frame 2: redraw blue (matches last uploaded uniform) -- cache hit, still renders blue.
        val frame2 =
            renderToBitmap(width = 80, height = 30) { canvas ->
                renderer.draw(
                    canvas,
                    strokeBlue,
                    coatIndex = 0,
                    paintPreferenceIndex = 0,
                    Matrix(),
                    0F,
                )
            }
        assertPixelMostlyBlue(frame2.getPixel(10, 10))
        assertEquals(2, renderer.getStrokeUniformUpdateCount())

        // Frame 3: round-trip back to red (A -> B -> A) -- re-uploads red uniforms and renders red.
        val frame3 =
            renderToBitmap(width = 80, height = 30) { canvas ->
                renderer.draw(
                    canvas,
                    strokeRed,
                    coatIndex = 0,
                    paintPreferenceIndex = 0,
                    Matrix(),
                    0F,
                )
            }
        assertPixelMostlyRed(frame3.getPixel(10, 10))
        assertEquals(3, renderer.getStrokeUniformUpdateCount())
    }

    @Test
    fun drawStroke_whenTextureMappingChangesForSameInkMesh_updatesUniforms() {
        val stampingBrush =
            Brush(
                family =
                    BrushFamily(
                        paint = BrushPaint(listOf(StampingTexture(clientTextureId = "test")))
                    ),
                size = 10f,
                epsilon = 0.1f,
            )
        val tilingBrush =
            Brush(
                family =
                    BrushFamily(
                        paint =
                            BrushPaint(
                                listOf(
                                    TilingTexture(
                                        clientTextureId = "test",
                                        sizeX = 10f,
                                        sizeY = 10f,
                                    )
                                )
                            )
                    ),
                size = 10f,
                epsilon = 0.1f,
            )
        val stampingStroke = Stroke(brush = stampingBrush, inputs = simpleInputs)
        val tilingStrokeSameMesh = Stroke(tilingBrush, simpleInputs, stampingStroke.shape)
        val inkMesh = stampingStroke.shape.renderGroupMeshes(0).single()
        val canvas = createCanvas()

        assertTrue(
            renderer.canDraw(canvas, stampingStroke, coatIndex = 0, paintPreferenceIndex = 0)
        )
        assertTrue(
            renderer.canDraw(canvas, tilingStrokeSameMesh, coatIndex = 0, paintPreferenceIndex = 0)
        )

        renderer.draw(canvas, stampingStroke, coatIndex = 0, paintPreferenceIndex = 0, Matrix(), 0F)
        val firstMesh = assertNotNull(renderer.getCachedAndroidMesh(inkMesh))
        assertEquals(1, renderer.getStrokeUniformUpdateCount())

        renderer.draw(
            canvas,
            tilingStrokeSameMesh,
            coatIndex = 0,
            paintPreferenceIndex = 0,
            Matrix(),
            0F,
        )
        assertEquals(2, renderer.getStrokeUniformUpdateCount())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            assertSame(firstMesh, renderer.getCachedAndroidMesh(inkMesh))
        } else {
            assertNotSame(firstMesh, renderer.getCachedAndroidMesh(inkMesh))
        }
    }

    private fun createCanvas() = Picture().beginRecording(100, 100)

    private fun renderToBitmap(width: Int, height: Int, block: (Canvas) -> Unit): Bitmap {
        val picture = Picture()
        val canvas = picture.beginRecording(width, height)
        canvas.drawColor(AndroidColor.TRANSPARENT)
        block(canvas)
        picture.endRecording()
        return Bitmap.createBitmap(picture).copy(Bitmap.Config.ARGB_8888, /* isMutable= */ false)
    }

    private fun assertPixelMostlyRed(pixel: Int) {
        val hex = pixel.toUInt().toString(16)
        assertTrue(AndroidColor.alpha(pixel) > 200, "Expected opaque red pixel, got 0x$hex")
        assertTrue(AndroidColor.red(pixel) > 200, "Expected high red channel, got 0x$hex")
        assertTrue(AndroidColor.blue(pixel) < 50, "Expected low blue channel, got 0x$hex")
    }

    private fun assertPixelMostlyBlue(pixel: Int) {
        val hex = pixel.toUInt().toString(16)
        assertTrue(AndroidColor.alpha(pixel) > 200, "Expected opaque blue pixel, got 0x$hex")
        assertTrue(AndroidColor.blue(pixel) > 200, "Expected high blue channel, got 0x$hex")
        assertTrue(AndroidColor.red(pixel) < 50, "Expected low red channel, got 0x$hex")
    }

    private class FakeClock(var currentTimeMillis: Long = 1000L)
}
