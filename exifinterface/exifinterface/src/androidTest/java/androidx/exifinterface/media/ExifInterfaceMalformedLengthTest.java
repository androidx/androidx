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

import static androidx.exifinterface.media.ExifInterfaceTestUtil.copyFromResourceToFile;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;

import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;

import androidx.exifinterface.test.R;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SmallTest;

import com.google.common.io.Files;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Tests untrusted length and offset bounds checks in {@link ExifInterface}. */
@RunWith(AndroidJUnit4.class)
public class ExifInterfaceMalformedLengthTest {
    private static final int TAG_IMAGE_WIDTH_NUMBER = 0x0100;
    private static final int TAG_IMAGE_LENGTH_NUMBER = 0x0101;
    private static final int TAG_BITS_PER_SAMPLE_NUMBER = 0x0102;
    private static final int TAG_COMPRESSION_NUMBER = 0x0103;
    private static final int TAG_MAKE_NUMBER = 0x010F;
    private static final int TAG_MODEL_NUMBER = 0x0110;
    private static final int TAG_STRIP_OFFSETS_NUMBER = 0x0111;
    private static final int TAG_STRIP_BYTE_COUNTS_NUMBER = 0x0117;
    private static final int TAG_JPEG_INTERCHANGE_FORMAT_NUMBER = 0x0201;
    private static final int TAG_JPEG_INTERCHANGE_FORMAT_LENGTH_NUMBER = 0x0202;
    private static final int TAG_EXIF_IFD_POINTER_NUMBER = 0x8769;
    private static final int TAG_EXIF_VERSION_NUMBER = 0x9000;
    private static final int TAG_MAKER_NOTE_NUMBER = 0x927C;
    private static final int TAG_PIXEL_X_DIMENSION_NUMBER = 0xA002;
    private static final int TAG_PIXEL_Y_DIMENSION_NUMBER = 0xA003;

    private static final int IFD_FORMAT_STRING = 2;
    private static final int IFD_FORMAT_USHORT = 3;
    private static final int IFD_FORMAT_ULONG = 4;
    private static final int IFD_FORMAT_UNDEFINED = 7;

