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

package androidx.compose.remote.creation.compose.capture

import android.graphics.Bitmap
import android.graphics.BlendMode as AndroidBlendMode
import android.graphics.BlendModeColorFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint as AndroidPaint
import androidx.collection.intSetOf
import androidx.compose.remote.core.Operation
import androidx.compose.remote.core.Operations
import androidx.compose.remote.core.PaintContext
import androidx.compose.remote.core.RemoteComposeBuffer
import androidx.compose.remote.core.WireBuffer as CoreWireBuffer
import androidx.compose.remote.core.operations.PaintData
import androidx.compose.remote.core.operations.paint.PaintBundle
import androidx.compose.remote.core.operations.paint.PaintChanges
import androidx.compose.remote.core.operations.paint.PaintPathEffects
import androidx.compose.remote.creation.compose.layout.RemoteCanvas
import androidx.compose.remote.creation.compose.shaders.RemoteShader
import androidx.compose.remote.creation.compose.state.CompatAndroidRemotePaint
import androidx.compose.remote.creation.compose.state.RemoteBlendMode
import androidx.compose.remote.creation.compose.state.RemoteBlendModeColorFilter
import androidx.compose.remote.creation.compose.state.RemoteColor
import androidx.compose.remote.creation.compose.state.RemoteFilterQuality
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createIdentity
import androidx.compose.remote.creation.compose.state.RemoteMatrix3x3.Companion.createRotate
import androidx.compose.remote.creation.compose.state.RemotePaint
import androidx.compose.remote.creation.compose.state.RemotePaintingStyle
import androidx.compose.remote.creation.compose.state.RemoteStrokeCap
import androidx.compose.remote.creation.compose.state.RemoteStrokeJoin
import androidx.compose.remote.creation.compose.state.asRemotePaint
import androidx.compose.remote.creation.compose.state.rc
import androidx.compose.remote.creation.compose.state.rf
import androidx.compose.remote.creation.compose.text.RemoteFontVariation
import androidx.compose.remote.creation.compose.text.RemoteTypeface
import androidx.compose.remote.creation.compose.text.RemoteTypeface.Companion.create
import androidx.compose.remote.creation.compose.text.toRemoteFontVariationSettings
import androidx.compose.remote.document.RemotePaintWriter
import androidx.compose.remote.document.RemoteStringId
import androidx.compose.remote.document.mvf
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.unit.sp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.ByteArrayInputStream
import kotlin.test.assertFailsWith
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PaintTrackerTest {
    private lateinit var creationState: RemoteComposeCaptureState
    private lateinit var tracker: PaintTracker
    private lateinit var remoteContext: AndroidRemoteContext
    private lateinit var paintContext: PaintContext

    @Before
    fun setUp() {
        creationState = createTestCreationState(width = 500, height = 500)
        tracker = PaintTracker()
        remoteContext = AndroidRemoteContext()
        remoteContext.useCanvas(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
        paintContext = remoteContext.paintContext!!
    }

    @Test
    fun testInitialSync() {
        val paint = RemotePaint {
            color = RemoteColor.Red
            strokeWidth = 5f.rf
        }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mColor).isEqualTo(android.graphics.Color.RED)
        assertThat(changes.mStrokeWidth).isEqualTo(5f)
    }

    @Test
    fun testInitialSync_WhiteColor() {
        val paint = RemotePaint { color = RemoteColor.White }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.colorSet).isTrue()
        assertThat(changes.mColor).isEqualTo(android.graphics.Color.WHITE)
    }

    @Test
    fun testInitialSync_DefaultColor() {
        val paint = RemotePaint()
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.colorSet).isTrue()
        assertThat(changes.mColor).isEqualTo(android.graphics.Color.BLACK)
    }

    @Test
    fun testDeltaOptimization() {
        val paint1 = RemotePaint {
            color = RemoteColor.Red
            strokeWidth = 5f.rf
        }
        tracker.updateWithPaint(paint1, PaintBundle(), creationState)
        tracker.reset(force = false)

        val paint2 = RemotePaint {
            color = RemoteColor.Red // Unchanged
            strokeWidth = 10f.rf // Changed
        }
        val bundle2 = PaintBundle()
        tracker.updateWithPaint(paint2, bundle2, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes)

        assertThat(changes.colorSet).isFalse()
        assertThat(changes.strokeWidthSet).isTrue()
        assertThat(changes.mStrokeWidth).isEqualTo(10f)
    }

    @Test
    fun testForceSync() {
        val paint = RemotePaint { color = RemoteColor.Red }
        tracker.updateWithPaint(paint, PaintBundle(), creationState)

        tracker.reset(force = true)

        val bundle2 = PaintBundle()
        tracker.updateWithPaint(paint, bundle2, creationState)

        assertThat(tracker.isChanged).isTrue()
        val changes = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes)
        assertThat(changes.colorSet).isTrue()
        assertThat(changes.mColor).isEqualTo(android.graphics.Color.RED)
    }

    @Test
    fun testStyleSync() {
        val paint = RemotePaint {
            style = RemotePaintingStyle.Stroke
            strokeCap = RemoteStrokeCap.Round
            strokeJoin = RemoteStrokeJoin.Bevel
        }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mStyle).isEqualTo(1) // STYLE_STROKE
        assertThat(changes.mStrokeCap).isEqualTo(1) // ROUND
        assertThat(changes.mStrokeJoin).isEqualTo(2) // BEVEL
    }

    @Test
    fun testComposeToAndroidTransition() {
        // Sync with DefaultRemotePaint first
        val paint1 = RemotePaint { color = RemoteColor.Blue }
        tracker.updateWithPaint(paint1, PaintBundle(), creationState)
        tracker.reset(force = false)

        // Sync with Android Paint
        val androidPaint =
            android.graphics.Paint().apply {
                color = android.graphics.Color.GREEN
                style = android.graphics.Paint.Style.FILL
            }
        val bundle2 = PaintBundle()
        tracker.updateWithPaint(androidPaint.asRemotePaint(), bundle2, creationState)

        assertThat(tracker.isChanged).isTrue()
        val changes = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes)
        assertThat(changes.mColor).isEqualTo(android.graphics.Color.GREEN)
    }

    @Test
    fun testTypefaceSync() {
        val paint = RemotePaint { typeface = RemoteTypeface.Monospace }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mFontType).isEqualTo(3) // FONT_TYPE_MONOSPACE
    }

    @Test
    fun testNamedTypefaceSync() {
        val paint = RemotePaint {
            typeface = RemoteTypeface.Named("RobotoFlex", weight = 700, isItalic = true)
        }
        val bundle = PaintBundle()
        val typefaceId = creationState.document.addText("RobotoFlex")
        remoteContext.loadText(typefaceId, "RobotoFlex")

        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mFontString).isEqualTo("RobotoFlex")
        assertThat(changes.mWeight).isEqualTo(700)
        assertThat(changes.mItalic).isTrue()
    }

    @Test
    fun testNamedTypefaceMapsToFontType() {
        val paintDefault = RemotePaint { typeface = create("default") }
        val paintMono = RemotePaint { typeface = create("monospace") }
        val paintSerif = RemotePaint { typeface = create("serif") }
        val paintSansSerif = RemotePaint { typeface = create("sans-serif") }

        val bundleDefault = PaintBundle()
        val bundleMono = PaintBundle()
        val bundleSerif = PaintBundle()
        val bundleSansSerif = PaintBundle()

        val changesDefault = TestPaintChanges()
        val changesMono = TestPaintChanges()
        val changesSerif = TestPaintChanges()
        val changesSansSerif = TestPaintChanges()

        tracker.updateWithPaint(paintDefault, bundleDefault, creationState)
        tracker.updateWithPaint(paintMono, bundleMono, creationState)
        tracker.updateWithPaint(paintSerif, bundleSerif, creationState)
        tracker.updateWithPaint(paintSansSerif, bundleSansSerif, creationState)

        bundleDefault.applyPaintChange(paintContext, changesDefault)
        bundleMono.applyPaintChange(paintContext, changesMono)
        bundleSerif.applyPaintChange(paintContext, changesSerif)
        bundleSansSerif.applyPaintChange(paintContext, changesSansSerif)

        assertThat(changesDefault.mFontType).isEqualTo(0) // FONT_TYPE_DEFAULT
        assertThat(changesMono.mFontType).isEqualTo(3) // FONT_TYPE_MONOSPACE
        assertThat(changesSerif.mFontType).isEqualTo(2) // FONT_TYPE_SERIF
        assertThat(changesSansSerif.mFontType).isEqualTo(1) // FONT_TYPE_SANS_SERIF
    }

    @Test
    fun testTypefaceStyleSync() {
        val paintNormal = RemotePaint {
            typeface = create("sans-serif", RemoteTypeface.Style.Normal)
        }
        val paintBold = RemotePaint { typeface = create("sans-serif", RemoteTypeface.Style.Bold) }
        val paintItalic = RemotePaint {
            typeface = create("sans-serif", RemoteTypeface.Style.Italic)
        }
        val paintBoldItalic = RemotePaint {
            typeface = create("sans-serif", RemoteTypeface.Style.BoldItalic)
        }

        val bundleNormal = PaintBundle()
        val bundleBold = PaintBundle()
        val bundleItalic = PaintBundle()
        val bundleBoldItalic = PaintBundle()

        val changesNormal = TestPaintChanges()
        val changesBold = TestPaintChanges()
        val changesItalic = TestPaintChanges()
        val changesBoldItalic = TestPaintChanges()

        tracker.updateWithPaint(paintNormal, bundleNormal, creationState)
        tracker.updateWithPaint(paintBold, bundleBold, creationState)
        tracker.updateWithPaint(paintItalic, bundleItalic, creationState)
        tracker.updateWithPaint(paintBoldItalic, bundleBoldItalic, creationState)

        bundleNormal.applyPaintChange(paintContext, changesNormal)
        bundleBold.applyPaintChange(paintContext, changesBold)
        bundleItalic.applyPaintChange(paintContext, changesItalic)
        bundleBoldItalic.applyPaintChange(paintContext, changesBoldItalic)

        assertThat(changesNormal.mWeight).isEqualTo(400)
        assertThat(changesNormal.mItalic).isFalse()

        assertThat(changesBold.mWeight).isEqualTo(700)
        assertThat(changesBold.mItalic).isFalse()

        assertThat(changesItalic.mWeight).isEqualTo(400)
        assertThat(changesItalic.mItalic).isTrue()

        assertThat(changesBoldItalic.mWeight).isEqualTo(700)
        assertThat(changesBoldItalic.mItalic).isTrue()
    }

    @Test
    fun testFontVariationSettingsSync() {
        val settings =
            RemoteFontVariation.Settings(
                RemoteFontVariation.weight(500.rf),
                RemoteFontVariation.width(100f.rf),
            )
        val paint = RemotePaint { fontVariationSettings = settings }
        val bundle = PaintBundle()

        val wghtId = creationState.document.addText("wght")
        val wdthId = creationState.document.addText("wdth")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(wdthId, "wdth")

        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wght", "wdth"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(500f, 100f))
    }

    @Test
    fun testFontFeatureSettingsSync() {
        val paint = RemotePaint { fontFeatureSettings = "tnum" }
        val bundle = PaintBundle()

        val tnumId = creationState.document.addText("tnum")
        remoteContext.loadText(tnumId, "tnum")

        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("tnum"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(1f))
    }

    @Test
    fun testMultipleFontFeatureSettingsSync() {
        val paint = RemotePaint { fontFeatureSettings = "'tnum' 1, 'zero' 1" }
        val bundle = PaintBundle()

        val tnumId = creationState.document.addText("tnum")
        val zeroId = creationState.document.addText("zero")
        remoteContext.loadText(tnumId, "tnum")
        remoteContext.loadText(zeroId, "zero")

        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("tnum", "zero"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(1f, 1f))
    }

    @Test
    fun testFontFeatureAndVariationSettingsCombinedSync() {
        val settings = RemoteFontVariation.Settings(RemoteFontVariation.weight(600.rf))
        val paint = RemotePaint {
            fontFeatureSettings = "tnum"
            fontVariationSettings = settings
        }
        val bundle = PaintBundle()

        val wghtId = creationState.document.addText("wght")
        val tnumId = creationState.document.addText("tnum")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(tnumId, "tnum")

        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wght", "tnum"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(600f, 1f))
    }

    @Test
    fun testFontVariationSettingsSync_WithoutCoreText_FallbackToWeight400() {
        val stateWithoutCoreText =
            createTestCreationState(
                width = 500,
                height = 500,
                profile =
                    createProfile(
                        supportedOperations = intSetOf(Operations.HEADER, Operations.DATA_TEXT)
                    ),
            )
        val paint = RemotePaint { fontVariationSettings = null }
        val bundle = PaintBundle()

        val wghtId = stateWithoutCoreText.document.addText("wght")
        remoteContext.loadText(wghtId, "wght")

        tracker.updateWithPaint(paint, bundle, stateWithoutCoreText)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags?.single()).isEqualTo("wght")
        assertThat(changes.mFontAxisValues?.single()).isEqualTo(400f)
    }

    @Test
    fun testFontVariationSettingsSync_WithoutCoreText_FallbackToWeight400NotResentForEqualWeight() {
        val stateWithoutCoreText =
            createTestCreationState(
                width = 500,
                height = 500,
                profile =
                    createProfile(
                        supportedOperations = intSetOf(Operations.HEADER, Operations.DATA_TEXT)
                    ),
            )
        tracker.updateWithPaint(
            RemotePaint { fontVariationSettings = null },
            PaintBundle(),
            stateWithoutCoreText,
        )
        tracker.reset(force = false)

        val paint = RemotePaint {
            fontVariationSettings = RemoteFontVariation.Settings(RemoteFontVariation.weight(400.rf))
        }
        tracker.updateWithPaint(paint, PaintBundle(), stateWithoutCoreText)

        assertThat(tracker.isChanged).isFalse()
    }

    @Test
    fun testFontVariationSettingsSync_WithoutCoreText_PreservesTypefaceWeight() {
        val stateWithoutCoreText =
            createTestCreationState(
                width = 500,
                height = 500,
                profile =
                    createProfile(
                        supportedOperations = intSetOf(Operations.HEADER, Operations.DATA_TEXT)
                    ),
            )
        val paint = RemotePaint {
            typeface = RemoteTypeface.Named("RobotoFlex", weight = 700, isItalic = false)
            fontVariationSettings = null
        }
        val bundle = PaintBundle()

        val robotoId = stateWithoutCoreText.document.addText("RobotoFlex")
        val wghtId = stateWithoutCoreText.document.addText("wght")
        remoteContext.loadText(robotoId, "RobotoFlex")
        remoteContext.loadText(wghtId, "wght")

        tracker.updateWithPaint(paint, bundle, stateWithoutCoreText)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags?.single()).isEqualTo("wght")
        assertThat(changes.mFontAxisValues?.single()).isEqualTo(700f)
    }

    @Test
    fun testFontVariationSettingsSync_WithCoreText_SendsEmptyAxis() {
        val stateWithCoreText =
            createTestCreationState(
                width = 500,
                height = 500,
                profile =
                    createProfile(
                        supportedOperations =
                            intSetOf(Operations.HEADER, Operations.DATA_TEXT, Operations.CORE_TEXT)
                    ),
            )
        val settings = RemoteFontVariation.Settings(RemoteFontVariation.weight(500.rf))
        val paintWithSettings = RemotePaint { fontVariationSettings = settings }
        val wghtId = stateWithCoreText.document.addText("wght")
        remoteContext.loadText(wghtId, "wght")
        tracker.updateWithPaint(paintWithSettings, PaintBundle(), stateWithCoreText)
        tracker.reset(force = false)

        val paintNull = RemotePaint { fontVariationSettings = null }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paintNull, bundle, stateWithCoreText)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.fontVariationAxesSet).isTrue()
        assertThat(changes.mFontAxisTags).isEmpty()
        assertThat(changes.mFontAxisValues).isEmpty()
    }

    private fun createStateWithCoreTextAndMatrix(): RemoteComposeCaptureState =
        createTestCreationState(
                width = 500,
                height = 500,
                profile =
                    createProfile(
                        supportedOperations =
                            intSetOf(
                                Operations.HEADER,
                                Operations.DATA_TEXT,
                                Operations.CORE_TEXT,
                                Operations.MATRIX_EXPRESSION,
                            )
                    ),
            )
            .also { state -> remoteContext.loadText(state.document.addText("wght"), "wght") }

    @Test
    fun testInvalidate_setsForceAndChangedFlags() {
        val paint = RemotePaint { color = RemoteColor.Red }
        tracker.updateWithPaint(paint, PaintBundle(), creationState)
        tracker.reset(force = false)
        tracker.updateWithPaint(paint, PaintBundle(), creationState)
        assertThat(tracker.isChanged).isFalse()

        tracker.invalidate()

        assertThat(tracker.force).isTrue()
        assertThat(tracker.isChanged).isTrue()
    }

    @Test
    fun testInvalidate_reemitsAllTrackedPropertiesAfterResetFalse() {
        val paint = RemotePaint {
            color = RemoteColor.Red
            strokeWidth = 6f.rf
            textSize = 18f.rf
            strokeCap = RemoteStrokeCap.Round
            strokeJoin = RemoteStrokeJoin.Bevel
            style = RemotePaintingStyle.Stroke
            blendMode = RemoteBlendMode.Multiply
            filterQuality = RemoteFilterQuality.High
            colorFilter = RemoteBlendModeColorFilter(RemoteColor.Blue, RemoteBlendMode.SrcIn)
        }
        tracker.updateWithPaint(paint, PaintBundle(), creationState)
        tracker.invalidate()
        tracker.reset(force = false)

        val reemittedBundle = PaintBundle()
        tracker.updateWithPaint(paint, reemittedBundle, creationState)

        assertThat(tracker.isChanged).isTrue()
        val changes = TestPaintChanges()
        reemittedBundle.applyPaintChange(paintContext, changes)
        assertThat(changes.colorSet).isTrue()
        assertThat(changes.mColor).isEqualTo(Color.RED)
        assertThat(changes.mStrokeWidth).isEqualTo(6f)
        assertThat(changes.mTextSize).isEqualTo(18f)
        assertThat(changes.mStrokeCap).isEqualTo(RemoteStrokeCap.Round.value)
        assertThat(changes.mStrokeJoin).isEqualTo(RemoteStrokeJoin.Bevel.value)
        assertThat(changes.mStyle).isEqualTo(RemotePaintingStyle.Stroke.value)
        assertThat(changes.mBlendMode).isEqualTo(RemoteBlendMode.Multiply.value)
        assertThat(changes.filterBitmapSet).isTrue()
        assertThat(changes.mFilterBitmap).isTrue()
        assertThat(changes.colorFilterSet).isTrue()
        assertThat(changes.mColorFilterColor).isEqualTo(Color.BLUE)
    }

    @Test
    fun testInvalidate_thenResetFalse_clearsNullableColorFilterShaderAndFontVariations() {
        val stateWithCoreText = createStateWithCoreTextAndMatrix()
        val initialPaint = RemotePaint {
            color = RemoteColor.Red
            colorFilter = RemoteBlendModeColorFilter(RemoteColor.Blue, RemoteBlendMode.SrcIn)
            shader = DummyShader(createRotate(45f.rf))
            fontVariationSettings = RemoteFontVariation.Settings(RemoteFontVariation.weight(600.rf))
        }
        tracker.updateWithPaint(initialPaint, PaintBundle(), stateWithCoreText)

        // Invalidate then call reset(force = false) (as RemoteCanvas.usePaintInternal does).
        // A paint with null colorFilter, shader, and fontVariationSettings must still clear all
        // three on the wire.
        tracker.invalidate()
        tracker.reset(force = false)
        val clearedBundle = PaintBundle()
        tracker.updateWithPaint(RemotePaint(), clearedBundle, stateWithCoreText)

        assertThat(tracker.isChanged).isTrue()
        val clearedChanges = TestPaintChanges()
        clearedBundle.applyPaintChange(paintContext, clearedChanges)
        assertThat(clearedChanges.mClearedMask and (1L shl PaintBundle.COLOR_FILTER))
            .isNotEqualTo(0L)
        assertThat(clearedChanges.shaderSet).isTrue()
        assertThat(clearedChanges.mShader).isEqualTo(0)
        assertThat(clearedChanges.fontVariationAxesSet).isTrue()
        assertThat(clearedChanges.mFontAxisTags).isEmpty()
        assertThat(clearedChanges.mFontAxisValues).isEmpty()
    }

    @Test
    fun testInvalidate_consumedAfterFirstEmit_subsequentIdenticalPaintDoesNotReemit() {
        val stateWithCoreText = createStateWithCoreTextAndMatrix()
        val defaultPaint = RemotePaint()
        tracker.invalidate()
        tracker.reset(force = false)
        tracker.updateWithPaint(defaultPaint, PaintBundle(), stateWithCoreText)

        tracker.reset(force = false)
        tracker.updateWithPaint(defaultPaint, PaintBundle(), stateWithCoreText)

        assertThat(tracker.isChanged).isFalse()
    }

    @Test
    fun testInvalidate_thenResetFalse_resetsIdentityShaderMatrixToZero() {
        val stateWithCoreText = createStateWithCoreTextAndMatrix()
        tracker.updateWithPaint(
            RemotePaint { shader = DummyShader(createRotate(45f.rf)) },
            PaintBundle(),
            stateWithCoreText,
        )

        tracker.invalidate()
        tracker.reset(force = false)
        val identityShaderBundle = PaintBundle()
        tracker.updateWithPaint(
            RemotePaint { shader = DummyShader(createIdentity()) },
            identityShaderBundle,
            stateWithCoreText,
        )

        val identityShaderChanges = TestPaintChanges()
        identityShaderBundle.applyPaintChange(paintContext, identityShaderChanges)
        assertThat(identityShaderChanges.mShaderMatrix).isEqualTo(0f)
    }

    @Test
    fun testInvalidate_directUpdateWithoutReset_consumesPendingForceSync() {
        val stateWithCoreText = createStateWithCoreTextAndMatrix()
        val identityShaderPaint = RemotePaint { shader = DummyShader(createIdentity()) }

        // Direct updateWithPaint after invalidate (without reset) consumes pendingForceSync so
        // the following reset(force = false) with identical paint does not re-emit.
        tracker.invalidate()
        tracker.updateWithPaint(identityShaderPaint, PaintBundle(), stateWithCoreText)
        tracker.reset(force = false)
        tracker.updateWithPaint(identityShaderPaint, PaintBundle(), stateWithCoreText)

        assertThat(tracker.isChanged).isFalse()
    }

    @Test
    fun testFontVariationSettingsSync_NegativeZero() {
        val wghtId = creationState.document.addText("wght")
        remoteContext.loadText(wghtId, "wght")
        val negativeZeroPaint = RemotePaint {
            fontVariationSettings =
                RemoteFontVariation.Settings(RemoteFontVariation.weight((-0f).rf))
        }
        val bundle = PaintBundle()
        tracker.updateWithPaint(negativeZeroPaint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.mFontAxisValues!!.single().toRawBits()).isEqualTo((-0f).toRawBits())

        tracker.reset(force = false)
        val zeroPaint = RemotePaint {
            fontVariationSettings = RemoteFontVariation.Settings(RemoteFontVariation.weight(0f.rf))
        }
        tracker.updateWithPaint(zeroPaint, PaintBundle(), creationState)

        // 0f and -0f are equal axis values, so the axes are not sent again.
        assertThat(tracker.isChanged).isFalse()
    }

    @Test
    fun testFontFeatureSettingsOverrideVariationAxesInPlace() {
        val paint = RemotePaint {
            fontVariationSettings =
                RemoteFontVariation.Settings(
                    RemoteFontVariation.width(100f.rf),
                    RemoteFontVariation.weight(700.rf),
                )
            fontFeatureSettings = "'wght' 300, tnum"
        }
        val bundle = PaintBundle()
        val wdthId = creationState.document.addText("wdth")
        val wghtId = creationState.document.addText("wght")
        val tnumId = creationState.document.addText("tnum")
        remoteContext.loadText(wdthId, "wdth")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(tnumId, "tnum")

        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wdth", "wght", "tnum"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(100f, 300f, 1f))
    }

    @Test
    fun testDuplicateFontFeatureSettings() {
        val featuresOnly = RemotePaint { fontFeatureSettings = "'tnum' 0, 'tnum' 1" }
        assertFailsWith<IllegalArgumentException> {
            tracker.updateWithPaint(featuresOnly, PaintBundle(), creationState)
        }

        val wghtId = creationState.document.addText("wght")
        val tnumId = creationState.document.addText("tnum")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(tnumId, "tnum")
        val withVariations = RemotePaint {
            fontVariationSettings = RemoteFontVariation.Settings(RemoteFontVariation.weight(400.rf))
            fontFeatureSettings = "'tnum' 0, 'tnum' 1"
        }
        val bundle = PaintBundle()
        tracker.reset(force = true)
        tracker.updateWithPaint(withVariations, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wght", "tnum"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(400f, 1f))
    }

    @Test
    fun testFontVariationSettingsSync_DensityDependentSettingThrows() {
        val paint = RemotePaint {
            fontVariationSettings =
                FontVariation.Settings(FontVariation.opticalSizing(16.sp))
                    .toRemoteFontVariationSettings()
        }

        val exception =
            assertFailsWith<IllegalArgumentException> {
                tracker.updateWithPaint(paint, PaintBundle(), creationState)
            }
        assertThat(exception).hasMessageThat().isEqualTo("density must not be null")
    }

    @Test
    fun testFontVariationSettingsSync_UnchangedDensityDependentSettingIsNotResolvedAgain() {
        val paint = RemotePaint {
            fontVariationSettings =
                FontVariation.Settings(FontVariation.opticalSizing(16.sp))
                    .toRemoteFontVariationSettings()
        }
        assertFailsWith<IllegalArgumentException> {
            tracker.updateWithPaint(paint, PaintBundle(), creationState)
        }

        tracker.reset(force = false)
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        // The tracker already holds these settings, so it does not resolve or send them again.
        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.fontVariationAxesSet).isFalse()
    }

    @Test
    fun testFontFeatureSettingsOverrideDensityDependentVariationAxis() {
        val paint = RemotePaint {
            fontVariationSettings =
                FontVariation.Settings(FontVariation.opticalSizing(16.sp))
                    .toRemoteFontVariationSettings()
            fontFeatureSettings = "'opsz' 12"
        }
        val bundle = PaintBundle()
        val opszId = creationState.document.addText("opsz")
        remoteContext.loadText(opszId, "opsz")

        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("opsz"))
        assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(12f))
    }

    // Note: The following tests are partially disabled out because Robolectric does not support
    // reading fontVariationSettings from android.graphics.Paint (the getter returns null).
    // See https://github.com/robolectric/robolectric/issues/11126
    // This prevents us from verifying that settings applied to Android Paint are picked up
    // by PaintTracker in unit tests. These should work on a real device or emulator (API 26+).
    //

    @Test
    fun testFontVariationSettingsSync_RemotePaint() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)

        val settings =
            RemoteFontVariation.Settings(
                RemoteFontVariation.weight(500.rf),
                RemoteFontVariation.width(100f.rf),
            )
        val paint = RemotePaint { fontVariationSettings = settings }
        val bundle = PaintBundle()

        // TODO fix after https://github.com/robolectric/robolectric/issues/11126
        //         assertThat(paint.fontVariationSettings).isNotNull()

        val wghtId = creationState.document.addText("wght")
        val wdthId = creationState.document.addText("wdth")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(wdthId, "wdth")

        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        // TODO fix after https://github.com/robolectric/robolectric/issues/11126
        //         assertThat(changes.fontVariationAxesSet).isTrue()
        //         assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wght", "wdth"))
        //         assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(500f, 100f))
    }

    @Test
    fun testFontVariationSettingsSync_AndroidPaintDirect() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O)

        val androidPaint = android.graphics.Paint()
        androidPaint.fontVariationSettings = "'wght' 500.0, 'wdth' 100.0"

        val paint = androidPaint.asRemotePaint()
        val bundle = PaintBundle()

        val wghtId = creationState.document.addText("wght")
        val wdthId = creationState.document.addText("wdth")
        remoteContext.loadText(wghtId, "wght")
        remoteContext.loadText(wdthId, "wdth")

        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        // TODO fix after https://github.com/robolectric/robolectric/issues/11126
        //         assertThat(changes.fontVariationAxesSet).isTrue()
        //         assertThat(changes.mFontAxisTags).isEqualTo(arrayOf("wght", "wdth"))
        //         assertThat(changes.mFontAxisValues).isEqualTo(floatArrayOf(500f, 100f))
    }

    @Test
    fun paintSnapshotTest() {
        val paint = RemotePaint { color = RemoteColor.Red }
        val remoteCanvas = RemoteCanvas(creationState)
        remoteCanvas.drawRect(0f.rf, 0f.rf, 100f.rf, 100f.rf, paint)

        // Modify the input paint immediately after capturing the draw operation
        paint.color = RemoteColor.Blue

        // Verify that modifying the input paint does not alter the emitted UsePaint operations
        remoteCanvas.flush()
        val buffer = creationState.writer.buffer
        val operations = ArrayList<Operation>()
        buffer.buffer.index = 0
        buffer.inflateFromBuffer(operations)

        val paintData = operations.filterIsInstance<PaintData>().first()
        val changes = TestPaintChanges()
        paintData.mPaintData.applyPaintChange(paintContext, changes)

        // If snapshotting failed, the mutation to Color.BLUE would have leaked into the recorded
        // operation
        assertThat(changes.mColor).isEqualTo(android.graphics.Color.RED)
    }

    @Test
    fun testShaderMatrix_identityMatrix_noShaderMatrixSet() {
        val paint = RemotePaint { shader = DummyShader(createIdentity()) }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mShaderMatrix).isNull()
    }

    @Test
    fun testShaderMatrix_nonIdentityMatrix_setsShaderMatrix() {
        val paint = RemotePaint { shader = DummyShader(createRotate(45f.rf)) }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.mShaderMatrix).isNotNull()
        assertThat(changes.mShaderMatrix).isNotEqualTo(0f)
    }

    @Test
    fun testShaderMatrix_transitionFromNonIdentityToIdentity_resetsShaderMatrix() {
        val paint1 = RemotePaint { shader = DummyShader(createRotate(45f.rf)) }
        val bundle1 = PaintBundle()
        tracker.updateWithPaint(paint1, bundle1, creationState)

        val paint2 = RemotePaint { shader = DummyShader(createIdentity()) }
        val bundle2 = PaintBundle()
        tracker.updateWithPaint(paint2, bundle2, creationState)

        val changes = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes)

        assertThat(changes.mShaderMatrix).isEqualTo(0f)
    }

    @Test
    fun testShaderMatrix_transitionFromIdentityToIdentity_doesNotSetShaderMatrix() {
        val paint1 = RemotePaint { shader = DummyShader(createIdentity()) }
        val bundle1 = PaintBundle()
        tracker.updateWithPaint(paint1, bundle1, creationState)

        val paint2 = RemotePaint { shader = DummyShader(createIdentity()) }
        val bundle2 = PaintBundle()
        tracker.updateWithPaint(paint2, bundle2, creationState)

        val changes = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes)

        assertThat(changes.mShaderMatrix).isNull()
    }

    @Test
    fun testFilterQuality_initialSync_default() {
        val paint = RemotePaint {}
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.filterBitmapSet).isTrue()
        assertThat(changes.mFilterBitmap).isTrue() // Defaults to Low -> true
    }

    @Test
    fun testFilterQuality_initialSync_none() {
        val paint = RemotePaint { filterQuality = RemoteFilterQuality.None }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.filterBitmapSet).isTrue()
        assertThat(changes.mFilterBitmap).isFalse()
    }

    @Test
    fun testFilterQuality_initialSync_low() {
        val paint = RemotePaint { filterQuality = RemoteFilterQuality.Low }
        val bundle = PaintBundle()
        tracker.updateWithPaint(paint, bundle, creationState)

        assertThat(tracker.isChanged).isTrue()

        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)

        assertThat(changes.filterBitmapSet).isTrue()
        assertThat(changes.mFilterBitmap).isTrue()
    }

    @Test
    fun testFilterQuality_deltaOptimization() {
        // Initial draw with Low (filtering on)
        val paint1 = RemotePaint { filterQuality = RemoteFilterQuality.Low }
        tracker.updateWithPaint(paint1, PaintBundle(), creationState)
        tracker.reset(force = false)

        // Second draw with None (filtering off) -> should emit update
        val paint2 = RemotePaint { filterQuality = RemoteFilterQuality.None }
        val bundle2 = PaintBundle()
        tracker.updateWithPaint(paint2, bundle2, creationState)

        assertThat(tracker.isChanged).isTrue()
        val changes2 = TestPaintChanges()
        bundle2.applyPaintChange(paintContext, changes2)
        assertThat(changes2.filterBitmapSet).isTrue()
        assertThat(changes2.mFilterBitmap).isFalse()

        // Third draw with None -> delta optimization should NOT re-emit filterBitmap
        tracker.reset(force = false)
        val paint3 = RemotePaint { filterQuality = RemoteFilterQuality.None }
        val bundle3 = PaintBundle()
        tracker.updateWithPaint(paint3, bundle3, creationState)
        val changes3 = TestPaintChanges()
        bundle3.applyPaintChange(paintContext, changes3)
        assertThat(changes3.filterBitmapSet).isFalse()
    }

    @Test
    fun testFilterQuality_compatAndroidRemotePaintFilterBitmapFalse() {
        val compatPaint = CompatAndroidRemotePaint().apply { isFilterBitmap = false }
        val bundle = PaintBundle()
        tracker.updateWithPaint(compatPaint.asRemotePaint(), bundle, creationState)

        assertThat(tracker.isChanged).isTrue()
        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        assertThat(changes.filterBitmapSet).isTrue()
        assertThat(changes.mFilterBitmap).isFalse()
    }

    @Test
    fun testAndroidPaintBlendModeSync() {
        assertThat(AndroidBlendModes.map { it.first })
            .containsExactlyElementsIn(AndroidBlendMode.entries)
        for ((androidBlendMode, remoteBlendMode) in AndroidBlendModes) {
            val androidPaint = AndroidPaint().apply { blendMode = androidBlendMode }
            assertThat(androidPaint.blendMode).isEqualTo(androidBlendMode)

            val paint = androidPaint.asRemotePaint()

            assertWithMessage("$androidBlendMode").that(paint.blendMode).isEqualTo(remoteBlendMode)
            assertWithMessage("$androidBlendMode")
                .that(initialSync(paint).mBlendMode)
                .isEqualTo(remoteBlendMode.value)
        }
    }

    @Test
    fun testAndroidPaintBlendModeColorFilterSync() {
        val filterColor = android.graphics.Color.argb(0x80, 0x12, 0x34, 0x56)
        for ((androidBlendMode, remoteBlendMode) in AndroidBlendModes) {
            val androidPaint =
                AndroidPaint().apply {
                    colorFilter = BlendModeColorFilter(filterColor, androidBlendMode)
                }

            val paint = androidPaint.asRemotePaint()
            val colorFilter = paint.colorFilter as RemoteBlendModeColorFilter

            assertWithMessage("$androidBlendMode").that(colorFilter.color).isEqualTo(filterColor.rc)
            assertWithMessage("$androidBlendMode")
                .that(colorFilter.blendMode)
                .isEqualTo(remoteBlendMode)
            val changes = initialSync(paint)
            assertWithMessage("$androidBlendMode")
                .that(changes.mColorFilterColor)
                .isEqualTo(filterColor)
            assertWithMessage("$androidBlendMode")
                .that(changes.mColorFilterMode)
                .isEqualTo(remoteBlendMode.value)
        }
    }

    @Test
    fun testAndroidPaintStyleSync() {
        val styles =
            listOf(
                Pair(AndroidPaint.Style.FILL, RemotePaintingStyle.Fill),
                Pair(AndroidPaint.Style.STROKE, RemotePaintingStyle.Stroke),
                Pair(
                    AndroidPaint.Style.FILL_AND_STROKE,
                    RemotePaintingStyle.Fill,
                ),
            )
        assertThat(styles.map { it.first }).containsExactlyElementsIn(AndroidPaint.Style.entries)
        for ((androidStyle, remoteStyle) in styles) {
            val androidPaint = AndroidPaint().apply { style = androidStyle }
            assertThat(androidPaint.style).isEqualTo(androidStyle)

            val paint = androidPaint.asRemotePaint()

            assertWithMessage("$androidStyle").that(paint.style).isEqualTo(remoteStyle)
            assertWithMessage("$androidStyle")
                .that(initialSync(paint).mStyle)
                .isEqualTo(remoteStyle.value)
        }
    }

    @Test
    fun testAndroidPaintStrokeCapSync() {
        val strokeCaps =
            listOf(
                Pair(AndroidPaint.Cap.BUTT, RemoteStrokeCap.Butt),
                Pair(AndroidPaint.Cap.ROUND, RemoteStrokeCap.Round),
                Pair(AndroidPaint.Cap.SQUARE, RemoteStrokeCap.Square),
            )
        assertThat(strokeCaps.map { it.first }).containsExactlyElementsIn(AndroidPaint.Cap.entries)
        for ((androidCap, remoteCap) in strokeCaps) {
            val androidPaint = AndroidPaint().apply { strokeCap = androidCap }
            assertThat(androidPaint.strokeCap).isEqualTo(androidCap)

            val paint = androidPaint.asRemotePaint()

            assertWithMessage("$androidCap").that(paint.strokeCap).isEqualTo(remoteCap)
            assertWithMessage("$androidCap")
                .that(initialSync(paint).mStrokeCap)
                .isEqualTo(remoteCap.value)
        }
    }

    @Test
    fun testAndroidPaintStrokeJoinSync() {
        val strokeJoins =
            listOf(
                Pair(AndroidPaint.Join.MITER, RemoteStrokeJoin.Miter),
                Pair(AndroidPaint.Join.ROUND, RemoteStrokeJoin.Round),
                Pair(AndroidPaint.Join.BEVEL, RemoteStrokeJoin.Bevel),
            )
        assertThat(strokeJoins.map { it.first })
            .containsExactlyElementsIn(AndroidPaint.Join.entries)
        for ((androidJoin, remoteJoin) in strokeJoins) {
            val androidPaint = AndroidPaint().apply { strokeJoin = androidJoin }
            assertThat(androidPaint.strokeJoin).isEqualTo(androidJoin)

            val paint = androidPaint.asRemotePaint()

            assertWithMessage("$androidJoin").that(paint.strokeJoin).isEqualTo(remoteJoin)
            assertWithMessage("$androidJoin")
                .that(initialSync(paint).mStrokeJoin)
                .isEqualTo(remoteJoin.value)
        }
    }

    @Test
    fun testAndroidPaintNullBlendModeStyleCapAndJoinSync() {
        val androidPaint = NullEnumPaint()
        assertThat(androidPaint.blendMode).isNull()
        assertThat(androidPaint.style).isNull()
        assertThat(androidPaint.strokeCap).isNull()
        assertThat(androidPaint.strokeJoin).isNull()

        val paint = androidPaint.asRemotePaint()
        val changes = initialSync(paint)

        assertThat(paint.blendMode).isEqualTo(RemoteBlendMode.SrcOver)
        assertThat(changes.mBlendMode).isEqualTo(RemoteBlendMode.SrcOver.value)
        assertThat(paint.style).isEqualTo(RemotePaintingStyle.Fill)
        assertThat(changes.mStyle).isEqualTo(RemotePaintingStyle.Fill.value)
        assertThat(paint.strokeCap).isEqualTo(RemoteStrokeCap.Butt)
        assertThat(changes.mStrokeCap).isEqualTo(RemoteStrokeCap.Butt.value)
        assertThat(paint.strokeJoin).isEqualTo(RemoteStrokeJoin.Miter)
        assertThat(changes.mStrokeJoin).isEqualTo(RemoteStrokeJoin.Miter.value)
    }

    /** Syncs [paint] with a new [PaintTracker] and returns the changes it writes. */
    private fun initialSync(paint: RemotePaint): TestPaintChanges {
        val bundle = PaintBundle()
        PaintTracker().updateWithPaint(paint, bundle, creationState)
        val changes = TestPaintChanges()
        bundle.applyPaintChange(paintContext, changes)
        return changes
    }

    /** A platform paint without a blend mode whose style, stroke cap, and stroke join are null. */
    private class NullEnumPaint : AndroidPaint() {
        override fun getStyle(): AndroidPaint.Style? = null

        override fun getStrokeCap(): AndroidPaint.Cap? = null

        override fun getStrokeJoin(): AndroidPaint.Join? = null
    }

    @Test
    fun testPaintBundleWriterExtendedMethods() {
        val dash = PaintPathEffects.dash(1f, 6f, 3f)
        val doc = creationState.document
        doc.writePaint { paint ->
            paint.setColor(0xFF112233.toInt())
            paint.setImageFilterQuality(2)
            paint.setAlpha(0.75f.mvf)
            paint.setTextStyle(typefaceId = 42, weight = 600, isItalic = false, isFontData = true)
            paint.setFallbackTypeFace(
                typefaceId = PaintBundle.FONT_TYPE_MONOSPACE,
                weight = 700,
                isItalic = true,
            )
            paint.setPathEffect(dash)
            paint.setTwoPointConicalGradient(
                colors = intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()),
                colorIdMask = 0,
                stops = listOf(0f.mvf, 1f.mvf),
                startX = 1f.mvf,
                startY = 2f.mvf,
                startRadius = 3f.mvf,
                endX = 20f.mvf,
                endY = 25f.mvf,
                endRadius = 10f.mvf,
                tileMode = 0,
            )
        }
        val coreBuf = RemoteComposeBuffer.fromInputStream(ByteArrayInputStream(doc.toByteArray()))
        val ops = ArrayList<Operation>()
        coreBuf.buffer.index = 0
        coreBuf.inflateFromBuffer(ops)
        val paintOp = ops.filterIsInstance<PaintData>().single()

        val expectedTail = PaintBundle()
        expectedTail.setAlpha(0.75f)
        expectedTail.setTextStyle(42, 600, false, true)
        expectedTail.setFallbackTypeFace(PaintBundle.FONT_TYPE_MONOSPACE, 700, true)
        expectedTail.setPathEffect(dash)
        expectedTail.setRadialGradient(
            intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()),
            0,
            floatArrayOf(0f, 1f),
            1f,
            2f,
            3f,
            20f,
            25f,
            10f,
            0,
        )
        val tailWb = CoreWireBuffer()
        expectedTail.writeBundle(tailWb)
        tailWb.index = 0
        val tailCount = tailWb.readInt()
        val expectedWords =
            IntArray(3 + tailCount).apply {
                this[0] = PaintBundle.COLOR
                this[1] = 0xFF112233.toInt()
                this[2] = PaintBundle.IMAGE_FILTER_QUALITY or (2 shl 16)
                for (i in 0 until tailCount) {
                    this[3 + i] = tailWb.readInt()
                }
            }

        val actualWb = CoreWireBuffer()
        paintOp.mPaintData.writeBundle(actualWb)
        actualWb.index = 0
        val actualCount = actualWb.readInt()
        val actualWords = IntArray(actualCount) { actualWb.readInt() }
        assertThat(actualWords).isEqualTo(expectedWords)

        val changes = TestPaintChanges()
        paintOp.mPaintData.applyPaintChange(paintContext, changes)
        assertThat(changes.mColor).isEqualTo(0xFF112233.toInt())
        assertThat(changes.mImageFilterQuality).isEqualTo(2)
        assertThat(changes.mAlpha).isEqualTo(0.75f)
        assertThat(changes.mFontType).isEqualTo(42)
        assertThat(changes.mWeight).isEqualTo(600)
        assertThat(changes.mFallbackFontType).isEqualTo(PaintBundle.FONT_TYPE_MONOSPACE)
        assertThat(changes.mFallbackWeight).isEqualTo(700)
        assertThat(changes.mFallbackItalic).isTrue()
        assertThat(changes.mPathEffect).isEqualTo(dash)
        assertThat(changes.twoPointConicalGradientSet).isTrue()
    }

    @Test
    fun testPaintBundleWriterLargePathEffectRoundTrip() {
        val intervals = FloatArray(128) { idx -> (idx + 1).toFloat() }
        val largeDash = PaintPathEffects.dash(2.5f, *intervals)
        val bundle = PaintBundle()
        val writer = PaintBundleWriter(bundle)
        writer.setColor(0xFF445566.toInt())
        writer.setImageFilterQuality(3)
        writer.setPathEffect(largeDash)
        writer.flush()

        val wireBuffer = CoreWireBuffer()
        bundle.writeBundle(wireBuffer)
        wireBuffer.index = 0
        val roundTripped = PaintBundle()
        roundTripped.readBundle(wireBuffer)

        val changes = TestPaintChanges()
        roundTripped.applyPaintChange(paintContext, changes)
        assertThat(changes.mColor).isEqualTo(0xFF445566.toInt())
        assertThat(changes.mImageFilterQuality).isEqualTo(3)
        assertThat(changes.mPathEffect).isEqualTo(largeDash)
    }

    private fun PaintTracker.updateWithPaint(
        paint: RemotePaint,
        bundle: PaintBundle,
        creationState: RemoteComposeCreationState,
    ) {
        updateWithPaint(paint, PaintBundleWriter(bundle), creationState)
    }

    private fun AndroidRemoteContext.loadText(id: RemoteStringId, text: String) {
        loadText(id.id, text)
    }

    private class DummyShader(override var remoteMatrix3x3: RemoteMatrix3x3) : RemoteShader() {
        override fun apply(
            creationState: RemoteComposeCreationState,
            paintWriter: RemotePaintWriter,
        ) {
            paintWriter.setShader(1)
        }
    }

    // Helper classes for verification
    class TestPaintChanges : PaintChanges {
        var mColor: Int = 0
        var colorSet = false
        var mStrokeWidth: Float = 0f
        var strokeWidthSet = false
        var mAlpha: Float = 1f
        var alphaSet = false
        var mStyle: Int = -1
        var mStrokeCap: Int = -1
        var mStrokeJoin: Int = -1
        var mStrokeMiter: Float = 0f
        var mFontType: Int = -1
        var mFontAxisTags: Array<out String>? = null
        var mFontAxisValues: FloatArray? = null
        var fontVariationAxesSet = false
        var mFontString: String? = null
        var mWeight: Int = -1
        var mItalic: Boolean = false

        override fun setColor(color: Int) {
            this.mColor = color
            this.colorSet = true
        }

        override fun setStrokeWidth(width: Float) {
            this.mStrokeWidth = width
            this.strokeWidthSet = true
        }

        override fun setAlpha(a: Float) {
            this.mAlpha = a
            this.alphaSet = true
        }

        override fun setStyle(style: Int) {
            this.mStyle = style
        }

        override fun setStrokeCap(cap: Int) {
            this.mStrokeCap = cap
        }

        override fun setStrokeJoin(join: Int) {
            this.mStrokeJoin = join
        }

        override fun setStrokeMiter(miter: Float) {
            this.mStrokeMiter = miter
        }

        override fun setTypeFace(fontType: Int, weight: Int, italic: Boolean) {
            this.mFontType = fontType
            this.mWeight = weight
            this.mItalic = italic
        }

        var mTextSize: Float = -1f

        override fun setTextSize(size: Float) {
            this.mTextSize = size
        }

        override fun setTypeFace(fontString: String, weight: Int, italic: Boolean) {
            this.mFontString = fontString
            this.mWeight = weight
            this.mItalic = italic
        }

        var mFallbackFontType: Int = -1
        var mFallbackWeight: Int = -1
        var mFallbackItalic: Boolean = false
        var mImageFilterQuality: Int = -1
        var mPathEffect: FloatArray? = null
        var twoPointConicalGradientSet: Boolean = false

        override fun setFallbackTypeFace(fontType: Int, weight: Int, italic: Boolean) {
            this.mFallbackFontType = fontType
            this.mFallbackWeight = weight
            this.mFallbackItalic = italic
        }

        var mShader: Int = -1
        var shaderSet: Boolean = false

        override fun setShader(shader: Int) {
            this.mShader = shader
            this.shaderSet = true
        }

        override fun setImageFilterQuality(quality: Int) {
            this.mImageFilterQuality = quality
        }

        var mBlendMode: Int = -1

        override fun setBlendMode(mode: Int) {
            this.mBlendMode = mode
        }

        var mFilterBitmap: Boolean = true
        var filterBitmapSet: Boolean = false

        override fun setFilterBitmap(filter: Boolean) {
            this.mFilterBitmap = filter
            this.filterBitmapSet = true
        }

        override fun setAntiAlias(aa: Boolean) {}

        var mShaderMatrix: Float? = null
        var mColorFilterColor: Int = 0
        var mColorFilterMode: Int = -1
        var colorFilterSet: Boolean = false
        var mClearedMask: Long = 0L

        override fun setColorFilter(color: Int, mode: Int) {
            this.mColorFilterColor = color
            this.mColorFilterMode = mode
            this.colorFilterSet = true
        }

        override fun setShaderMatrix(matrixId: Float) {
            this.mShaderMatrix = matrixId
        }

        override fun clear(mask: Long) {
            this.mClearedMask = this.mClearedMask or mask
        }

        override fun setLinearGradient(
            colorsArray: IntArray,
            stopsArray: FloatArray?,
            startX: Float,
            startY: Float,
            endX: Float,
            endY: Float,
            tileMode: Int,
        ) {}

        override fun setRadialGradient(
            colorsArray: IntArray,
            stopsArray: FloatArray?,
            centerX: Float,
            centerY: Float,
            radius: Float,
            tileMode: Int,
        ) {}

        override fun setRadialGradient(
            colors: IntArray,
            stops: FloatArray?,
            startX: Float,
            startY: Float,
            startRadius: Float,
            endX: Float,
            endY: Float,
            endRadius: Float,
            tileMode: Int,
        ) {
            this.twoPointConicalGradientSet = true
        }

        override fun setSweepGradient(
            colorsArray: IntArray,
            stopsArray: FloatArray?,
            centerX: Float,
            centerY: Float,
        ) {}

        override fun setFontVariationAxes(tags: Array<out String>, values: FloatArray) {
            this.mFontAxisTags = tags
            this.mFontAxisValues = values
            this.fontVariationAxesSet = true
        }

        override fun setTextureShader(
            bitmapId: Int,
            tileX: Short,
            tileY: Short,
            filterMode: Short,
            maxAnisotropy: Short,
        ) {}

        override fun setPathEffect(pathEffect: FloatArray?) {
            this.mPathEffect = pathEffect
        }
    }
}

