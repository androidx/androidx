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

package androidx.compose.integration.hero.socialfeed.implementation.images

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.tracing.trace
import java.io.File

/**
 * The pictures of the feed's images, as JPEG files in the app's cache directory, like the files an
 * image loader keeps in its disk cache.
 *
 * The app paints them once, the first time it runs ([paintPicture]), so it doesn't need to ship any
 * image files. Each time an image loads, its file is decoded, so that loading it takes the CPU time
 * that decoding a downloaded image takes in an image loader.
 */
internal class FeedPictures(context: Context) {
    private val directory = File(context.cacheDir, "feed_pictures")

    init {
        trace("FeedPictures:create") {
            directory.mkdirs()
            for (sizePx in SizesPx) {
                for (look in 0 until Looks) {
                    file(look, sizePx).let { if (!it.exists()) write(look, sizePx, it) }
                }
            }
        }
    }

    /** Decodes the picture of [sizePx] by [sizePx] pixels for [seed], on the calling thread. */
    fun decode(seed: Int, sizePx: Int): ImageBitmap =
        trace("FeedPictures:decode") {
            require(sizePx in SizesPx) { "No pictures of $sizePx pixels, add it to SizesPx" }
            val file = file(Math.floorMod(seed, Looks), sizePx)
            val bitmap = BitmapFactory.decodeFile(file.path) ?: error("Couldn't decode $file")
            bitmap.asImageBitmap()
        }

    private fun file(look: Int, sizePx: Int) = File(directory, "$sizePx-$look.jpg")

    private fun write(look: Int, sizePx: Int, file: File) {
        val bitmap = paintPicture(look, sizePx)
        // Written under another name first, so that a file that exists is always complete.
        val partial = File(directory, "${file.name}.partial")
        partial.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        partial.renameTo(file)
        bitmap.recycle()
    }

    private companion object {
        // The sizes of the feed's images.
        val SizesPx = intArrayOf(160, 240, 720)

        // As many as the looks that paintPicture paints: 4 palettes, by 5 positions of the sun.
        const val Looks = 20
    }
}

/**
 * Paints a photo-like picture of [sizePx] by [sizePx] pixels, which differs with [seed]: a sky
 * gradient, a sun and rolling hills.
 */
private fun paintPicture(seed: Int, sizePx: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val palette = Palettes[Math.floorMod(seed, Palettes.size)]
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val size = sizePx.toFloat()
    paint.shader =
        LinearGradient(0f, 0f, 0f, size, palette.skyTop, palette.skyBottom, Shader.TileMode.CLAMP)
    canvas.drawRect(0f, 0f, size, size, paint)
    paint.shader = null
    paint.color = palette.sun
    canvas.drawCircle(
        size * (0.25f + Math.floorMod(seed, 5) * 0.12f),
        size * 0.3f,
        size * 0.12f,
        paint,
    )
    for (hill in 0 until 3) {
        paint.color = if (hill % 2 == 0) palette.nearHills else palette.farHills
        paint.alpha = 160 + hill * 30
        canvas.drawOval(
            -size * 0.3f + hill * size * 0.35f,
            size * (0.55f + hill * 0.08f),
            size * (0.6f + hill * 0.35f),
            size * 1.4f,
            paint,
        )
    }
    return bitmap
}

private class Palette(
    val skyTop: Int,
    val skyBottom: Int,
    val sun: Int,
    val nearHills: Int,
    val farHills: Int,
)

private val Palettes =
    listOf(
        Palette(
            0xFF8EC5FC.toInt(),
            0xFFE0C3FC.toInt(),
            0xFFFFF3B0.toInt(),
            0xFF4CAF50.toInt(),
            0xFF2E7D32.toInt(),
        ),
        Palette(
            0xFFFFB199.toInt(),
            0xFFFF0844.toInt(),
            0xFFFFE082.toInt(),
            0xFF6D4C41.toInt(),
            0xFF3E2723.toInt(),
        ),
        Palette(
            0xFF43CEA2.toInt(),
            0xFF185A9D.toInt(),
            0xFFFFFFFF.toInt(),
            0xFF1B5E20.toInt(),
            0xFF004D40.toInt(),
        ),
        Palette(
            0xFFF6D365.toInt(),
            0xFFFDA085.toInt(),
            0xFFFFFDE7.toInt(),
            0xFF8D6E63.toInt(),
            0xFF5D4037.toInt(),
        ),
    )