    private static final int COMPRESSION_UNCOMPRESSED = 1;
    private static final int COMPRESSION_JPEG = 6;

    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    @SmallTest
    public void constructor_untrustedJfifThumbnailLengthInTiff_skipsThumbnailWithoutOom()
            throws Exception {
        byte[] tiffBytes = createMinimalJfifThumbnailTiff(/* thumbnailLength= */ Integer.MAX_VALUE);
        File file = tempFolder.newFile("bogus_jfif_thumb.dng");
        Files.write(tiffBytes, file);

        ExifInterface fromStream = new ExifInterface(new ByteArrayInputStream(tiffBytes));
        ExifInterface fromFile = new ExifInterface(file);

        assertThat(fromStream.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(fromStream.hasThumbnail()).isFalse();
        assertThat(fromStream.getThumbnailBytes()).isNull();
        assertThat(fromStream.getThumbnailBitmap()).isNull();
        // Omit hasThumbnail() for File/FileDescriptor here: when stream length is unknown at
        // construction time, JFIF thumbnails are deferred lazily and rejected safely in
        // getThumbnailBytes() (via File.length() / Os.fstat() bounds checks).
        assertThat(fromFile.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(fromFile.getThumbnailBytes()).isNull();
        assertThat(fromFile.getThumbnailBitmap()).isNull();

        FileDescriptor fd = Os.open(file.getAbsolutePath(), OsConstants.O_RDONLY, /* mode= */ 0);
        try {
            ExifInterface fromFd = new ExifInterface(fd);
            assertThat(fromFd.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
            assertThat(fromFd.getThumbnailBytes()).isNull();
            assertThat(fromFd.getThumbnailBitmap()).isNull();
        } finally {
            try {
                Os.close(fd);
            } catch (ErrnoException ignored) {
                // Best-effort cleanup.
            }
        }
    }

    @Test
    @SmallTest
    public void constructor_untrustedJfifThumbnailLengthInJpegApp1_skipsThumbnailWithoutOom()
            throws IOException {
        // Wrapping TIFF inside JPEG APP1 exercises known-length ByteOrderedDataInputStream(byte[]).
        byte[] jpegBytes =
                wrapTiffInJpeg(
                        createMinimalJfifThumbnailTiff(/* thumbnailLength= */ Integer.MAX_VALUE));
        File file = tempFolder.newFile("bogus_jfif_thumb.jpg");
        Files.write(jpegBytes, file);

        ExifInterface fromStream = new ExifInterface(new ByteArrayInputStream(jpegBytes));
        ExifInterface fromFile = new ExifInterface(file);

        assertThat(fromStream.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(fromStream.hasThumbnail()).isFalse();
        assertThat(fromStream.getThumbnailBytes()).isNull();
        assertThat(fromStream.getThumbnailBitmap()).isNull();
        assertThat(fromFile.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(fromFile.hasThumbnail()).isFalse();
        assertThat(fromFile.getThumbnailBytes()).isNull();
        assertThat(fromFile.getThumbnailBitmap()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_untrustedIfdComponentCount_abortsParsingWithoutOom()
            throws IOException {
        File dngFile = tempFolder.newFile("source.dng");
        copyFromResourceToFile(R.raw.dng_with_exif_with_xmp, dngFile);
        byte[] malformedDng =
                mutateTiffTagValue(
                        Files.toByteArray(dngFile),
                        TAG_MODEL_NUMBER,
                        /* newCount= */ 500_000_000,
                        /* newValOrOffset= */ 120);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(malformedDng));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("LGE");
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MODEL)).isNull();
    }

    @Test
    @SmallTest
    public void constructor_untrustedStripByteCountIntMax_skipsThumbnailWithoutOom()
            throws IOException {
        byte[] tiffBytes = createMinimalStripThumbnailTiff(/* stripByteCount= */ Integer.MAX_VALUE);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.hasThumbnail()).isFalse();
        assertThat(exifInterface.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_unsignedMsbStripByteCount_skipsThumbnailWithoutOom()
            throws IOException {
        byte[] tiffBytes = createMinimalStripThumbnailTiff(/* stripByteCount= */ 0xFFFF_FFFE);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.hasThumbnail()).isFalse();
        assertThat(exifInterface.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_zeroLengthAndEmptyStripThumbnails_skipsThumbnail() throws IOException {
        ExifInterface fromEmpty =
                new ExifInterface(new ByteArrayInputStream(createEmptyStripThumbnailTiff()));
        ExifInterface fromZero =
                new ExifInterface(
                        new ByteArrayInputStream(
                                createMinimalStripThumbnailTiff(/* stripByteCount= */ 0)));

        assertThat(fromEmpty.hasThumbnail()).isFalse();
        assertThat(fromEmpty.getThumbnailBytes()).isNull();
        assertThat(fromZero.hasThumbnail()).isFalse();
        assertThat(fromZero.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_multiStripTotalExceedingIntMax_skipsThumbnailWithoutOom()
            throws IOException {
        byte[] tiffBytes = createTwoStripOverflowThumbnailTiff();

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.hasThumbnail()).isFalse();
        assertThat(exifInterface.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_outOfBoundsStripOffset_skipsThumbnail() throws IOException {
        byte[] tiffBytes =
                mutateTiffTagValue(
                        createMinimalStripThumbnailTiff(/* stripByteCount= */ 20),
                        TAG_STRIP_OFFSETS_NUMBER,
                        /* newCount= */ 1,
                        /* newValOrOffset= */ 120);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.hasThumbnail()).isFalse();
        assertThat(exifInterface.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_subIfdOffsetExceedingIntMax_ignoresSubIfd() throws IOException {
        byte[] tiffBytes = createMinimalIfdWithExifPointer(/* exifIfdOffset= */ 0x8000_1000);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXIF_VERSION)).isNull();
    }

    @Test
    @SmallTest
    public void constructor_untrustedPngChunkLength_failsGracefullyWithoutCrash()
            throws IOException {
        byte[] negativeLenPng = createPngWithBogusExifChunkLength(/* chunkLength= */ -1);
        byte[] hugePositiveLenPng =
                createPngWithBogusExifChunkLength(/* chunkLength= */ Integer.MAX_VALUE);

        assertThat(
                        new ExifInterface(new ByteArrayInputStream(negativeLenPng))
                                .getAttribute(ExifInterface.TAG_MAKE))
                .isNull();
        assertThat(
                        new ExifInterface(new ByteArrayInputStream(hugePositiveLenPng))
                                .getAttribute(ExifInterface.TAG_MAKE))
                .isNull();
    }

    @Test
    @SmallTest
    public void constructor_truncatedWebpWithHugeExifOrXmpChunkLength_failsGracefullyWithoutOom()
            throws IOException {
        byte[] hugeExifWebp =
                createTruncatedWebpWithChunk(
                        /* fourCc= */ "EXIF",
                        /* riffSize= */ 512 * 1024 * 1024,
                        /* chunkLength= */ 500 * 1024 * 1024);
        byte[] hugeXmpWebp =
                createTruncatedWebpWithChunk(
                        /* fourCc= */ "XMP ",
                        /* riffSize= */ 512 * 1024 * 1024,
                        /* chunkLength= */ 500 * 1024 * 1024);

        assertThat(
                        new ExifInterface(new ByteArrayInputStream(hugeExifWebp))
                                .getAttribute(ExifInterface.TAG_MAKE))
                .isNull();
        assertThat(
                        new ExifInterface(new ByteArrayInputStream(hugeXmpWebp))
                                .getAttribute(ExifInterface.TAG_XMP))
                .isNull();
    }

    @Test
    @SmallTest
    public void constructor_shortStandaloneExifStream_returnsEmptyAttributes() throws IOException {
        ExifInterface exifInterface =
                new ExifInterface(
                        new ByteArrayInputStream(new byte[] {1, 2, 3, 4}),
                        ExifInterface.STREAM_TYPE_EXIF_DATA_ONLY);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isNull();
    }

    @Test
    @SmallTest
    public void constructor_untrustedPngItxtLength_failsGracefullyWithoutOom() throws IOException {
        byte[] badPngItxt = createPngWithBogusItxtXmpLength(/* chunkLength= */ Integer.MAX_VALUE);

        assertThat(
                        new ExifInterface(new ByteArrayInputStream(badPngItxt))
                                .getAttribute(ExifInterface.TAG_XMP))
                .isNull();
    }

    @Test
    @SmallTest
    public void constructor_rafInvalidJpegOffset_failsGracefully() throws IOException {
        File jpegFile = tempFolder.newFile("raf_decoy_jpeg.jpg");
        copyFromResourceToFile(R.raw.jpeg_with_exif_byte_order_ii, jpegFile);
        byte[] embeddedJpeg = Files.toByteArray(jpegFile);
        // Place a valid embedded JPEG at offset 96 (where a pre-CL no-op skipFully(-56) would
        // land) with offsetToJpeg=40 so this test fails if the bytesToJpeg < 0 guard is removed.
        byte[] badRafSmallOffset =
                createRafWithEmbeddedJpegAt(
                        /* headerOffsetToJpeg= */ 40,
                        /* actualJpegOffset= */ 96,
                        embeddedJpeg,
                        /* cfaHeaderOffset= */ 96 + embeddedJpeg.length,
                        /* appendDecoyCfa= */ false);

        assertThat(
                        new ExifInterface(new ByteArrayInputStream(badRafSmallOffset))
                                .getAttribute(ExifInterface.TAG_MAKE))
                .isNull();
    }

    @Test
    @SmallTest
    public void constructor_rafUntrustedJpegLength_failsGracefullyWithoutOom() throws IOException {
        byte[] badRafHugeJpeg =
                createRafWithBogusOffsets(
                        /* offsetToJpeg= */ 120,
                        /* jpegLength= */ Integer.MAX_VALUE,
                        /* cfaHeaderOffset= */ 200);

        assertThat(
                        new ExifInterface(new ByteArrayInputStream(badRafHugeJpeg))
                                .getAttribute(ExifInterface.TAG_MAKE))
                .isNull();
    }

    @Test
    @SmallTest
    public void constructor_rafInvalidCfaHeaderOffset_failsGracefully() throws IOException {
        File jpegFile = tempFolder.newFile("raf_embedded.jpg");
        copyFromResourceToFile(R.raw.jpeg_with_exif_byte_order_ii, jpegFile);
        byte[] embeddedJpeg = Files.toByteArray(jpegFile);
        // Valid embedded JPEG succeeds first so getRafAttributes() reaches the bytesToCfa < 0
        // guard for both negative and pre-current-position cfaHeaderOffset values. A decoy CFA
        // directory (888x999) is appended immediately after the JPEG so a no-op skipFully() would
        // parse the decoy dimensions and fail the assertions below.
        byte[] badRafNegativeCfa =
                createRafWithEmbeddedJpegAt(
                        /* headerOffsetToJpeg= */ 120,
                        /* actualJpegOffset= */ 120,
                        embeddedJpeg,
                        /* cfaHeaderOffset= */ -5,
                        /* appendDecoyCfa= */ true);
        byte[] badRafBackwardCfa =
                createRafWithEmbeddedJpegAt(
                        /* headerOffsetToJpeg= */ 120,
                        /* actualJpegOffset= */ 120,
                        embeddedJpeg,
                        /* cfaHeaderOffset= */ 100,
                        /* appendDecoyCfa= */ true);

        ExifInterface fromNegativeCfa =
                new ExifInterface(new ByteArrayInputStream(badRafNegativeCfa));
        ExifInterface fromBackwardCfa =
                new ExifInterface(new ByteArrayInputStream(badRafBackwardCfa));

        assertThat(fromNegativeCfa.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");
        assertThat(fromNegativeCfa.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0))
                .isNotEqualTo(888);
        assertThat(fromNegativeCfa.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0))
                .isNotEqualTo(999);
        assertThat(fromBackwardCfa.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");
        assertThat(fromBackwardCfa.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0))
                .isNotEqualTo(888);
        assertThat(fromBackwardCfa.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0))
                .isNotEqualTo(999);
    }

    @Test
    @SmallTest
    public void constructor_truncatedJpegSizeProbeInTiff_preservesTiffAttributesWithoutOom()
            throws IOException {
        // IFD0 omits ImageWidth/ImageLength so retrieveJpegImageSize() probes the truncated JPEG
        // pointer; the EOFException must be caught locally so parsing continues through
        // validateImages() (copying PixelX/YDimension) and setThumbnailData() (IFD1 thumbnail).
        byte[] expectedThumbnail = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        byte[] tiffBytes =
                createTiffWithTruncatedJpegSizeProbe(
                        /* jpegLength= */ Integer.MAX_VALUE, expectedThumbnail);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MODEL)).isEqualTo("B");
        assertThat(exifInterface.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)).isEqualTo(640);
        assertThat(exifInterface.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)).isEqualTo(480);
        assertThat(exifInterface.hasThumbnail()).isTrue();
        assertThat(exifInterface.getThumbnailBytes()).isEqualTo(expectedThumbnail);
    }

    @Test
    @SmallTest
    public void saveAttributes_unreadableLazyThumbnail_throwsIoException() throws IOException {
        File jpegFile = tempFolder.newFile("unreadable_lazy_thumb.jpg");
        copyFromResourceToFile(R.raw.jpeg_with_exif_byte_order_ii, jpegFile);
        ExifInterface exifInterface = new ExifInterface(jpegFile);
        assertThat(exifInterface.hasThumbnail()).isTrue();

        // Replace the file on disk with a minimal valid JPEG shorter than the lazy thumbnail
        // offset so writeExifSegment() receives null from getThumbnailBytes() and fails cleanly
        // with IOException instead of throwing NullPointerException.
        byte[] shortJpeg = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9};
        Files.write(shortJpeg, jpegFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "Updated");

        IOException error = assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(error).hasCauseThat().isInstanceOf(IOException.class);
        assertThat(error)
                .hasCauseThat()
                .hasMessageThat()
                .contains("Failed to read thumbnail bytes");
        assertThat(Files.toByteArray(jpegFile)).isEqualTo(shortJpeg);
    }

    @Test
    @SmallTest
    public void saveAttributes_pngWithMalformedChunkLength_throwsIoException() throws IOException {
        for (int badChunkLength : new int[] {-1, Integer.MAX_VALUE}) {
            File pngFile = tempFolder.newFile("malformed_save_" + badChunkLength + ".png");
            copyFromResourceToFile(R.raw.png_with_exif_and_xmp_byte_order_ii, pngFile);
            ExifInterface exifInterface = new ExifInterface(pngFile);
            byte[] badPng = createPngWithBogusExifChunkLength(badChunkLength);
            Files.write(badPng, pngFile);
            exifInterface.setAttribute(ExifInterface.TAG_MAKE, "Updated");

            IOException error = assertThrows(IOException.class, exifInterface::saveAttributes);

            assertThat(error).hasCauseThat().isInstanceOf(IOException.class);
            assertThat(error)
                    .hasCauseThat()
                    .hasMessageThat()
                    .contains("Encountered invalid PNG chunk length");
            assertThat(Files.toByteArray(pngFile)).isEqualTo(badPng);
        }
    }

    @Test
    @SmallTest
    public void saveAttributes_truncatedLargePngWithOversizedExifChunk_throwsIoException()
            throws IOException {
        // When tempFile.length() > 8192, BufferedInputStream drops its mark(0) and delegates
        // skip() to FileInputStream.skip() (lseek), which succeeds past EOF unless skipFully()
        // checks mLength. Verify savePngAttributes() rejects the truncated chunk instead of
        // silently overwriting the file with a truncated PNG.
        File pngFile = tempFolder.newFile("truncated_large_save.png");
        copyFromResourceToFile(R.raw.png_without_exif, pngFile);
        ExifInterface initialExif = new ExifInterface(pngFile);
        initialExif.setAttribute(ExifInterface.TAG_MAKE, "Orig");
        initialExif.saveAttributes();
        ExifInterface exifInterface = new ExifInterface(pngFile);

        byte[] badPng =
                createLargeTruncatedPngWithOversizedExifChunk(/* declaredExifLen= */ 20_000);
        Files.write(badPng, pngFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "Updated");

        IOException error = assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(error).hasCauseThat().isInstanceOf(EOFException.class);
        assertThat(Files.toByteArray(pngFile)).isEqualTo(badPng);
    }

    @Test
    @SmallTest
    public void saveAttributes_truncatedLargeWebpWithOversizedExifChunk_throwsIoException()
            throws IOException {
        // Mirror the >8 KiB PNG save test for saveWebpAttributes()'s setLength(tempFile.length())
        // path so skipping a truncated EXIF chunk past EOF fails with EOFException instead of
        // succeeding via FileInputStream.skip() (lseek).
        File webpFile = tempFolder.newFile("truncated_large_save.webp");
        copyFromResourceToFile(R.raw.webp_without_exif, webpFile);
        ExifInterface initialExif = new ExifInterface(webpFile);
        initialExif.setAttribute(ExifInterface.TAG_MAKE, "Orig");
        initialExif.saveAttributes();
        ExifInterface exifInterface = new ExifInterface(webpFile);

        byte[] badWebp =
                createLargeTruncatedWebpWithOversizedExifChunk(/* declaredExifLen= */ 20_000);
        Files.write(badWebp, webpFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "Updated");

        IOException error = assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(error).hasCauseThat().hasCauseThat().isInstanceOf(EOFException.class);
        assertThat(Files.toByteArray(webpFile)).isEqualTo(badWebp);
    }

    @Test
    @SmallTest
    public void constructor_orfUnsignedJfifThumbnailOffsetExceedingIntMax_skipsThumbnail()
            throws IOException {
        // In ORF, mOrfMakerNoteOffset (128) is added to TAG_JPEG_INTERCHANGE_FORMAT. With an
        // unsigned high-bit offset 0xFFFF_FFF0, signed 32-bit math previously wrapped to +112
        // (valid within the 256-byte buffer), whereas unsigned 64-bit math exceeds Int.MAX_VALUE.
        byte[] orfBytes = createOrfWithUnsignedHighBitJfifThumbnail(/* makerNoteOffset= */ 128);
        File orfFile = tempFolder.newFile("orf_unsigned_offset.orf");
        Files.write(orfBytes, orfFile);

        ExifInterface streamExif = new ExifInterface(new ByteArrayInputStream(orfBytes));
        ExifInterface fileExif = new ExifInterface(orfFile);

        assertThat(streamExif.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(streamExif.hasThumbnail()).isFalse();
        assertThat(streamExif.getThumbnailBytes()).isNull();
        assertThat(fileExif.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(fileExif.hasThumbnail()).isFalse();
        assertThat(fileExif.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_nonConsecutiveStripThumbnailExceedingChunkSize_readsIncrementally()
            throws IOException {
        // First strip (70 KiB) exceeds the 64 KiB unknown-length chunk size so copyExactBytes()
        // exercises multiple chunk iterations on the happy path, followed by a 10 KiB second strip.
        int strip1Len = 70 * 1024;
        int strip2Len = 10 * 1024;
        byte[] tiffBytes =
                createLargeNonConsecutiveStripThumbnailTiff(strip1Len, strip2Len, /* gap= */ 16);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.hasThumbnail()).isTrue();
        assertThat(exifInterface.getThumbnailRange()).isNull();
        byte[] thumbnailBytes = exifInterface.getThumbnailBytes();
        assertThat(thumbnailBytes).isNotNull();
        assertThat(thumbnailBytes.length).isEqualTo(strip1Len + strip2Len);
        assertThat(thumbnailBytes[0]).isEqualTo((byte) 0x33);
        assertThat(thumbnailBytes[strip1Len - 1]).isEqualTo((byte) 0x33);
        assertThat(thumbnailBytes[strip1Len]).isEqualTo((byte) 0x55);
        assertThat(thumbnailBytes[strip1Len + strip2Len - 1]).isEqualTo((byte) 0x55);
    }

    @Test
    @SmallTest
    public void constructor_untrustedStripThumbnailInJpegApp1_fastFailsOnKnownLength()
            throws IOException {
        // Wrapping strip TIFFs inside known-length containers exercises handleThumbnailFromStrips()
        // pre-alloc guards: Integer.MAX_VALUE would OOM without offset+byteCount <= remainingSource
        // and 16,384 overlapping strips in a 131,200-byte WebP EXIF chunk (each 0 + 131,071 <=
        // 131,200, total 2,147,467,264 <= Integer.MAX_VALUE) would OOM without offset <
        // previousEnd.
        byte[] singleStripExceedsApp1 =
                wrapTiffInJpeg(
                        createMinimalStripThumbnailTiff(/* stripByteCount= */ Integer.MAX_VALUE));
        byte[] overlappingHugeStripsWebp =
                wrapTiffInWebpExif(
                        createOverlappingStripsTiff(
                                /* stripCount= */ 16_384,
                                /* stripByteCount= */ 131_071,
                                /* tiffSize= */ 131_200));

        ExifInterface singleExif =
                new ExifInterface(new ByteArrayInputStream(singleStripExceedsApp1));
        ExifInterface overlappingExif =
                new ExifInterface(new ByteArrayInputStream(overlappingHugeStripsWebp));

        assertThat(singleExif.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(singleExif.hasThumbnail()).isFalse();
        assertThat(singleExif.getThumbnailBytes()).isNull();
        assertThat(overlappingExif.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(overlappingExif.hasThumbnail()).isFalse();
        assertThat(overlappingExif.getThumbnailBytes()).isNull();
    }

    @Test
    @SmallTest
    public void constructor_negativeTiffTagValueOffset_abortsWithoutResettingToZero()
            throws IOException {
        // A tag with byteCount > 4 and value offset 0x8000_0000 (signed negative int) previously
        // caused SeekableByteOrderedDataInputStream.seek() to reset to offset 0 and read the TIFF
        // header ("II*...") as TAG_MODEL.
        byte[] tiffBytes = createTiffWithTagOffset(TAG_MODEL_NUMBER, /* count= */ 6, 0x8000_0000);

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(tiffBytes));

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("A");
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MODEL)).isNull();
    }

    @Test
    @SmallTest
    public void byteOrderedDataInputStream_partialReadEof_keepsPositionInSync() throws IOException {
        byte[] oneByte = new byte[] {0x12};
        ExifInterface.SeekableByteOrderedDataInputStream shortStream =
                new ExifInterface.SeekableByteOrderedDataInputStream(oneByte);
        assertThrows(EOFException.class, shortStream::readShort);
        assertThat(shortStream.position()).isEqualTo(1L);
        shortStream.seek(0);
        assertThat(shortStream.read()).isEqualTo(0x12);

        ExifInterface.ByteOrderedDataInputStream unsignedShortStream =
                new ExifInterface.ByteOrderedDataInputStream(oneByte);
        assertThrows(EOFException.class, unsignedShortStream::readUnsignedShort);
        assertThat(unsignedShortStream.position()).isEqualTo(1L);

        ExifInterface.ByteOrderedDataInputStream charStream =
                new ExifInterface.ByteOrderedDataInputStream(oneByte);
        assertThrows(EOFException.class, charStream::readChar);
        assertThat(charStream.position()).isEqualTo(1L);

        ExifInterface.ByteOrderedDataInputStream intStream =
                new ExifInterface.ByteOrderedDataInputStream(new byte[] {1, 2, 3});
        assertThrows(EOFException.class, intStream::readInt);
        assertThat(intStream.position()).isEqualTo(3L);

        ExifInterface.ByteOrderedDataInputStream longStream =
                new ExifInterface.ByteOrderedDataInputStream(new byte[] {1, 2, 3, 4, 5});
        assertThrows(EOFException.class, longStream::readLong);
        assertThat(longStream.position()).isEqualTo(5L);

        // Verify readChar() remains big-endian regardless of configured ByteOrder.
        ExifInterface.ByteOrderedDataInputStream beChar =
                new ExifInterface.ByteOrderedDataInputStream(new byte[] {0x12, 0x34});
        beChar.setByteOrder(ByteOrder.LITTLE_ENDIAN);
        assertThat(beChar.readChar()).isEqualTo((char) 0x1234);
        assertThat(beChar.position()).isEqualTo(2L);

        // read(), read(byte[], int, int), and primitive readers at EOF leave position() unchanged.
        assertThat(beChar.read()).isEqualTo(-1);
        assertThat(beChar.position()).isEqualTo(2L);
        assertThat(beChar.read(new byte[4], /* off= */ 0, /* len= */ 4)).isEqualTo(-1);
        assertThat(beChar.position()).isEqualTo(2L);
        assertThrows(EOFException.class, beChar::readByte);
        assertThat(beChar.position()).isEqualTo(2L);
        assertThrows(EOFException.class, beChar::readUnsignedByte);
        assertThat(beChar.position()).isEqualTo(2L);
        assertThrows(EOFException.class, beChar::readBoolean);
        assertThat(beChar.position()).isEqualTo(2L);

        // readFully() partial-read EOF keeps mPosition synced; negative len throws IOOBE.
        ExifInterface.ByteOrderedDataInputStream readFullyStream =
                new ExifInterface.ByteOrderedDataInputStream(new byte[] {1, 2, 3});
        assertThrows(
                IndexOutOfBoundsException.class,
                () -> readFullyStream.readFully(new byte[4], /* off= */ 0, /* len= */ -1));
        assertThat(readFullyStream.position()).isEqualTo(0L);
        assertThrows(EOFException.class, () -> readFullyStream.readFully(new byte[5]));
        assertThat(readFullyStream.position()).isEqualTo(3L);

        // skipFully(long) partial-read EOF on unknown-length stream keeps mPosition synced.
        ExifInterface.ByteOrderedDataInputStream skipEofStream =
                new ExifInterface.ByteOrderedDataInputStream(
                        new ByteArrayInputStream(new byte[] {1, 2, 3}));
        assertThrows(EOFException.class, () -> skipEofStream.skipFully(5L));
        assertThat(skipEofStream.position()).isEqualTo(3L);

        // skipFully(long) with > Integer.MAX_VALUE skip must not truncate to signed int.
        long largeSkip = (long) Integer.MAX_VALUE + 1L;
        InputStream largeSkipInput =
                new InputStream() {
                    @Override
                    public int read() {
                        return -1;
                    }

                    @Override
                    public long skip(long n) {
                        return n;
                    }
                };
        ExifInterface.ByteOrderedDataInputStream largeSkipStream =
                new ExifInterface.ByteOrderedDataInputStream(largeSkipInput);
        largeSkipStream.skipFully(largeSkip);
        assertThat(largeSkipStream.position()).isEqualTo(largeSkip);
    }

    @Test
    @SmallTest
    public void byteOrderedDataInputStream_setLengthSkipAndSeekBounds() throws IOException {
        ExifInterface.SeekableByteOrderedDataInputStream stream =
                new ExifInterface.SeekableByteOrderedDataInputStream(new byte[] {10, 20, 30, 40});
        stream.setLength(ExifInterface.ByteOrderedDataInputStream.LENGTH_UNSET);
        assertThat(stream.length())
                .isEqualTo(ExifInterface.ByteOrderedDataInputStream.LENGTH_UNSET);
        stream.setLength(4L);
        assertThat(stream.length()).isEqualTo(4L);
        assertThrows(IllegalArgumentException.class, () -> stream.setLength(-2L));

        assertThrows(IOException.class, () -> stream.skipFully(-1L));
        assertThrows(EOFException.class, () -> stream.skipFully(5L));
        assertThat(stream.position()).isEqualTo(0L);
        stream.skipFully(2L);
        assertThat(stream.position()).isEqualTo(2L);
        assertThat(stream.read()).isEqualTo(30);

        // Clear mLength so seek() rejection is verified independently of skipFully()'s length
        // check, and assert position() stays 3L without consuming the 4th byte.
        stream.setLength(ExifInterface.ByteOrderedDataInputStream.LENGTH_UNSET);
        assertThrows(EOFException.class, () -> stream.seek(-1L));
        assertThat(stream.position()).isEqualTo(3L);
        assertThrows(EOFException.class, () -> stream.seek(Integer.MAX_VALUE + 1L));
        assertThat(stream.position()).isEqualTo(3L);

        // Failed reset() must not zero mPosition out of sync with the underlying stream.
        FilterInputStream failingReset =
                new FilterInputStream(new ByteArrayInputStream(new byte[] {1, 2, 3, 4})) {
                    @Override
                    public synchronized void reset() throws IOException {
                        throw new IOException("reset failed");
                    }
                };
        ExifInterface.SeekableByteOrderedDataInputStream failResetStream =
                new ExifInterface.SeekableByteOrderedDataInputStream(failingReset);
        failResetStream.skipFully(2L);
        assertThrows(IOException.class, () -> failResetStream.seek(0L));
        assertThat(failResetStream.position()).isEqualTo(2L);
    }

    private static byte[] mutateTiffTagValue(
            byte[] tiffBytes, int targetTag, int newCount, int newValOrOffset) {
        byte[] copy = tiffBytes.clone();
        ByteBuffer buf =
                ByteBuffer.wrap(copy)
                        .order(copy[0] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int ifdOffset = buf.getInt(4);
        while (ifdOffset > 0 && ifdOffset + 2 <= buf.limit()) {
            int count = buf.getShort(ifdOffset) & 0xFFFF;
            for (int i = 0; i < count; i++) {
                int entry = ifdOffset + 2 + i * 12;
                if (entry + 12 > buf.limit()) {
                    break;
                }
                if ((buf.getShort(entry) & 0xFFFF) == targetTag) {
                    buf.putInt(entry + 4, newCount);
                    buf.putInt(entry + 8, newValOrOffset);
                    return copy;
                }
            }
            int nextPos = ifdOffset + 2 + count * 12;
            if (nextPos + 4 > buf.limit()) {
                break;
            }
            ifdOffset = buf.getInt(nextPos);
        }
        throw new IllegalArgumentException(
                "TIFF tag not found: 0x" + Integer.toHexString(targetTag));
    }

    private static byte[] createMinimalJfifThumbnailTiff(int thumbnailLength) {
        // Populate TAG_IMAGE_WIDTH & TAG_IMAGE_LENGTH on IFD1 so retrieveJpegImageSize() does not
        // short-circuit before setThumbnailData() -> handleThumbnailFromJfif().
        ByteBuffer buf = ByteBuffer.allocate(160).order(ByteOrder.LITTLE_ENDIAN);
        writeTiffHeaderAndMakeIfd0(buf, /* nextIfdOffset= */ 26);
        buf.position(26);
        buf.putShort((short) 5);
        writeIfdEntry(
                buf, TAG_IMAGE_WIDTH_NUMBER, IFD_FORMAT_USHORT, /* count= */ 1, /* value= */ 16);
        writeIfdEntry(
                buf, TAG_IMAGE_LENGTH_NUMBER, IFD_FORMAT_USHORT, /* count= */ 1, /* value= */ 16);
        writeIfdEntry(
                buf, TAG_COMPRESSION_NUMBER, IFD_FORMAT_USHORT, /* count= */ 1, COMPRESSION_JPEG);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* value= */ 120);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_LENGTH_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                thumbnailLength);
        buf.putInt(0);
        return buf.array();
    }

    private static byte[] wrapTiffInJpeg(byte[] tiffBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE1});
        int app1Len = 2 + 6 + tiffBytes.length;
        out.write((app1Len >> 8) & 0xFF);
        out.write(app1Len & 0xFF);
        out.write(new byte[] {'E', 'x', 'i', 'f', 0, 0});
        out.write(tiffBytes);
        out.write(new byte[] {(byte) 0xFF, (byte) 0xD9});
        return out.toByteArray();
    }

