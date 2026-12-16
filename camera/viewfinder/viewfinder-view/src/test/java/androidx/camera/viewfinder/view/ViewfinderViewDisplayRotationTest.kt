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

package androidx.camera.viewfinder.view

import android.app.Activity
import android.app.Presentation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.SurfaceTexture
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Looper.getMainLooper
import android.util.Size
import android.view.Display
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.camera.viewfinder.core.ScaleType
import androidx.camera.viewfinder.core.TransformationInfo
import androidx.camera.viewfinder.core.TransformationMode
import androidx.camera.viewfinder.core.ViewfinderSurfaceRequest
import androidx.camera.viewfinder.core.impl.RefCounted
import androidx.camera.viewfinder.core.impl.Transformations
import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadows.ShadowDisplay
import org.robolectric.shadows.ShadowDisplayManager

/** Robolectric unit tests for external display rotation handling in [ViewfinderView]. */
@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(sdk = [Config.TARGET_SDK])
class ViewfinderViewDisplayRotationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val defaultDisplay: Display = ShadowDisplay.getDefaultDisplay()
    private val addedDisplayIds = mutableListOf<Int>()
    private val cleanupActions = mutableListOf<() -> Unit>()
    private var activityController: ActivityController<Activity>? = null
    private var presentationToDismiss: Presentation? = null

    @Before
    fun setUp() {
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
    }

    @After
    fun tearDown() {
        for (action in cleanupActions.asReversed()) {
            action()
        }
        cleanupActions.clear()
        presentationToDismiss?.dismiss()
        presentationToDismiss = null
        activityController?.pause()?.stop()?.destroy()
        activityController = null
        for (displayId in addedDisplayIds) {
            ShadowDisplayManager.removeDisplay(displayId)
        }
        addedDisplayIds.clear()
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(getMainLooper()).idle()
    }

    @Test
    fun embeddedMode_onExternalDisplay_followsDefaultDisplayRotation() {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val externalDisplayId =
            ShadowDisplayManager.addDisplay("w1920dp-h1080dp", /* displayType= */ 2)
        addedDisplayIds.add(externalDisplayId)
        val externalDisplay = displayManager.getDisplay(externalDisplayId)
        assertThat(
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS).map {
                    it.displayId
                }
            )
            .doesNotContain(externalDisplayId)
        shadowOf(externalDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)

        val viewfinderView =
            createAttachedViewfinderView(
                width = 300,
                height = 200,
                displayOverride = externalDisplay,
            )
        assertThat(viewfinderView.display.displayId).isEqualTo(externalDisplayId)

        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 0,
                transformationMode = TransformationMode.DEFERRED,
            )
        val request =
            ViewfinderSurfaceRequest(
                width = SURFACE_WIDTH,
                height = SURFACE_HEIGHT,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val textureView = provideTextureViewSurface(viewfinderView)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        // Quarter-turn (90 -> 0) on DEFAULT_DISPLAY updates TextureView correction immediately.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 0,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        // Subsequent quarter-turn (0 -> 270) also updates TextureView correction immediately.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_270)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 270,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        // Rotating the external display itself must be ignored.
        shadowOf(externalDisplay).setRotation(Surface.ROTATION_180)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 270,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )
    }

    @Test
    fun embeddedMode_onDefaultDisplay_ignoresExternalDisplayChanges() {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val externalDisplayId =
            ShadowDisplayManager.addDisplay("w1920dp-h1080dp", /* displayType= */ 2)
        addedDisplayIds.add(externalDisplayId)
        val externalDisplay = displayManager.getDisplay(externalDisplayId)
        assertThat(
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS).map {
                    it.displayId
                }
            )
            .doesNotContain(externalDisplayId)
        shadowOf(externalDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)

        val viewfinderView =
            createAttachedViewfinderView(width = 200, height = 300, displayOverride = null)
        assertThat(viewfinderView.display.displayId).isEqualTo(Display.DEFAULT_DISPLAY)

        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 90,
                transformationMode = TransformationMode.DEFERRED,
            )
        val request =
            ViewfinderSurfaceRequest(
                width = SURFACE_WIDTH,
                height = SURFACE_HEIGHT,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val textureView = provideTextureViewSurface(viewfinderView)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        val initialTransform = textureView.getTransform(null)
        assertThat(initialTransform.isIdentity).isTrue()

        shadowOf(externalDisplay).setRotation(Surface.ROTATION_180)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null)).isEqualTo(initialTransform)

        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )
    }

    @Test
    fun embeddedMode_onSecondaryBuiltInDisplay_followsOwnDisplayRotation() {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val builtInDisplayId =
            ShadowDisplayManager.addDisplay("w1080dp-h1920dp", /* displayType= */ 1)
        addedDisplayIds.add(builtInDisplayId)
        val builtInDisplay = displayManager.getDisplay(builtInDisplayId)
        assertThat(
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS).map {
                    it.displayId
                }
            )
            .contains(builtInDisplayId)
        shadowOf(builtInDisplay).setRotation(Surface.ROTATION_90)
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)

        val viewfinderView =
            createAttachedViewfinderView(
                width = 200,
                height = 300,
                displayOverride = builtInDisplay,
            )
        assertThat(viewfinderView.display.displayId).isEqualTo(builtInDisplayId)

        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 0,
                transformationMode = TransformationMode.DEFERRED,
            )
        val request =
            ViewfinderSurfaceRequest(
                width = SURFACE_WIDTH,
                height = SURFACE_HEIGHT,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val textureView = provideTextureViewSurface(viewfinderView)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        // Rotating DEFAULT_DISPLAY must be ignored on a secondary built-in display.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_180)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        // Rotating the secondary built-in display itself updates TextureView correction.
        shadowOf(builtInDisplay).setRotation(Surface.ROTATION_270)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 270,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM, Build.VERSION_CODES.BAKLAVA])
    fun preApi36Point1_secondaryBuiltInDisplay_fallsBackToDefaultDisplay() {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val builtInDisplayId =
            ShadowDisplayManager.addDisplay("w1080dp-h1920dp", /* displayType= */ 1)
        addedDisplayIds.add(builtInDisplayId)
        val builtInDisplay = displayManager.getDisplay(builtInDisplayId)
        shadowOf(builtInDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)

        val viewfinderView =
            createAttachedViewfinderView(
                width = 200,
                height = 300,
                displayOverride = builtInDisplay,
            )
        assertThat(viewfinderView.display.displayId).isEqualTo(builtInDisplayId)

        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 0,
                transformationMode = TransformationMode.DEFERRED,
            )
        val request =
            ViewfinderSurfaceRequest(
                width = SURFACE_WIDTH,
                height = SURFACE_HEIGHT,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val textureView = provideTextureViewSurface(viewfinderView)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )

        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(getMainLooper()).idle()
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 0,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun getBitmap_onExternalDisplay_followsDefaultDisplayRotation() {
        val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val externalDisplayId =
            ShadowDisplayManager.addDisplay("w1920dp-h1080dp", /* displayType= */ 2)
        addedDisplayIds.add(externalDisplayId)
        val externalDisplay = displayManager.getDisplay(externalDisplayId)
        assertThat(
                displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS).map {
                    it.displayId
                }
            )
            .doesNotContain(externalDisplayId)
        shadowOf(externalDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)

        val viewfinderView =
            createAttachedViewfinderView(
                width = 200,
                height = 200,
                displayOverride = externalDisplay,
            )
        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 0,
                transformationMode = TransformationMode.DEFERRED,
            )
        viewfinderView.mViewfinderTransformation.setResolution(Size(200, 200))

        val sourceBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        cleanupActions.add { sourceBitmap.recycle() }
        val canvas = Canvas(sourceBitmap)
        val paint = Paint()
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, 100f, 100f, paint)
        paint.color = Color.GREEN
        canvas.drawRect(100f, 0f, 200f, 100f, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, 100f, 100f, 200f, paint)
        paint.color = Color.YELLOW
        canvas.drawRect(100f, 100f, 200f, 200f, paint)

        val stubTextureView = TextureView(viewfinderView.context)
        viewfinderView.mImplementation =
            object :
                ViewfinderImplementation(viewfinderView, viewfinderView.mViewfinderTransformation) {
                override fun getViewfinder(): View = stubTextureView

                override fun onSurfaceRequested(
                    surfaceRequest: ViewfinderSurfaceRequest,
                    surfaceResponse: CallbackToFutureAdapter.Completer<RefCounted<Surface>>,
                ) {}

                override fun onImplementationReplaced() {}

                override fun getViewfinderBitmap(): Bitmap = sourceBitmap
            }

        fun readQuadrantColors(bitmap: Bitmap): List<Int> {
            cleanupActions.add { bitmap.recycle() }
            return listOf(
                bitmap.getPixel(50, 50),
                bitmap.getPixel(150, 50),
                bitmap.getPixel(50, 150),
                bitmap.getPixel(150, 150),
            )
        }

        // At DEFAULT_DISPLAY = ROTATION_90 (270° clockwise content correction),
        // quadrants (TL=R, TR=G, BL=B, BR=Y) rotate to (TL=G, TR=Y, BL=R, BR=B).
        assertThat(readQuadrantColors(checkNotNull(viewfinderView.bitmap)))
            .isEqualTo(listOf(Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE))

        // Rotating the external display itself must be ignored.
        shadowOf(externalDisplay).setRotation(Surface.ROTATION_180)
        shadowOf(getMainLooper()).idle()
        assertThat(readQuadrantColors(checkNotNull(viewfinderView.bitmap)))
            .isEqualTo(listOf(Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE))

        // Rotating DEFAULT_DISPLAY back to ROTATION_0 restores upright quadrants.
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_0)
        shadowOf(getMainLooper()).idle()
        assertThat(readQuadrantColors(checkNotNull(viewfinderView.bitmap)))
            .isEqualTo(listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW))
    }

    @Test
    fun requestSurfaceSessionBeforeAttach_externalMode_appliesTransformAfterAttach() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        activityController = controller
        val activity = controller.get()
        val viewfinderView = ViewfinderView(activity)
        assertThat(viewfinderView.display).isNull()

        viewfinderView.scaleType = ScaleType.FIT_CENTER
        viewfinderView.transformationInfo = TransformationInfo(sourceRotation = 90)
        val request =
            ViewfinderSurfaceRequest(
                width = 4080,
                height = 3072,
                implementationMode = ImplementationMode.EXTERNAL,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val container = FrameLayout(activity)
        container.addView(viewfinderView, FrameLayout.LayoutParams(1008, 2244))
        activity.setContentView(container)
        container.measure(
            View.MeasureSpec.makeMeasureSpec(1008, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2244, View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, 1008, 2244)
        shadowOf(getMainLooper()).idle()

        val surfaceView = findSurfaceView(viewfinderView)
        val callback =
            (viewfinderView.mImplementation as SurfaceViewImplementation).mSurfaceHolderCallback
        val holder: SurfaceHolder = surfaceView.holder
        callback.surfaceChanged(holder, PixelFormat.OPAQUE, 4080, 3072)
        cleanupActions.add { callback.surfaceDestroyed(holder) }
        shadowOf(getMainLooper()).idle()

        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        assertThat(surfaceView.scaleX).isWithin(1e-3f).of(1008f / 4080f)
        assertThat(surfaceView.scaleY).isWithin(1e-3f).of(1338.75f / 3072f)
        assertThat(surfaceView.translationX).isWithin(1e-3f).of(0f)
        assertThat(surfaceView.translationY).isWithin(1e-3f).of(452.625f)
    }

    @Test
    fun requestSurfaceSessionBeforeAttach_embeddedMode_appliesTransformAfterAttach() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        activityController = controller
        val activity = controller.get()
        val viewfinderView = ViewfinderView(activity)
        assertThat(viewfinderView.display).isNull()

        viewfinderView.scaleType = ScaleType.FIT_CENTER
        viewfinderView.transformationInfo = TransformationInfo(sourceRotation = 90)
        val request =
            ViewfinderSurfaceRequest(
                width = 4080,
                height = 3072,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val container = FrameLayout(activity)
        container.addView(viewfinderView, FrameLayout.LayoutParams(1008, 2244))
        activity.setContentView(container)
        container.measure(
            View.MeasureSpec.makeMeasureSpec(1008, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2244, View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, 1008, 2244)
        shadowOf(getMainLooper()).idle()

        val textureView = provideTextureViewSurface(viewfinderView, 4080, 3072)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }

        assertThat(textureView.scaleX).isWithin(1e-3f).of(1008f / 4080f)
        assertThat(textureView.scaleY).isWithin(1e-3f).of(1338.75f / 3072f)
        assertThat(textureView.translationX).isWithin(1e-3f).of(0f)
        assertThat(textureView.translationY).isWithin(1e-3f).of(452.625f)
        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 0,
                    width = 4080,
                    height = 3072,
                )
            )
    }

    @Test
    fun reattachAfterDisplayRotationChange_updatesTextureViewTransform() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        activityController = controller
        val activity = controller.get()
        val container = FrameLayout(activity)
        val viewfinderView = ViewfinderView(activity)
        container.addView(viewfinderView, FrameLayout.LayoutParams(200, 300))
        activity.setContentView(container)
        container.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, 200, 300)
        shadowOf(getMainLooper()).idle()

        viewfinderView.transformationInfo =
            TransformationInfo(
                sourceRotation = 90,
                transformationMode = TransformationMode.DEFERRED,
            )
        val request =
            ViewfinderSurfaceRequest(
                width = SURFACE_WIDTH,
                height = SURFACE_HEIGHT,
                implementationMode = ImplementationMode.EMBEDDED,
            )
        val sessionFuture = viewfinderView.requestSurfaceSessionAsync(request)
        cleanupActions.add { sessionFuture.cancel(false) }

        val textureView = provideTextureViewSurface(viewfinderView)
        assertThat(sessionFuture.isDone).isTrue()
        val session = sessionFuture.get()
        cleanupActions.add { session.close() }
        assertThat(textureView.getTransform(null).isIdentity).isTrue()

        // Detach, rotate DEFAULT_DISPLAY while detached, and re-attach with the exact same size.
        // Robolectric retains the Surface across detach, exercising redrawViewfinder() on attach.
        container.removeView(viewfinderView)
        shadowOf(getMainLooper()).idle()
        shadowOf(defaultDisplay).setRotation(Surface.ROTATION_90)
        shadowOf(getMainLooper()).idle()

        container.addView(viewfinderView, FrameLayout.LayoutParams(200, 300))
        container.measure(
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, 200, 300)
        shadowOf(getMainLooper()).idle()

        assertThat(textureView.getTransform(null))
            .isEqualTo(
                Transformations.getTextureViewCorrectionMatrix(
                    displayRotationDegrees = 90,
                    width = SURFACE_WIDTH,
                    height = SURFACE_HEIGHT,
                )
            )
    }

    private fun createAttachedViewfinderView(
        width: Int,
        height: Int,
        displayOverride: Display?,
    ): ViewfinderView {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        activityController = controller
        val activity = controller.get()
        val parentContext =
            if (displayOverride != null) {
                Presentation(activity, displayOverride).also { presentationToDismiss = it }.context
            } else {
                activity
            }
        val container = FrameLayout(parentContext)
        val viewfinderView = ViewfinderView(parentContext)
        container.addView(viewfinderView, FrameLayout.LayoutParams(width, height))
        val presentation = presentationToDismiss
        if (presentation != null) {
            presentation.setContentView(container)
            presentation.show()
        } else {
            activity.setContentView(container)
        }
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        container.layout(0, 0, width, height)
        shadowOf(getMainLooper()).idle()
        return viewfinderView
    }

    private fun provideTextureViewSurface(
        viewfinderView: ViewfinderView,
        width: Int = SURFACE_WIDTH,
        height: Int = SURFACE_HEIGHT,
    ): TextureView {
        for (i in 0 until viewfinderView.childCount) {
            val child = viewfinderView.getChildAt(i)
            if (child is TextureView) {
                val surfaceTexture = SurfaceTexture(0)
                val listener = checkNotNull(child.surfaceTextureListener)
                listener.onSurfaceTextureAvailable(surfaceTexture, width, height)
                cleanupActions.add { listener.onSurfaceTextureDestroyed(surfaceTexture) }
                shadowOf(getMainLooper()).idle()
                return child
            }
        }
        throw AssertionError("Expected TextureView child in ViewfinderView")
    }

    private fun findSurfaceView(viewfinderView: ViewfinderView): SurfaceView {
        for (i in 0 until viewfinderView.childCount) {
            val child = viewfinderView.getChildAt(i)
            if (child is SurfaceView) {
                return child
            }
        }
        throw AssertionError("Expected SurfaceView child in ViewfinderView")
    }

    private companion object {
        private const val SURFACE_WIDTH = 640
        private const val SURFACE_HEIGHT = 480
    }
}
