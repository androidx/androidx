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

package androidx.compose.ui.graphics

import androidx.annotation.IntRange
import androidx.collection.MutableIntList
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawScopeMarker
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isFinite
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.util.fastForEachIndexed
import androidx.compose.ui.util.fastRoundToInt
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * An [ImageBitmap] containing sprites and the pixel bounds of each sprite.
 *
 * In a [TextureAtlas], a **sprite** is an individual 2D visual element such as an image, text,
 * emoji, or custom vector shape rendered into a distinct rectangular region of the master [image].
 *
 * Create instances using [rememberTextureAtlas] in composition or [buildTextureAtlas] outside
 * composition.
 *
 * Access sprites by their index (`0` to [spriteCount] - 1). Query each sprite's pixel coordinates
 * within [image] using [getSpriteOffset] and [getSpriteSize], or individual edges with
 * [getSpriteLeft], [getSpriteTop], [getSpriteRight], and [getSpriteBottom].
 *
 * [TextureAtlas] uses [image] directly without copying it. Do not modify [image] after creating the
 * atlas; changes may not be drawn.
 *
 * @property image master [ImageBitmap] containing all packed sprites
 * @property spriteCount total number of sprites packed into this atlas
 * @see TextureAtlasScope
 */
@Immutable
public class TextureAtlas
internal constructor(
    public val image: ImageBitmap,
    /**
     * Stores `[left, top, right, bottom]` pixel coordinates for each sprite; caller guarantees
     * validity.
     */
    private val spriteBounds: IntArray,
) {
    public val spriteCount: Int = spriteBounds.size / SpriteBoundsStride

    /**
     * Creates a [TextureAtlas] from a pre-built [image] and [spriteBounds].
     *
     * @param image master [ImageBitmap] containing all packed sprites
     * @param spriteBounds pixel bounds of each sprite in [image] (`left` and `top` inclusive,
     *   `right` and `bottom` exclusive), where `0 <= left < right <= image.width` and `0 <= top <
     *   bottom <= image.height`
     * @throws IllegalArgumentException if [spriteBounds] is empty, or if any sprite has `left >=
     *   right`, `top >= bottom`, or a coordinate outside [image]
     */
    @RememberInComposition
    public constructor(
        image: ImageBitmap,
        spriteBounds: List<IntRect>,
    ) : this(image = image, spriteBounds = flattenSpriteBounds(image, spriteBounds))

    private fun checkSpriteIndex(spriteIndex: Int) {
        requirePrecondition(spriteIndex in 0..<spriteCount) {
            "spriteIndex ($spriteIndex) must be in range [0, $spriteCount)"
        }
    }

    /**
     * Returns the left pixel coordinate (inclusive) of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return left pixel coordinate (inclusive) in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteLeft(@IntRange(from = 0) spriteIndex: Int): Int {
        checkSpriteIndex(spriteIndex)
        return spriteBounds[spriteIndex * SpriteBoundsStride + 0]
    }

    /**
     * Returns the top pixel coordinate (inclusive) of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return top pixel coordinate (inclusive) in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteTop(@IntRange(from = 0) spriteIndex: Int): Int {
        checkSpriteIndex(spriteIndex)
        return spriteBounds[spriteIndex * SpriteBoundsStride + 1]
    }

    /**
     * Returns the right pixel coordinate (exclusive) of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return right pixel coordinate (exclusive) in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteRight(@IntRange(from = 0) spriteIndex: Int): Int {
        checkSpriteIndex(spriteIndex)
        return spriteBounds[spriteIndex * SpriteBoundsStride + 2]
    }

    /**
     * Returns the bottom pixel coordinate (exclusive) of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return bottom pixel coordinate (exclusive) in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteBottom(@IntRange(from = 0) spriteIndex: Int): Int {
        checkSpriteIndex(spriteIndex)
        return spriteBounds[spriteIndex * SpriteBoundsStride + 3]
    }

    /**
     * Returns the top-left pixel offset of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return top-left pixel offset in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteOffset(@IntRange(from = 0) spriteIndex: Int): IntOffset {
        checkSpriteIndex(spriteIndex)
        val offset = spriteIndex * SpriteBoundsStride
        return IntOffset(
            x = spriteBounds[offset + 0],
            y = spriteBounds[offset + 1],
        )
    }

    /**
     * Returns the size in pixels of the sprite at [spriteIndex] in [image].
     *
     * @param spriteIndex index of the sprite (`0` to [spriteCount] - 1)
     * @return size in pixels of the sprite in [image]
     * @throws IllegalArgumentException if [spriteIndex] is negative or greater than or equal to
     *   [spriteCount]
     */
    public fun getSpriteSize(@IntRange(from = 0) spriteIndex: Int): IntSize {
        checkSpriteIndex(spriteIndex)
        val offset = spriteIndex * SpriteBoundsStride
        return IntSize(
            width = spriteBounds[offset + 2] - spriteBounds[offset + 0],
            height = spriteBounds[offset + 3] - spriteBounds[offset + 1],
        )
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TextureAtlas) return false

        if (image != other.image) return false
        if (!spriteBounds.contentEquals(other.spriteBounds)) return false

        return true
    }

    override fun hashCode(): Int {
        var result = image.hashCode()
        result = 31 * result + spriteBounds.contentHashCode()
        return result
    }

    override fun toString(): String = "TextureAtlas(image=$image, spriteCount=$spriteCount)"
}

