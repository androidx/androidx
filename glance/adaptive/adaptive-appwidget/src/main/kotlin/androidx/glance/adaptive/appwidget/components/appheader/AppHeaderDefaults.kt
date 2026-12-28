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

package androidx.glance.adaptive.appwidget.components.appheader

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Design geometry, typography, and app-identity helpers shared by the universal `AppHeader` across
 * backends.
 */
internal object AppHeaderDefaults {

    /** Edge length of the circular app icon (`24 dp`). */
    val AppIconSize: Dp = 24.dp

    /** Horizontal gap between the app icon, title, and trailing header action (`4 dp`). */
    val SlotGap: Dp = 4.dp

    /** Vertical padding around the single-line title text (`4 dp`). */
    val TitleVerticalPadding: Dp = 4.dp

    /** Type size of the single-line header title (`title-medium`, `16 sp`). */
    val TitleTextSize: TextUnit = 16.sp

    /** Width of the trailing header action pill and touch target (`52 dp`). */
    val ActionTouchWidth: Dp = 52.dp

    /** Height of the trailing header action touch target (`48 dp`). */
    val ActionTouchHeight: Dp = 48.dp

    /** Height of the filled trailing header action pill (`32 dp`). */
    val ActionVisualHeight: Dp = 32.dp

    /** Corner radius that rounds the ends of the [ActionVisualHeight] pill fully (`16 dp`). */
    val ActionCornerRadius: Dp = 16.dp

    /** Edge length of the glyph centered inside the header action pill (`20 dp`). */
    val ActionGlyphSize: Dp = 20.dp

    /**
     * Upper bound in pixels for the rasterized circular app icon bitmap (`24 dp` up to 6x density),
     * capping RemoteViews Binder and RemoteCompose document payload size.
     */
    @VisibleForTesting const val MAX_APP_ICON_SIZE_PX: Int = 144

    @VisibleForTesting const val MAX_CACHED_ICONS: Int = 4

    private val iconCacheLock = Any()
    private val iconCache =
        LinkedHashMap<AppIconCacheKey, Bitmap>(MAX_CACHED_ICONS + 2, 0.75f, true)

    private data class AppIconCacheKey(
        val packageName: String,
        val iconRes: Int,
        val edgePx: Int,
        val nightMode: Int,
        val densityDpi: Int,
        val layoutDirection: Int,
        val dynamicAccent: Int,
    )

    /**
     * Resolves the header title: returns [title] when non-blank, otherwise falls back to the
     * calling application's manifest label from [PackageManager].
     */
    fun resolveAppTitle(context: Context, title: String?): String? {
        if (!title.isNullOrBlank()) return title
        val label = context.applicationInfo.loadLabel(context.packageManager).toString()
        return label.takeIf { it.isNotBlank() }
    }

