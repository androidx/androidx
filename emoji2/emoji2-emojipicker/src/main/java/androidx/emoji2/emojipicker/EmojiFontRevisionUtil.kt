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

package androidx.emoji2.emojipicker

import android.graphics.Paint
import android.graphics.text.TextRunShaper
import android.os.Build
import android.text.Spanned
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import androidx.emoji2.text.EmojiCompat
import androidx.emoji2.text.EmojiSpan
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference

/** Utility to check whether the active emoji font supports 3D couple emoji shadow masks. */
internal object EmojiFontRevisionUtil {
    private const val TAG = "EmojiFontRevisionUtil"
    private const val SAMPLE_COUPLE_EMOJI = "🤝"

    // Build.VERSION_CODES.CINNAMON_BUN. This module compiles against an SDK that predates that
    // constant, so the value is spelled out.
    private const val ANDROID_17_SDK_INT = 37

    // OpenType / TrueType sfnt and table tags (ASCII 4-byte values)
    private const val TAG_TTCF = 0x74746366 // 'ttcf'
    private const val TAG_HEAD = 0x68656164 // 'head'
    private const val TAG_SBIX = 0x73626978 // 'sbix'

    private const val SFNT_HEADER_SIZE = 12
    private const val TTC_HEADER_MIN_SIZE = 12
    private const val TABLE_RECORD_SIZE = 16
    private const val MAX_NUM_TABLES = 4096

    private const val SFNT_VERSION_TRUETYPE = 0x00010000
    private const val SFNT_VERSION_OTTO = 0x4F54544F // 'OTTO'
    private const val SFNT_VERSION_TRUE = 0x74727565 // 'true'

    private const val HEAD_MIN_SIZE = 54
    private const val HEAD_TABLE_VERSION = 0x00010000
    private const val HEAD_MAGIC_NUMBER = 0x5F0F3CF5
    private const val HEAD_MAGIC_NUMBER_OFFSET = 12
    private const val HEAD_FONT_REVISION_MAJOR_OFFSET = 4
    private const val HEAD_FONT_REVISION_MINOR_OFFSET = 6

    /** Expected major revision for NotoColorEmoji 3.052. */
    const val EMOJI_FONT_REVISION_3_052_MAJOR = 3

    /**
     * Expected minor revision for font version 3.052 in OpenType 16.16 fixed-point format
     * (round(0.052 * 65536) = 3408, or 0x0D50).
     */
    const val EMOJI_FONT_REVISION_3_052_MINOR = 3408

    private const val SBIX_MIN_SIZE = 8

    /** Revision of the active 3D emoji font, which determines the shadow mask assets to use. */
    enum class Emoji3dFontRevision {
        /** The active emoji font does not support 3D couple emojis. */
        UNSUPPORTED,

        /** The active emoji font is exactly revision 3.052. */
        REVISION_3052,

        /** The active emoji font is a 3D font with a revision above 3.052. */
        ABOVE_REVISION_3052,
    }

    private val emoji3dFontRevisionCache = AtomicReference<Emoji3dFontRevision?>(null)

    @VisibleForTesting
    internal fun setEmoji3dFontRevisionForTesting(value: Emoji3dFontRevision?) {
        emoji3dFontRevisionCache.set(value)
    }

    @VisibleForTesting
    internal fun getCachedFontRevisionForTesting(): Emoji3dFontRevision? =
        emoji3dFontRevisionCache.get()

    /**
     * Returns true if 3D couple emoji selection is supported on the current device.
     *
     * Requires Android 17+, an active system/APEX font supporting 3D (`sbix` format with
     * revision >= 3.052), and that EmojiCompat is not replacing couple emojis with 2D compat spans.
     *
     * The EmojiCompat check runs a lookup on every call, so resolve this once per popup rather than
     * once per cell.
     */
    fun is3dCoupleEmojisEnabled(): Boolean =
        getEmoji3dFontRevision() != Emoji3dFontRevision.UNSUPPORTED &&
            !isEmojiCompatReplacingCoupleEmojis()

