/*
 * Copyright 2018 The Android Open Source Project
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

import static androidx.exifinterface.media.ExifInterfaceTestUtil.IFD_FORMAT_STRING;
import static androidx.exifinterface.media.ExifInterfaceTestUtil.countOccurrences;
import static androidx.exifinterface.media.ExifInterfaceTestUtil.createJpegWithSingleExifTag;
import static androidx.test.core.app.ApplicationProvider.getApplicationContext;

import static com.google.common.base.Preconditions.checkState;
import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.fail;

import android.Manifest;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.location.Location;
import android.os.Build;
import android.os.StrictMode;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.util.Log;

import androidx.exifinterface.test.R;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;
import androidx.test.rule.GrantPermissionRule;

import com.google.common.base.Charsets;
import com.google.common.io.ByteStreams;
import com.google.common.io.Files;
import com.google.common.primitives.Bytes;
import com.google.common.primitives.Ints;
import com.google.common.truth.Expect;

import org.jspecify.annotations.Nullable;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Test {@link ExifInterface}.
 */
// TODO: Add NEF test file from CTS after reducing file size in order to test uncompressed thumbnail
// image.
@RunWith(AndroidJUnit4.class)
@SuppressWarnings("deprecation")
public class ExifInterfaceTest {
    private static final String TAG = ExifInterface.class.getSimpleName();
    private static final boolean VERBOSE = false;  // lots of logging
    private static final boolean ENABLE_STRICT_MODE_FOR_UNBUFFERED_IO = true;

    /** Test XMP value that is different to all the XMP values embedded in the test images. */
    private static final String TEST_XMP =
            "<?xpacket begin='' id='W5M0MpCehiHzreSzNTczkc9d'?>"
                    + "<x:xmpmeta xmlns:x='adobe:ns:meta/' x:xmptk='Image::ExifTool 10.73'>"
                    + "<rdf:RDF xmlns:rdf='http://www.w3.org/1999/02/22-rdf-syntax-ns#'>"
                    + "<rdf:Description rdf:about='' xmlns:photoshop='http://ns.adobe.com/photoshop/1.0/'>"
                    + "<photoshop:DateCreated>2024-03-15T17:44:18</photoshop:DateCreated>"
                    + "</rdf:Description>"
                    + "</rdf:RDF>"
                    + "</x:xmpmeta>"
                    + "<?xpacket end='w'?>";

    /** A byte pattern that should appear exactly once per XMP 'segment' in an image file. */
    private static final byte[] XMP_XPACKET_BEGIN_BYTES =
            "<?xpacket begin=".getBytes(Charsets.UTF_8);

    /** The iTXt chunk type, XMP keyword and 5 null bytes that start every XMP iTXt chunk. */
    public static final byte[] PNG_ITXT_XMP_CHUNK_PREFIX =
            Bytes.concat("iTXt".getBytes(Charsets.US_ASCII), ExifInterface.PNG_ITXT_XMP_KEYWORD);

    @Rule
    public GrantPermissionRule mRuntimePermissionRule =
            GrantPermissionRule.grant(Manifest.permission.WRITE_EXTERNAL_STORAGE);

    private static final String WEBP_WITHOUT_EXIF_WITH_ANIM_DATA =
            "webp_with_anim_without_exif.webp";

    private static final double DELTA = 1e-8;
    // We translate double to rational in a 1/10000 precision.
    private static final double RATIONAL_DELTA = 0.0001;

    private static final String[] EXIF_TAGS = {
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_DATETIME_ORIGINAL,
            ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_FLASH,
            ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_IMAGE_LENGTH,
            ExifInterface.TAG_IMAGE_WIDTH,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.TAG_WHITE_BALANCE
    };

    @Rule
    public final TemporaryFolder tempFolder = new TemporaryFolder();

    @Rule public final Expect expect = Expect.create();

    @Before
    public void setUp() {
        if (ENABLE_STRICT_MODE_FOR_UNBUFFERED_IO && Build.VERSION.SDK_INT >= 26) {
            StrictMode.setThreadPolicy(new StrictMode.ThreadPolicy.Builder()
                    .detectUnbufferedIo()
                    .penaltyDeath()
                    .build());
        }
    }

