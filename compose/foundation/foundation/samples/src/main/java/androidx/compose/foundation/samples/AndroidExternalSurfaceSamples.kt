/*
 * Copyright 2023 The Android Open Source Project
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

package androidx.compose.foundation.samples

import android.graphics.Rect
import android.os.Build
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.WindowManager
import android.widget.TextView
import android.window.InputTransferToken
import androidx.annotation.RequiresApi
import androidx.annotation.Sampled
import androidx.compose.foundation.AndroidEmbeddedExternalSurface
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.AndroidExternalSurfaceZOrder
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.sin
import kotlinx.coroutines.awaitCancellation

@Sampled
@Composable
fun AndroidExternalSurfaceColors() {
    AndroidExternalSurface(modifier = Modifier.fillMaxWidth().height(400.dp)) {
        // Resources can be initialized/cached here

        // A surface is available, we can start rendering
        onSurface { surface, width, height ->
            var w = width
            var h = height

            // Initial draw to avoid a black frame
            surface.lockCanvas(Rect(0, 0, w, h)).apply {
                drawColor(Color.Blue.toArgb())
                surface.unlockCanvasAndPost(this)
            }

            // React to surface dimension changes
            surface.onChanged { newWidth, newHeight ->
                w = newWidth
                h = newHeight
            }

            // Cleanup if needed
            surface.onDestroyed {}

            // Render loop, automatically cancelled on surface destruction
            while (true) {
                withFrameNanos { time ->
                    surface.lockCanvas(Rect(0, 0, w, h)).apply {
                        val timeMs = time / 1_000_000L
                        val t = 0.5f + 0.5f * sin(timeMs / 1_000.0f)
                        drawColor(lerp(Color.Blue, Color.Green, t).toArgb())
                        surface.unlockCanvasAndPost(this)
                    }
                }
            }
        }
    }
}

@Sampled
@Composable
fun AndroidEmbeddedExternalSurfaceColors() {
    AndroidEmbeddedExternalSurface(modifier = Modifier.fillMaxWidth().height(400.dp)) {
        // Resources can be initialized/cached here

        // A surface is available, we can start rendering
        onSurface { surface, width, height ->
            var w = width
            var h = height

            // Initial draw to avoid a black frame
            surface.lockCanvas(Rect(0, 0, w, h)).apply {
                drawColor(Color.Yellow.toArgb())
                surface.unlockCanvasAndPost(this)
            }

            // React to surface dimension changes
            surface.onChanged { newWidth, newHeight ->
                w = newWidth
                h = newHeight
            }

            // Cleanup if needed
            surface.onDestroyed {}

            // Render loop, automatically cancelled on surface destruction
            while (true) {
                withFrameNanos { time ->
                    surface.lockCanvas(Rect(0, 0, w, h)).apply {
                        val timeMs = time / 1_000_000L
                        val t = 0.5f + 0.5f * sin(timeMs / 1_000.0f)
                        drawColor(lerp(Color.Yellow, Color.Red, t).toArgb())
                        surface.unlockCanvasAndPost(this)
                    }
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.R)
@Sampled
@Composable
fun AndroidExternalSurfaceChildSurfaceHostSample() {
    val context = LocalContext.current

    AndroidExternalSurface(
        modifier = Modifier.fillMaxWidth().height(200.dp),
        zOrder = AndroidExternalSurfaceZOrder.OnTop,
    ) {
        onChildSurfaceHost {
            val viewHost =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                    SurfaceControlViewHost(context, display, inputTransferToken)
                } else {
                    SurfaceControlViewHost(context, display, hostToken)
                }
            try {
                val embeddedView =
                    TextView(context).apply {
                        text = "Embedded SurfacePackage Content"
                        setBackgroundColor(Color.Cyan.toArgb())
                    }
                viewHost.setView(embeddedView, size.width, size.height)
                setChildSurfacePackage(viewHost.surfacePackage)

                onSizeChanged { viewHost.relayout(it.width, it.height) }
                awaitCancellation()
            } finally {
                viewHost.release()
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
@Sampled
@Composable
fun AndroidExternalSurfaceChildSurfaceHostTouchTransferSample() {
    val context = LocalContext.current
    val windowManager = remember(context) { context.getSystemService(WindowManager::class.java) }
    var hostInputToken by remember { mutableStateOf<InputTransferToken?>(null) }
    var embeddedInputToken by remember { mutableStateOf<InputTransferToken?>(null) }

    AndroidExternalSurface(
        modifier =
            Modifier.fillMaxWidth().height(200.dp).pointerInteropFilter { event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    val hostToken = hostInputToken
                    val embeddedToken = embeddedInputToken
                    if (hostToken != null && embeddedToken != null) {
                        return@pointerInteropFilter windowManager?.transferTouchGesture(
                            hostToken,
                            embeddedToken,
                        ) == true
                    }
                }
                false
            },
        zOrder = AndroidExternalSurfaceZOrder.Behind,
    ) {
        onChildSurfaceHost {
            hostInputToken = inputTransferToken
            val viewHost = SurfaceControlViewHost(context, display, inputTransferToken)
            try {
                val embeddedView =
                    TextView(context).apply {
                        text = "Interactive Behind SurfacePackage"
                        setBackgroundColor(Color.Cyan.toArgb())
                    }
                viewHost.setView(embeddedView, size.width, size.height)
                val pkg = viewHost.surfacePackage
                embeddedInputToken = pkg?.inputTransferToken
                setChildSurfacePackage(pkg)

                onSizeChanged { viewHost.relayout(it.width, it.height) }
                awaitCancellation()
            } finally {
                embeddedInputToken = null
                hostInputToken = null
                viewHost.release()
            }
        }
    }
}