    /**
     * Resolves and caches the revision of the active emoji font.
     *
     * The first lookup shapes text and reads the font header, so call this off the main thread
     * before a variant popup needs the result.
     */
    fun preWarmFontRevision() {
        getEmoji3dFontRevision()
    }

    /**
     * Returns true if the active emoji font is a 3D (`sbix`) font with a revision above 3.052,
     * which uses the updated shadow mask assets.
     */
    fun isNotoColorEmojiFontRevisionAbove3052(): Boolean =
        getEmoji3dFontRevision() == Emoji3dFontRevision.ABOVE_REVISION_3052

    /** Returns the cached [Emoji3dFontRevision] of the active emoji font. */
    fun getEmoji3dFontRevision(): Emoji3dFontRevision {
        val cached = emoji3dFontRevisionCache.get()
        if (cached != null) {
            return cached
        }
        val result =
            if (Build.VERSION.SDK_INT < ANDROID_17_SDK_INT) {
                Emoji3dFontRevision.UNSUPPORTED
            } else {
                Api31Impl.checkActiveEmojiFontRevision()
            }
        emoji3dFontRevisionCache.compareAndSet(null, result)
        return emoji3dFontRevisionCache.get() ?: result
    }

    private fun isEmojiCompatReplacingCoupleEmojis(): Boolean {
        if (!EmojiPickerView.emojiCompatLoaded || !EmojiCompat.isConfigured()) {
            return false
        }
        val emojiCompat = EmojiCompat.get()
        if (emojiCompat.loadState != EmojiCompat.LOAD_STATE_SUCCEEDED) {
            return false
        }
        val processed = emojiCompat.process(SAMPLE_COUPLE_EMOJI)
        return processed is Spanned &&
            processed.getSpans(0, processed.length, EmojiSpan::class.java).isNotEmpty()
    }