    private static byte[] createMinimalStripThumbnailTiff(int stripByteCount) {
        return createStripThumbnailTiff(/* stripCount= */ 1, stripByteCount);
    }

    private static byte[] createEmptyStripThumbnailTiff() {
        return createStripThumbnailTiff(/* stripCount= */ 0, /* stripByteCount= */ 0);
    }

    private static byte[] createStripThumbnailTiff(int stripCount, int stripByteCount) {
        ByteBuffer buf = ByteBuffer.allocate(128).order(ByteOrder.LITTLE_ENDIAN);
        writeTiffHeaderAndMakeIfd0(buf, /* nextIfdOffset= */ 26);
        buf.position(26);
        buf.putShort((short) 4);
        writeIfdEntry(
                buf,
                TAG_BITS_PER_SAMPLE_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 3,
                /* offset= */ 80);
        writeIfdEntry(
                buf,
                TAG_COMPRESSION_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 1,
                COMPRESSION_UNCOMPRESSED);
        writeIfdEntry(buf, TAG_STRIP_OFFSETS_NUMBER, IFD_FORMAT_ULONG, stripCount, /* value= */ 0);
        writeIfdEntry(
                buf, TAG_STRIP_BYTE_COUNTS_NUMBER, IFD_FORMAT_ULONG, stripCount, stripByteCount);
        buf.putInt(0);
        buf.position(80);
        buf.putShort((short) 8).putShort((short) 8).putShort((short) 8);
        return buf.array();
    }

