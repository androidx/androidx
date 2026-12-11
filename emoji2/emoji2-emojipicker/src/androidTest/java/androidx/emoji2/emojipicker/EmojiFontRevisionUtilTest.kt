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

import androidx.emoji2.emojipicker.EmojiFontRevisionUtil.Emoji3dFontRevision
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SmallTest
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@SmallTest
@RunWith(AndroidJUnit4::class)
class EmojiFontRevisionUtilTest {

    private var savedEmojiCompatLoaded: Boolean = false

    @Before
    fun setUp() {
        savedEmojiCompatLoaded = EmojiPickerView.emojiCompatLoaded
        EmojiPickerView.emojiCompatLoaded = false
    }

    @After
    fun tearDown() {
        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(null)
        EmojiPickerView.emojiCompatLoaded = savedEmojiCompatLoaded
    }

    @Test
    fun testExtractFontMetadata_revisions() {
        val rev3052 =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(rev3052, 0)?.toEmoji3dFontRevision(),
        )

        val aboveMinor =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR + 1,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.ABOVE_REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(aboveMinor, 0)?.toEmoji3dFontRevision(),
        )

        val belowMinor =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR - 1,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.UNSUPPORTED,
            EmojiFontRevisionUtil.extractFontMetadata(belowMinor, 0)?.toEmoji3dFontRevision(),
        )

        val belowMajor =
            buildSyntheticSfnt(majorRevision = 2, minorRevision = 0xFFFF, includeSbix = true)
        assertEquals(
            Emoji3dFontRevision.UNSUPPORTED,
            EmojiFontRevisionUtil.extractFontMetadata(belowMajor, 0)?.toEmoji3dFontRevision(),
        )

        val aboveMajor =
            buildSyntheticSfnt(majorRevision = 4, minorRevision = 0, includeSbix = true)
        assertEquals(
            Emoji3dFontRevision.ABOVE_REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(aboveMajor, 0)?.toEmoji3dFontRevision(),
        )

        // Minor revision is unsigned 16-bit (high bit set must not be treated as negative).
        val highBitMinor =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = 0x8000,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.ABOVE_REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(highBitMinor, 0)?.toEmoji3dFontRevision(),
        )

        val negativeMajor =
            buildSyntheticSfnt(majorRevision = -1, minorRevision = 0, includeSbix = true)
        assertEquals(
            Emoji3dFontRevision.UNSUPPORTED,
            EmojiFontRevisionUtil.extractFontMetadata(negativeMajor, 0)?.toEmoji3dFontRevision(),
        )

        val noSbix =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = false,
            )
        assertEquals(
            Emoji3dFontRevision.UNSUPPORTED,
            EmojiFontRevisionUtil.extractFontMetadata(noSbix, 0)?.toEmoji3dFontRevision(),
        )
    }

    @Test
    fun testExtractFontMetadata_sfntVersionsAndTtc() {
        val otto =
            buildSyntheticSfnt(
                sfntVersion = 0x4F54544F, // 'OTTO'
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(otto, 0)?.toEmoji3dFontRevision(),
        )

        val trueMagic =
            buildSyntheticSfnt(
                sfntVersion = 0x74727565, // 'true'
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        assertEquals(
            Emoji3dFontRevision.REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(trueMagic, 0)?.toEmoji3dFontRevision(),
        )

        val invalidMagic =
            buildSyntheticSfnt(
                sfntVersion = 0x12345678,
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(invalidMagic, 0))

        // Non-TTC rejects non-zero and negative ttcIndex.
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(otto, 1))
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(otto, -1))

        val font0 =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        val font1 =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR + 1,
                includeSbix = true,
            )
        val ttc = buildSyntheticTtc(font0, font1)
        assertEquals(
            Emoji3dFontRevision.REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(ttc, 0)?.toEmoji3dFontRevision(),
        )
        assertEquals(
            Emoji3dFontRevision.ABOVE_REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(ttc, 1)?.toEmoji3dFontRevision(),
        )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(ttc, 2))
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(ttc, -1))
    }

    @Test
    fun testExtractFontMetadata_ttcSharedTableBeforeFontOffset() {
        val font0 =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        val font1 =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR + 1,
                includeSbix = true,
            )
        val ttc = buildSyntheticTtc(font0, font1)
        val font0Offset = ttc.getInt(12)
        val font1Offset = ttc.getInt(16)
        val font0SbixOffset = ttc.getInt(font0Offset + 28 + 8)
        val font1SbixOffsetPos = font1Offset + 28 + 8

        // Point font 1's 'sbix' record to font 0's shared 'sbix' table located before font1Offset.
        ttc.putInt(font1SbixOffsetPos, font0SbixOffset)
        assertEquals(
            Emoji3dFontRevision.ABOVE_REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(ttc, 1)?.toEmoji3dFontRevision(),
        )

        // A table pointing inside the TTC header must be rejected.
        ttc.putInt(font1SbixOffsetPos, 4)
        assertFalse(EmojiFontRevisionUtil.extractFontMetadata(ttc, 1)!!.hasSbix)

        // A table overlapping font 1's SFNT header must be rejected.
        ttc.putInt(font1SbixOffsetPos, font1Offset - 4)
        assertFalse(EmojiFontRevisionUtil.extractFontMetadata(ttc, 1)!!.hasSbix)
    }

    @Test
    fun testExtractFontMetadata_validationAndBufferSafety() {
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(ByteBuffer.allocate(4), 0))

        val badHeadVersion =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
                headVersion = 0x00020000,
            )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(badHeadVersion, 0))

        val badHeadMagic =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
                headMagic = 0x11223344,
            )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(badHeadMagic, 0))

        val truncatedHead =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
                headLength = 53,
            )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(truncatedHead, 0))

        val truncatedSbix =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
                sbixLength = 7,
            )
        val truncatedSbixMetadata = EmojiFontRevisionUtil.extractFontMetadata(truncatedSbix, 0)
        assertNotNull(truncatedSbixMetadata)
        assertFalse(truncatedSbixMetadata!!.hasSbix)
        assertEquals(Emoji3dFontRevision.UNSUPPORTED, truncatedSbixMetadata.toEmoji3dFontRevision())

        val missingHead =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeHead = false,
                includeSbix = true,
            )
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(missingHead, 0))

        val zeroTables = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        zeroTables.putInt(0, 0x00010000)
        zeroTables.putShort(4, 0)
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(zeroTables, 0))

        val tooManyTables = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        tooManyTables.putInt(0, 0x00010000)
        tooManyTables.putShort(4, 4097)
        assertNull(EmojiFontRevisionUtil.extractFontMetadata(tooManyTables, 0))

        val outOfBoundsSbix =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        // Corrupt the 'sbix' table record length so offset + length exceeds buffer limit.
        outOfBoundsSbix.putInt(28 + 12, 9999)
        val oobSbixMetadata = EmojiFontRevisionUtil.extractFontMetadata(outOfBoundsSbix, 0)
        assertNotNull(oobSbixMetadata)
        assertFalse(oobSbixMetadata!!.hasSbix)

        // Caller's ByteBuffer position, limit, and byte order must not be mutated.
        val callerBuffer =
            buildSyntheticSfnt(
                majorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MAJOR,
                minorRevision = EmojiFontRevisionUtil.EMOJI_FONT_REVISION_3_052_MINOR,
                includeSbix = true,
            )
        callerBuffer.order(ByteOrder.LITTLE_ENDIAN)
        callerBuffer.position(7)
        val initialLimit = callerBuffer.limit()
        assertEquals(
            Emoji3dFontRevision.REVISION_3052,
            EmojiFontRevisionUtil.extractFontMetadata(callerBuffer, 0)?.toEmoji3dFontRevision(),
        )
        assertEquals(7, callerBuffer.position())
        assertEquals(initialLimit, callerBuffer.limit())
        assertEquals(ByteOrder.LITTLE_ENDIAN, callerBuffer.order())
    }

    @Test
    fun testFontRevisionHelpers_cachedValues() {
        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(Emoji3dFontRevision.UNSUPPORTED)
        assertFalse(EmojiFontRevisionUtil.is3dCoupleEmojisEnabled())
        assertFalse(EmojiFontRevisionUtil.isNotoColorEmojiFontRevisionAbove3052())

        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(Emoji3dFontRevision.REVISION_3052)
        assertTrue(EmojiFontRevisionUtil.is3dCoupleEmojisEnabled())
        assertFalse(EmojiFontRevisionUtil.isNotoColorEmojiFontRevisionAbove3052())

        EmojiFontRevisionUtil.setEmoji3dFontRevisionForTesting(
            Emoji3dFontRevision.ABOVE_REVISION_3052
        )
        assertTrue(EmojiFontRevisionUtil.is3dCoupleEmojisEnabled())
        assertTrue(EmojiFontRevisionUtil.isNotoColorEmojiFontRevisionAbove3052())
    }

    private fun buildSyntheticSfnt(
        majorRevision: Int,
        minorRevision: Int,
        includeSbix: Boolean,
        includeHead: Boolean = true,
        sfntVersion: Int = 0x00010000,
        headVersion: Int = 0x00010000,
        headMagic: Int = 0x5F0F3CF5,
        headLength: Int = 54,
        sbixLength: Int = 8,
    ): ByteBuffer {
        val numTables = (if (includeHead) 1 else 0) + (if (includeSbix) 1 else 0)
        val headerAndDirSize = 12 + numTables * 16
        val headPayloadSize = if (includeHead) maxOf(headLength, 16) else 0
        val sbixPayloadSize = if (includeSbix) sbixLength else 0
        val buf = ByteBuffer.allocate(headerAndDirSize + headPayloadSize + sbixPayloadSize)
        buf.order(ByteOrder.BIG_ENDIAN)

        // SFNT offset table
        buf.putInt(0, sfntVersion)
        buf.putShort(4, numTables.toShort())

        var recPos = 12
        var dataOffset = headerAndDirSize

        if (includeHead) {
            buf.putInt(recPos, 0x68656164) // 'head'
            buf.putInt(recPos + 8, dataOffset)
            buf.putInt(recPos + 12, headLength)
            buf.putInt(dataOffset, headVersion)
            buf.putShort(dataOffset + 4, majorRevision.toShort())
            buf.putShort(dataOffset + 6, minorRevision.toShort())
            buf.putInt(dataOffset + 12, headMagic)
            recPos += 16
            dataOffset += headPayloadSize
        }

        if (includeSbix) {
            buf.putInt(recPos, 0x73626978) // 'sbix'
            buf.putInt(recPos + 8, dataOffset)
            buf.putInt(recPos + 12, sbixLength)
        }

        return buf
    }

    /**
     * Packs multiple standalone SFNT buffers into a TrueType Collection ('ttcf'), rebasing table
     * offsets.
     */
    private fun buildSyntheticTtc(vararg fonts: ByteBuffer): ByteBuffer {
        val ttcHeaderSize = 12 + fonts.size * 4
        val totalSize = ttcHeaderSize + fonts.sumOf { it.limit() }
        val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
        buf.putInt(0, 0x74746366) // 'ttcf'
        buf.putInt(4, 0x00010000)
        buf.putInt(8, fonts.size)

        var cursor = ttcHeaderSize
        for ((index, font) in fonts.withIndex()) {
            buf.putInt(12 + index * 4, cursor)
            val src = font.asReadOnlyBuffer().order(ByteOrder.BIG_ENDIAN)
            val bytes = ByteArray(src.limit())
            src.position(0)
            src.get(bytes)
            buf.position(cursor)
            buf.put(bytes)

            // Rebase each table record's offset from SFNT-relative to TTC-relative.
            val numTables = buf.getShort(cursor + 4).toInt() and 0xFFFF
            for (t in 0 until numTables) {
                val offsetFieldPos = cursor + 12 + t * 16 + 8
                buf.putInt(offsetFieldPos, buf.getInt(offsetFieldPos) + cursor)
            }
            cursor += bytes.size
        }
        buf.position(0)
        return buf
    }
}