/**
 * Builds a [TextureAtlas].
 *
 * Runs [block] and draws all added sprites on the calling thread, so call it off the main thread
 * for large atlases.
 *
 * In composition, use [rememberTextureAtlas] to remember the atlas and rebuild it when [density],
 * [layoutDirection], or caller-provided keys change.
 *
 * @sample androidx.compose.ui.graphics.samples.BuildTextureAtlasSample
 * @param density converts sprite sizes and drawing units to pixels
 * @param layoutDirection layout direction provided to each sprite's [DrawScope]
 * @param block adds sprites to the atlas
 * @return the built [TextureAtlas]
 * @throws IllegalArgumentException if [block] adds no sprites, any sprite size does not have finite
 *   positive width and height, or packed atlas dimensions exceed `4096x4096` pixels
 */
@RememberInComposition
public fun buildTextureAtlas(
    density: Density,
    layoutDirection: LayoutDirection,
    block: TextureAtlasScope.() -> Unit,
): TextureAtlas {
    val scope = TextureAtlasScope(density, layoutDirection)
    try {
        scope.block()
    } finally {
        scope.isConsumed = true
    }
    return packTextureAtlas(scope.sprites, density, layoutDirection)
}

/**
 * Adds sprites to a [TextureAtlas].
 *
 * Add sprites from images ([addImage]) or custom drawings ([addSprite]). Sprites are indexed
 * starting from `0` in the order they are added.
 *
 * Do not store references to this scope outside [buildTextureAtlas] or [rememberTextureAtlas];
 * using this scope after the block completes or inside an [addSprite] callback throws
 * [IllegalStateException].
 *
 * @see rememberTextureAtlas
 * @see buildTextureAtlas
 */