    private static byte[] createTwoStripOverflowThumbnailTiff() {
        return createTwoStripThumbnailTiff(
                /* strip1Offset= */ 0,
                /* strip2Offset= */ 0x6000_0000,
                /* strip1Len= */ 0x6000_0000,
                /* strip2Len= */ 0x6000_0000);
    }

    private static byte[] createTwoStripThumbnailTiff(
            int strip1Offset, int strip2Offset, int strip1Len, int strip2Len) {
        ByteBuffer buf = ByteBuffer.allocate(160).order(ByteOrder.LITTLE_ENDIAN);
        writeTiffHeaderAndMakeIfd0(buf, /* nextIfdOffset= */ 26);
        buf.position(26);
        buf.putShort((short) 4);
        writeIfdEntry(
                buf,
                TAG_BITS_PER_SAMPLE_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 3,
                /* offset= */ 80);
        writeIfdEntry(
                buf,
                TAG_COMPRESSION_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 1,
                COMPRESSION_UNCOMPRESSED);
        writeIfdEntry(
                buf, TAG_STRIP_OFFSETS_NUMBER, IFD_FORMAT_ULONG, /* count= */ 2, /* offset= */ 96);
        writeIfdEntry(
                buf,
                TAG_STRIP_BYTE_COUNTS_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 2,
                /* offset= */ 104);
        buf.putInt(0);
        buf.position(80);
        buf.putShort((short) 8).putShort((short) 8).putShort((short) 8);
        buf.position(96);
        buf.putInt(strip1Offset).putInt(strip2Offset);
        buf.position(104);
        buf.putInt(strip1Len).putInt(strip2Len);
        return buf.array();
    }