    /**
     * Rasterizes the calling application's icon into a circular [sizePx] × [sizePx] [Bitmap]
     * (clamped to `[2, MAX_APP_ICON_SIZE_PX]`), or returns `null` if no drawable can be loaded.
     *
     * Results are cached by package, icon resource, size, night mode, density, layout direction,
     * and dynamic accent so responsive `RemoteViews` maps share a single [Bitmap] instance in
     * `RemoteViews.BitmapCache` instead of serializing duplicate copies over Binder.
     */
    fun resolveAppIconBitmap(context: Context, sizePx: Int): Bitmap? {
        val edge = sizePx.coerceIn(2, MAX_APP_ICON_SIZE_PX)
        val resources = context.resources
        val config = resources.configuration
        val dynamicAccent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AppHeaderApi31Impl.resolveDynamicAccent(context)
            } else {
                0
            }
        val cacheKey =
            AppIconCacheKey(
                packageName = context.packageName,
                iconRes = context.applicationInfo.icon,
                edgePx = edge,
                nightMode = config.uiMode and Configuration.UI_MODE_NIGHT_MASK,
                densityDpi = resources.displayMetrics.densityDpi,
                layoutDirection = config.layoutDirection,
                dynamicAccent = dynamicAccent,
            )
        synchronized(iconCacheLock) {
            iconCache[cacheKey]
                ?.takeIf { !it.isRecycled }
                ?.let {
                    return it
                }
        }
        val drawable = loadApplicationIcon(context) ?: return null
        val bitmap = rasterizeCircularIcon(drawable, edge)
        synchronized(iconCacheLock) {
            val existing = iconCache[cacheKey]?.takeIf { !it.isRecycled }
            if (existing != null) {
                bitmap.recycle()
                return existing
            }
            if (!iconCache.containsKey(cacheKey) && iconCache.size >= MAX_CACHED_ICONS) {
                // Evict without recycling so any in-flight RemoteViews keeps a valid bitmap.
                val eldest = iconCache.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next()
                    eldest.remove()
                }
            }
            iconCache[cacheKey] = bitmap
            return bitmap
        }
    }

    /**
     * Test-only overload rasterizing a deterministic [iconOverride] drawable without reading or
     * mutating the process-wide app-icon cache.
     */
    @VisibleForTesting
    fun resolveAppIconBitmap(sizePx: Int, iconOverride: Drawable): Bitmap =
        rasterizeCircularIcon(iconOverride, sizePx.coerceIn(2, MAX_APP_ICON_SIZE_PX))

    @VisibleForTesting
    fun clearAppIconCache() {
        synchronized(iconCacheLock) { iconCache.clear() }
    }

    private fun rasterizeCircularIcon(drawable: Drawable, edge: Int): Bitmap {
        val source = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
        try {
            val sourceCanvas = Canvas(source)
            drawSourceIcon(drawable, sourceCanvas, edge)
            val output = Bitmap.createBitmap(edge, edge, Bitmap.Config.ARGB_8888)
            val outputCanvas = Canvas(output)
            val radius = edge / 2f
            val paint =
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
            outputCanvas.drawCircle(radius, radius, radius, paint)
            return output
        } finally {
            source.recycle()
        }
    }

    private fun drawSourceIcon(drawable: Drawable, canvas: Canvas, edge: Int) {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                AppHeaderApi26Impl.drawIfAdaptive(drawable, canvas, edge)
        ) {
            return
        }
        val previousBounds = Rect(drawable.bounds)
        try {
            drawable.setBounds(0, 0, edge, edge)
            drawable.draw(canvas)
        } finally {
            drawable.bounds = previousBounds
        }
    }

    private fun loadApplicationIcon(context: Context): Drawable? =
        try {
            context.applicationInfo.loadUnbadgedIcon(context.packageManager)
        } catch (_: Resources.NotFoundException) {
            null
        }
}

@RequiresApi(Build.VERSION_CODES.O)
private object AppHeaderApi26Impl {
    /**
     * Draws an [AdaptiveIconDrawable]'s background and foreground layers full-bleed across the
     * `edge × edge` viewport (accounting for the outer adaptive inset), avoiding any OEM
     * non-circular launcher mask before the circular clip is applied.
     */
    fun drawIfAdaptive(drawable: Drawable, canvas: Canvas, edge: Int): Boolean {
        if (drawable !is AdaptiveIconDrawable) return false
        val inset = (edge * AdaptiveIconDrawable.getExtraInsetFraction()).roundToInt()
        val background = drawable.background
        val foreground = drawable.foreground
        val prevBgBounds = background?.bounds?.let(::Rect)
        val prevFgBounds = foreground?.bounds?.let(::Rect)
        try {
            canvas.drawColor(Color.BLACK)
            background?.let {
                it.setBounds(-inset, -inset, edge + inset, edge + inset)
                it.draw(canvas)
            }
            foreground?.let {
                it.setBounds(-inset, -inset, edge + inset, edge + inset)
                it.draw(canvas)
            }
        } finally {
            if (background != null && prevBgBounds != null) {
                background.bounds = prevBgBounds
            }
            if (foreground != null && prevFgBounds != null) {
                foreground.bounds = prevFgBounds
            }
        }
        return true
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private object AppHeaderApi31Impl {
    fun resolveDynamicAccent(context: Context): Int =
        try {
            context.getColor(android.R.color.system_accent1_500)
        } catch (_: Resources.NotFoundException) {
            0
        }
}