@DrawScopeMarker
public class TextureAtlasScope
internal constructor(
    private val atlasDensity: Density,
    private val atlasLayoutDirection: LayoutDirection,
) {
    /**
     * [Density] used to resolve sprite sizes and drawing units, matching the instance passed to
     * [buildTextureAtlas] or provided by composition.
     */
    public val density: Density
        get() {
            ensureNotConsumed()
            return atlasDensity
        }

    /** Layout direction provided to each sprite's [DrawScope]. */
    public val layoutDirection: LayoutDirection
        get() {
            ensureNotConsumed()
            return atlasLayoutDirection
        }

    internal val sprites = mutableListOf<SpriteEntry>()
    internal var isConsumed: Boolean = false

    /**
     * Adds a custom-drawn sprite to the atlas.
     *
     * Runs [onDraw] after the builder block returns, in the order sprites were added, in a
     * [DrawScope] with origin `(0, 0)` and pixel size resolved from [size]. Clips any drawing
     * outside the sprite bounds.
     *
     * @param size size of the sprite. Defaults to `64.dp` by `64.dp`. Must have finite positive
     *   width and height. If either resolved dimension exceeds `1024` pixels, both dimensions and
     *   the [DrawScope] density scale down proportionally so the larger dimension is `1024` pixels;
     *   each dimension is at least `1` pixel
     * @param onDraw drawing commands to render the sprite
     * @throws IllegalArgumentException if [size] does not have finite positive width and height
     * @throws IllegalStateException if called outside [buildTextureAtlas] or
     *   [rememberTextureAtlas], or from inside an [onDraw] callback
     */
    public fun addSprite(size: DpSize = DpSize(64.dp, 64.dp), onDraw: DrawScope.() -> Unit) {
        ensureNotConsumed()
        requireValidSpriteSize(size)
        val widthPx = with(atlasDensity) { size.width.toPx() }.coerceAtMost(Float.MAX_VALUE)
        val heightPx = with(atlasDensity) { size.height.toPx() }.coerceAtMost(Float.MAX_VALUE)
        addSpriteEntry(widthPx, heightPx, onDraw)
    }

    /**
     * Adds an [ImageBitmap] sprite to the atlas.
     *
     * Uses [image]'s intrinsic pixel dimensions when [size] is [DpSize.Unspecified]. When [size] is
     * specified, scales [image] to fill [size] without preserving its aspect ratio. In either case,
     * if a resolved dimension exceeds `1024` pixels, both dimensions scale down proportionally so
     * the larger dimension is `1024` pixels; each dimension is at least `1` pixel.
     *
     * Do not modify [image] while the atlas is building.
     *
     * Note: [ImageBitmapConfig.Gpu] images can block while the atlas builds; prefer non-Gpu images
     * sized close to the target sprite size.
     *
     * @param image bitmap image to render into the sprite
     * @param size target size of the sprite. Defaults to [DpSize.Unspecified] to use [image]'s
     *   intrinsic pixel size
     * @throws IllegalArgumentException if [size] is specified and does not have finite positive
     *   width and height
     * @throws IllegalStateException if called outside [buildTextureAtlas] or
     *   [rememberTextureAtlas], or from inside an [addSprite] callback
     */
    public fun addImage(image: ImageBitmap, size: DpSize = DpSize.Unspecified) {
        ensureNotConsumed()
        val drawImageSprite: DrawScope.() -> Unit = {
            // The atlas canvas is software-backed, so Gpu images need a temporary software copy.
            image.useAsSoftwareImageBitmap { softwareImage ->
                drawImage(
                    image = softwareImage,
                    dstSize =
                        IntSize(
                            this.size.width.fastRoundToInt(),
                            this.size.height.fastRoundToInt(),
                        ),
                )
            }
        }
        if (size.isUnspecified) {
            addSpriteEntry(image.width.toFloat(), image.height.toFloat(), drawImageSprite)
        } else {
            addSprite(size = size, onDraw = drawImageSprite)
        }
    }

    private fun addSpriteEntry(widthPx: Float, heightPx: Float, onDraw: DrawScope.() -> Unit) {
        val scale = spriteDownscaleFactor(widthPx, heightPx)
        sprites.add(
            SpriteEntry(
                index = sprites.size,
                sizePx = scaledSpriteSizePx(widthPx, heightPx, scale),
                drawDensity = scaledDrawDensity(atlasDensity, scale),
                onDraw = onDraw,
            )
        )
    }

    private fun ensureNotConsumed() {
        if (isConsumed) {
            throw IllegalStateException(
                "Cannot use TextureAtlasScope outside the buildTextureAtlas " +
                    "or rememberTextureAtlas block."
            )
        }
    }
}

/**
 * Runs [block] with a software-backed version of this [ImageBitmap].
 *
 * - Passes this [ImageBitmap] to [block] when it is already software-backed.
 * - Copies an [ImageBitmapConfig.Gpu] image into a temporary software bitmap, passes the copy to
 *   [block], and recycles the copy when [block] returns.
 *
 * Note: Copying an [ImageBitmapConfig.Gpu] image blocks the calling thread.
 *
 * @param block receives the software-backed [ImageBitmap]; use it only for work that finishes
 *   before returning (such as drawing onto a software canvas) and do not keep it
 */
internal expect fun ImageBitmap.useAsSoftwareImageBitmap(block: (ImageBitmap) -> Unit)

@Suppress("ListIterator")
private fun flattenSpriteBounds(image: ImageBitmap, spriteBounds: List<IntRect>): IntArray {
    val spriteCount = spriteBounds.size
    requirePrecondition(spriteCount > 0) { "spriteBounds cannot be empty" }
    requirePrecondition(spriteCount <= Int.MAX_VALUE / SpriteBoundsStride) {
        "spriteBounds size ($spriteCount) exceeds maximum supported sprite count " +
            "(${Int.MAX_VALUE / SpriteBoundsStride})"
    }

    val flattenedBounds = IntArray(spriteCount * SpriteBoundsStride)
    val imageWidth = image.width
    val imageHeight = image.height

    spriteBounds.forEachIndexed { spriteIndex, rect ->
        requirePrecondition(
            rect.left in 0..<rect.right &&
                rect.right <= imageWidth &&
                rect.top in 0..<rect.bottom &&
                rect.bottom <= imageHeight
        ) {
            "Sprite $spriteIndex bounds $rect " +
                "must satisfy 0 <= left < right <= $imageWidth and " +
                "0 <= top < bottom <= $imageHeight"
        }
        val offset = spriteIndex * SpriteBoundsStride
        flattenedBounds[offset + 0] = rect.left
        flattenedBounds[offset + 1] = rect.top
        flattenedBounds[offset + 2] = rect.right
        flattenedBounds[offset + 3] = rect.bottom
    }

    return flattenedBounds
}

