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

package androidx.compose.foundation.particles

import android.os.Build
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.nativePaint
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.requireView
import kotlin.math.min

/**
 * Hardware-accelerated canvases support [android.graphics.Canvas.drawVertices] only on Android 10
 * (API 29) and above; below that, the call draws nothing, so this returns `false` to skip building
 * the mesh. Software canvases support it on all API levels.
 */
internal actual fun DrawScope.canDrawParticleMesh(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        !drawContext.canvas.nativeCanvas.isHardwareAccelerated

internal actual fun DelegatableNode.isParticleRenderingSupported(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
        (node.isAttached && !requireView().isHardwareAccelerated)

/**
 * Renders the particle quad mesh onto Android's native [android.graphics.Canvas], batching up to
 * [MaxQuadsPerDrawCall] quads per [android.graphics.Canvas.drawVertices] call.
 */
internal actual fun DrawScope.drawParticleMesh(mesh: ParticleMesh) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        // Software Canvas.drawVertices below API 29 checks colors.length >= vertexCount * 2
        // (the number of (x, y) position floats) even though only 1 color per vertex is read.
        // Pad to the mesh capacity so the buffer grows once per capacity tier.
        mesh.padColorsBuffer(mesh.capacity * VerticesPerQuad * 2)
    }
    val quadCount = mesh.quadCount
    drawIntoCanvas { canvas ->
        val nativeCanvas = canvas.nativeCanvas
        val nativePaint = mesh.paint.nativePaint
        var quadOffset = 0
        while (quadOffset < quadCount) {
            val batchQuadCount = min(quadCount - quadOffset, MaxQuadsPerDrawCall)
            nativeCanvas.drawVertices(
                android.graphics.Canvas.VertexMode.TRIANGLES,
                // Note: Despite the `vertexCount` parameter name in Canvas.drawVertices, this is
                // the number of floats to read from `verts` (2 values per 2D vertex), not the
                // number of vertices.
                batchQuadCount * FloatsPerQuad,
                mesh.verticesBuffer,
                quadOffset * FloatsPerQuad,
                mesh.textureCoordinatesBuffer,
                quadOffset * FloatsPerQuad,
                mesh.colorsBuffer,
                quadOffset * VerticesPerQuad,
                mesh.indicesBuffer,
                0,
                batchQuadCount * IndicesPerQuad,
                nativePaint,
            )
            quadOffset += batchQuadCount
        }
    }
}