    @RequiresApi(31)
    private object Api31Impl {
        fun checkActiveEmojiFontRevision(): Emoji3dFontRevision {
            try {
                val paint = Paint()
                val glyphs =
                    TextRunShaper.shapeTextRun(
                        /* text= */ SAMPLE_COUPLE_EMOJI,
                        /* start= */ 0,
                        /* count= */ SAMPLE_COUPLE_EMOJI.length,
                        /* contextStart= */ 0,
                        /* contextCount= */ SAMPLE_COUPLE_EMOJI.length,
                        /* x= */ 0f,
                        /* y= */ 0f,
                        /* isRtl= */ false,
                        /* paint= */ paint,
                    )
                if (glyphs.glyphCount() > 0) {
                    val font = glyphs.getFont(0)
                    val metadata = extractFontMetadata(font.buffer, font.ttcIndex)
                    if (metadata != null) {
                        return metadata.toEmoji3dFontRevision()
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to inspect active emoji font via TextRunShaper", e)
            }
            return Emoji3dFontRevision.UNSUPPORTED
        }
    }

    /** Metadata extracted from an OpenType/TrueType font. */
    @VisibleForTesting
    internal data class FontMetadata(
        val majorRevision: Int,
        val minorRevision: Int,
        val hasSbix: Boolean,
    ) {
        fun isRevision3052(): Boolean =
            hasSbix &&
                majorRevision == EMOJI_FONT_REVISION_3_052_MAJOR &&
                minorRevision == EMOJI_FONT_REVISION_3_052_MINOR

        fun isAboveRevision3052(): Boolean =
            hasSbix &&
                (majorRevision > EMOJI_FONT_REVISION_3_052_MAJOR ||
                    (majorRevision == EMOJI_FONT_REVISION_3_052_MAJOR &&
                        minorRevision > EMOJI_FONT_REVISION_3_052_MINOR))

        fun toEmoji3dFontRevision(): Emoji3dFontRevision =
            when {
                isRevision3052() -> Emoji3dFontRevision.REVISION_3052
                isAboveRevision3052() -> Emoji3dFontRevision.ABOVE_REVISION_3052
                else -> Emoji3dFontRevision.UNSUPPORTED
            }
    }

    /**
     * Extracts [FontMetadata] from an OpenType/TrueType [ByteBuffer] with full structural bounds
     * checking, or returns `null` if the buffer is not a valid SFNT/TTC font.
     */
    @VisibleForTesting
    internal fun extractFontMetadata(rawBuffer: ByteBuffer, ttcIndex: Int): FontMetadata? {
        val buf = rawBuffer.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN)
        val limit = buf.limit().toLong()
        if (limit < SFNT_HEADER_SIZE || ttcIndex < 0) {
            return null
        }

        // 1. Resolve TrueType Collection ('ttcf') header if present; otherwise offset is 0.
        var sfntOffset = 0L
        var ttcHeaderEnd = 0L
        var sfntVersion = buf.getInt(0)
        if (sfntVersion == TAG_TTCF) {
            if (limit < TTC_HEADER_MIN_SIZE) {
                return null
            }
            val numFonts = buf.getInt(8).toLong() and 0xFFFFFFFFL
            val offsetEntryPos = 12L + ttcIndex.toLong() * 4L
            if (ttcIndex >= numFonts || offsetEntryPos + 4L > limit) {
                return null
            }
            ttcHeaderEnd = 12L + numFonts * 4L
            sfntOffset = buf.getInt(offsetEntryPos.toInt()).toLong() and 0xFFFFFFFFL
            if (sfntOffset < ttcHeaderEnd || sfntOffset + SFNT_HEADER_SIZE > limit) {
                return null
            }
            sfntVersion = buf.getInt(sfntOffset.toInt())
        } else if (ttcIndex != 0) {
            return null
        }

        // 2. Validate SFNT magic (TrueType 1.0, OpenType CFF 'OTTO', or 'true').
        if (
            sfntVersion != SFNT_VERSION_TRUETYPE &&
                sfntVersion != SFNT_VERSION_OTTO &&
                sfntVersion != SFNT_VERSION_TRUE
        ) {
            return null
        }

        // 3. Validate table count and ensure the entire Table Directory fits within the buffer.
        val numTables = buf.getShort(sfntOffset.toInt() + 4).toInt() and 0xFFFF
        val dirOffset = sfntOffset + SFNT_HEADER_SIZE
        val minTableDataOffset = dirOffset + numTables.toLong() * TABLE_RECORD_SIZE
        if (numTables <= 0 || numTables > MAX_NUM_TABLES || minTableDataOffset > limit) {
            return null
        }

        var foundHead = false
        var majorRevision = -1
        var minorRevision = 0
        var hasSbix = false

        // 4. Scan 16-byte Table Records for 'head' and 'sbix'.
        for (i in 0 until numTables) {
            val recPos = (dirOffset + i.toLong() * TABLE_RECORD_SIZE).toInt()
            val tag = buf.getInt(recPos)
            val offset = buf.getInt(recPos + 8).toLong() and 0xFFFFFFFFL
            val length = buf.getInt(recPos + 12).toLong() and 0xFFFFFFFFL
            val afterThisDirectory = offset >= minTableDataOffset && offset + length <= limit
            val sharedBeforeThisFont =
                sfntOffset > 0L && offset >= ttcHeaderEnd && offset + length <= sfntOffset
            if (!afterThisDirectory && !sharedBeforeThisFont) {
                continue
            }
            if (tag == TAG_HEAD) {
                if (length < HEAD_MIN_SIZE) {
                    return null
                }
                val headBase = offset.toInt()
                if (
                    buf.getInt(headBase) != HEAD_TABLE_VERSION ||
                        buf.getInt(headBase + HEAD_MAGIC_NUMBER_OFFSET) != HEAD_MAGIC_NUMBER
                ) {
                    return null
                }
                majorRevision = buf.getShort(headBase + HEAD_FONT_REVISION_MAJOR_OFFSET).toInt()
                minorRevision =
                    buf.getShort(headBase + HEAD_FONT_REVISION_MINOR_OFFSET).toInt() and 0xFFFF
                foundHead = true
            } else if (tag == TAG_SBIX) {
                if (length >= SBIX_MIN_SIZE) {
                    hasSbix = true
                }
            }
        }
        return if (foundHead) FontMetadata(majorRevision, minorRevision, hasSbix) else null
    }
}