/** Every platform blend mode with the remote blend mode that it converts to. */
private val AndroidBlendModes =
    listOf(
        Pair(AndroidBlendMode.CLEAR, RemoteBlendMode.Clear),
        Pair(AndroidBlendMode.SRC, RemoteBlendMode.Src),
        Pair(AndroidBlendMode.DST, RemoteBlendMode.Dst),
        Pair(AndroidBlendMode.SRC_OVER, RemoteBlendMode.SrcOver),
        Pair(AndroidBlendMode.DST_OVER, RemoteBlendMode.DstOver),
        Pair(AndroidBlendMode.SRC_IN, RemoteBlendMode.SrcIn),
        Pair(AndroidBlendMode.DST_IN, RemoteBlendMode.DstIn),
        Pair(AndroidBlendMode.SRC_OUT, RemoteBlendMode.SrcOut),
        Pair(AndroidBlendMode.DST_OUT, RemoteBlendMode.DstOut),
        Pair(AndroidBlendMode.SRC_ATOP, RemoteBlendMode.SrcAtop),
        Pair(AndroidBlendMode.DST_ATOP, RemoteBlendMode.DstAtop),
        Pair(AndroidBlendMode.XOR, RemoteBlendMode.Xor),
        Pair(AndroidBlendMode.PLUS, RemoteBlendMode.Plus),
        Pair(AndroidBlendMode.MODULATE, RemoteBlendMode.Modulate),
        Pair(AndroidBlendMode.SCREEN, RemoteBlendMode.Screen),
        Pair(AndroidBlendMode.OVERLAY, RemoteBlendMode.Overlay),
        Pair(AndroidBlendMode.DARKEN, RemoteBlendMode.Darken),
        Pair(AndroidBlendMode.LIGHTEN, RemoteBlendMode.Lighten),
        Pair(AndroidBlendMode.COLOR_DODGE, RemoteBlendMode.ColorDodge),
        Pair(AndroidBlendMode.COLOR_BURN, RemoteBlendMode.ColorBurn),
        Pair(AndroidBlendMode.HARD_LIGHT, RemoteBlendMode.Hardlight),
        Pair(AndroidBlendMode.SOFT_LIGHT, RemoteBlendMode.Softlight),
        Pair(AndroidBlendMode.DIFFERENCE, RemoteBlendMode.Difference),
        Pair(AndroidBlendMode.EXCLUSION, RemoteBlendMode.Exclusion),
        Pair(AndroidBlendMode.MULTIPLY, RemoteBlendMode.Multiply),
        Pair(AndroidBlendMode.HUE, RemoteBlendMode.Hue),
        Pair(AndroidBlendMode.SATURATION, RemoteBlendMode.Saturation),
        Pair(AndroidBlendMode.COLOR, RemoteBlendMode.Color),
        Pair(AndroidBlendMode.LUMINOSITY, RemoteBlendMode.Luminosity),
    )
