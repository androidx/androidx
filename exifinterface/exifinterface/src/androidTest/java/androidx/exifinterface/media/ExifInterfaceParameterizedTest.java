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

import static androidx.exifinterface.media.ExifInterfaceTestUtil.createTestExifInterface;

import static com.google.common.truth.Truth.assertThat;

import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;

import com.google.testing.junit.testparameterinjector.TestParameter;
import com.google.testing.junit.testparameterinjector.TestParameterInjector;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;

import java.io.IOException;

/** Parameterized tests for {@link ExifInterface}. */
// TODO(b/455513752): Merge back into ExifInterfaceTest and remove @SdkSuppress once a fix for
// https://github.com/google/TestParameterInjector/issues/67 is released.
@SdkSuppress(minSdkVersion = 26)
@RunWith(TestParameterInjector.class)
public class ExifInterfaceParameterizedTest {
    private static final String TEST_DATETIME = "2020:01:01 00:00:00";
    private static final long TEST_DATETIME_EPOCH_MS = 1577836800000L; // 2020-01-01T00:00:00Z

    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();

    enum MalformedOffsetTimeCase {
        EMPTY(""),
        SIGN_ONLY("+"),
        SINGLE_HOUR_DIGIT("+0"),
        HOUR_ONLY("+09"),
        MISSING_MINUTES("+09:"),
        SINGLE_MINUTE_DIGIT("+09:0"),
        EXTRA_MINUTE_DIGIT("+09:000"),
        MINUTE_OUT_OF_RANGE("+09:60"),
        NEGATIVE_MINUTE("+09:-1"),
        NEGATIVE_HOUR_AFTER_PLUS("+-1:00"),
        POSITIVE_HOUR_OUT_OF_RANGE("+15:00"),
        NEGATIVE_HOUR_OUT_OF_RANGE("-15:00"),
        MISSING_SIGN("09:00"),
        INVALID_SIGN("*09:00"),
        INVALID_SEPARATOR("+09-00"),
        DOUBLE_PLUS_HOUR("++1:00"),
        PLUS_IN_MINUTE("+09:+1"),
        PLUS_IN_HOUR_AND_MINUTE("-+1:+5"),
        EXIF_UNKNOWN_SPACES("   :  "),
        ALL_SPACES("      "),
        SIGN_WITH_SPACES("+  :  "),
        NON_DIGITS("+ab:cd");

        final String mOffset;

        MalformedOffsetTimeCase(String offset) {
            mOffset = offset;
        }
    }

    enum ValidOffsetTimeCase {
        ZERO_POSITIVE("+00:00", 0L),
        ZERO_NEGATIVE("-00:00", 0L),
        POSITIVE_UTC_PLUS_9("+09:00", -9 * 3600_000L),
        NEGATIVE_UTC_MINUS_5_30("-05:30", (5 * 60 + 30) * 60_000L),
        MAX_POSITIVE_HOUR("+14:00", -14 * 3600_000L),
        MAX_NEGATIVE_HOUR("-14:00", 14 * 3600_000L),
        MAX_MINUTE("+00:59", -59 * 60_000L);

        final String mOffset;
        final long mExpectedShiftMs;

        ValidOffsetTimeCase(String offset, long expectedShiftMs) {
            mOffset = offset;
            mExpectedShiftMs = expectedShiftMs;
        }
    }

    @Test
    @SmallTest
    public void testGetDateTime_malformedOffsetTimeIgnored(
            @TestParameter MalformedOffsetTimeCase offsetCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        exif.setAttribute(ExifInterface.TAG_DATETIME, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, offsetCase.mOffset);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offsetCase.mOffset);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offsetCase.mOffset);
        exif.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, "123");

        assertThat(exif.getDateTime()).isEqualTo(TEST_DATETIME_EPOCH_MS);
        assertThat(exif.getDateTimeOriginal()).isEqualTo(TEST_DATETIME_EPOCH_MS + 123L);
        assertThat(exif.getDateTimeDigitized()).isEqualTo(TEST_DATETIME_EPOCH_MS);
    }

    @Test
    @SmallTest
    public void testGetDateTime_validOffsetTime(@TestParameter ValidOffsetTimeCase offsetCase)
            throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        exif.setAttribute(ExifInterface.TAG_DATETIME, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, TEST_DATETIME);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME, offsetCase.mOffset);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offsetCase.mOffset);
        exif.setAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED, offsetCase.mOffset);

        long expected = TEST_DATETIME_EPOCH_MS + offsetCase.mExpectedShiftMs;
        assertThat(exif.getDateTime()).isEqualTo(expected);
        assertThat(exif.getDateTimeOriginal()).isEqualTo(expected);
        assertThat(exif.getDateTimeDigitized()).isEqualTo(expected);
    }
}
