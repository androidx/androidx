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

package androidx.compose.ui.graphics.layer.backdrop

import android.graphics.Canvas as NativeCanvas
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.collection.mutableScatterSetOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayerV29

/**
 * A capture-free copy of [layer]: an isolated [GraphicsLayerV29] synced lazily with [layer]'s
 * properties and recorded without backdrop captures.
 *
 * Wrapped children drawn by [layer] substitute their own mirrors; unwrapped children are referenced
 * directly and recorded in [referencedLayers] so this mirror re-records if any of them later joins
 * a backdrop.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal class IsolatedLayerMirror(
    private val layer: GraphicsLayer,
    private val host: BackdropHostImpl,
) {
    private val mirrorImpl = GraphicsLayerV29(layer.impl.ownerId)
    private var isRecording = false
    private var isPropertiesDirty = true
    private var isRecordFailed = false

    val referencedLayers = mutableScatterSetOf<GraphicsLayer>()

    /** Returns true while this mirror is recording into [canvas]. */
    fun isRecordingInto(canvas: NativeCanvas): Boolean =
        isRecording && mirrorImpl.isRecordingInto(canvas)

    /** Marks layer properties dirty so they are re-synced before the next draw. */
    fun markPropertiesDirty() {
        isPropertiesDirty = true
    }

    private fun syncPropertiesIfNeeded() {
        if (!isPropertiesDirty || layer.isReleased) return
        isPropertiesDirty = false
        layer.syncPropertiesTo(mirrorImpl)
    }

    /** Records [layer]'s draw block into this capture-free mirror. */
    fun record() {
        // A draw block that draws its own layer records nothing more on re-entry.
        if (isRecording || layer.isReleased) return
        isRecordFailed = false
        syncPropertiesIfNeeded()
        referencedLayers.clear()
        isRecording = true
        host.onMirrorRecordingStarted(this)
        try {
            Snapshot.withoutReadObservation {
                mirrorImpl.record(
                    layer.recordedDensity,
                    layer.recordedLayoutDirection,
                    layer,
                ) {
                    // Leave drawContext.graphicsLayer null so drawn children report as parentless.
                    drawContext.graphicsLayer = null
                    with(layer) { clipToPathOutline { layer.replayDrawBlock(this) } }
                }
            }
        } catch (_: Exception) {
            isRecordFailed = true
            mirrorImpl.discardDisplayList()
        } finally {
            host.onMirrorRecordingFinished()
            isRecording = false
        }
    }

    /** Draws this mirror into [canvas], lazily re-recording if HWUI discarded its display list. */
    fun draw(canvas: Canvas) {
        // HWUI discards the display list of a RenderNode that nothing references.
        if (!mirrorImpl.hasDisplayList && !isRecordFailed) record()
        syncPropertiesIfNeeded()
        if (mirrorImpl.hasDisplayList) mirrorImpl.draw(canvas)
    }

    /** Releases tracked child references and discards the mirror's display list. */
    fun release() {
        referencedLayers.clear()
        mirrorImpl.discardDisplayList()
    }
}