    private static byte[] createTiffWithTagOffset(int tagNumber, int count, int valueOffset) {
        ByteBuffer buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        buf.position(8);
        buf.putShort((short) 2);
        writeIfdEntry(buf, TAG_MAKE_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'A');
        writeIfdEntry(buf, tagNumber, IFD_FORMAT_STRING, count, valueOffset);
        buf.putInt(0);
        return buf.array();
    }

    private static byte[] createMinimalIfdWithExifPointer(int exifIfdOffset) {
        ByteBuffer buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        buf.position(8);
        buf.putShort((short) 2);
        writeIfdEntry(buf, TAG_MAKE_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'A');
        writeIfdEntry(
                buf, TAG_EXIF_IFD_POINTER_NUMBER, IFD_FORMAT_ULONG, /* count= */ 1, exifIfdOffset);
        // Place a decoy 1-entry Exif IFD right at byte 34 (where an unguarded negative seek no-op
        // would land). As a 32-bit little-endian nextIfdOffset for IFD0, bytes 34..37 decode to
        // 0x9000_0001 (< 0), which IFD0 ignores while a stray Exif sub-IFD read would parse
        // TAG_EXIF_VERSION = "0231".
        buf.putShort((short) 1);
        writeIfdEntry(
                buf,
                TAG_EXIF_VERSION_NUMBER,
                IFD_FORMAT_UNDEFINED,
                /* count= */ 4,
                ('0') | ('2' << 8) | ('3' << 16) | ('1' << 24));
        buf.putInt(0);
        return buf.array();
    }