internal class SpriteEntry(
    val index: Int,
    val sizePx: IntSize,
    val drawDensity: Density,
    val onDraw: DrawScope.() -> Unit,
) {
    val slotWidth: Int
        get() = sizePx.width + SpriteSpacingPx * 2

    val slotHeight: Int
        get() = sizePx.height + SpriteSpacingPx * 2
}

private fun requireValidSpriteSize(size: DpSize) {
    requirePrecondition(
        size.isSpecified &&
            size.width > 0.dp &&
            size.width.isFinite &&
            size.height > 0.dp &&
            size.height.isFinite
    ) {
        "size ($size) must have finite positive width and height"
    }
}

/**
 * Scale factor (`<= 1f`) that fits `[widthPx, heightPx]` within [MaxSpriteSizePx] without changing
 * the aspect ratio.
 */
private fun spriteDownscaleFactor(widthPx: Float, heightPx: Float): Float =
    min(1f, MaxSpriteSizePx / max(widthPx, heightPx))

private fun scaledSpriteSizePx(widthPx: Float, heightPx: Float, scale: Float): IntSize =
    IntSize(
        width = (widthPx * scale).fastRoundToInt().coerceIn(1, MaxSpriteSizePx),
        height = (heightPx * scale).fastRoundToInt().coerceIn(1, MaxSpriteSizePx),
    )

private fun scaledDrawDensity(density: Density, scale: Float): Density =
    if (scale < 1f && density.density * scale > 0f) {
        Density(density.density * scale, density.fontScale)
    } else {
        density
    }

private fun packTextureAtlas(
    sprites: List<SpriteEntry>,
    density: Density,
    layoutDirection: LayoutDirection,
): TextureAtlas {
    val spriteCount = sprites.size
    requirePrecondition(spriteCount > 0) { "TextureAtlas requires at least one sprite" }

    var totalArea = 0L
    var maxSlotWidth = 0
    for (i in 0 until spriteCount) {
        val sprite = sprites[i]
        totalArea += sprite.slotWidth.toLong() * sprite.slotHeight.toLong()
        requirePrecondition(totalArea <= MaxAtlasAreaPx) { atlasOverflowMessage(spriteCount) }
        maxSlotWidth = max(maxSlotWidth, sprite.slotWidth)
    }

    val spriteBounds = IntArray(spriteCount * SpriteBoundsStride)
    val atlasSize = packSpriteBounds(sprites, totalArea, maxSlotWidth, spriteBounds)
    val image = drawSpritesIntoAtlas(sprites, spriteBounds, atlasSize, density, layoutDirection)
    image.prepareToDraw()
    return TextureAtlas(image = image, spriteBounds = spriteBounds)
}

private fun drawSpritesIntoAtlas(
    sprites: List<SpriteEntry>,
    spriteBounds: IntArray,
    atlasSize: IntSize,
    density: Density,
    layoutDirection: LayoutDirection,
): ImageBitmap {
    val image = ImageBitmap(atlasSize.width, atlasSize.height)
    val canvas = Canvas(image)
    CanvasDrawScope().draw(
        density = density,
        layoutDirection = layoutDirection,
        canvas = canvas,
        size = Size(atlasSize.width.toFloat(), atlasSize.height.toFloat()),
    ) {
        sprites.fastForEachIndexed { spriteIndex, sprite ->
            val offset = spriteIndex * SpriteBoundsStride
            val left = spriteBounds[offset + 0]
            val top = spriteBounds[offset + 1]
            val right = spriteBounds[offset + 2]
            val bottom = spriteBounds[offset + 3]

            drawContext.density = sprite.drawDensity
            drawContext.layoutDirection = layoutDirection
            inset(
                left = left.toFloat(),
                top = top.toFloat(),
                right = size.width - right,
                bottom = size.height - bottom,
            ) {
                clipRect(block = sprite.onDraw)
            }
        }
    }
    return image
}

/**
 * Packs [sprites] into a 2D atlas using First-Fit Decreasing Height (FFDH) shelf bin packing,
 * writing each sprite's pixel bounds into [spriteBounds] at its original insertion index.
 *
 * Sprites are sorted tallest-first (breaking ties by width descending, then index ascending) so
 * every existing horizontal shelf is guaranteed to be tall enough for subsequent sprites. Each
 * sprite is placed on the first shelf with enough remaining width, or opens a new shelf below. Aims
 * for a roughly square width (`sqrt(totalArea)`) first and retries once at [MaxAtlasDimensionPx] if
 * that overflows vertically.
 */
