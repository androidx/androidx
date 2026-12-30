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

import static org.junit.Assert.assertThrows;

import android.location.Location;

import androidx.test.filters.SdkSuppress;
import androidx.test.filters.SmallTest;

import com.google.common.truth.Expect;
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
    private static final double LAT_LONG_DELTA = 1e-8;
    private static final double RATIONAL_DELTA = 0.0001;
    private static final long TEST_GPS_TIMESTAMP_MS = 1689328448000L; // 2023-07-14T09:54:32.000Z

    @Rule public final TemporaryFolder tempFolder = new TemporaryFolder();
    @Rule public final Expect expect = Expect.create();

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

    enum NonFiniteDoubleCase {
        NAN(Double.NaN),
        POSITIVE_INFINITY(Double.POSITIVE_INFINITY),
        NEGATIVE_INFINITY(Double.NEGATIVE_INFINITY);

        final double mValue;

        NonFiniteDoubleCase(double value) {
            mValue = value;
        }
    }

    enum TinyDoubleCase {
        POSITIVE_1E_20(1e-20),
        NEGATIVE_1E_20(-1e-20),
        POSITIVE_MIN_VALUE(Double.MIN_VALUE),
        NEGATIVE_MIN_VALUE(-Double.MIN_VALUE),
        JUST_BELOW_INVERSE_MAX_LONG(Math.nextDown(1.0 / Long.MAX_VALUE)),
        NEGATIVE_JUST_BELOW_INVERSE_MAX_LONG(-Math.nextDown(1.0 / Long.MAX_VALUE));

        final double mValue;

        TinyDoubleCase(double value) {
            mValue = value;
        }
    }

    enum NonFiniteDecimalCase {
        NAN("NaN"),
        POSITIVE_INFINITY("Infinity"),
        NEGATIVE_INFINITY("-Infinity");

        final String mValue;

        NonFiniteDecimalCase(String value) {
            mValue = value;
        }
    }

    enum NegativeDecimalCase {
        NEGATIVE("-0.125"),
        NEGATIVE_TINY("-1e-20"),
        NEGATIVE_MIN_VALUE(Double.toString(-Double.MIN_VALUE)),
        NEGATIVE_JUST_BELOW_INVERSE_MAX_LONG(Double.toString(-Math.nextDown(1.0 / Long.MAX_VALUE)));

        final String mValue;

        NegativeDecimalCase(String value) {
            mValue = value;
        }
    }

    enum NonFiniteSlashRationalCase {
        NAN_NUMERATOR("NaN/1"),
        NAN_DENOMINATOR("1/NaN"),
        POSITIVE_INFINITY_NUMERATOR("Infinity/1"),
        NEGATIVE_INFINITY_NUMERATOR("-Infinity/1"),
        POSITIVE_INFINITY_DENOMINATOR("1/Infinity"),
        NEGATIVE_INFINITY_DENOMINATOR("1/-Infinity"),
        COMMA_SEPARATED_WITH_NAN("1/2,NaN/1");

        final String mValue;

        NonFiniteSlashRationalCase(String value) {
            mValue = value;
        }
    }

    @Test
    @SmallTest
    public void testSetAltitude_nonFiniteThrowsAndDoesNotPersist(
            @TestParameter NonFiniteDoubleCase invalidCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        assertThrows(IllegalArgumentException.class, () -> exif.setAltitude(invalidCase.mValue));
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE)).isNull();
        assertThat(exif.getAttribute(ExifInterface.TAG_GPS_ALTITUDE_REF)).isNull();

        exif.setAltitude(12.5);
        assertThrows(IllegalArgumentException.class, () -> exif.setAltitude(invalidCase.mValue));
        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(12.5);
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_nonFiniteThrows(
            @TestParameter NonFiniteDoubleCase invalidCase) {
        assertThrows(
                IllegalArgumentException.class,
                () -> ExifInterface.Rational.createFromDouble(invalidCase.mValue));
    }

    @Test
    @SmallTest
    public void testRationalFromDouble_tinyValueClampsToZero(
            @TestParameter TinyDoubleCase tinyCase) {
        ExifInterface.Rational result = ExifInterface.Rational.createFromDouble(tinyCase.mValue);

        expect.that(result.numerator).isEqualTo(0);
        expect.that(result.denominator).isEqualTo(1);
    }

    @Test
    @SmallTest
    public void testSetFNumber_nonFiniteDecimalIgnored(
            @TestParameter NonFiniteDecimalCase invalidCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        exif.setAttribute(ExifInterface.TAG_F_NUMBER, "1.4");

        exif.setAttribute(ExifInterface.TAG_F_NUMBER, invalidCase.mValue);

        assertThat(exif.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo("1.4");
    }

    @Test
    @SmallTest
    public void testSetFNumber_negativeDecimalIgnored(
            @TestParameter NegativeDecimalCase invalidCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        exif.setAttribute(ExifInterface.TAG_F_NUMBER, "1.4");

        exif.setAttribute(ExifInterface.TAG_F_NUMBER, invalidCase.mValue);

        assertThat(exif.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo("1.4");
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_nonFiniteAltitudeLeavesExistingAttributesIntact(
            @TestParameter NonFiniteDoubleCase invalidCase) throws IOException {
        ExifInterface exif = createExifWithPopulatedGpsInfo(tempFolder);
        Location invalid = new Location("other");
        invalid.setLatitude(1.0);
        invalid.setLongitude(2.0);
        invalid.setAltitude(invalidCase.mValue);

        assertThrows(IllegalArgumentException.class, () -> exif.setGpsInfo(invalid));

        assertPopulatedGpsInfoUnchanged(exif);
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 34)
    public void testSetGpsInfo_nonFiniteMslAltitudeLeavesExistingAttributesIntact(
            @TestParameter NonFiniteDoubleCase invalidCase) throws IOException {
        ExifInterface exif = createExifWithPopulatedGpsInfo(tempFolder);
        Location invalid = new Location("other");
        invalid.setLatitude(1.0);
        invalid.setLongitude(2.0);
        invalid.setAltitude(100.0);
        invalid.setMslAltitudeMeters(invalidCase.mValue);

        assertThrows(IllegalArgumentException.class, () -> exif.setGpsInfo(invalid));

        assertPopulatedGpsInfoUnchanged(exif);
    }

    @Test
    @SmallTest
    @SdkSuppress(minSdkVersion = 34)
    public void testSetGpsInfo_finiteMslAltitudeIgnoresNonFiniteEllipsoidAltitude(
            @TestParameter NonFiniteDoubleCase invalidCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        Location location = new Location("gps");
        location.setLatitude(37.422);
        location.setLongitude(-122.084);
        location.setAltitude(invalidCase.mValue);
        location.setMslAltitudeMeters(72.5);

        exif.setGpsInfo(location);

        assertThat(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(72.5);
    }

    @Test
    @SmallTest
    public void testSetGpsInfo_nonFiniteSpeedLeavesExistingAttributesIntact(
            @TestParameter NonFiniteDoubleCase invalidCase) throws IOException {
        ExifInterface exif = createExifWithPopulatedGpsInfo(tempFolder);
        Location invalid = new Location("other");
        invalid.setLatitude(1.0);
        invalid.setLongitude(2.0);
        invalid.setSpeed((float) invalidCase.mValue);

        assertThrows(IllegalArgumentException.class, () -> exif.setGpsInfo(invalid));

        assertPopulatedGpsInfoUnchanged(exif);
    }

    @Test
    @SmallTest
    public void testSetRationalAttribute_nonFiniteSlashRationalIgnored(
            @TestParameter NonFiniteSlashRationalCase invalidCase) throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        exif.setAttribute(ExifInterface.TAG_F_NUMBER, "1.4");
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "50/1");
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, "-1/2");

        exif.setAttribute(ExifInterface.TAG_F_NUMBER, invalidCase.mValue);
        exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, invalidCase.mValue);
        exif.setAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE, invalidCase.mValue);

        assertThat(exif.getAttribute(ExifInterface.TAG_F_NUMBER)).isEqualTo("1.4");
        assertThat(exif.getAttribute(ExifInterface.TAG_FOCAL_LENGTH)).isEqualTo("50/1");
        assertThat(exif.getAttribute(ExifInterface.TAG_EXPOSURE_BIAS_VALUE)).isEqualTo("-1/2");
    }

    private static ExifInterface createExifWithPopulatedGpsInfo(TemporaryFolder tempFolder)
            throws IOException {
        ExifInterface exif = createTestExifInterface(tempFolder);
        Location location = new Location("gps");
        location.setLatitude(37.422);
        location.setLongitude(-122.084);
        location.setAltitude(42.5);
        location.setTime(TEST_GPS_TIMESTAMP_MS);
        exif.setGpsInfo(location);
        // Use non-default mph speed tags to verify a failing setGpsInfo() does not rewrite
        // TAG_GPS_SPEED_REF to "K" before throwing.
        exif.setAttribute(ExifInterface.TAG_GPS_SPEED_REF, ExifInterface.GPS_SPEED_MILES_PER_HOUR);
        exif.setAttribute(ExifInterface.TAG_GPS_SPEED, "60/1");
        return exif;
    }

    private void assertPopulatedGpsInfoUnchanged(ExifInterface exif) {
        expect.that(exif.getAttribute(ExifInterface.TAG_GPS_PROCESSING_METHOD)).isEqualTo("gps");
        expect.that(exif.getLatLong())
                .usingTolerance(LAT_LONG_DELTA)
                .containsExactly(37.422, -122.084)
                .inOrder();
        expect.that(exif.getAltitude(Double.NaN)).isWithin(RATIONAL_DELTA).of(42.5);
        expect.that(exif.getAttribute(ExifInterface.TAG_GPS_SPEED_REF))
                .isEqualTo(ExifInterface.GPS_SPEED_MILES_PER_HOUR);
        expect.that(exif.getAttribute(ExifInterface.TAG_GPS_SPEED)).isEqualTo("60/1");
        expect.that(exif.getGpsDateTime()).isEqualTo(TEST_GPS_TIMESTAMP_MS);
    }
}
