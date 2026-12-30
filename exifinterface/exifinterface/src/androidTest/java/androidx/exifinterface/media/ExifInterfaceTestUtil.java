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

package androidx.exifinterface.media;

import static androidx.test.core.app.ApplicationProvider.getApplicationContext;

import androidx.annotation.RawRes;

import com.google.common.io.ByteStreams;

import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Shared helpers for {@link ExifInterface} instrumentation tests. */
final class ExifInterfaceTestUtil {
    private static final int TAG_EXIF_IFD_POINTER_NUMBER = 0x8769;
    static final int IFD_FORMAT_STRING = 2;
    private static final int IFD_FORMAT_ULONG = 4;

    private ExifInterfaceTestUtil() {}

    static void copyFromResourceToFile(@RawRes int resourceId, File file) throws IOException {
        try (InputStream inputStream =
                        getApplicationContext().getResources().openRawResource(resourceId);
                FileOutputStream outputStream = new FileOutputStream(file)) {
            ByteStreams.copy(inputStream, outputStream);
        }
    }

    static ExifInterface createTestExifInterface(TemporaryFolder tempFolder) throws IOException {
        File originalFile = tempFolder.newFile();
        File jpgFile = new File(originalFile.getAbsolutePath() + ".jpg");
        if (!originalFile.renameTo(jpgFile)) {
            throw new IOException("Rename from " + originalFile + " to " + jpgFile + " failed.");
        }
        return new ExifInterface(jpgFile.getAbsolutePath());
    }

    /**
     * Builds a minimal JPEG with an APP1 Exif segment containing a single inline (<= 4 byte) tag
     * in the Exif SubIFD.
     */
    static InputStream createJpegWithSingleExifTag(
            ByteOrder byteOrder, int tagNumber, int format, byte[] valueBytes) {
        return new ByteArrayInputStream(
                buildJpegWithSingleExifTag(byteOrder, tagNumber, format, valueBytes));
    }

    private static byte[] buildJpegWithSingleExifTag(
            ByteOrder byteOrder, int tagNumber, int format, byte[] valueBytes) {
        if (valueBytes.length > 4) {
            throw new IllegalArgumentException(
                    "Inline IFD value must be at most 4 bytes, got " + valueBytes.length);
        }
        int tiffSize = 44;
        int app1Length = 2 + ExifInterface.IDENTIFIER_EXIF_APP1.length + tiffSize;
        ByteBuffer buffer =
                ByteBuffer.allocate(ExifInterface.JPEG_SIGNATURE.length + 1 + app1Length + 2);
        buffer.order(ByteOrder.BIG_ENDIAN);
        buffer.put(ExifInterface.JPEG_SIGNATURE);
        buffer.put(ExifInterface.MARKER_APP1);
        buffer.putShort((short) app1Length);
        buffer.put(ExifInterface.IDENTIFIER_EXIF_APP1);

        // TIFF Header
        byte alignByte = byteOrder == ByteOrder.LITTLE_ENDIAN ? (byte) 'I' : (byte) 'M';
        buffer.put(alignByte);
        buffer.put(alignByte);
        buffer.order(byteOrder);
        buffer.putShort(ExifInterface.START_CODE);
        buffer.putInt(8);

        // IFD0: 1 entry pointing to Exif SubIFD at TIFF offset 26
        buffer.putShort((short) 1);
        buffer.putShort((short) TAG_EXIF_IFD_POINTER_NUMBER);
        buffer.putShort((short) IFD_FORMAT_ULONG);
        buffer.putInt(1);
        buffer.putInt(26);
        buffer.putInt(0);

        // Exif SubIFD at TIFF offset 26: 1 entry for the target 1-byte-per-component tag
        buffer.putShort((short) 1);
        buffer.putShort((short) tagNumber);
        buffer.putShort((short) format);
        buffer.putInt(valueBytes.length);
        buffer.put(valueBytes);
        for (int i = valueBytes.length; i < 4; i++) {
            buffer.put((byte) 0);
        }
        buffer.putInt(0);

        // JPEG EOI
        buffer.put((byte) 0xFF);
        buffer.put((byte) 0xD9);
        return buffer.array();
    }

    /**
     * Returns the number of times {@code pattern} appears in {@code source}.
     *
     * <p>Overlapping occurrences are counted multiple times, e.g. {@code countOccurrences([0, 1, 0,
     * 1, 0], [0, 1, 0])} will return 2.
     */
    static int countOccurrences(byte[] source, byte[] pattern) {
        int count = 0;
        for (int i = 0; i <= source.length - pattern.length; i++) {
            if (containsAtIndex(source, i, pattern)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns {@code true} if {@code source} contains {@code pattern} starting at {@code index}.
     *
     * @throws IndexOutOfBoundsException if {@code source.length < index + pattern.length}.
     */
    private static boolean containsAtIndex(byte[] source, int index, byte[] pattern) {
        for (int i = 0; i < pattern.length; i++) {
            if (pattern[i] != source[index + i]) {
                return false;
            }
        }
        return true;
    }
}