private fun packSpriteBounds(
    sprites: List<SpriteEntry>,
    totalArea: Long,
    maxSlotWidth: Int,
    spriteBounds: IntArray,
): IntSize {
    val spriteCount = sprites.size

    val sortedSprites = Array(spriteCount) { sprites[it] }
    sortedSprites.sortWith(SpritePackingComparator)

    val initialMaxWidth =
        max(maxSlotWidth, ceil(sqrt(totalArea.toDouble())).toInt())
            .coerceAtMost(MaxAtlasDimensionPx)
    var atlasSize = packShelves(sortedSprites, initialMaxWidth, spriteBounds)
    if (atlasSize == AtlasOverflow && initialMaxWidth < MaxAtlasDimensionPx) {
        atlasSize = packShelves(sortedSprites, MaxAtlasDimensionPx, spriteBounds)
    }
    requirePrecondition(atlasSize != AtlasOverflow) { atlasOverflowMessage(spriteCount) }
    return atlasSize
}

private fun packShelves(
    sortedSprites: Array<SpriteEntry>,
    maxWidth: Int,
    spriteBounds: IntArray,
): IntSize {
    val shelfTops = MutableIntList()
    val shelfUsedWidths = MutableIntList()
    var atlasWidth = 0
    var atlasHeight = 0

    for (sprite in sortedSprites) {
        val slotWidth = sprite.slotWidth
        val slotHeight = sprite.slotHeight
        val shelfIndex = shelfUsedWidths.indexOfFirst { it + slotWidth <= maxWidth }

        val slotX: Int
        val slotY: Int
        if (shelfIndex >= 0) {
            slotX = shelfUsedWidths[shelfIndex]
            slotY = shelfTops[shelfIndex]
            shelfUsedWidths[shelfIndex] = slotX + slotWidth
        } else {
            if (atlasHeight > MaxAtlasDimensionPx - slotHeight) return AtlasOverflow
            slotX = 0
            slotY = atlasHeight
            shelfTops.add(slotY)
            shelfUsedWidths.add(slotWidth)
            atlasHeight += slotHeight
        }

        atlasWidth = max(atlasWidth, slotX + slotWidth)
        writeSpriteBounds(spriteBounds, sprite.index, slotX, slotY, sprite.sizePx)
    }

    return IntSize(atlasWidth, atlasHeight)
}

private fun writeSpriteBounds(
    spriteBounds: IntArray,
    spriteIndex: Int,
    slotX: Int,
    slotY: Int,
    sizePx: IntSize,
) {
    val left = slotX + SpriteSpacingPx
    val top = slotY + SpriteSpacingPx
    val offset = spriteIndex * SpriteBoundsStride
    spriteBounds[offset + 0] = left
    spriteBounds[offset + 1] = top
    spriteBounds[offset + 2] = left + sizePx.width
    spriteBounds[offset + 3] = top + sizePx.height
}

private fun atlasOverflowMessage(spriteCount: Int): String =
    "TextureAtlas for $spriteCount sprites exceeds maximum " +
        "${MaxAtlasDimensionPx}x${MaxAtlasDimensionPx}px; reduce sprite count or sprite sizes"

private val SpritePackingComparator =
    Comparator<SpriteEntry> { a, b ->
        val heightComparison = b.sizePx.height.compareTo(a.sizePx.height)
        if (heightComparison != 0) {
            heightComparison
        } else {
            val widthComparison = b.sizePx.width.compareTo(a.sizePx.width)
            if (widthComparison != 0) widthComparison else a.index.compareTo(b.index)
        }
    }

/** Returned by [packShelves] when the sprites do not fit within [MaxAtlasDimensionPx]. */
private val AtlasOverflow = IntSize(Int.MIN_VALUE, Int.MIN_VALUE)

/** Number of bound values stored per sprite (`[left, top, right, bottom]`). */
private const val SpriteBoundsStride: Int = 4

private const val MaxSpriteSizePx: Int = 1024

/**
 * Transparent spacing in pixels inserted on each side of a sprite in the atlas.
 *
 * Scaling, rotating, or sampling sprites with bilinear filtering ([FilterQuality.Low]) can sample
 * adjacent pixels at sprite edges. A 1-pixel transparent margin on each side blends sprite edges
 * into transparency instead of neighboring sprites.
 */
private const val SpriteSpacingPx: Int = 1

private const val MaxAtlasDimensionPx: Int = 4096
private const val MaxAtlasAreaPx: Long = MaxAtlasDimensionPx.toLong() * MaxAtlasDimensionPx.toLong()