    @Test
    @LargeTest
    public void testJpegWithExifIntelByteOrder() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_II);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_II);
    }

    @Test
    @LargeTest
    public void testJpegWithExifMotorolaByteOrder() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_mm, "jpeg_with_exif_byte_order_mm.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_MM);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_MM);
    }

    @Test
    @LargeTest
    public void testJpegWithExifAndXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_with_xmp, "jpeg_with_exif_with_xmp.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP);
    }

    /**
     * {@link R.raw#jpeg_with_app1_after_dqt} is the same as {@link
     * R.raw#jpeg_with_exif_byte_order_ii} but with the APP1 Exif segment moved after the DQT
     * segment.
     */
    @Test
    @LargeTest
    public void testJpegWithApp1AfterDqt() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_app1_after_dqt, "jpeg_with_app1_after_dqt.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_APP1_AFTER_DQT);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_APP1_AFTER_DQT);
    }

    // https://issuetracker.google.com/309843390
    @Test
    @LargeTest
    public void testJpegWithExifAndXmp_doesntDuplicateXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_with_xmp, "jpeg_with_exif_with_xmp.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);

        exifInterface.saveAttributes();

        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
    }

    /**
     * {@link R.raw#jpeg_with_xmp_in_exif_first_then_separate_app1} contains an Exif APP1 segment
     * with the same XMP as {@link R.raw#jpeg_with_exif_with_xmp}, a separate XMP APP1 segment
     * containing {@link #TEST_XMP}.
     *
     * <p>This test asserts that the Exif XMP is returned, but that the separate XMP APP1 segment is
     * preserved when saving.
     */
    @Test
    @LargeTest
    public void testJpegWithXmpInTwoSegments_exifFirst_exifXmpReturned_separateXmpPreserved()
            throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_xmp_in_exif_first_then_separate_app1,
                        "jpeg_with_xmp_in_exif_first_then_separate_app1.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        String xmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);

        String expectedXmp =
                ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.getXmp(
                        getApplicationContext().getResources());
        assertThat(xmp).isEqualTo(expectedXmp);

        exifInterface.saveAttributes();

        xmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(xmp).isEqualTo(expectedXmp);
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, TEST_XMP.getBytes(Charsets.UTF_8))).isEqualTo(1);
    }

    /**
     * Same as {@link
     * #testJpegWithXmpInTwoSegments_exifFirst_exifXmpReturned_separateXmpPreserved()} but with the
     * standalone XMP APP1 segment before the Exif one.
     */
    @Test
    @LargeTest
    public void
            testJpegWithXmpInTwoSegmentsWithSeparateApp1First_exifXmpReturnedSeparateXmpPreserved()
                    throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_xmp_in_separate_app1_first_then_exif,
                        "jpeg_with_xmp_in_separate_app1_first_then_exif.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        String xmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);

        String expectedXmp =
                ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.getXmp(
                        getApplicationContext().getResources());
        assertThat(xmp).isEqualTo(expectedXmp);

        exifInterface.saveAttributes();

        xmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(xmp).isEqualTo(expectedXmp);
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, TEST_XMP.getBytes(Charsets.UTF_8))).isEqualTo(1);
    }

    @Test
    @LargeTest
    public void testJpegWithXmpInTwoSegments_setNullRemovesBoth() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_xmp_in_exif_first_then_separate_app1,
                        "jpeg_with_xmp_in_exif_first_then_separate_app1.jpg");
        byte[] imageBytes = Files.toByteArray(imageFile);
        checkState(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES) == 2);
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

        assertThat(exifInterface.hasAttribute(ExifInterface.TAG_XMP)).isFalse();
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP)).isNull();

        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(0);
        byte[] xmpApp1SegmentMarker = "http://ns.adobe.com/xap/1.0/\0".getBytes(Charsets.US_ASCII);
        assertThat(countOccurrences(imageBytes, xmpApp1SegmentMarker)).isEqualTo(0);
        assertThat(new ExifInterface(imageFile).hasAttribute(ExifInterface.TAG_XMP)).isFalse();

        // Re-adding XMP after clearing writes to a standalone APP1 segment.
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, xmpApp1SegmentMarker)).isEqualTo(1);
        assertThat(
                        new String(
                                new ExifInterface(imageFile)
                                        .getAttributeBytes(ExifInterface.TAG_XMP),
                                Charsets.UTF_8))
                .isEqualTo(TEST_XMP);
    }

    @Test
    @LargeTest
    public void testJpeg_noXmp_addXmp_writtenInSeparateSegment() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        checkState(!exifInterface.hasAttribute(ExifInterface.TAG_XMP));
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        byte[] imageBytes = Files.toByteArray(imageFile);
        byte[] xmpApp1SegmentMarker = "http://ns.adobe.com/xap/1.0/\0".getBytes(Charsets.US_ASCII);
        assertThat(countOccurrences(imageBytes, xmpApp1SegmentMarker)).isEqualTo(1);
    }

    // https://issuetracker.google.com/264729367
    @Test
    @LargeTest
    public void testJpegWithInvalidOffset() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_invalid_offset, "jpeg_with_exif_invalid_offset.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_INVALID_OFFSET);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_EXIF_INVALID_OFFSET);
    }

    // https://issuetracker.google.com/263747161
    @Test
    @LargeTest
    public void testJpegWithFullApp1Segment() throws Throwable {
        File srcFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_full_app1_segment,
                        "jpeg_with_exif_full_app1_segment.jpg");
        File imageFile = clone(srcFile);
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        // Add a really long string that makes the Exif data too large for the JPEG APP1 segment.
        char[] longStringChars = new char[500];
        Arrays.fill(longStringChars, 'a');
        String longString = new String(longStringChars);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, longString);

        IOException expected = assertThrows(IOException.class,
                exifInterface::saveAttributes);
        assertThat(expected)
                .hasCauseThat()
                .hasMessageThat()
                .contains("exceeds the max size of a JPEG APP1 segment");
        expectBitmapsEquivalent(srcFile, imageFile);
    }

    @Test
    @SmallTest
    public void testCorruptJpeg_saveAttributesThrowsAndPreservesFile() throws Throwable {
        // Valid JPEG SOI + 0xFF marker prefix, then truncated before marker length:
        // saveJpegAttributes buffers a new Exif APP1 segment before throwing EOFException.
        byte[] corruptJpegBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00};
        File imageFile = tempFolder.newFile("corrupt_jpeg.jpg");
        Files.write(corruptJpegBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        IOException thrown = assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(thrown).hasCauseThat().isInstanceOf(EOFException.class);
        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptJpegBytes);
    }

    @Test
    @SmallTest
    public void testCorruptJpegViaFileDescriptor_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        byte[] corruptJpegBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00};
        File imageFile = tempFolder.newFile("corrupt_jpeg_fd.jpg");
        Files.write(corruptJpegBytes, imageFile);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDWR, OsConstants.S_IRWXU);
        IOException thrown;
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

            thrown = assertThrows(IOException.class, exifInterface::saveAttributes);
        } finally {
            closeQuietly(fd);
        }

        assertThat(thrown).hasCauseThat().isInstanceOf(EOFException.class);
        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptJpegBytes);
    }

    @Test
    @SmallTest
    public void testSaveAttributes_readOnlyFileDescriptorSmallImage_throwsIoException()
            throws Throwable {
        // webp_without_exif.webp is < 8 KB, so saveWebpAttributes's output fits in
        // BufferedOutputStream's buffer and the write error occurs on flush.
        File imageFile = copyFromResourceToFile(R.raw.webp_without_exif, "readonly_small.webp");
        byte[] originalBytes = Files.toByteArray(imageFile);
        checkState(originalBytes.length < 8192);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDONLY, OsConstants.S_IRWXU);
        IOException thrown;
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

            thrown = assertThrows(IOException.class, exifInterface::saveAttributes);
        } finally {
            closeQuietly(fd);
        }

        // Verify the primary save failure came from flushing the write (IOException) rather than
        // Os.ftruncate (ErrnoException), and the restore failure is attached as suppressed.
        assertThat(thrown).hasCauseThat().isInstanceOf(IOException.class);
        assertThat(thrown.getSuppressed()).hasLength(1);
        assertThat(thrown.getSuppressed()[0]).isInstanceOf(IOException.class);
        assertThat(Files.toByteArray(imageFile)).isEqualTo(originalBytes);
    }

    @Test
    @SmallTest
    public void testCorruptJpegViaReadOnlyFileDescriptor_saveAttributesPreservesCauseAndSuppressed()
            throws Throwable {
        byte[] corruptJpegBytes = new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00};
        File imageFile = tempFolder.newFile("corrupt_jpeg_readonly_fd.jpg");
        Files.write(corruptJpegBytes, imageFile);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDONLY, OsConstants.S_IRWXU);
        IOException thrown;
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

            thrown = assertThrows(IOException.class, exifInterface::saveAttributes);
        } finally {
            closeQuietly(fd);
        }

        assertThat(thrown).hasCauseThat().isInstanceOf(EOFException.class);
        assertThat(thrown.getSuppressed()).hasLength(1);
        assertThat(thrown.getSuppressed()[0]).isInstanceOf(IOException.class);
        assertThat(thrown.getSuppressed()[0]).isNotInstanceOf(EOFException.class);
        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptJpegBytes);
    }

    @Test
    @SmallTest
    public void testSaveAttributesViaFileDescriptor_shrinkingFileTruncatesTrailingBytes()
            throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.webp_with_exif_and_xmp, "shrink_fd.webp");
        byte[] originalBytes = Files.toByteArray(imageFile);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDWR, OsConstants.S_IRWXU);
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

            exifInterface.saveAttributes();
        } finally {
            closeQuietly(fd);
        }

        byte[] savedBytes = Files.toByteArray(imageFile);
        int riffFileSize = ByteBuffer.wrap(savedBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4) + 8;
        assertThat(savedBytes.length).isEqualTo(riffFileSize);
        assertThat(savedBytes.length).isLessThan(originalBytes.length);
        assertThat(countOccurrences(savedBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(0);
        ExifInterface reloaded = new ExifInterface(imageFile);
        assertThat(reloaded.getAttribute(ExifInterface.TAG_XMP)).isNull();
        assertThat(reloaded.getAttribute(ExifInterface.TAG_MAKE))
                .isEqualTo(ExpectedAttributes.WEBP_WITH_EXIF_AND_XMP.make);
    }

    @Test
    @LargeTest
    public void testJpegWithFill1Byte() throws Throwable {
        // One fill bytes added before each marker
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_fill_1byte, "jpeg_with_fill_1byte.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_FILL_1BYTE);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_FILL_1BYTE);
    }

    @Test
    @LargeTest
    public void testJpegWithFill2Bytes() throws Throwable {
        // Two fill bytes added before each marker
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_fill_2bytes, "jpeg_with_fill_2bytes.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.JPEG_WITH_FILL_2BYTES);
        testWritingExif(imageFile, ExpectedAttributes.JPEG_WITH_FILL_2BYTES);
    }

    @Test
    @LargeTest
    public void testDngWithExifAndXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(R.raw.dng_with_exif_with_xmp, "dng_with_exif_with_xmp.dng");
        readFromFilesWithExif(imageFile, ExpectedAttributes.DNG_WITH_EXIF_WITH_XMP);
    }

    @Test
    @SmallTest
    public void testDngWithXmp_setNullClearsAttribute() throws Throwable {
        File imageFile =
                copyFromResourceToFile(R.raw.dng_with_exif_with_xmp, "dng_with_exif_with_xmp.dng");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        checkState(exifInterface.hasAttribute(ExifInterface.TAG_XMP));

        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

        assertThat(exifInterface.hasAttribute(ExifInterface.TAG_XMP)).isFalse();
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP)).isNull();
    }

    @Test
    @LargeTest
    public void testPngWithExifAndXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.png_with_exif_and_xmp_byte_order_ii,
                        "png_with_exif_and_xmp_byte_order_ii.png");
        readFromFilesWithExif(imageFile, ExpectedAttributes.PNG_WITH_EXIF_AND_XMP_BYTE_ORDER_II);
        testWritingExif(imageFile, ExpectedAttributes.PNG_WITH_EXIF_AND_XMP_BYTE_ORDER_II);
    }

    /**
     * Old versions of {@link ExifInterface} used to only read and write XMP from inside the eXIf
     * PNG chunk (stored under IFD tag 700), instead of the iTXt chunk.
     *
     * <p>The <a
     * href="https://github.com/adobe/XMP-Toolkit-SDK/blob/main/docs/XMPSpecificationPart3.pdf">XMP
     * spec (section 1.1.5)</a> describes the only valid location for XMP data as the iTXt chunk.
     *
     * <p>This test ensures that if a file contains only XMP in eXIf, it will still be read and
     * written from there (for compatibility with previous versions of the library).
     */
    @Test
    @LargeTest
    public void testPngWithXmpInsideExif() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.png_with_xmp_inside_exif, "png_with_xmp_inside_exif.png");

        // Check the file has the properties we expect before we run the test (XMP but no iTXt
        // chunk).
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(Bytes.indexOf(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX)).isEqualTo(-1);

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        String actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        String expectedXmp =
                ExpectedAttributes.PNG_WITH_EXIF_AND_XMP_BYTE_ORDER_II.getXmp(
                        getApplicationContext().getResources());
        assertThat(actualXmp).isEqualTo(expectedXmp);

        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX)).isEqualTo(0);
    }

    /**
     * Old versions of {@link ExifInterface} used to only read and write XMP from inside the eXIf
     * PNG chunk (stored under IFD tag 700), instead of the iTXt chunk.
     *
     * <p>The <a
     * href="https://github.com/adobe/XMP-Toolkit-SDK/blob/main/docs/XMPSpecificationPart3.pdf">XMP
     * spec (section 1.1.5)</a> describes the only valid location for XMP data as the iTXt chunk.
     *
     * <p>This test ensures that if a file contains XMP in both eXIf and in iTXt, only the XMP in
     * iTXt is exposed (and modified) via {@link ExifInterface#TAG_XMP}, but saving the file
     * persists both.
     *
     * <p>{@code png_with_xmp_in_both_exif_and_itxt.png} contains the iTXt chunk from {@code
     * png_with_exif_byte_order_ii.png}, with XMP in its eXIf chunk similar to {@link #TEST_XMP} but
     * with {@code photoshop:DateCreated} set to {@code 2024-11-11T17:44:18}.
     */
    @Test
    @LargeTest
    public void testPngWithXmpInBothExifAndItxt_itxtPreferred_bothPersisted() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.png_with_xmp_in_both_exif_and_itxt,
                        "png_with_xmp_in_both_exif_and_itxt.png");
        // Check the file has the properties we expect before we run the test.
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(2);
        assertThat(Bytes.indexOf(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX)).isNotEqualTo(-1);

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        String actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        String expectedXmp =
                ExpectedAttributes.PNG_WITH_EXIF_AND_XMP_BYTE_ORDER_II.getXmp(
                        getApplicationContext().getResources());
        assertThat(actualXmp).isEqualTo(expectedXmp);

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        // Re-open the file so it gets re-parsed
        exifInterface = new ExifInterface(imageFile);

        actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(actualXmp).isEqualTo(TEST_XMP);
        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(2);
        int itxtIndex = Bytes.indexOf(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX);
        assertThat(itxtIndex).isNotEqualTo(-1);
        assertThat(exifInterface.getAttributeRange(ExifInterface.TAG_XMP)[0])
                .isEqualTo(itxtIndex + PNG_ITXT_XMP_CHUNK_PREFIX.length);
    }

    @Test
    @LargeTest
    public void testPngWithXmpInBothExifAndItxt_setNullRemovesBoth() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.png_with_xmp_in_both_exif_and_itxt,
                        "png_with_xmp_in_both_exif_and_itxt.png");
        byte[] imageBytes = Files.toByteArray(imageFile);
        checkState(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES) == 2);
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

        assertThat(exifInterface.hasAttribute(ExifInterface.TAG_XMP)).isFalse();
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP)).isNull();

        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(0);
        assertThat(countOccurrences(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX)).isEqualTo(0);
        assertThat(new ExifInterface(imageFile).hasAttribute(ExifInterface.TAG_XMP)).isFalse();

        // Re-adding XMP after clearing writes to a standalone iTXt chunk.
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, PNG_ITXT_XMP_CHUNK_PREFIX)).isEqualTo(1);
        assertThat(
                        new String(
                                new ExifInterface(imageFile)
                                        .getAttributeBytes(ExifInterface.TAG_XMP),
                                Charsets.UTF_8))
                .isEqualTo(TEST_XMP);
    }

    @Test
    @SmallTest
    public void testPngWithItxtXmp_failedSavePreservesSeparateXmpMarkerFlag() throws Throwable {
        File imageFile = tempFolder.newFile("small_png_with_xmp.png");
        try (FileOutputStream out = new FileOutputStream(imageFile)) {
            Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                    .compress(Bitmap.CompressFormat.PNG, /* quality= */ 100, out);
        }
        ExifInterface setupExif = new ExifInterface(imageFile);
        setupExif.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        setupExif.saveAttributes();
        checkState(imageFile.length() < 8192);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDONLY, OsConstants.S_IRWXU);
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            checkState(exifInterface.mFileOnDiskContainsSeparateXmpMarker);
            exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

            assertThrows(IOException.class, exifInterface::saveAttributes);

            assertThat(exifInterface.mFileOnDiskContainsSeparateXmpMarker).isTrue();
        } finally {
            closeQuietly(fd);
        }
    }

    @Test
    @LargeTest
    public void testPngWithExif_doesntDuplicateXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.png_with_exif_and_xmp_byte_order_ii,
                        "png_with_exif_and_xmp_byte_order_ii.png");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
    }

    @Test
    @LargeTest
    public void testPngWithoutExif() throws Throwable {
        File imageFile =
                copyFromResourceToFile(R.raw.png_without_exif, "png_without_exif.png");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    @Test
    @LargeTest
    public void testStandaloneData_jpegIntelByteOrder() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        readFromStandaloneDataWithExif(
                imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_II_STANDALONE);
    }

    @Test
    @LargeTest
    public void testStandaloneData_jpegMotorolaByteOrder() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_mm, "jpeg_with_exif_byte_order_mm.jpg");
        readFromStandaloneDataWithExif(
                imageFile, ExpectedAttributes.JPEG_WITH_EXIF_BYTE_ORDER_MM_STANDALONE);
    }

    @Test
    @LargeTest
    public void testWebpWithExif() throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.webp_with_exif, "webp_with_exif.jpg");
        readFromFilesWithExif(imageFile, ExpectedAttributes.WEBP_WITH_EXIF);
        testWritingExif(imageFile, ExpectedAttributes.WEBP_WITH_EXIF);
    }

    @Test
    @LargeTest
    public void testWebpWithExifAndXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(R.raw.webp_with_exif_and_xmp, "webp_with_exif_and_xmp.webp");
        readFromFilesWithExif(imageFile, ExpectedAttributes.WEBP_WITH_EXIF_AND_XMP);
        testWritingExif(imageFile, ExpectedAttributes.WEBP_WITH_EXIF_AND_XMP);
    }

    /**
     * Old versions of {@link ExifInterface} used to only read and write XMP from inside the {@code
     * 'EXIF'} WebP chunk (stored under IFD tag 700), instead of the standalone {@code 'XMP '}
     * chunk.
     *
     * <p>The <a href="https://developers.google.com/speed/webp/docs/riff_container">WebP Container
     * Specification</a> describes the standalone {@code 'XMP '} chunk as the location for XMP
     * metadata.
     *
     * <p>This test ensures that if a file contains only XMP in Exif, it will still be read and
     * written from there (for compatibility with previous versions of the library).
     */
    @Test
    @LargeTest
    public void testWebpWithXmpInsideExif() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_with_xmp_inside_exif, "webp_with_xmp_inside_exif.webp");

        // Check the file has the properties we expect before we run the test (XMP but no 'XMP '
        // chunk).
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(Bytes.indexOf(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(-1);
        assertThat(hasVp8xXmpFlag(imageBytes)).isFalse();

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        String actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        String expectedXmp =
                ExpectedAttributes.WEBP_WITH_EXIF_AND_XMP.getXmp(
                        getApplicationContext().getResources());
        assertThat(actualXmp).isEqualTo(expectedXmp);

        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(0);
        assertThat(hasVp8xXmpFlag(imageBytes)).isFalse();

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        // Re-open the file so it gets re-parsed.
        exifInterface = new ExifInterface(imageFile);

        actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(actualXmp).isEqualTo(TEST_XMP);
        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(0);
        assertThat(hasVp8xXmpFlag(imageBytes)).isFalse();
    }

    /**
     * Old versions of {@link ExifInterface} used to only read and write XMP from inside the {@code
     * 'EXIF'} WebP chunk (stored under IFD tag 700), instead of the standalone {@code 'XMP '}
     * chunk.
     *
     * <p>The <a href="https://developers.google.com/speed/webp/docs/riff_container">WebP Container
     * Specification</a> describes the standalone {@code 'XMP '} chunk as the location for XMP
     * metadata.
     *
     * <p>This test ensures that if a file contains XMP in both Exif and in {@code 'XMP '}, only the
     * XMP in {@code 'XMP '} is exposed (and modified) via {@link ExifInterface#TAG_XMP}, but saving
     * the file persists both.
     *
     * <p>{@code webp_with_xmp_in_both_exif_and_xmp_chunk.webp} contains the {@code 'XMP '} chunk
     * from {@code webp_with_exif_and_xmp.webp}, with XMP in its {@code 'EXIF'} chunk similar to
     * {@link #TEST_XMP} but with {@code photoshop:DateCreated} set to {@code 2024-11-11T17:44:18}.
     */
    @Test
    @LargeTest
    public void testWebpWithXmpInBothExifAndXmpChunk_xmpChunkPreferred_bothPersisted()
            throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_with_xmp_in_both_exif_and_xmp_chunk,
                        "webp_with_xmp_in_both_exif_and_xmp_chunk.webp");
        // Check the file has the properties we expect before we run the test.
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(2);
        assertThat(Bytes.indexOf(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isNotEqualTo(-1);

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        String actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        String expectedXmp =
                ExpectedAttributes.WEBP_WITH_EXIF_AND_XMP.getXmp(
                        getApplicationContext().getResources());
        assertThat(actualXmp).isEqualTo(expectedXmp);

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        // Re-open the file so it gets re-parsed
        exifInterface = new ExifInterface(imageFile);

        actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(actualXmp).isEqualTo(TEST_XMP);
        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(2);
        assertThat(countOccurrences(imageBytes, TEST_XMP.getBytes(Charsets.UTF_8))).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, "2024-11-11T17:44:18".getBytes(Charsets.UTF_8)))
                .isEqualTo(1);
        int xmpChunkIndex = Bytes.indexOf(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP);
        assertThat(xmpChunkIndex).isNotEqualTo(-1);
        assertThat(exifInterface.getAttributeRange(ExifInterface.TAG_XMP)[0])
                .isEqualTo(
                        xmpChunkIndex
                                + ExifInterface.WEBP_CHUNK_TYPE_XMP.length
                                + 4 /* chunk size */);
        assertThat(hasVp8xXmpFlag(imageBytes)).isTrue();
    }

    @Test
    @LargeTest
    public void testWebpWithXmpInBothExifAndXmpChunk_setNullRemovesBoth() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_with_xmp_in_both_exif_and_xmp_chunk,
                        "webp_with_xmp_in_both_exif_and_xmp_chunk.webp");
        byte[] imageBytes = Files.toByteArray(imageFile);
        checkState(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES) == 2);
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

        assertThat(exifInterface.hasAttribute(ExifInterface.TAG_XMP)).isFalse();
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP)).isNull();

        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(0);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(0);
        assertThat(hasVp8xXmpFlag(imageBytes)).isFalse();
        assertThat(new ExifInterface(imageFile).hasAttribute(ExifInterface.TAG_XMP)).isFalse();

        // Re-adding XMP after clearing writes to a standalone 'XMP ' chunk.
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(1);
        assertThat(hasVp8xXmpFlag(imageBytes)).isTrue();
        assertThat(
                        new String(
                                new ExifInterface(imageFile)
                                        .getAttributeBytes(ExifInterface.TAG_XMP),
                                Charsets.UTF_8))
                .isEqualTo(TEST_XMP);
    }

    // https://issuetracker.google.com/580289629
    @Test
    @LargeTest
    public void testWebpWithExifAndXmp_doesntDuplicateXmp() throws Throwable {
        File imageFile =
                copyFromResourceToFile(R.raw.webp_with_exif_and_xmp, "webp_with_exif_and_xmp.webp");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(1);
        assertThat(hasVp8xXmpFlag(imageBytes)).isTrue();

        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);
        exifInterface.saveAttributes();

        imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(0);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(0);
        assertThat(hasVp8xXmpFlag(imageBytes)).isFalse();
    }

    @Test
    @LargeTest
    public void testWebp_noXmp_addXmp_writtenInSeparateChunk() throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.webp_without_exif, "webp_without_exif.webp");
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        checkState(!exifInterface.hasAttribute(ExifInterface.TAG_XMP));

        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        exifInterface = new ExifInterface(imageFile);
        String actualXmp =
                new String(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP), Charsets.UTF_8);
        assertThat(actualXmp).isEqualTo(TEST_XMP);
        byte[] imageBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(imageBytes, XMP_XPACKET_BEGIN_BYTES)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP)).isEqualTo(1);
        int xmpChunkIndex = Bytes.indexOf(imageBytes, ExifInterface.WEBP_CHUNK_TYPE_XMP);
        assertThat(exifInterface.getAttributeRange(ExifInterface.TAG_XMP)[0])
                .isEqualTo(
                        xmpChunkIndex
                                + ExifInterface.WEBP_CHUNK_TYPE_XMP.length
                                + 4 /* chunk size */);
        assertThat(hasVp8xXmpFlag(imageBytes)).isTrue();
    }

    // https://issuetracker.google.com/281638358
    @Test
    @LargeTest
    public void testWebpWithExifApp1() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.invalid_webp_with_jpeg_app1_marker,
                        "invalid_webp_with_jpeg_app1_marker.webp");
        ExifInterface exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttributeRange(ExifInterface.TAG_ORIENTATION))
                .isEqualTo(new long[] {12444, 2});
        assertThat(Arrays.copyOfRange(Files.toByteArray(imageFile), 12444, 12446))
                .isEqualTo(exifInterface.getAttributeBytes(ExifInterface.TAG_ORIENTATION));
        readFromFilesWithExif(imageFile, ExpectedAttributes.INVALID_WEBP_WITH_JPEG_APP1_MARKER);
        testWritingExif(imageFile, ExpectedAttributes.INVALID_WEBP_WITH_JPEG_APP1_MARKER);
    }

    @Test
    @SmallTest
    public void testWebpWithInvalidRiffSize_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        // Corrupt RIFF header size (-1 / 0xFFFFFFFF): loadAttributes swallows the parse error,
        // and saveAttributes() must reject the corrupt RIFF size and preserve the file.
        byte[] corruptRiffBytes =
                Files.toByteArray(copyFromResourceToFile(R.raw.webp_with_exif, "webp_source.webp"));
        ByteBuffer.wrap(corruptRiffBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, -1);
        File imageFile = tempFolder.newFile("corrupt_riff_size.webp");
        Files.write(corruptRiffBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptRiffBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithInvalidTrailingChunkSize_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        // Corrupt trailing chunk size (-1) after Exif: getWebpAttributes parses Exif before hitting
        // the corrupt 'JUNK' chunk (whose IOException is swallowed by loadAttributes), and
        // saveAttributes() must reject the corrupt chunk and preserve the file.
        byte[] validWebpBytes =
                Files.toByteArray(copyFromResourceToFile(R.raw.webp_with_exif, "webp_source.webp"));
        int validRiffSize =
                ByteBuffer.wrap(validWebpBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
        byte[] corruptTrailingBytes =
                ByteBuffer.allocate(validWebpBytes.length + 8)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(validWebpBytes)
                        .put(new byte[] {'J', 'U', 'N', 'K'})
                        .putInt(-1)
                        .putInt(4, validRiffSize + 8)
                        .array();
        File imageFile = tempFolder.newFile("corrupt_trailing_chunk.webp");
        Files.write(corruptTrailingBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptTrailingBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithUnexpectedFirstChunkType_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        byte[] unexpectedFirstChunkBytes =
                ByteBuffer.allocate(20)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'R', 'I', 'F', 'F'})
                        .putInt(12)
                        .put(new byte[] {'W', 'E', 'B', 'P', 'J', 'U', 'N', 'K'})
                        .putInt(0)
                        .array();
        File imageFile = tempFolder.newFile("unexpected_first_chunk.webp");
        Files.write(unexpectedFirstChunkBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(unexpectedFirstChunkBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithInvalidVp8xChunkSize_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        byte[] invalidVp8xBytes =
                ByteBuffer.allocate(30)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'R', 'I', 'F', 'F'})
                        .putInt(0x70000000)
                        .put(new byte[] {'W', 'E', 'B', 'P', 'V', 'P', '8', 'X'})
                        .putInt(0x6FFFFFF0)
                        .array();
        File imageFile = tempFolder.newFile("invalid_vp8x_size.webp");
        Files.write(invalidVp8xBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(invalidVp8xBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithInvalidRiffSizeViaFileDescriptor_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        byte[] corruptRiffBytes =
                Files.toByteArray(copyFromResourceToFile(R.raw.webp_with_exif, "webp_source.webp"));
        ByteBuffer.wrap(corruptRiffBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, -1);
        File imageFile = tempFolder.newFile("corrupt_riff_size_fd.webp");
        Files.write(corruptRiffBytes, imageFile);
        FileDescriptor fd =
                Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDWR, OsConstants.S_IRWXU);
        try {
            ExifInterface exifInterface = new ExifInterface(fd);
            exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

            assertThrows(IOException.class, exifInterface::saveAttributes);
        } finally {
            closeQuietly(fd);
        }

        assertThat(Files.toByteArray(imageFile)).isEqualTo(corruptRiffBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithAnimatedVp8xWithoutAnmf_saveAttributesThrowsAndPreservesFile()
            throws Throwable {
        // Animated VP8X chunk (animation flag bit 1 set) followed by ANIM and no ANMF chunks.
        byte[] animatedWithoutAnmfBytes =
                ByteBuffer.allocate(44)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'R', 'I', 'F', 'F'})
                        .putInt(36)
                        .put(new byte[] {'W', 'E', 'B', 'P', 'V', 'P', '8', 'X'})
                        .putInt(10)
                        .put((byte) (1 << 1)) // Animation flag
                        .put(new byte[9])
                        .put(new byte[] {'A', 'N', 'I', 'M'})
                        .putInt(6)
                        .put(new byte[6])
                        .array();
        File imageFile = tempFolder.newFile("animated_without_anmf.webp");
        Files.write(animatedWithoutAnmfBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(animatedWithoutAnmfBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithAnimatedExifBetweenAnimAndAnmf_saveAttributesMovesAndUpdatesExif()
            throws Throwable {
        byte[] animBytes =
                Files.toByteArray(
                        copyFromResourceToFile(
                                R.raw.webp_with_anim_without_exif, "anim_source.webp"));
        byte[] exifSourceBytes =
                Files.toByteArray(copyFromResourceToFile(R.raw.webp_with_exif, "exif_source.webp"));
        byte[] exifFourCc = "EXIF".getBytes(Charsets.US_ASCII);
        byte[] anmfFourCc = "ANMF".getBytes(Charsets.US_ASCII);
        int firstAnmfStart = Bytes.indexOf(animBytes, anmfFourCc);
        int exifChunkStart = Bytes.indexOf(exifSourceBytes, exifFourCc);
        byte[] exifChunk =
                Arrays.copyOfRange(exifSourceBytes, exifChunkStart, exifSourceBytes.length);
        int animRiffSize = ByteBuffer.wrap(animBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
        byte[] exifBeforeAnmfBytes =
                ByteBuffer.allocate(animBytes.length + exifChunk.length)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(animBytes, 0, firstAnmfStart)
                        .put(exifChunk)
                        .put(animBytes, firstAnmfStart, animBytes.length - firstAnmfStart)
                        .putInt(4, animRiffSize + exifChunk.length)
                        .array();
        // Set the VP8X Exif flag (bit 3) at offset 20.
        exifBeforeAnmfBytes[20] = (byte) (exifBeforeAnmfBytes[20] | (1 << 3));
        File imageFile = tempFolder.newFile("anim_exif_before_anmf.webp");
        Files.write(exifBeforeAnmfBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");

        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");
        exifInterface.saveAttributes();

        byte[] savedBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(savedBytes, exifFourCc)).isEqualTo(1);
        assertThat(countOccurrences(savedBytes, anmfFourCc))
                .isEqualTo(countOccurrences(animBytes, anmfFourCc));
        int exifIndex = Bytes.indexOf(savedBytes, exifFourCc);
        assertThat(exifIndex).isGreaterThan(Bytes.indexOf(savedBytes, anmfFourCc));
        assertThat(
                        countOccurrences(
                                Arrays.copyOfRange(savedBytes, exifIndex, savedBytes.length),
                                anmfFourCc))
                .isEqualTo(0);
        assertThat(new ExifInterface(imageFile).getAttribute(ExifInterface.TAG_MAKE))
                .isEqualTo("abc");
    }

    @Test
    @SmallTest
    public void testWebpWithAnimatedExifAndXmpBetweenAnmfChunks_saveAttributesMovesMetadata()
            throws Throwable {
        byte[] animBytes =
                Files.toByteArray(
                        copyFromResourceToFile(
                                R.raw.webp_with_anim_without_exif, "anim_source.webp"));
        byte[] metadataSourceBytes =
                Files.toByteArray(
                        copyFromResourceToFile(
                                R.raw.webp_with_exif_and_xmp, "metadata_source.webp"));
        byte[] exifFourCc = "EXIF".getBytes(Charsets.US_ASCII);
        byte[] xmpFourCc = "XMP ".getBytes(Charsets.US_ASCII);
        byte[] anmfFourCc = "ANMF".getBytes(Charsets.US_ASCII);
        ByteBuffer animBuffer = ByteBuffer.wrap(animBytes).order(ByteOrder.LITTLE_ENDIAN);
        int firstAnmfStart = Bytes.indexOf(animBytes, anmfFourCc);
        int firstAnmfSize = animBuffer.getInt(firstAnmfStart + anmfFourCc.length);
        int secondAnmfStart =
                firstAnmfStart + anmfFourCc.length + 4 + firstAnmfSize + (firstAnmfSize % 2);
        int secondAnmfSize = animBuffer.getInt(secondAnmfStart + anmfFourCc.length);
        int thirdAnmfStart =
                secondAnmfStart + anmfFourCc.length + 4 + secondAnmfSize + (secondAnmfSize % 2);
        int exifChunkStart = Bytes.indexOf(metadataSourceBytes, exifFourCc);
        int xmpChunkStart = Bytes.indexOf(metadataSourceBytes, xmpFourCc);
        byte[] exifChunk = Arrays.copyOfRange(metadataSourceBytes, exifChunkStart, xmpChunkStart);
        byte[] xmpChunk =
                Arrays.copyOfRange(metadataSourceBytes, xmpChunkStart, metadataSourceBytes.length);
        int animRiffSize = animBuffer.getInt(4);
        byte[] interleavedBytes =
                ByteBuffer.allocate(animBytes.length + exifChunk.length + xmpChunk.length)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(animBytes, 0, secondAnmfStart)
                        .put(exifChunk)
                        .put(animBytes, secondAnmfStart, thirdAnmfStart - secondAnmfStart)
                        .put(xmpChunk)
                        .put(animBytes, thirdAnmfStart, animBytes.length - thirdAnmfStart)
                        .putInt(4, animRiffSize + exifChunk.length + xmpChunk.length)
                        .array();
        // Set the VP8X Exif (bit 3) and XMP (bit 2) flags at offset 20.
        interleavedBytes[20] = (byte) (interleavedBytes[20] | (1 << 3) | (1 << 2));
        File imageFile = tempFolder.newFile("anim_interleaved_exif_xmp.webp");
        Files.write(interleavedBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");
        assertThat(exifInterface.hasAttribute(ExifInterface.TAG_XMP)).isTrue();

        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        exifInterface.saveAttributes();

        byte[] savedBytes = Files.toByteArray(imageFile);
        assertThat(countOccurrences(savedBytes, exifFourCc)).isEqualTo(1);
        assertThat(countOccurrences(savedBytes, xmpFourCc)).isEqualTo(1);
        assertThat(countOccurrences(savedBytes, anmfFourCc))
                .isEqualTo(countOccurrences(animBytes, anmfFourCc));
        int exifIndex = Bytes.indexOf(savedBytes, exifFourCc);
        int xmpIndex = Bytes.indexOf(savedBytes, xmpFourCc);
        assertThat(exifIndex).isGreaterThan(Bytes.indexOf(savedBytes, anmfFourCc));
        assertThat(xmpIndex).isGreaterThan(exifIndex);
        assertThat(
                        countOccurrences(
                                Arrays.copyOfRange(savedBytes, exifIndex, savedBytes.length),
                                anmfFourCc))
                .isEqualTo(0);
        ExifInterface reloadedExifInterface = new ExifInterface(imageFile);
        assertThat(reloadedExifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("abc");
        assertThat(reloadedExifInterface.getAttributeBytes(ExifInterface.TAG_XMP))
                .isEqualTo(TEST_XMP.getBytes(Charsets.UTF_8));
    }

    @Test
    @SmallTest
    public void testWebpWithNonKeyframeVp8_saveAttributesThrowsAndPreservesFile() throws Throwable {
        assertInvalidVp8HeaderThrowsAndPreservesFile(
                /* frameTagFirstByte= */ (byte) 1, /* width= */ 1, /* height= */ 1);
    }

    @Test
    @SmallTest
    public void testWebpWithZeroVp8Width_saveAttributesThrowsAndPreservesFile() throws Throwable {
        assertInvalidVp8HeaderThrowsAndPreservesFile(
                /* frameTagFirstByte= */ (byte) 0, /* width= */ 0, /* height= */ 1);
    }

    @Test
    @SmallTest
    public void testWebpWithZeroVp8Height_saveAttributesThrowsAndPreservesFile() throws Throwable {
        assertInvalidVp8HeaderThrowsAndPreservesFile(
                /* frameTagFirstByte= */ (byte) 0, /* width= */ 1, /* height= */ 0);
    }

    private void assertInvalidVp8HeaderThrowsAndPreservesFile(
            byte frameTagFirstByte, int width, int height) throws Throwable {
        byte[] invalidVp8Bytes =
                ByteBuffer.allocate(30)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'R', 'I', 'F', 'F'})
                        .putInt(22)
                        .put(new byte[] {'W', 'E', 'B', 'P', 'V', 'P', '8', ' '})
                        .putInt(10)
                        .put(new byte[] {frameTagFirstByte, 0, 0}) // VP8 frame tag
                        .put(new byte[] {(byte) 0x9d, (byte) 0x01, (byte) 0x2a}) // VP8 signature
                        .putInt(width | (height << 16))
                        .array();
        File imageFile = tempFolder.newFile("invalid_vp8.webp");
        Files.write(invalidVp8Bytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");

        assertThrows(IOException.class, exifInterface::saveAttributes);

        assertThat(Files.toByteArray(imageFile)).isEqualTo(invalidVp8Bytes);
    }

    @Test
    @LargeTest
    public void testWebpWithoutExif() throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.webp_without_exif, "webp_without_exif.webp");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    // https://issuetracker.google.com/342697059
    @Test
    @LargeTest
    @SdkSuppress(minSdkVersion = 25) // Parsing the large image causes OOM on API 24 FTL emulators.
    public void testWebpWithoutExifHeight8192px() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_without_exif_height_8192px,
                        "webp_without_exif_height_8192px.webp");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    @Test
    @LargeTest
    public void testWebpWithoutExifWithAnimData() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_with_anim_without_exif, WEBP_WITHOUT_EXIF_WITH_ANIM_DATA);
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    @Test
    @SmallTest
    public void testWebpWithAnimAndTrailingUnknownChunk_preservesTrailingChunkInLittleEndian()
            throws Throwable {
        byte[] animBytes =
                Files.toByteArray(
                        copyFromResourceToFile(
                                R.raw.webp_with_anim_without_exif, "anim_source.webp"));
        int originalRiffSize = ByteBuffer.wrap(animBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
        byte[] trailingTestChunk =
                ByteBuffer.allocate(12)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'T', 'E', 'S', 'T'})
                        .putInt(4)
                        .put(new byte[] {1, 2, 3, 4})
                        .array();
        byte[] animWithTestChunkBytes =
                ByteBuffer.allocate(animBytes.length + trailingTestChunk.length)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(animBytes)
                        .put(trailingTestChunk)
                        .putInt(4, originalRiffSize + trailingTestChunk.length)
                        .array();
        File imageFile = tempFolder.newFile("anim_with_test_chunk.webp");
        Files.write(animWithTestChunkBytes, imageFile);

        ExifInterface exifInterface = new ExifInterface(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");
        exifInterface.saveAttributes();

        byte[] savedBytes = Files.toByteArray(imageFile);
        assertThat(
                        Arrays.copyOfRange(
                                savedBytes,
                                savedBytes.length - trailingTestChunk.length,
                                savedBytes.length))
                .isEqualTo(trailingTestChunk);

        ExifInterface reloadedExif = new ExifInterface(imageFile);
        assertThat(reloadedExif.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("abc");
        reloadedExif.saveAttributes();
        byte[] secondSavedBytes = Files.toByteArray(imageFile);
        assertThat(
                        Arrays.copyOfRange(
                                secondSavedBytes,
                                secondSavedBytes.length - trailingTestChunk.length,
                                secondSavedBytes.length))
                .isEqualTo(trailingTestChunk);

        new ExifInterface(imageFile).saveAttributes();
        assertThat(Files.toByteArray(imageFile)).isEqualTo(secondSavedBytes);
    }

    @Test
    @SmallTest
    public void testWebpWithOddSizedExifBeforeVp8_saveAttributesMovesAndUpdatesExif()
            throws Throwable {
        File sourceFile = copyFromResourceToFile(R.raw.webp_with_exif, "webp_source.webp");
        byte[] sourceBytes = Files.toByteArray(sourceFile);
        ByteBuffer sourceBuffer = ByteBuffer.wrap(sourceBytes).order(ByteOrder.LITTLE_ENDIAN);
        int vp8xEnd = 12 + 8 + sourceBuffer.getInt(16);
        int vp8Size = sourceBuffer.getInt(vp8xEnd + 4);
        int vp8End = vp8xEnd + 8 + vp8Size + (vp8Size % 2);
        int exifSize = sourceBuffer.getInt(vp8End + 4);
        byte[] vp8xChunk = Arrays.copyOfRange(sourceBytes, 12, vp8xEnd);
        byte[] vp8Chunk = Arrays.copyOfRange(sourceBytes, vp8xEnd, vp8End);
        byte[] exifPayload = Arrays.copyOfRange(sourceBytes, vp8End + 8, vp8End + 8 + exifSize);
        // Append 1 zero byte so the Exif chunk payload has an odd length (plus 1 RIFF pad byte).
        int oddExifSize = exifPayload.length + 1;
        int riffPayloadSize = 4 + vp8xChunk.length + 8 + oddExifSize + 1 + vp8Chunk.length;
        byte[] reorderedBytes =
                ByteBuffer.allocate(8 + riffPayloadSize)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(new byte[] {'R', 'I', 'F', 'F'})
                        .putInt(riffPayloadSize)
                        .put(new byte[] {'W', 'E', 'B', 'P'})
                        .put(vp8xChunk)
                        .put(new byte[] {'E', 'X', 'I', 'F'})
                        .putInt(oddExifSize)
                        .put(exifPayload)
                        .put((byte) 0) // extra byte making Exif payload odd-sized
                        .put((byte) 0) // RIFF padding byte for odd chunk size
                        .put(vp8Chunk)
                        .array();
        File imageFile = tempFolder.newFile("odd_exif_before_vp8.webp");
        Files.write(reorderedBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("SAMSUNG");

        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");
        exifInterface.saveAttributes();

        byte[] savedBytes = Files.toByteArray(imageFile);
        byte[] exifFourCc = "EXIF".getBytes(Charsets.US_ASCII);
        byte[] vp8FourCc = "VP8 ".getBytes(Charsets.US_ASCII);
        assertThat(countOccurrences(savedBytes, exifFourCc)).isEqualTo(1);
        assertThat(Bytes.indexOf(savedBytes, vp8FourCc))
                .isLessThan(Bytes.indexOf(savedBytes, exifFourCc));
        assertThat(new ExifInterface(imageFile).getAttribute(ExifInterface.TAG_MAKE))
                .isEqualTo("abc");
        expectBitmapsEquivalent(sourceFile, imageFile);
    }

    @Test
    @SmallTest
    public void testWebpLosslessWithExifAndThumbnail_saveAttributesPreservesThumbnail()
            throws Throwable {
        byte[] losslessBytes =
                Files.toByteArray(
                        copyFromResourceToFile(
                                R.raw.webp_lossless_alpha_without_exif, "lossless_source.webp"));
        byte[] exifSourceBytes =
                Files.toByteArray(copyFromResourceToFile(R.raw.webp_with_exif, "exif_source.webp"));
        int exifChunkStart = Bytes.indexOf(exifSourceBytes, "EXIF".getBytes(Charsets.US_ASCII));
        byte[] exifChunk =
                Arrays.copyOfRange(exifSourceBytes, exifChunkStart, exifSourceBytes.length);
        int losslessRiffSize =
                ByteBuffer.wrap(losslessBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4);
        // Simple VP8L file with an appended 'EXIF' chunk (non-compliant, but exercises VP8L -> VP8X
        // conversion when a thumbnail is already present).
        byte[] losslessWithExifBytes =
                ByteBuffer.allocate(losslessBytes.length + exifChunk.length)
                        .order(ByteOrder.LITTLE_ENDIAN)
                        .put(losslessBytes)
                        .put(exifChunk)
                        .putInt(4, losslessRiffSize + exifChunk.length)
                        .array();
        File imageFile = tempFolder.newFile("lossless_with_exif.webp");
        Files.write(losslessWithExifBytes, imageFile);
        ExifInterface exifInterface = new ExifInterface(imageFile);
        byte[] originalThumbnail = exifInterface.getThumbnailBytes();
        checkState(originalThumbnail != null);

        exifInterface.saveAttributes();

        assertThat(exifInterface.getThumbnailBytes()).isEqualTo(originalThumbnail);
    }

    @Test
    @LargeTest
    public void testWebpWithoutExifWithLosslessEncoding() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_lossless_without_exif, "webp_lossless_without_exif.webp");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    @Test
    @LargeTest
    public void testWebpWithoutExifWithLosslessEncodingAndAlpha() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_lossless_alpha_without_exif,
                        "webp_lossless_alpha_without_exif.webp");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    /**
     * {@code webp_without_exif_trailing_data.webp} contains the same data as {@code
     * webp_without_exif.webp} with {@code 0xDEADBEEFDEADBEEF} appended on the end (but excluded
     * from the RIFF length).
     *
     * <p>This test ensures the resulting file is valid (i.e. the trailing data is still excluded
     * from RIFF length).
     */
    // https://issuetracker.google.com/385766064
    @Test
    @LargeTest
    public void testWebpWithoutExifAndTrailingData() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_without_exif_trailing_data,
                        "webp_without_exif_trailing_data.webp");
        testWritingExif(imageFile, /* expectedAttributes= */ null);
    }

    /**
     * {@code webp_without_exif_trailing_data.webp} contains the same data as {@code
     * webp_without_exif.webp} with {@code 0xDEADBEEFDEADBEEF} appended on the end (but excluded
     * from the RIFF length).
     *
     * <p>This test ensures the trailing data is preserved.
     */
    // https://issuetracker.google.com/385766064
    @Test
    @LargeTest
    public void testWebpWithoutExifAndTrailingData_trailingDataPreserved() throws Throwable {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.webp_without_exif_trailing_data,
                        "webp_without_exif_trailing_data.webp");

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        exifInterface.saveAttributes();

        byte[] imageData = Files.toByteArray(imageFile);
        byte[] expectedTrailingData =
                new byte[] {
                    (byte) 0xDE,
                    (byte) 0xAD,
                    (byte) 0xBE,
                    (byte) 0xEF,
                    (byte) 0xDE,
                    (byte) 0xAD,
                    (byte) 0xBE,
                    (byte) 0xEF
                };
        byte[] actualTrailingData =
                Arrays.copyOfRange(
                        imageData,
                        imageData.length - expectedTrailingData.length,
                        imageData.length);
        assertThat(actualTrailingData).isEqualTo(expectedTrailingData);
    }

    /**
     * Support for retrieving EXIF from HEIC was added in SDK 28.
     */
    @Test
    @LargeTest
    public void testHeicFile() throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.heic_with_exif, "heic_with_exif.heic");
        if (Build.VERSION.SDK_INT >= 28) {
            // Reading XMP data from HEIC was added in SDK 31.
            readFromFilesWithExif(
                    imageFile,
                    Build.VERSION.SDK_INT >= 31
                            ? ExpectedAttributes.HEIC_WITH_EXIF_API_31_AND_ABOVE
                            : ExpectedAttributes.HEIC_WITH_EXIF_BELOW_API_31);
        } else {
            // Make sure that an exception is not thrown and that image length/width tag values
            // return default values, not the actual values.
            ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
            String defaultTagValue = "0";
            assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH))
                    .isEqualTo(defaultTagValue);
            assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH)).isEqualTo(defaultTagValue);
        }
    }

    /**
     * Support for retrieving EXIF from AVIF was added in SDK 31.
     */
    @Test
    @LargeTest
    public void testAvifFile() throws Throwable {
        File imageFile = copyFromResourceToFile(R.raw.avif_with_exif, "avif_with_exif.avif");
        if (Build.VERSION.SDK_INT >= 31) {
            // Reading EXIF and XMP data from AVIF was added in SDK 31.
            readFromFilesWithExif(imageFile, ExpectedAttributes.AVIF_WITH_EXIF);
        } else {
            // Make sure that an exception is not thrown and that image length/width tag values
            // return default values, not the actual values.
            ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
            String defaultTagValue = "0";
            assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_LENGTH))
                    .isEqualTo(defaultTagValue);
            assertThat(exif.getAttribute(ExifInterface.TAG_IMAGE_WIDTH)).isEqualTo(defaultTagValue);
        }
    }

    @Test
    @SmallTest
    public void testIsSupportedMimeType() {
        assertThrows(NullPointerException.class, () -> ExifInterface.isSupportedMimeType(null));
        assertThat(ExifInterface.isSupportedMimeType("image/jpeg")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-adobe-dng")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-canon-cr2")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-nikon-nef")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-nikon-nrw")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-sony-arw")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-panasonic-rw2")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-olympus-orf")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-pentax-pef")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-samsung-srw")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/x-fuji-raf")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/heic"))
                .isEqualTo(Build.VERSION.SDK_INT >= 28);
        assertThat(ExifInterface.isSupportedMimeType("image/heif"))
                .isEqualTo(Build.VERSION.SDK_INT >= 28);
        assertThat(ExifInterface.isSupportedMimeType("image/avif"))
                .isEqualTo(Build.VERSION.SDK_INT >= 31);
        assertThat(ExifInterface.isSupportedMimeType("image/png")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/webp")).isTrue();
        assertThat(ExifInterface.isSupportedMimeType("image/gif")).isFalse();
    }

    @Test
    @SmallTest
    public void testDoNotFailOnCorruptedImage() throws Throwable {
        Random random = new Random(/* seed= */ 0);
        byte[] bytes = new byte[8096];
        random.nextBytes(bytes);
        // Overwrite the start of the random bytes with some JPEG-like data, so it starts like a
        // plausible image with EXIF data.
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        buffer.put(ExifInterface.JPEG_SIGNATURE);
        buffer.put(ExifInterface.MARKER_APP1);
        buffer.putShort((short) 350);
        buffer.put(ExifInterface.IDENTIFIER_EXIF_APP1);
        buffer.putShort(ExifInterface.BYTE_ALIGN_MM);
        buffer.put((byte) 0);
        buffer.put(ExifInterface.START_CODE);
        buffer.putInt(8);
        // Number of primary tag directories
        buffer.putShort((short) 1);
        // Corruption starts here

        ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(bytes));
        exifInterface.getAttribute(ExifInterface.TAG_ARTIST);
        // Test will fail if the ExifInterface constructor or getter throw an exception.
    }

    @Test
    @SmallTest
    public void testDoNotFailOnCorruptedWebpImage() throws Throwable {
        int[][] invalidRiffAndChunkSizes = {
            /* {riffSize, exifChunkSize} */
            {0, 0}, // fileSize (8) < 12-byte WebP header
            {-1, 0}, // negative riffSize (fileSize = 7 < 12)
            {Integer.MAX_VALUE, 0}, // riffSize + 8 overflows negative
            {12, -1}, // negative chunkSize
            {12, Integer.MAX_VALUE}, // chunkSize + 1 padding overflows negative
            {12, 100}, // chunkSize exceeds remaining RIFF fileSize
        };
        for (int[] sizes : invalidRiffAndChunkSizes) {
            byte[] bytes =
                    ByteBuffer.allocate(32)
                            .order(ByteOrder.LITTLE_ENDIAN)
                            .put(new byte[] {'R', 'I', 'F', 'F'})
                            .putInt(sizes[0])
                            .put(new byte[] {'W', 'E', 'B', 'P', 'E', 'X', 'I', 'F'})
                            .putInt(sizes[1])
                            .array();
            ExifInterface exifInterface = new ExifInterface(new ByteArrayInputStream(bytes));
            assertThat(exifInterface.getAttribute(ExifInterface.TAG_ARTIST)).isNull();
        }
    }

    @Test
    @SmallTest
    public void testLensSerialNumber_readWriteAndClear() throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "lens_serial_number.jpg");
        ExifInterface exif = new ExifInterface(imageFile);

        String serial = "SN-12345678";
        exif.setAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER, serial);
        assertThat(exif.getAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER)).isEqualTo(serial);
        exif.saveAttributes();

        exif = new ExifInterface(imageFile);
        assertThat(exif.getAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER)).isEqualTo(serial);
        long[] range = exif.getAttributeRange(ExifInterface.TAG_LENS_SERIAL_NUMBER);
        assertThat(range).isNotNull();
        assertThat(range[0]).isGreaterThan(0L);
        assertThat(range[1]).isEqualTo(serial.length() + 1L);
        byte[] fileBytes = Files.toByteArray(imageFile);
        int start = (int) range[0];
        assertThat(Arrays.copyOfRange(fileBytes, start, start + (int) range[1]))
                .isEqualTo((serial + "\0").getBytes(Charsets.US_ASCII));

        exif.setAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER, null);
        exif.saveAttributes();

        exif = new ExifInterface(imageFile);
        assertThat(exif.getAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER)).isNull();
        assertThat(exif.getAttributeRange(ExifInterface.TAG_LENS_SERIAL_NUMBER)).isNull();
    }

    @Test
    @SmallTest
    public void testLensSerialNumber_readFromHandBuiltExifIfd() throws IOException {
        ExifInterface exif =
                new ExifInterface(
                        createJpegWithSingleExifTag(
                                ByteOrder.LITTLE_ENDIAN,
                                /* tagNumber= */ 0xA435,
                                IFD_FORMAT_STRING,
                                new byte[] {'0', '0', '7', 0}));

        assertThat(exif.getAttribute(ExifInterface.TAG_LENS_SERIAL_NUMBER)).isEqualTo("007");
    }

    @Test
    @SmallTest
    public void testSetGpsInfo() throws IOException {
        final String provider = "ExifInterfaceTest";
        final long timestamp = 1689328448000L; // 2023-07-14T09:54:32.000Z
        final float speedInMeterPerSec = 36.627533f;
        double latitudeDegrees = -68.3434534737;
        double longitudeDegrees = -58.57834236352;
        double altitudeMeters = 18.02038;
        Location location = new Location(provider);
        location.setLatitude(latitudeDegrees);
        location.setLongitude(longitudeDegrees);
        location.setAltitude(altitudeMeters);
        location.setSpeed(speedInMeterPerSec);
        location.setTime(timestamp);
        ExifInterface exif = createTestExifInterface();
        exif.setGpsInfo(location);

        double[] latLong = exif.getLatLong();
        assertThat(latLong)
                .usingTolerance(DELTA)
                .containsExactly(latitudeDegrees, longitudeDegrees)
                .inOrder();
        assertThat(exif.getAltitude(0)).isWithin(RATIONAL_DELTA).of(altitudeMeters);
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_SPEED_REF)).isEqualTo("K");
        float speedInKmph = speedInMeterPerSec * TimeUnit.HOURS.toSeconds(1) / 1000;
        assertThat(exif.getAttributeDouble(ExifInterface.TAG_GPS_SPEED, 0.0))
                .isWithin(RATIONAL_DELTA)
                .of(speedInKmph);
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)).isEqualTo(provider);
        // GPS time's precision is secs.
        assertThat(TimeUnit.MILLISECONDS.toSeconds(exif.getGpsDateTime()))
                .isEqualTo(TimeUnit.MILLISECONDS.toSeconds(timestamp));
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_nullIsNoOp() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location full = createPopulatedLocation();
        exif.setGpsInfo(full);

        exif.setGpsInfo(null);

        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)).isEqualTo("gps");
        assertThat(exif.getLatLong())
                .usingTolerance(DELTA)
                .containsExactly(37.422, -122.084)
                .inOrder();
        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(42.5);
        assertThat(exif.getAttributeDouble(ExifInterface.TAG_GPS_SPEED, -1.0))
                .isWithin(RATIONAL_DELTA)
                .of(36.0);
        assertThat(exif.getGpsDateTime()).isEqualTo(1689328448000L);
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_invalidLatLongLeavesExistingAttributesIntact() throws IOException {
        ExifInterface exif = createTestExifInterface();
        exif.setGpsInfo(createPopulatedLocation());

        Location badLat = new Location("other");
        badLat.setLatitude(91.0);
        badLat.setLongitude(0.0);
        assertThrows(IllegalArgumentException.class, () -> exif.setGpsInfo(badLat));

        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)).isEqualTo("gps");
        assertThat(exif.getLatLong())
                .usingTolerance(DELTA)
                .containsExactly(37.422, -122.084)
                .inOrder();
        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(42.5);
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_omitsAndClearsUnsetFields() throws IOException {
        ExifInterface exif = createTestExifInterface();
        exif.setGpsInfo(createPopulatedLocation());

        Location minimal = new Location("fused");
        minimal.setLatitude(51.5074);
        minimal.setLongitude(-0.1278);
        exif.setGpsInfo(minimal);

        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)).isEqualTo("fused");
        assertThat(exif.getLatLong())
                .usingTolerance(DELTA)
                .containsExactly(51.5074, -0.1278)
                .inOrder();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF)).isNull();
        assertThat(exif.getAltitude(Double.NaN)).isNaN();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_SPEED)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_SPEED_REF)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP)).isNull();
        assertThat(exif.getGpsDateTime()).isNull();
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_clearsNegativeTimestamp() throws IOException {
        ExifInterface exif = createTestExifInterface();
        exif.setGpsInfo(createPopulatedLocation());

        Location negativeTime = new Location("gps");
        negativeTime.setLatitude(1.0);
        negativeTime.setLongitude(2.0);
        negativeTime.setTime(-1000L);
        exif.setGpsInfo(negativeTime);

        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_DATESTAMP)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP)).isNull();
        assertThat(exif.getGpsDateTime()).isNull();
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_preservesExplicitZeros() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location explicitZeros = new Location("gps");
        explicitZeros.setLatitude(0.0);
        explicitZeros.setLongitude(0.0);
        explicitZeros.setAltitude(0.0);
        explicitZeros.setSpeed(0.0f);
        explicitZeros.setTime(1689328448000L);

        exif.setGpsInfo(explicitZeros);

        assertThat(exif.getAltitude(Double.NaN)).isEqualTo(0.0);
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_SPEED_REF))
                .isEqualTo(ExifInterface.GPS_SPEED_KILOMETERS_PER_HOUR);
        assertThat(exif.getAttributeDouble(ExifInterface.TAG_GPS_SPEED, -1.0)).isEqualTo(0.0);
        assertThat(exif.getGpsDateTime()).isEqualTo(1689328448000L);
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_highSpeedUsesDoublePrecision() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location loc = new Location("gps");
        // In float, 10_000_000f * 3600L / 1000 loses precision (35_999_996 vs. 36_000_000).
        loc.setSpeed(10_000_000f);

        exif.setGpsInfo(loc);

        assertThat(exif.getAttributeDouble(ExifInterface.TAG_GPS_SPEED, -1.0))
                .isEqualTo(36_000_000.0);
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_maxFloatSpeedDoesNotOverflowToInfinity() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location loc = new Location("gps");
        loc.setSpeed(Float.MAX_VALUE);

        exif.setGpsInfo(loc);

        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_SPEED)).isNotNull();
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 34)
    public void testSetGpsInfo_prefersMslAltitudeOverEllipsoidAltitude() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location both = new Location("gps");
        both.setLatitude(37.422);
        both.setLongitude(-122.084);
        both.setAltitude(100.0);
        both.setMslAltitudeMeters(72.5);

        exif.setGpsInfo(both);

        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(72.5);
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 34)
    public void testSetGpsInfo_usesMslAltitudeWhenEllipsoidAltitudeUnset() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location mslOnly = new Location("gps");
        mslOnly.setLatitude(37.422);
        mslOnly.setLongitude(-122.084);
        mslOnly.setMslAltitudeMeters(-12.5);

        exif.setGpsInfo(mslOnly);

        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(-12.5);
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 34)
    public void testSetGpsInfo_fallsBackToEllipsoidAltitudeWhenMslUnset() throws IOException {
        ExifInterface exif = createTestExifInterface();
        Location ellipsoidOnly = new Location("gps");
        ellipsoidOnly.setLatitude(37.422);
        ellipsoidOnly.setLongitude(-122.084);
        ellipsoidOnly.setAltitude(100.0);

        exif.setGpsInfo(ellipsoidOnly);

        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(100.0);
    }

    private static Location createPopulatedLocation() {
        Location location = new Location("gps");
        location.setLatitude(37.422);
        location.setLongitude(-122.084);
        location.setAltitude(42.5);
        location.setSpeed(10.0f);
        location.setTime(1689328448000L);
        return location;
    }

    @Test
    @SmallTest
    public void testSetLatLong_withValidValues() throws IOException {
        testSetLatLong(0d, 0d);
        testSetLatLong(45d, -45d);
        testSetLatLong(90d, 90d);
        testSetLatLong(-60d, -120d);
        testSetLatLong(0.00000001, 180d);
        testSetLatLong(89.999999999, 0.00000001);
        testSetLatLong(14.2465923626, -179.99999999999);
        testSetLatLong(-68.3434534737, -58.57834236352);
    }

    private void testSetLatLong(double latitude, double longitude) throws IOException {
        ExifInterface exif = createTestExifInterface();

        exif.setLatLong(latitude, longitude);

        assertThat(exif.getLatLong())
                .usingTolerance(DELTA)
                .containsExactly(latitude, longitude)
                .inOrder();
    }

    @Test
    @SmallTest
    public void testSetLatLong_withInvalidLatitude() throws IOException {
        double longitude = -5.003427;
        assertLatLongInvalidAndNotPersisted(Double.NaN, longitude);
        assertLatLongInvalidAndNotPersisted(Double.POSITIVE_INFINITY, longitude);
        assertLatLongInvalidAndNotPersisted(Double.NEGATIVE_INFINITY, longitude);
        assertLatLongInvalidAndNotPersisted(90.0000000001, longitude);
        assertLatLongInvalidAndNotPersisted(263.34763236326, longitude);
        assertLatLongInvalidAndNotPersisted(-1e5, longitude);
        assertLatLongInvalidAndNotPersisted(347.32525, longitude);
        assertLatLongInvalidAndNotPersisted(-176.346347754, longitude);
    }

    @Test
    @SmallTest
    public void testSetLatLong_withInvalidLongitude() throws IOException {
        double latitude = 56.796626;
        assertLatLongInvalidAndNotPersisted(latitude, Double.NaN);
        assertLatLongInvalidAndNotPersisted(latitude, Double.POSITIVE_INFINITY);
        assertLatLongInvalidAndNotPersisted(latitude, Double.NEGATIVE_INFINITY);
        assertLatLongInvalidAndNotPersisted(latitude, 180.0000000001);
        assertLatLongInvalidAndNotPersisted(latitude, 263.34763236326);
        assertLatLongInvalidAndNotPersisted(latitude, -1e10);
        assertLatLongInvalidAndNotPersisted(latitude, 347.325252623);
        assertLatLongInvalidAndNotPersisted(latitude, -4000.346323236);
    }

    /**
     * Passes the parameters to {@link ExifInterface#setLatLong} and asserts it throws an exception
     * because one or both are invalid, and then all the corresponding getters still return 'unset'
     * values.
     */
    private void assertLatLongInvalidAndNotPersisted(double latitude, double longitude)
            throws IOException {
        ExifInterface exif = createTestExifInterface();

        assertThrows(IllegalArgumentException.class, () -> exif.setLatLong(latitude, longitude));

        assertThat(exif.getLatLong()).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_LATITUDE_REF)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF)).isNull();
    }

    @Test
    @SmallTest
    public void testSetAltitude() throws IOException {
        testSetAltitudeInternal(0);
        testSetAltitudeInternal(-2000);
        testSetAltitudeInternal(10000);
        testSetAltitudeInternal(-355.99999999999);
        testSetAltitudeInternal(18.02038);
    }

    private void testSetAltitudeInternal(double altitude) throws IOException {
        ExifInterface exif = createTestExifInterface();
        exif.setAltitude(altitude);
        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(altitude);
    }

    /**
     * JPEG_WITH_DATETIME_TAG_PRIMARY_FORMAT contains the following tags:
     *   TAG_DATETIME, TAG_DATETIME_ORIGINAL, TAG_DATETIME_DIGITIZED = "2016:01:29 18:32:27"
     *   TAG_OFFSET_TIME, TAG_OFFSET_TIME_ORIGINAL, TAG_OFFSET_TIME_DIGITIZED = "100000"
     *   TAG_DATETIME, TAG_DATETIME_ORIGINAL, TAG_DATETIME_DIGITIZED = "+09:00"
     */
    @Test
    @SmallTest
    public void testGetSetDateTime() throws IOException {
        final long expectedGetDatetimeValue =
                1454027547000L /* TAG_DATETIME value ("2016:01:29 18:32:27") converted to msec */
                + 100L /* TAG_SUBSEC_TIME value ("100000") converted to msec */
                + 32400000L /* TAG_OFFSET_TIME value ("+09:00") converted to msec */;
        // GPS datetime does not support subsec precision
        final long expectedGetGpsDatetimeValue =
                1454027547000L /* TAG_DATETIME value ("2016:01:29 18:32:27") converted to msec */
                + 32400000L /* TAG_OFFSET_TIME value ("+09:00") converted to msec */;
        final String expectedDatetimeOffsetStringValue = "+09:00";

        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_datetime_tag_primary_format,
                        "jpeg_with_datetime_tag_primary_format.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        // Test getting datetime values
        assertThat(exif.getDateTime()).isEqualTo(expectedGetDatetimeValue);
        assertThat(exif.getDateTimeOriginal()).isEqualTo(expectedGetDatetimeValue);
        assertThat(exif.getDateTimeDigitized()).isEqualTo(expectedGetDatetimeValue);
        assertThat(exif.getGpsDateTime()).isEqualTo(expectedGetGpsDatetimeValue);
        assertThat(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME))
                .isEqualTo(expectedDatetimeOffsetStringValue);
        assertThat(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
                .isEqualTo(expectedDatetimeOffsetStringValue);
        assertThat(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED))
                .isEqualTo(expectedDatetimeOffsetStringValue);

        // Test setting datetime values
        final long newTimestamp = 1689328448000L; // 2023-07-14T09:54:32.000Z
        final long expectedDatetimeOffsetLongValue = 32400000L;
        exif.setDateTime(newTimestamp);
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getDateTime()).isEqualTo(newTimestamp - expectedDatetimeOffsetLongValue);

        // Test that setting null throws NPE
        try {
            exif.setDateTime(null);
            fail();
        } catch (NullPointerException e) {
            // Expected
        }

        // Test that setting negative value throws IAE
        try {
            exif.setDateTime(-1L);
            fail();
        } catch (IllegalArgumentException e) {
            // Expected
        }
    }

    /**
     * Test whether ExifInterface can correctly get and set datetime value for a secondary format:
     * Primary format example: 2020:01:01 00:00:00
     * Secondary format example: 2020-01-01 00:00:00
     *
     * Getting a datetime tag value with the secondary format should work for both
     * {@link ExifInterface#getAttribute(String)} and {@link ExifInterface#getDateTime()}.
     * Setting a datetime tag value with the secondary format with
     * {@link ExifInterface#setAttribute(String, String)} should automatically convert it to the
     * primary format.
     *
     * JPEG_WITH_DATETIME_TAG_SECONDARY_FORMAT contains the following tags:
     *   TAG_DATETIME, TAG_DATETIME_ORIGINAL, TAG_DATETIME_DIGITIZED = "2016:01:29 18:32:27"
     *   TAG_OFFSET_TIME, TAG_OFFSET_TIME_ORIGINAL, TAG_OFFSET_TIME_DIGITIZED = "100000"
     *   TAG_DATETIME, TAG_DATETIME_ORIGINAL, TAG_DATETIME_DIGITIZED = "+09:00"
     */
    @Test
    @SmallTest
    public void testGetSetDateTimeForSecondaryFormat() throws Exception {
        // Test getting datetime values
        final long expectedGetDatetimeValue =
                1454027547000L /* TAG_DATETIME value ("2016:01:29 18:32:27") converted to msec */
                + 100L /* TAG_SUBSEC_TIME value ("100000") converted to msec */
                + 32400000L /* TAG_OFFSET_TIME value ("+09:00") converted to msec */;
        final String expectedDateTimeStringValue = "2016-01-29 18:32:27";

        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_datetime_tag_secondary_format,
                        "jpeg_with_datetime_tag_secondary_format.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME))
                .isEqualTo(expectedDateTimeStringValue);
        assertThat(exif.getDateTime()).isEqualTo(expectedGetDatetimeValue);

        // Test setting datetime value: check that secondary format value is modified correctly
        // when it is saved.
        final long newDateTimeLongValue =
                1577772000000L /* TAG_DATETIME value ("2020-01-01 00:00:00") converted to msec */
                + 100L /* TAG_SUBSEC_TIME value ("100000") converted to msec */
                + 32400000L /* TAG_OFFSET_TIME value ("+09:00") converted to msec */;
        final String newDateTimeStringValue = "2020-01-01 00:00:00";
        final String modifiedNewDateTimeStringValue = "2020:01:01 00:00:00";

        exif.setAttribute(ExifInterface.TAG_DATETIME, newDateTimeStringValue);
        exif.saveAttributes();
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME))
                .isEqualTo(modifiedNewDateTimeStringValue);
        assertThat(exif.getDateTime()).isEqualTo(newDateTimeLongValue);
    }

    @Test
    @SmallTest
    public void testGetSetDateTimeConcurrent() throws Exception {
        final int numThreads = 8;
        final int numIterations = 100;
        final long baseTimestamp = 1577836800000L; // 2020-01-01T00:00:00.000Z
        final long secondaryExpectedDatetime =
                1454027547000L /* "2016-01-29 18:32:27" */
                + 100L /* "100000" */
                + 32400000L /* "+09:00" */;
        final File secondaryFormatFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_datetime_tag_secondary_format,
                        "jpeg_with_datetime_tag_secondary_format_concurrent.jpg");

        final List<ExifInterface> primaryExifs = new ArrayList<>(numThreads);
        final List<ExifInterface> secondaryExifs = new ArrayList<>(numThreads);
        for (int i = 0; i < numThreads; i++) {
            primaryExifs.add(createTestExifInterface());
            secondaryExifs.add(new ExifInterface(secondaryFormatFile.getAbsolutePath()));
        }

        final ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final List<Future<Void>> futures = new ArrayList<>(numThreads);

        try {
            for (int t = 0; t < numThreads; t++) {
                final int threadIndex = t;
                final ExifInterface exif = primaryExifs.get(t);
                final ExifInterface secondaryExif = secondaryExifs.get(t);
                futures.add(
                        executor.submit(
                                new Callable<Void>() {
                                    @Override
                                    public Void call() throws Exception {
                                        startLatch.await();
                                        for (int i = 0; i < numIterations; i++) {
                                            long timestamp =
                                                    baseTimestamp
                                                            + (threadIndex * 86400000L)
                                                            + (i * 61000L)
                                                            + (threadIndex * 100L + (i % 100));
                                            exif.setDateTime(timestamp);
                                            assertThat(exif.getDateTime()).isEqualTo(timestamp);

                                            String formattedDateTime =
                                                    exif.getAttribute(ExifInterface.TAG_DATETIME);
                                            String formattedSubsec =
                                                    exif.getAttribute(
                                                            ExifInterface.TAG_SUBSEC_TIME);
                                            exif.setAttribute(
                                                    ExifInterface.TAG_DATETIME_ORIGINAL,
                                                    formattedDateTime);
                                            exif.setAttribute(
                                                    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
                                                    formattedSubsec);
                                            exif.setAttribute(
                                                    ExifInterface.TAG_DATETIME_DIGITIZED,
                                                    formattedDateTime);
                                            exif.setAttribute(
                                                    ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
                                                    formattedSubsec);
                                            assertThat(exif.getDateTimeOriginal())
                                                    .isEqualTo(timestamp);
                                            assertThat(exif.getDateTimeDigitized())
                                                    .isEqualTo(timestamp);

                                            long gpsTimestamp = (timestamp / 1000L) * 1000L;
                                            Location location = new Location("ExifInterfaceTest");
                                            location.setLatitude(37.4219999);
                                            location.setLongitude(-122.0840575);
                                            location.setAltitude(10.0);
                                            location.setSpeed(5.0f);
                                            location.setTime(gpsTimestamp);
                                            exif.setGpsInfo(location);
                                            assertThat(exif.getGpsDateTime())
                                                    .isEqualTo(gpsTimestamp);

                                            // Also exercise secondary formatter parsing.
                                            assertThat(secondaryExif.getDateTime())
                                                    .isEqualTo(secondaryExpectedDatetime);
                                            assertThat(secondaryExif.getDateTimeOriginal())
                                                    .isEqualTo(secondaryExpectedDatetime);
                                            assertThat(secondaryExif.getDateTimeDigitized())
                                                    .isEqualTo(secondaryExpectedDatetime);
                                            secondaryExif.setAttribute(
                                                    ExifInterface.TAG_GPS_DATESTAMP, "2020-01-01");
                                            secondaryExif.setAttribute(
                                                    ExifInterface.TAG_GPS_TIMESTAMP, "00:00:00");
                                            assertThat(secondaryExif.getGpsDateTime())
                                                    .isEqualTo(baseTimestamp);
                                        }
                                        return null;
                                    }
                                }));
            }
            startLatch.countDown();
            for (Future<Void> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @SmallTest
    public void testSetFNumber_decimalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        String value = "1.4";
        exifInterface.setAttribute(ExifInterface.TAG_F_NUMBER, value);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo(value);
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_F_NUMBER, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(1.4);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo(value);
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_F_NUMBER, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(1.4);
    }

    @Test
    @SmallTest
    public void testSetFNumber_rationalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_F_NUMBER, "7/5");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo("1.4");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_F_NUMBER, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(1.4);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo("1.4");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_F_NUMBER, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(1.4);
    }

    @Test
    @SmallTest
    public void testSetDigitalZoomRatio_decimalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        String value = "0.8";
        exifInterface.setAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO, value);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO))
                .isEqualTo("0.8");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_DIGITAL_ZOOM_RATIO, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.8);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO))
                .isEqualTo("0.8");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_DIGITAL_ZOOM_RATIO, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.8);
    }

    @Test
    @SmallTest
    public void testSetDigitalZoomRatio_rationalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO, "12/5");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO))
                .isEqualTo("2.4");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_DIGITAL_ZOOM_RATIO, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(2.4);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_DIGITAL_ZOOM_RATIO))
                .isEqualTo("2.4");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_DIGITAL_ZOOM_RATIO, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(2.4);
    }

    // https://issuetracker.google.com/312680558
    @Test
    @SmallTest
    public void testSetExposureTime_decimalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.000625");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                .isEqualTo("6.25E-4");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_EXPOSURE_TIME, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.000625);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                .isEqualTo("6.25E-4");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_EXPOSURE_TIME, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.000625);
    }

    @Test
    @SmallTest
    public void testSetExposureTime_rationalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "1/1600");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                .isEqualTo("6.25E-4");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_EXPOSURE_TIME, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.000625);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXPOSURE_TIME))
                .isEqualTo("6.25E-4");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_EXPOSURE_TIME, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(0.000625);
    }

    @Test
    @SmallTest
    public void testSetSubjectDistance_decimalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        String value = "3.5";
        exifInterface.setAttribute(ExifInterface.TAG_SUBJECT_DISTANCE, value);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBJECT_DISTANCE)).isEqualTo(value);
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_SUBJECT_DISTANCE, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(3.5);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBJECT_DISTANCE)).isEqualTo(value);
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_SUBJECT_DISTANCE, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(3.5);
    }

    @Test
    @SmallTest
    public void testSetSubjectDistance_rationalString() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_SUBJECT_DISTANCE, "7/2");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBJECT_DISTANCE)).isEqualTo("3.5");
        double result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_SUBJECT_DISTANCE, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(3.5);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBJECT_DISTANCE)).isEqualTo("3.5");
        result =
                exifInterface.getAttributeDouble(
                        ExifInterface.TAG_SUBJECT_DISTANCE, /* defaultValue= */ -1);
        assertThat(result).isEqualTo(3.5);
    }

    @Test
    @SmallTest
    public void testSetGpsTimestamp_integers() throws Exception {
        // Deliberately use an image with an existing GPS timestamp value to overwrite.
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_with_xmp, "jpeg_with_exif_with_xmp.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        String timestamp = "11:06:52";
        exifInterface.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, timestamp);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(timestamp);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(timestamp);
    }

    @Test
    @SmallTest
    public void testSetGpsTimestamp_rationals_failsSilently() throws Exception {
        // Deliberately use an image with an existing GPS timestamp value to overwrite.
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_with_xmp, "jpeg_with_exif_with_xmp.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, "11/2:06/5:52/8");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.gpsTimestamp);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.gpsTimestamp);
    }

    @Test
    @SmallTest
    public void testSetGpsTimestamp_decimals_failsSilently() throws Exception {
        // Deliberately use an image with an existing GPS timestamp value to overwrite.
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_with_xmp, "jpeg_with_exif_with_xmp.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, "11.5:06.3:52.8");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.gpsTimestamp);

        exifInterface.saveAttributes();
        exifInterface = new ExifInterface(imageFile);

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
                .isEqualTo(ExpectedAttributes.JPEG_WITH_EXIF_WITH_XMP.gpsTimestamp);
    }

    @Test
    @SmallTest
    public void testSetUndefinedFormatAttribute() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exifInterface = new ExifInterface(imageFile);

        exifInterface.setAttribute(ExifInterface.TAG_EXIF_VERSION, "0232");
        exifInterface.setAttribute(ExifInterface.TAG_FLASHPIX_VERSION, "0101");

        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXIF_VERSION)).isEqualTo("0232");
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_EXIF_VERSION))
                .isEqualTo(new byte[] {'0', '2', '3', '2'});
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_FLASHPIX_VERSION))
                .isEqualTo("0101");
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_FLASHPIX_VERSION))
                .isEqualTo(new byte[] {'0', '1', '0', '1'});

        exifInterface.saveAttributes();

        // Verify the raw little-endian TIFF IFD entries use format 7 (IFD_FORMAT_UNDEFINED)
        // and component count 4 (with no trailing NUL byte).
        byte[] imageBytes = Files.toByteArray(imageFile);
        byte[] expectedExifVersionEntry =
                new byte[] {
                    0x00, (byte) 0x90, 0x07, 0x00, 0x04, 0x00, 0x00, 0x00, '0', '2', '3', '2'
                };
        byte[] expectedFlashpixVersionEntry =
                new byte[] {
                    0x00, (byte) 0xA0, 0x07, 0x00, 0x04, 0x00, 0x00, 0x00, '0', '1', '0', '1'
                };
        assertThat(countOccurrences(imageBytes, expectedExifVersionEntry)).isEqualTo(1);
        assertThat(countOccurrences(imageBytes, expectedFlashpixVersionEntry)).isEqualTo(1);

        exifInterface = new ExifInterface(imageFile);
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_EXIF_VERSION)).isEqualTo("0232");
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_EXIF_VERSION))
                .isEqualTo(new byte[] {'0', '2', '3', '2'});
        assertThat(exifInterface.getAttribute(ExifInterface.TAG_FLASHPIX_VERSION))
                .isEqualTo("0101");
        assertThat(exifInterface.getAttributeBytes(ExifInterface.TAG_FLASHPIX_VERSION))
                .isEqualTo(new byte[] {'0', '1', '0', '1'});
    }

    @Test
    @LargeTest
    public void testAddDefaultValuesForCompatibility() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_datetime_tag_primary_format,
                        "jpeg_with_datetime_tag_primary_format.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());

        // 1. Check that the TAG_DATETIME value is not overwritten by TAG_DATETIME_ORIGINAL's value
        // when TAG_DATETIME value exists.
        final String dateTimeValue = "2017:02:02 22:22:22";
        final String dateTimeOriginalValue = "2017:01:01 11:11:11";
        exif.setAttribute(ExifInterface.TAG_DATETIME, dateTimeValue);
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, dateTimeOriginalValue);
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME)).isEqualTo(dateTimeValue);
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
                .isEqualTo(dateTimeOriginalValue);

        // 2. Check that when TAG_DATETIME has no value, it is set to TAG_DATETIME_ORIGINAL's value.
        exif.setAttribute(ExifInterface.TAG_DATETIME, null);
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getAttribute(ExifInterface.TAG_DATETIME)).isEqualTo(dateTimeOriginalValue);
    }

    @Test
    @LargeTest
    public void testSubsec() throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_datetime_tag_primary_format,
                        "jpeg_with_datetime_tag_primary_format.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());

        // Set initial value to 0
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, /* 0ms */ "000");
        exif.saveAttributes();
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo("000");
        long currentDateTimeValue = exif.getDateTime();

        // Test that single and double-digit values are set properly.
        // Note that since SubSecTime tag records fractions of a second, a single-digit value
        // should be counted as the first decimal value, which is why "1" becomes 100ms and "11"
        // becomes 110ms.
        String oneDigitSubSec = "1";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, oneDigitSubSec);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 100);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(oneDigitSubSec);

        String twoDigitSubSec1 = "01";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, twoDigitSubSec1);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 10);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(twoDigitSubSec1);

        String twoDigitSubSec2 = "11";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, twoDigitSubSec2);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 110);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(twoDigitSubSec2);

        // Test that 3-digit values are set properly.
        String hundredMs = "100";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, hundredMs);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 100);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(hundredMs);

        // Test that values starting with zero are also supported.
        String oneMsStartingWithZeroes = "001";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, oneMsStartingWithZeroes);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 1);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME))
                .isEqualTo(oneMsStartingWithZeroes);

        String tenMsStartingWithZero = "010";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, tenMsStartingWithZero);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 10);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME))
                .isEqualTo(tenMsStartingWithZero);

        // Test that values with more than three digits are set properly. getAttribute() should
        // return the whole string, but getDateTime() should only add the first three digits
        // because it supports only up to 1/1000th of a second.
        String fourDigitSubSec = "1234";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, fourDigitSubSec);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 123);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(fourDigitSubSec);

        String fiveDigitSubSec = "23456";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, fiveDigitSubSec);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 234);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(fiveDigitSubSec);

        String sixDigitSubSec = "345678";
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME, sixDigitSubSec);
        exif.saveAttributes();
        assertThat(exif.getDateTime()).isEqualTo(currentDateTimeValue + 345);
        assertThat(exif.getAttribute(ExifInterface.TAG_SUBSEC_TIME)).isEqualTo(sixDigitSubSec);
    }

    @Test
    @LargeTest
    public void testRotation() throws IOException {
        // Test flip vertically.
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                ExifInterface::flipVertically,
                ExifInterface.ORIENTATION_ROTATE_90);

        // Test flip horizontally.
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                ExifInterface::flipHorizontally,
                ExifInterface.ORIENTATION_ROTATE_270);

        // Test rotate by degrees
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_UNDEFINED,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_UNDEFINED);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_NORMAL,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_90,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_180,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_ROTATE_270);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_NORMAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_ROTATE_180);
        testModifyOrientation(
                ExifInterface.ORIENTATION_ROTATE_270,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_ROTATE_90);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_VERTICAL,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSPOSE,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(-90),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(0),
                ExifInterface.ORIENTATION_TRANSVERSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(90),
                ExifInterface.ORIENTATION_FLIP_VERTICAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(180),
                ExifInterface.ORIENTATION_TRANSPOSE);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(270),
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL);
        testModifyOrientation(
                ExifInterface.ORIENTATION_TRANSVERSE,
                exifInterface -> exifInterface.rotate(540),
                ExifInterface.ORIENTATION_TRANSPOSE);
    }

    private void testModifyOrientation(
            int originalOrientation,
            ExifInterfaceOperation rotationOperation,
            int expectedOrientation)
            throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, Integer.toString(originalOrientation));
        rotationOperation.applyTo(exif);
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
                .isEqualTo(expectedOrientation);
        imageFile.delete();
    }

    @Test
    @LargeTest
    public void testRotation_byDegrees_invalid() throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThrows(IllegalArgumentException.class, () -> exif.rotate(108));
    }

    @Test
    @LargeTest
    public void testRotation_flipState() throws IOException {
        testFlipStateAndRotation(ExifInterface.ORIENTATION_UNDEFINED, false, 0);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_NORMAL, false, 0);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_ROTATE_90, false, 90);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_ROTATE_180, false, 180);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_ROTATE_270, false, 270);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_FLIP_HORIZONTAL, true, 0);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_TRANSVERSE, true, 90);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_FLIP_VERTICAL, true, 180);
        testFlipStateAndRotation(ExifInterface.ORIENTATION_TRANSPOSE, true, 270);
    }

    private void testFlipStateAndRotation(
            int orientation, boolean expectedFlipState, int expectedDegrees) throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        exif.setAttribute(ExifInterface.TAG_ORIENTATION, String.valueOf(orientation));
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.isFlipped()).isEqualTo(expectedFlipState);
        assertThat(exif.getRotationDegrees()).isEqualTo(expectedDegrees);
        imageFile.delete();
    }

    @Test
    @LargeTest
    public void testResetOrientation() throws IOException {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");
        ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
        exif.setAttribute(
                ExifInterface.TAG_ORIENTATION,
                Integer.toString(ExifInterface.ORIENTATION_FLIP_HORIZONTAL));
        exif.resetOrientation();
        exif.saveAttributes();
        exif = new ExifInterface(imageFile.getAbsolutePath());
        assertThat(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
                .isEqualTo(ExifInterface.ORIENTATION_NORMAL);
    }

    @SuppressWarnings("deprecation")
    @Test
    @SmallTest
    public void testInterchangeabilityBetweenTwoIsoSpeedTags() throws IOException {
        // Tests that two tags TAG_ISO_SPEED_RATINGS and TAG_PHOTOGRAPHIC_SENSITIVITY can be used
        // interchangeably.
        final String oldTag = ExifInterface.TAG_ISO_SPEED_RATINGS;
        final String newTag = ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY;
        final String isoValue = "50";

        ExifInterface exif = createTestExifInterface();
        exif.setAttribute(oldTag, isoValue);
        assertThat(exif.getAttribute(oldTag)).isEqualTo(isoValue);
        assertThat(exif.getAttribute(newTag)).isEqualTo(isoValue);

        exif = createTestExifInterface();
        exif.setAttribute(newTag, isoValue);
        assertThat(exif.getAttribute(oldTag)).isEqualTo(isoValue);
        assertThat(exif.getAttribute(newTag)).isEqualTo(isoValue);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble() {
        double value = 0.12345678;

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(150549);
        expect.that(result.denominator).isEqualTo(1219447);
        expect.that((double) result.numerator / result.denominator)
                .isWithin(0.00000000001)
                .of(value);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_niceFraction() {
        double value = 1.0 / 1600;
        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(1);
        expect.that(result.denominator).isEqualTo(1600);
        expect.that((double) result.numerator / result.denominator).isEqualTo(value);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_recurringDecimal() {
        double value = 1.0 / 3;
        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(1);
        expect.that(result.denominator).isEqualTo(3);
        expect.that((double) result.numerator / result.denominator).isEqualTo(value);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_negative() {
        double value = -0.12345678;

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(-150549);
        expect.that(result.denominator).isEqualTo(1219447);
        expect.that((double) result.numerator / result.denominator)
                .isWithin(0.00000000001)
                .of(value);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_maxLong() {
        double value = Long.MAX_VALUE;

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MAX_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_justLargerThanMaxLong() {
        double value = Math.nextUp(Long.MAX_VALUE);

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MAX_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_muchLargerThanMaxLong() {
        double value = Long.MAX_VALUE + 10000.0;

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MAX_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_minLong() {
        double value = Math.nextDown(Long.MIN_VALUE);

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MIN_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    // Ensure that a very large negative number, which is just higher (closer to positive infinity)
    // than Long.MIN_VALUE doesn't cause overflow.
    @Test
    @SmallTest
    public void testRationalFromDouble_justHigherThanMinLong() {
        double value = Math.nextUp(Long.MIN_VALUE);

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        long expectedNumerator = Math.round(value);
        expect.that(result.numerator).isEqualTo(expectedNumerator);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_justLowerThanMinLong() {
        double value = Math.nextDown(Long.MIN_VALUE);

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MIN_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_muchLowerThanMinLong() {
        double value = Long.MIN_VALUE - 1000.0;

        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(value);

        expect.that(result.numerator).isEqualTo(Long.MIN_VALUE);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_smallestRepresentableInverseMaxLong() {
        ExifInterface.Rational positive =
                ExifInterface.Rational.createFromDouble(1.0 / Long.MAX_VALUE);
        expect.that(positive.numerator).isEqualTo(1);
        expect.that(positive.denominator).isEqualTo(Long.MAX_VALUE);

        ExifInterface.Rational negative =
                ExifInterface.Rational.createFromDouble(-1.0 / Long.MAX_VALUE);
        expect.that(negative.numerator).isEqualTo(-1);
        expect.that(negative.denominator).isEqualTo(Long.MAX_VALUE);
    }

    @Test
    @SmallTest
    public void testByteOrderedDataOutputStream_writeMethodsIncrementSize() throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ExifInterface.ByteOrderedDataOutputStream stream =
                new ExifInterface.ByteOrderedDataOutputStream(baos, ByteOrder.LITTLE_ENDIAN);

        stream.write(0x2f);
        stream.write(new byte[] {1, 2});
        stream.write(new byte[] {3, 4, 5}, 1, 2);
        stream.writeByte(6);
        stream.writeShort((short) 0x0807);
        stream.writeUnsignedShort(0x0a09);
        stream.writeInt(0x0e0d0c0b);
        stream.writeUnsignedInt(0x1211100fL);

        assertThat(stream.mOutputStream.size()).isEqualTo(18);
        assertThat(baos.toByteArray())
                .isEqualTo(
                        new byte[] {
                            0x2f, 1, 2, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18
                        });
    }

    @Test
    @SmallTest
    public void testSaveAttributes_sortsIfdEntriesByTagNumber() throws Exception {
        File imageFile =
                copyFromResourceToFile(
                        R.raw.jpeg_with_exif_byte_order_ii, "jpeg_with_exif_byte_order_ii.jpg");

        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        // Set multiple attributes in IFD0 and Exif SubIFD with tag numbers that are not in
        // alphabetical order or natural hash order to ensure sorting is exercised.
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "CustomMake");
        exifInterface.setAttribute(ExifInterface.TAG_MODEL, "CustomModel");
        exifInterface.setAttribute(ExifInterface.TAG_SOFTWARE, "CustomSoftware");
        exifInterface.setAttribute(ExifInterface.TAG_ARTIST, "CustomArtist");
        exifInterface.setAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION, "CustomDesc");
        exifInterface.setAttribute(ExifInterface.TAG_DATETIME, "2026:01:01 00:00:00");
        exifInterface.setAttribute(ExifInterface.TAG_COPYRIGHT, "CustomCopyright");
        exifInterface.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.001");
        exifInterface.setAttribute(ExifInterface.TAG_F_NUMBER, "2.8");
        exifInterface.setAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS, "100");
        exifInterface.setAttribute(ExifInterface.TAG_USER_COMMENT, "CustomComment");
        exifInterface.saveAttributes();

        byte[] bytes = Files.toByteArray(imageFile);

        // Find APP1 marker (0xFF, 0xE1) and verify "Exif\0\0"
        int app1Offset = -1;
        for (int i = 0; i < bytes.length - 10; i++) {
            if (bytes[i] == (byte) 0xFF
                    && bytes[i + 1] == (byte) 0xE1
                    && bytes[i + 4] == 'E'
                    && bytes[i + 5] == 'x'
                    && bytes[i + 6] == 'i'
                    && bytes[i + 7] == 'f'
                    && bytes[i + 8] == 0
                    && bytes[i + 9] == 0) {
                app1Offset = i;
                break;
            }
        }
        assertThat(app1Offset).isAtLeast(0);

        int tiffOffset = app1Offset + 10;
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        if (bytes[tiffOffset] == 'I' && bytes[tiffOffset + 1] == 'I') {
            buffer.order(ByteOrder.LITTLE_ENDIAN);
        } else if (bytes[tiffOffset] == 'M' && bytes[tiffOffset + 1] == 'M') {
            buffer.order(ByteOrder.BIG_ENDIAN);
        } else {
            fail("Unexpected byte order: " + bytes[tiffOffset] + ", " + bytes[tiffOffset + 1]);
        }

        // Verify TIFF magic number 42
        assertThat(buffer.getShort(tiffOffset + 2) & 0xFFFF).isEqualTo(42);

        int ifd0Offset = buffer.getInt(tiffOffset + 4);
        int ifd0AbsOffset = tiffOffset + ifd0Offset;
        int ifd0EntryCount = buffer.getShort(ifd0AbsOffset) & 0xFFFF;
        assertThat(ifd0EntryCount).isGreaterThan(1);

        int previousTagNumber = -1;
        int exifSubIfdOffset = -1;
        for (int i = 0; i < ifd0EntryCount; i++) {
            int entryOffset = ifd0AbsOffset + 2 + i * 12;
            int tagNumber = buffer.getShort(entryOffset) & 0xFFFF;
            assertThat(tagNumber).isGreaterThan(previousTagNumber);
            previousTagNumber = tagNumber;

            if (tagNumber == 0x8769) { // TAG_EXIF_IFD_POINTER
                exifSubIfdOffset = buffer.getInt(entryOffset + 8);
            }
        }

        // Verify Exif SubIFD directory entries are also sorted
        assertThat(exifSubIfdOffset).isGreaterThan(0);
        int subIfdAbsOffset = tiffOffset + exifSubIfdOffset;
        int subIfdEntryCount = buffer.getShort(subIfdAbsOffset) & 0xFFFF;
        assertThat(subIfdEntryCount).isGreaterThan(1);

        int previousSubTagNumber = -1;
        for (int i = 0; i < subIfdEntryCount; i++) {
            int entryOffset = subIfdAbsOffset + 2 + i * 12;
            int tagNumber = buffer.getShort(entryOffset) & 0xFFFF;
            assertThat(tagNumber).isGreaterThan(previousSubTagNumber);
            previousSubTagNumber = tagNumber;
        }
    }

    private void printExifTagsAndValues(String fileName, ExifInterface exifInterface) {
        // Prints thumbnail information.
        if (exifInterface.hasThumbnail()) {
            byte[] thumbnailBytes = exifInterface.getThumbnailBytes();
            if (thumbnailBytes != null) {
                Log.v(TAG, fileName + " Thumbnail size = " + thumbnailBytes.length);
                Bitmap bitmap = exifInterface.getThumbnailBitmap();
                if (bitmap == null) {
                    Log.e(TAG, fileName + " Corrupted thumbnail!");
                } else {
                    Log.v(TAG, fileName + " Thumbnail size: " + bitmap.getWidth() + ", "
                            + bitmap.getHeight());
                }
            } else {
                Log.e(TAG, fileName + " Unexpected result: No thumbnails were found. "
                        + "A thumbnail is expected.");
            }
        } else {
            if (exifInterface.getThumbnailBytes() != null) {
                Log.e(TAG, fileName + " Unexpected result: A thumbnail was found. "
                        + "No thumbnail is expected.");
            } else {
                Log.v(TAG, fileName + " No thumbnail");
            }
        }

        // Prints GPS information.
        Log.v(TAG, fileName + " Altitude = " + exifInterface.getAltitude(.0));

        double[] latLong = exifInterface.getLatLong();
        if (latLong != null) {
            Log.v(TAG, fileName + " Latitude = " + latLong[0]);
            Log.v(TAG, fileName + " Longitude = " + latLong[1]);
        } else {
            Log.v(TAG, fileName + " No latlong data");
        }

        // Prints values.
        for (String tagKey : EXIF_TAGS) {
            String tagValue = exifInterface.getAttribute(tagKey);
            Log.v(TAG, fileName + " Key{" + tagKey + "} = '" + tagValue + "'");
        }
    }

    private void expectStringTag(ExifInterface exifInterface, String tag, String expectedValue) {
        String stringValue = exifInterface.getAttribute(tag);
        if (stringValue != null) {
            stringValue = stringValue.trim();
        }
        stringValue = ("".equals(stringValue)) ? null : stringValue;

        expect.that(stringValue).isEqualTo(expectedValue);
    }

    private void compareWithExpectedAttributes(
            ExifInterface exifInterface, ExpectedAttributes expectedAttributes, String verboseTag)
            throws IOException {
        if (VERBOSE) {
            printExifTagsAndValues(verboseTag, exifInterface);
        }
        // Checks a thumbnail image.
        expect.that(exifInterface.hasThumbnail()).isEqualTo(expectedAttributes.hasThumbnail);
        if (expectedAttributes.hasThumbnail) {
            expectThumbnailGettersSelfConsistentAndMatchExpectedValues(
                    expectedAttributes, exifInterface);
        }

        // Checks GPS information.
        double[] latLong = exifInterface.getLatLong();
        if (expectedAttributes.hasLatLong) {
            expect.that(latLong)
                    .usingExactEquality()
                    .containsExactly(
                            expectedAttributes.computedLatitude,
                            expectedAttributes.computedLongitude)
                    .inOrder();
            expect.that(exifInterface.hasAttribute(ExifInterface.TAG_GPS_LATITUDE)).isTrue();
            expect.that(exifInterface.hasAttribute(ExifInterface.TAG_GPS_LONGITUDE)).isTrue();
        } else {
            expect.that(latLong).isNull();
            expect.that(exifInterface.hasAttribute(ExifInterface.TAG_GPS_LATITUDE)).isFalse();
            expect.that(exifInterface.hasAttribute(ExifInterface.TAG_GPS_LONGITUDE)).isFalse();
        }
        expect.that(exifInterface.getAltitude(.0)).isEqualTo(expectedAttributes.computedAltitude);

        // Checks values.
        expectStringTag(exifInterface, ExifInterface.TAG_MAKE, expectedAttributes.make);
        expectStringTag(exifInterface, ExifInterface.TAG_MODEL, expectedAttributes.model);
        expect.that(exifInterface.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0))
                .isEqualTo(expectedAttributes.aperture);
        expectStringTag(
                exifInterface,
                ExifInterface.TAG_DATETIME_ORIGINAL,
                expectedAttributes.dateTimeOriginal);
        expect.that(exifInterface.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0))
                .isEqualTo(expectedAttributes.exposureTime);
        expectStringTag(
                exifInterface, ExifInterface.TAG_FOCAL_LENGTH, expectedAttributes.focalLength);
        expectStringTag(
                exifInterface, ExifInterface.TAG_GPS_ALTITUDE, expectedAttributes.gpsAltitude);
        expectStringTag(
                exifInterface,
                ExifInterface.TAG_GPS_ALTITUDE_REF,
                expectedAttributes.gpsAltitudeRef);
        expectStringTag(
                exifInterface, ExifInterface.TAG_GPS_DATESTAMP, expectedAttributes.gpsDatestamp);
        expectStringTag(
                exifInterface, ExifInterface.TAG_GPS_LATITUDE, expectedAttributes.gpsLatitude);
        expectStringTag(
                exifInterface,
                ExifInterface.TAG_GPS_LATITUDE_REF,
                expectedAttributes.gpsLatitudeRef);
        expectStringTag(
                exifInterface, ExifInterface.TAG_GPS_LONGITUDE, expectedAttributes.gpsLongitude);
        expectStringTag(
                exifInterface,
                ExifInterface.TAG_GPS_LONGITUDE_REF,
                expectedAttributes.gpsLongitudeRef);
        expectStringTag(
                exifInterface,
                ExifInterface.TAG_GPS_PROCESSING_METHOD,
                expectedAttributes.gpsProcessingMethod);
        expectStringTag(
                exifInterface, ExifInterface.TAG_GPS_TIMESTAMP, expectedAttributes.gpsTimestamp);
        expect.that(exifInterface.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0))
                .isEqualTo(expectedAttributes.imageLength);
        expect.that(exifInterface.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0))
                .isEqualTo(expectedAttributes.imageWidth);
        expectStringTag(
                exifInterface, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, expectedAttributes.iso);
        expect.that(exifInterface.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
                .isEqualTo(expectedAttributes.orientation);
        expect.that(exifInterface.getAttributeInt(ExifInterface.TAG_PIXEL_Y_DIMENSION, 0))
                .isEqualTo(expectedAttributes.pixelYDimension);

        // ExifInterface.TAG_XMP is documented as type byte[], so we access it using
        // getAttributeBytes instead of getAttribute, which would unavoidably convert it to an
        // ASCII string.
        //
        // The XMP spec (part 1, section 7.1) doesn't enforce a specific character encoding, but
        // part 3 requires that UTF-8 is used in the following formats supported by ExifInterface:
        // * DNG and other raw formats (as TIFF, section 3.2.3.1)
        // * JPEG (table 6)
        // * PNG (table 9)
        // * HEIF (as MP4, section 1.2.7.1)
        //
        // The WebP spec doesn't seem to specify the character encoding for XMP, so we assume UTF-8
        // here too.
        String xmp =
                exifInterface.hasAttribute(ExifInterface.TAG_XMP)
                        ? new String(
                                exifInterface.getAttributeBytes(ExifInterface.TAG_XMP),
                                Charsets.UTF_8)
                        : null;
        expect.that(xmp)
                .isEqualTo(expectedAttributes.getXmp(getApplicationContext().getResources()));
    }

    private void readFromStandaloneDataWithExif(
            File imageFile, ExpectedAttributes expectedAttributes) throws IOException {
        String verboseTag = imageFile.getName();

        byte[] exifBytes;
        try (FileInputStream fis = new FileInputStream(imageFile)) {
            // Skip the following marker bytes (0xff, 0xd8, 0xff, 0xe1)
            ByteStreams.skipFully(fis, 4);
            // Read the value of the length of the exif data
            short length = readShort(fis);
            exifBytes = new byte[length];
            ByteStreams.readFully(fis, exifBytes);
        }

        ByteArrayInputStream bin = new ByteArrayInputStream(exifBytes);
        ExifInterface exifInterface =
                new ExifInterface(bin, ExifInterface.STREAM_TYPE_EXIF_DATA_ONLY);
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
    }

    private void testExifInterfaceCommon(File imageFile, ExpectedAttributes expectedAttributes)
            throws IOException {
        String verboseTag = imageFile.getName();

        // Creates via file.
        ExifInterface exifInterface = new ExifInterface(imageFile);
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);

        // Creates via path.
        exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);

        // Creates via InputStream.
        try (InputStream in =
                new BufferedInputStream(new FileInputStream(imageFile.getAbsolutePath()))) {
            exifInterface = new ExifInterface(in);
            compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        }

        FileDescriptor fd = null;
        try {
            fd = Os.open(imageFile.getAbsolutePath(), OsConstants.O_RDONLY,
                    OsConstants.S_IRWXU);
            exifInterface = new ExifInterface(fd);
            compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        } catch (Exception e) {
            throw new IOException("Failed to open file descriptor", e);
        } finally {
            closeQuietly(fd);
        }
    }

    /**
     * Asserts (using {@link #expect}) that {@link ExifInterface#getThumbnailRange()} and {@link
     * ExifInterface#getAttributeRange(String)} return ranges that match {@code expectedAttributes}
     * and that can be used to directly read the underlying value from the file (which then also
     * matches {@code expectedAttributes}.
     */
    private void testExifInterfaceRange(File imageFile, ExpectedAttributes expectedAttributes)
            throws IOException {
        ExifInterface exifInterface = new ExifInterface(imageFile);

        if (exifInterface.hasThumbnail()) {
            long[] thumbnailRange = exifInterface.getThumbnailRange();
            expect.that(thumbnailRange)
                    .asList()
                    .containsExactly(
                            expectedAttributes.thumbnailOffset, expectedAttributes.thumbnailLength)
                    .inOrder();
            expectThumbnailMatchesFileBytes(imageFile, exifInterface, expectedAttributes);
        } else {
            expect.that(exifInterface.getThumbnailRange()).isNull();
        }

        if (exifInterface.hasAttribute(ExifInterface.TAG_MAKE)) {
            long[] makeRange = exifInterface.getAttributeRange(ExifInterface.TAG_MAKE);
            expect.that(makeRange)
                    .asList()
                    .containsExactly(expectedAttributes.makeOffset, expectedAttributes.makeLength)
                    .inOrder();
            try (InputStream in =
                    new BufferedInputStream(new FileInputStream(imageFile.getAbsolutePath()))) {
                ByteStreams.skipFully(in, makeRange[0]);
                byte[] makeBytes = new byte[Ints.checkedCast(makeRange[1])];
                ByteStreams.readFully(in, makeBytes);
                int nullIndex = -1;
                for (int i = 0; i < makeBytes.length; i++) {
                    if (makeBytes[i] == 0) {
                        nullIndex = i;
                        break;
                    }
                }
                assertThat(nullIndex).isAtLeast(0);
                String makeString = new String(makeBytes, 0, nullIndex, Charsets.US_ASCII);
                expect.that(makeString).isEqualTo(expectedAttributes.make);
            }
        } else {
            expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_MAKE)).isNull();
        }

        if (exifInterface.hasAttribute(ExifInterface.TAG_XMP)) {
            long[] xmpRange = exifInterface.getAttributeRange(ExifInterface.TAG_XMP);
            expect.that(xmpRange)
                    .asList()
                    .containsExactly(expectedAttributes.xmpOffset, expectedAttributes.xmpLength)
                    .inOrder();
            try (InputStream in =
                    new BufferedInputStream(new FileInputStream(imageFile.getAbsolutePath()))) {
                ByteStreams.skipFully(in, xmpRange[0]);
                byte[] xmpBytes = new byte[Ints.checkedCast(xmpRange[1])];
                ByteStreams.readFully(in, xmpBytes);
                String xmpData = new String(xmpBytes, Charset.forName("UTF-8"));
                expect.that(xmpData)
                        .isEqualTo(
                                expectedAttributes.getXmp(getApplicationContext().getResources()));
            }
        } else {
            expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_XMP)).isNull();
        }

        if (exifInterface.hasAttribute(ExifInterface.TAG_GPS_LATITUDE)) {
            expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_GPS_LATITUDE))
                    .asList()
                    .containsExactly(
                            expectedAttributes.gpsLatitudeOffset,
                            expectedAttributes.gpsLatitudeLength)
                    .inOrder();
            // TODO: Add code for retrieving raw latitude data using offset and length
        } else {
            expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_GPS_LATITUDE)).isNull();
        }
    }

    /**
     * Copies {@code srcFile} to a new location, modifies the Exif data, and asserts the resulting
     * file has the expected modifications.
     *
     * @param srcFile The file to copy and make changes to.
     * @param expectedAttributes The expected Exif values already present in {@code srcFile}, or
     *     {@code null} if none are present.
     */
    private void testWritingExif(File srcFile, @Nullable ExpectedAttributes expectedAttributes)
            throws IOException {
        expectSavingWithNoModificationsLeavesImageIntact(srcFile, expectedAttributes);

        expectSavingPersistsModifications(ExifInterface::new, srcFile, expectedAttributes);

        // Creates via FileDescriptor.
        AtomicReference<FileDescriptor> fileDescriptor = new AtomicReference<>();
        ExifInterfaceFactory createFromFileDescriptor =
                f -> {
                    try {
                        fileDescriptor.set(
                                Os.open(
                                        f.getAbsolutePath(),
                                        OsConstants.O_RDWR,
                                        OsConstants.S_IRWXU));
                    } catch (ErrnoException e) {
                        throw new IOException("Failed to open file descriptor", e);
                    }
                    return new ExifInterface(fileDescriptor.get());
                };
        try {
            expectSavingPersistsModifications(
                    createFromFileDescriptor, srcFile, expectedAttributes);
        } finally {
            closeQuietly(fileDescriptor.get());
        }
    }

    private void expectSavingWithNoModificationsLeavesImageIntact(
            File srcFile, @Nullable ExpectedAttributes expectedAttributes) throws IOException {
        File imageFile = clone(srcFile);
        String verboseTag = imageFile.getName();
        ExifInterface exifInterface = new ExifInterface(imageFile.getAbsolutePath());

        exifInterface.saveAttributes();

        exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        if (expectedAttributes != null) {
            compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        }
        expectBitmapsEquivalent(srcFile, imageFile);
        assertSecondSaveProducesIdenticalFile(imageFile);
    }

    private void expectSavingPersistsModifications(
            ExifInterfaceFactory exifInterfaceFactory,
            File srcFile,
            @Nullable ExpectedAttributes expectedAttributes)
            throws IOException {
        File imageFile = clone(srcFile);
        String verboseTag = imageFile.getName();

        ExifInterface exifInterface = exifInterfaceFactory.create(imageFile);
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, "abc");
        exifInterface.setAttribute(ExifInterface.TAG_XMP, TEST_XMP);
        // Check expected modifications are visible without saving to disk (but offsets are now
        // unknown).
        expect.that(exifInterface.getAttribute(ExifInterface.TAG_MAKE)).isEqualTo("abc");
        expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_MAKE))
                .isEqualTo(new long[] {-1, 4});
        byte[] expectedXmpBytes = TEST_XMP.getBytes(Charsets.UTF_8);
        expect.that(exifInterface.getAttributeBytes(ExifInterface.TAG_XMP))
                .isEqualTo(expectedXmpBytes);
        expect.that(exifInterface.getAttributeRange(ExifInterface.TAG_XMP))
                .isEqualTo(new long[] {-1, expectedXmpBytes.length});

        exifInterface.saveAttributes();

        ExpectedAttributes.Builder expectedAttributesBuilder =
                expectedAttributes != null
                        ? expectedAttributes.buildUpon()
                        : new ExpectedAttributes.Builder();
        expectedAttributes =
                expectedAttributesBuilder.setMake("abc").clearXmp().setXmp(TEST_XMP).build();

        // Check expected modifications are visible without re-parsing the file.
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        if (expectedAttributes.hasThumbnail) {
            expectThumbnailGettersSelfConsistentAndMatchExpectedValues(
                    expectedAttributes, exifInterface);
            // TODO: Check bitmap offset/length match underlying file before re-parsing (requires
            //  relaxing preconditions of ExifInterface.getThumbnailRange()).
        }

        // Re-parse the file to confirm the changes are persisted to disk, and the resulting file
        // can still be parsed as an image.
        exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        expectBitmapsEquivalent(srcFile, imageFile);
        if (expectedAttributes.hasThumbnail) {
            expectThumbnailGettersSelfConsistentAndMatchExpectedValues(
                    expectedAttributes, exifInterface);
            expectThumbnailMatchesFileBytes(imageFile, exifInterface, expectedAttributes);
        }

        // Clear the properties we overwrote to check passing null results in clearing.
        exifInterface.setAttribute(ExifInterface.TAG_MAKE, null);
        exifInterface.setAttribute(ExifInterface.TAG_XMP, null);

        expectedAttributes = expectedAttributesBuilder.setMake(null).clearXmp().build();
        // Check expected modifications are visible without saving to disk.
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);

        // Check expected modifications are visible without re-parsing the file.
        exifInterface.saveAttributes();
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
        // Re-parse the file to confirm the changes are persisted to disk
        exifInterface = new ExifInterface(imageFile.getAbsolutePath());
        compareWithExpectedAttributes(exifInterface, expectedAttributes, verboseTag);
    }

    private void readFromFilesWithExif(File imageFile, ExpectedAttributes expectedAttributes)
            throws IOException {

        // Test for reading from external data storage.
        testExifInterfaceCommon(imageFile, expectedAttributes);

        // Test for checking expected range by retrieving raw data with given offset and length.
        testExifInterfaceRange(imageFile, expectedAttributes);
    }

    /**
     * Asserts (using {@link #expect}) that {@link ExifInterface#getThumbnail()}, {@link
     * ExifInterface#getThumbnailBytes()}, and {@link ExifInterface#getThumbnailBitmap()} all return
     * self-consistent values that can be parsed by {@link BitmapFactory#decodeByteArray(byte[],
     * int, int)} and match the bitmap values in {@code expectedAttributes}.
     */
    private void expectThumbnailGettersSelfConsistentAndMatchExpectedValues(
            ExpectedAttributes expectedAttributes, ExifInterface exifInterface) {
        byte[] thumbnail = exifInterface.getThumbnail();
        byte[] thumbnailBytes = exifInterface.getThumbnailBytes();
        expect.that(thumbnail).isEqualTo(thumbnailBytes);
        expect.that(thumbnail.length).isEqualTo(expectedAttributes.thumbnailLength);

        Bitmap thumbnailBitmap = exifInterface.getThumbnailBitmap();
        expect.that(thumbnailBitmap.getWidth()).isEqualTo(expectedAttributes.thumbnailWidth);
        expect.that(thumbnailBitmap.getHeight()).isEqualTo(expectedAttributes.thumbnailHeight);
        expectBitmapsEquivalent(
                BitmapFactory.decodeByteArray(thumbnail, 0, thumbnail.length), thumbnailBitmap);
    }

    /**
     * Asserts (using {@link #expect}) that {@link ExifInterface#getThumbnailRange()} can be used to
     * read the bytes for a {@link Bitmap} directly from {@code file} and the result matches both
     * {@link ExifInterface#getThumbnailBitmap()} and the bitmap metadata in {@code
     * expectedAttributes}.
     */
    private void expectThumbnailMatchesFileBytes(
            File file, ExifInterface exifInterface, ExpectedAttributes expectedAttributes)
            throws IOException {
        byte[] thumbnailBytesFromFile;
        try (BufferedInputStream inputStream = new BufferedInputStream(new FileInputStream(file))) {
            long[] thumbnailRange = exifInterface.getThumbnailRange();
            ByteStreams.skipFully(inputStream, thumbnailRange[0]);
            thumbnailBytesFromFile = new byte[Ints.checkedCast(thumbnailRange[1])];
            ByteStreams.readFully(inputStream, thumbnailBytesFromFile);
        }
        Bitmap thumbnailBitmapFromFile =
                BitmapFactory.decodeByteArray(
                        thumbnailBytesFromFile, 0, thumbnailBytesFromFile.length);
        expect.that(thumbnailBitmapFromFile.getWidth())
                .isEqualTo(expectedAttributes.thumbnailWidth);
        expect.that(thumbnailBitmapFromFile.getHeight())
                .isEqualTo(expectedAttributes.thumbnailHeight);

        expectBitmapsEquivalent(thumbnailBitmapFromFile, exifInterface.getThumbnailBitmap());
    }

    private void closeQuietly(FileDescriptor fd) {
        if (fd != null) {
            try {
                Os.close(fd);
            } catch (RuntimeException rethrown) {
                throw rethrown;
            } catch (Exception ignored) {
            }
        }
    }

    private ExifInterface createTestExifInterface() throws IOException {
        return ExifInterfaceTestUtil.createTestExifInterface(tempFolder);
    }

    private short readShort(InputStream is) throws IOException {
        int ch1 = is.read();
        int ch2 = is.read();
        if ((ch1 | ch2) < 0) {
            throw new EOFException();
        }
        return (short) ((ch1 << 8) + (ch2));
    }

    /**
     * Asserts (using {@link #expect}) that {@code expectedImageFile} and {@code actualImageFile}
     * can be decoded by {@link BitmapFactory} and the results have the same metadata such as width,
     * height, and MIME type.
     *
     * <p>The assertion is skipped if the test is running on an API level where {@link
     * BitmapFactory} is known not to support the image format of {@code expectedImageFile} (as
     * determined by file extension).
     *
     * <p>This does not check the image itself for similarity/equality.
     */
    private void expectBitmapsEquivalent(File expectedImageFile, File actualImageFile) {
        if (Build.VERSION.SDK_INT < 26
                && expectedImageFile.getName().equals(WEBP_WITHOUT_EXIF_WITH_ANIM_DATA)) {
            // BitmapFactory can't parse animated WebP files on API levels before 26: b/259964971
            return;
        }
        BitmapFactory.Options expectedOptions = new BitmapFactory.Options();
        Bitmap expectedBitmap = Objects.requireNonNull(
                decodeBitmap(expectedImageFile, expectedOptions));
        BitmapFactory.Options actualOptions = new BitmapFactory.Options();
        Bitmap actualBitmap = Objects.requireNonNull(decodeBitmap(actualImageFile, actualOptions));
        expect.that(actualOptions.outWidth).isEqualTo(expectedOptions.outWidth);
        expect.that(actualOptions.outHeight).isEqualTo(expectedOptions.outHeight);
        expect.that(actualOptions.outMimeType).isEqualTo(expectedOptions.outMimeType);

        expectBitmapsEquivalent(expectedBitmap, actualBitmap);
    }

    /**
     * Asserts (using {@link #expect}) that {@code expected} and {@code actual} have the same width,
     * height and alpha presence.
     *
     * <p>This does not check the image itself for similarity/equality.
     */
    private void expectBitmapsEquivalent(Bitmap expected, Bitmap actual) {
        expect.that(actual.getWidth()).isEqualTo(expected.getWidth());
        expect.that(actual.getHeight()).isEqualTo(expected.getHeight());
        expect.that(actual.hasAlpha()).isEqualTo(expected.hasAlpha());
    }

    /**
     * Equivalent to {@link BitmapFactory#decodeFile(String, BitmapFactory.Options)} but uses a
     * {@link BufferedInputStream} to avoid violating
     * {@link StrictMode.ThreadPolicy.Builder#detectUnbufferedIo()}.
     */
    private static Bitmap decodeBitmap(File file, BitmapFactory.Options options) {
        try (BufferedInputStream inputStream = new BufferedInputStream(new FileInputStream(file))) {
            return BitmapFactory.decodeStream(inputStream, /* outPadding= */ null, options);
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Asserts that saving the file the second time (without modifying any attributes) produces
     * exactly the same bytes as the first save. The first save (with no modifications) is
     * expected to (possibly) change the file bytes because {@link ExifInterface} may
     * move/reformat the Exif block within the file, but the second save should not make further
     * modifications.
     */
    private void assertSecondSaveProducesIdenticalFile(File imageFileAfterOneSave)
            throws IOException {
        File imageFileAfterTwoSaves = clone(imageFileAfterOneSave);
        ExifInterface exifInterface = new ExifInterface(imageFileAfterTwoSaves.getAbsolutePath());
        exifInterface.saveAttributes();
        if (imageFileAfterOneSave.getAbsolutePath().endsWith(".png")
                || imageFileAfterOneSave.getAbsolutePath().endsWith(".webp")) {
            // PNG and (some) WebP files are (surprisingly) modified between the first and second
            // save (b/249097443), so we check the difference between second and third save instead.
            File imageFileAfterThreeSaves = clone(imageFileAfterTwoSaves);
            exifInterface = new ExifInterface(imageFileAfterThreeSaves.getAbsolutePath());
            exifInterface.saveAttributes();
            assertFileContentsEqual(imageFileAfterTwoSaves, imageFileAfterThreeSaves);
        } else {
            assertFileContentsEqual(imageFileAfterOneSave, imageFileAfterTwoSaves);
        }
    }

    private void assertFileContentsEqual(File expectedImageFile, File actualImageFile)
            throws IOException {
        byte[] expectedBytes = Files.toByteArray(expectedImageFile);
        byte[] actualBytes = Files.toByteArray(actualImageFile);
        assertThat(actualBytes).isEqualTo(expectedBytes);
    }

    private File clone(File original) throws IOException {
        File cloned = tempFolder.newFile(System.nanoTime() + "_" + original.getName());
        Files.copy(original, cloned);
        return cloned;
    }

    private File copyFromResourceToFile(int resourceId, String filename) throws IOException {
        File file = tempFolder.newFile(filename);
        ExifInterfaceTestUtil.copyFromResourceToFile(resourceId, file);
        return file;
    }

    /**
     * Returns whether the given extended-format WebP file has the XMP flag (bit 2) set in its
     * {@code 'VP8X'} chunk.
     */
    private static boolean hasVp8xXmpFlag(byte[] imageBytes) {
        // Offset 12 is the first chunk FourCC (after the 12-byte RIFF/WEBP header). Offset 20 is
        // the flags byte of the 'VP8X' chunk (after its 8-byte chunk header), where bit 2
        // indicates the presence of an 'XMP ' chunk.
        return imageBytes.length > 20
                && Arrays.equals(
                        Arrays.copyOfRange(imageBytes, 12, 16), "VP8X".getBytes(Charsets.US_ASCII))
                && (imageBytes[20] & ExifInterface.WEBP_VP8X_XMP_FLAG) != 0;
    }

    /**
     * An operation that can be applied to an {@link ExifInterface} instance.
     *
     * <p>We would use java.util.Consumer but it's not available before API 24, and there's no Guava
     * equivalent.
     */
    private interface ExifInterfaceOperation {
        void applyTo(ExifInterface exifInterface);
    }

    /**
     * A functional interface to construct an {@link ExifInterface} instance from a {@link File}.
     */
    private interface ExifInterfaceFactory {
        ExifInterface create(File file) throws IOException;
    }
}