    private static byte[] createPngWithBogusExifChunkLength(int chunkLength) {
        ByteBuffer buf = ByteBuffer.allocate(48).order(ByteOrder.BIG_ENDIAN);
        buf.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        buf.putInt(13).put("IHDR".getBytes(StandardCharsets.US_ASCII));
        buf.put(new byte[13 + 4]);
        buf.putInt(chunkLength).put("eXIf".getBytes(StandardCharsets.US_ASCII));
        return buf.array();
    }

    private static byte[] createTruncatedWebpWithChunk(
            String fourCc, int riffSize, int chunkLength) {
        ByteBuffer buf = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(riffSize);
        buf.put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put(fourCc.getBytes(StandardCharsets.US_ASCII)).putInt(chunkLength);
        return buf.array();
    }

    private static byte[] createPngWithBogusItxtXmpLength(int chunkLength) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        out.write(new byte[] {0, 0, 0, 13, 'I', 'H', 'D', 'R'});
        out.write(new byte[13 + 4]);
        ByteBuffer header = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
        header.putInt(chunkLength).put("iTXt".getBytes(StandardCharsets.US_ASCII));
        out.write(header.array());
        out.write("XML:com.adobe.xmp\0\0\0\0\0".getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private static byte[] createRafWithBogusOffsets(
            int offsetToJpeg, int jpegLength, int cfaHeaderOffset) {
        byte[] raf = new byte[160];
        System.arraycopy(
                "FUJIFILMCCD-RAW ".getBytes(StandardCharsets.US_ASCII),
                /* srcPos= */ 0,
                raf,
                /* destPos= */ 0,
                /* length= */ 16);
        ByteBuffer buf = ByteBuffer.wrap(raf).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(84, offsetToJpeg);
        buf.putInt(88, jpegLength);
        buf.putInt(92, cfaHeaderOffset);
        return raf;
    }

    private static byte[] createRafWithEmbeddedJpegAt(
            int headerOffsetToJpeg,
            int actualJpegOffset,
            byte[] embeddedJpeg,
            int cfaHeaderOffset,
            boolean appendDecoyCfa) {
        int cfaBytes = appendDecoyCfa ? 12 : 0;
        byte[] raf = new byte[actualJpegOffset + embeddedJpeg.length + cfaBytes];
        System.arraycopy(
                "FUJIFILMCCD-RAW ".getBytes(StandardCharsets.US_ASCII),
                /* srcPos= */ 0,
                raf,
                /* destPos= */ 0,
                /* length= */ 16);
        ByteBuffer buf = ByteBuffer.wrap(raf).order(ByteOrder.BIG_ENDIAN);
        buf.putInt(84, headerOffsetToJpeg);
        buf.putInt(88, embeddedJpeg.length);
        buf.putInt(92, cfaHeaderOffset);
        System.arraycopy(embeddedJpeg, /* srcPos= */ 0, raf, actualJpegOffset, embeddedJpeg.length);
        if (appendDecoyCfa) {
            int cfaPos = actualJpegOffset + embeddedJpeg.length;
            buf.putInt(cfaPos, 1); // 1 directory entry
            buf.putShort(cfaPos + 4, (short) 0x0111); // TAG_RAF_IMAGE_SIZE
            buf.putShort(cfaPos + 6, (short) 4); // 4 bytes
            buf.putShort(cfaPos + 8, (short) 999); // decoy imageLength
            buf.putShort(cfaPos + 10, (short) 888); // decoy imageWidth
        }
        return raf;
    }

    private static byte[] createLargeNonConsecutiveStripThumbnailTiff(
            int strip1Len, int strip2Len, int gap) {
        int strip1Offset = 160;
        int strip2Offset = strip1Offset + strip1Len + gap;
        byte[] tiff = new byte[strip2Offset + strip2Len];
        ByteBuffer buf = ByteBuffer.wrap(tiff).order(ByteOrder.LITTLE_ENDIAN);
        writeTiffHeaderAndMakeIfd0(buf, /* nextIfdOffset= */ 26);
        buf.position(26);
        buf.putShort((short) 4);
        writeIfdEntry(
                buf,
                TAG_BITS_PER_SAMPLE_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 3,
                /* offset= */ 80);
        writeIfdEntry(
                buf,
                TAG_COMPRESSION_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 1,
                COMPRESSION_UNCOMPRESSED);
        writeIfdEntry(
                buf, TAG_STRIP_OFFSETS_NUMBER, IFD_FORMAT_ULONG, /* count= */ 2, /* offset= */ 96);
        writeIfdEntry(
                buf,
                TAG_STRIP_BYTE_COUNTS_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 2,
                /* offset= */ 104);
        buf.putInt(0);
        buf.position(80);
        buf.putShort((short) 8).putShort((short) 8).putShort((short) 8);
        buf.position(96);
        buf.putInt(strip1Offset).putInt(strip2Offset);
        buf.position(104);
        buf.putInt(strip1Len).putInt(strip2Len);
        Arrays.fill(tiff, strip1Offset, strip1Offset + strip1Len, (byte) 0x33);
        Arrays.fill(tiff, strip2Offset, strip2Offset + strip2Len, (byte) 0x55);
        return tiff;
    }

    private static byte[] createTiffWithTruncatedJpegSizeProbe(
            int jpegLength, byte[] thumbnailBytes) {
        byte[] tiff = new byte[192];
        ByteBuffer buf = ByteBuffer.wrap(tiff).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        // IFD0 at offset 8 (5 entries -> 66 bytes, ends at 74; nextIfdOffset = 104 for IFD1).
        buf.position(8);
        buf.putShort((short) 5);
        writeIfdEntry(buf, TAG_MAKE_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'A');
        writeIfdEntry(buf, TAG_MODEL_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'B');
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 160);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_LENGTH_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                jpegLength);
        writeIfdEntry(
                buf,
                TAG_EXIF_IFD_POINTER_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 74);
        buf.putInt(104);
        // Exif sub-IFD at offset 74 (2 entries -> 30 bytes, ends at 104).
        buf.position(74);
        buf.putShort((short) 2);
        writeIfdEntry(
                buf,
                TAG_PIXEL_X_DIMENSION_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 640);
        writeIfdEntry(
                buf,
                TAG_PIXEL_Y_DIMENSION_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 480);
        buf.putInt(0);
        // IFD1 at offset 104 (3 entries -> 42 bytes, ends at 146) pointing to valid JFIF thumbnail.
        buf.position(104);
        buf.putShort((short) 3);
        writeIfdEntry(
                buf, TAG_COMPRESSION_NUMBER, IFD_FORMAT_USHORT, /* count= */ 1, COMPRESSION_JPEG);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 148);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_LENGTH_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                thumbnailBytes.length);
        buf.putInt(0);
        System.arraycopy(
                thumbnailBytes, /* srcPos= */ 0, tiff, /* destPos= */ 148, thumbnailBytes.length);
        return tiff;
    }

    private static byte[] createLargeTruncatedPngWithOversizedExifChunk(int declaredExifLen) {
        byte[] xmpKeyword = "XML:com.adobe.xmp\0\0\0\0\0".getBytes(StandardCharsets.US_ASCII);
        int paddingLen = 9000;
        ByteBuffer header = ByteBuffer.allocate(8 + 25 + 12 + paddingLen + 12 + xmpKeyword.length
                + 8 + 16).order(ByteOrder.BIG_ENDIAN);
        header.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
        header.putInt(13).put("IHDR".getBytes(StandardCharsets.US_ASCII)).put(new byte[13 + 4]);
        header.putInt(paddingLen)
                .put("tEXt".getBytes(StandardCharsets.US_ASCII))
                .put(new byte[paddingLen + 4]);
        // Clear needToHandleXmpChunk before the truncated eXIf chunk so eXIf clears the last loop
        // flag and exits into copy(dataInputStream, dataOutputStream).
        header.putInt(xmpKeyword.length)
                .put("iTXt".getBytes(StandardCharsets.US_ASCII))
                .put(xmpKeyword)
                .putInt(0);
        header.putInt(declaredExifLen)
                .put("eXIf".getBytes(StandardCharsets.US_ASCII))
                .put(new byte[16]);
        return header.array();
    }

    private static byte[] createLargeTruncatedWebpWithOversizedExifChunk(int declaredExifLen) {
        int vp8Len = 9000;
        int declaredRiffSize = 4 + (8 + 10) + (8 + vp8Len) + (8 + declaredExifLen);
        ByteBuffer buf =
                ByteBuffer.allocate(12 + (8 + 10) + (8 + vp8Len) + 8 + 16)
                        .order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(declaredRiffSize)
                .put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put("VP8X".getBytes(StandardCharsets.US_ASCII))
                .putInt(10)
                .put((byte) 0x08) // EXIF flag
                .put(new byte[9]);
        buf.put("VP8 ".getBytes(StandardCharsets.US_ASCII))
                .putInt(vp8Len)
                .put(new byte[vp8Len]);
        buf.put("EXIF".getBytes(StandardCharsets.US_ASCII))
                .putInt(declaredExifLen)
                .put(new byte[16]);
        return buf.array();
    }

    private static byte[] createOverlappingStripsTiff(
            int stripCount, int stripByteCount, int tiffSize) {
        byte[] tiff = new byte[tiffSize];
        ByteBuffer buf = ByteBuffer.wrap(tiff).order(ByteOrder.LITTLE_ENDIAN);
        writeTiffHeaderAndMakeIfd0(buf, /* nextIfdOffset= */ 26);

        int offsetsStart = 88;
        int byteCountsStart = offsetsStart + stripCount * 4;
        buf.position(26);
        buf.putShort((short) 4);
        writeIfdEntry(
                buf, TAG_BITS_PER_SAMPLE_NUMBER, IFD_FORMAT_USHORT, /* count= */ 3, /* off= */ 80);
        writeIfdEntry(
                buf,
                TAG_COMPRESSION_NUMBER,
                IFD_FORMAT_USHORT,
                /* count= */ 1,
                COMPRESSION_UNCOMPRESSED);
        writeIfdEntry(buf, TAG_STRIP_OFFSETS_NUMBER, IFD_FORMAT_ULONG, stripCount, offsetsStart);
        writeIfdEntry(
                buf, TAG_STRIP_BYTE_COUNTS_NUMBER, IFD_FORMAT_ULONG, stripCount, byteCountsStart);
        buf.putInt(0);
        buf.position(80);
        buf.putShort((short) 8).putShort((short) 8).putShort((short) 8);

        buf.position(offsetsStart);
        for (int i = 0; i < stripCount; i++) {
            buf.putInt(0);
        }
        buf.position(byteCountsStart);
        for (int i = 0; i < stripCount; i++) {
            buf.putInt(stripByteCount);
        }
        return tiff;
    }

    private static byte[] wrapTiffInWebpExif(byte[] tiffBytes) {
        int paddedLen = (tiffBytes.length % 2 == 1) ? tiffBytes.length + 1 : tiffBytes.length;
        ByteBuffer buf = ByteBuffer.allocate(12 + 8 + paddedLen).order(ByteOrder.LITTLE_ENDIAN);
        buf.put("RIFF".getBytes(StandardCharsets.US_ASCII))
                .putInt(4 + 8 + paddedLen)
                .put("WEBP".getBytes(StandardCharsets.US_ASCII));
        buf.put("EXIF".getBytes(StandardCharsets.US_ASCII))
                .putInt(tiffBytes.length)
                .put(tiffBytes);
        return buf.array();
    }

    private static byte[] createOrfWithUnsignedHighBitJfifThumbnail(int makerNoteOffset) {
        byte[] orf = new byte[256];
        ByteBuffer buf = ByteBuffer.wrap(orf).order(ByteOrder.LITTLE_ENDIAN);
        buf.put((byte) 'I').put((byte) 'I').putShort((short) 0x4F52).putInt(8);

        buf.position(8);
        buf.putShort((short) 2);
        writeIfdEntry(buf, TAG_MAKE_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'A');
        writeIfdEntry(buf, TAG_EXIF_IFD_POINTER_NUMBER, IFD_FORMAT_ULONG, /* count= */ 1, 40);
        buf.putInt(72);

        buf.position(40);
        buf.putShort((short) 1);
        writeIfdEntry(
                buf, TAG_MAKER_NOTE_NUMBER, IFD_FORMAT_UNDEFINED, /* count= */ 16, makerNoteOffset);
        buf.putInt(0);

        buf.position(72);
        buf.putShort((short) 3);
        writeIfdEntry(
                buf, TAG_COMPRESSION_NUMBER, IFD_FORMAT_USHORT, /* count= */ 1, COMPRESSION_JPEG);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                0xFFFF_FFF0);
        writeIfdEntry(
                buf,
                TAG_JPEG_INTERCHANGE_FORMAT_LENGTH_NUMBER,
                IFD_FORMAT_ULONG,
                /* count= */ 1,
                /* valueOrOffset= */ 16);
        buf.putInt(0);
        return orf;
    }

    private static void writeTiffHeaderAndMakeIfd0(ByteBuffer buf, int nextIfdOffset) {
        buf.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(8);
        buf.position(8);
        buf.putShort((short) 1);
        writeIfdEntry(buf, TAG_MAKE_NUMBER, IFD_FORMAT_STRING, /* count= */ 2, 'A');
        buf.putInt(nextIfdOffset);
    }

    private static void writeIfdEntry(
            ByteBuffer buf, int tag, int format, int count, int valueOrOffset) {
        buf.putShort((short) tag).putShort((short) format).putInt(count).putInt(valueOrOffset);
    }
}
