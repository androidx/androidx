/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.camera.core.impl.utils;

import static com.google.common.truth.Truth.assertThat;
import static com.google.common.truth.Truth.assertWithMessage;

import android.location.Location;
import android.os.SystemClock;

import androidx.exifinterface.media.ExifInterface;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.internal.DoNotInstrument;
import org.robolectric.shadows.ShadowLog;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RunWith(RobolectricTestRunner.class)
@DoNotInstrument
@Config(sdk = {Config.ALL_SDKS},
        instrumentedPackages = { "androidx.camera.core.impl.utils" })
public class ExifTest {
    private static final InputStream FAKE_INPUT_STREAM =
            new InputStream() {
                @Override
                public int read() {
                    return 0;
                }
            };
    private Exif mExif;

    @Before
    public void setup() throws Exception {
        ShadowLog.stream = System.out;
        mExif = Exif.createFromInputStream(FAKE_INPUT_STREAM);
    }

    @Test
    public void defaultsAreExpectedValues() {
        assertThat(mExif.getRotation()).isEqualTo(0);
        assertThat(mExif.isFlippedHorizontally()).isFalse();
        assertThat(mExif.isFlippedVertically()).isFalse();
        assertThat(mExif.getTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);
        assertThat(mExif.getLocation()).isNull();
        assertThat(mExif.getDescription()).isNull();
    }

    @Test
    public void rotateProducesCorrectRotation() {
        assertThat(mExif.getRotation()).isEqualTo(0);
        mExif.rotate(90);
        assertThat(mExif.getRotation()).isEqualTo(90);
        mExif.rotate(90);
        assertThat(mExif.getRotation()).isEqualTo(180);
        mExif.rotate(90);
        assertThat(mExif.getRotation()).isEqualTo(270);
        mExif.rotate(90);
        assertThat(mExif.getRotation()).isEqualTo(0);
        mExif.rotate(-90);
        assertThat(mExif.getRotation()).isEqualTo(270);
        mExif.rotate(360);
        assertThat(mExif.getRotation()).isEqualTo(270);
        mExif.rotate(500 * 360 - 90);
        assertThat(mExif.getRotation()).isEqualTo(180);
    }

    @Test
    public void orientationCanBeSet() {
        int setOrientation = 90;

        mExif.setOrientation(setOrientation);

        assertThat(mExif.getOrientation()).isEqualTo(setOrientation);
    }

    @Test
    public void flipHorizontallyWillToggle() {
        assertThat(mExif.isFlippedHorizontally()).isFalse();
        mExif.flipHorizontally();
        assertThat(mExif.isFlippedHorizontally()).isTrue();
        mExif.flipHorizontally();
        assertThat(mExif.isFlippedHorizontally()).isFalse();
    }

    @Test
    public void flipVerticallyWillToggle() {
        assertThat(mExif.isFlippedVertically()).isFalse();
        mExif.flipVertically();
        assertThat(mExif.isFlippedVertically()).isTrue();
        mExif.flipVertically();
        assertThat(mExif.isFlippedVertically()).isFalse();
    }

    @Test
    public void flipAndRotateUpdatesHorizontalAndVerticalFlippedState() {
        assertThat(mExif.getRotation()).isEqualTo(0);
        assertThat(mExif.isFlippedHorizontally()).isFalse();
        assertThat(mExif.isFlippedVertically()).isFalse();

        mExif.rotate(-90);
        assertThat(mExif.getRotation()).isEqualTo(270);

        mExif.flipHorizontally();
        assertThat(mExif.getRotation()).isEqualTo(90);
        assertThat(mExif.isFlippedVertically()).isTrue();

        mExif.flipVertically();
        assertThat(mExif.getRotation()).isEqualTo(90);
        assertThat(mExif.isFlippedHorizontally()).isFalse();
        assertThat(mExif.isFlippedVertically()).isFalse();

        mExif.rotate(90);
        assertThat(mExif.getRotation()).isEqualTo(180);

        mExif.flipVertically();
        assertThat(mExif.getRotation()).isEqualTo(0);
        assertThat(mExif.isFlippedHorizontally()).isTrue();
        assertThat(mExif.isFlippedVertically()).isFalse();

        mExif.flipHorizontally();
        assertThat(mExif.getRotation()).isEqualTo(0);
        assertThat(mExif.isFlippedHorizontally()).isFalse();
        assertThat(mExif.isFlippedVertically()).isFalse();
    }

    @Test
    public void timestampCanBeAttachedAndRemoved() {
        assertThat(mExif.getTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);

        mExif.attachTimestamp();
        assertThat(mExif.getTimestamp()).isNotEqualTo(Exif.INVALID_TIMESTAMP);

        mExif.removeTimestamp();
        assertThat(mExif.getTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);
    }

    @Test
    public void attachedTimestampUsesSystemWallTime() {
        long beforeTimestamp = SystemClock.uptimeMillis();
        ShadowSystemClock.advanceBy(100, TimeUnit.MILLISECONDS);

        mExif.attachTimestamp();
        ShadowSystemClock.advanceBy(100, TimeUnit.MILLISECONDS);
        long afterTimestamp = SystemClock.uptimeMillis();

        // Check that the attached timestamp is in the closed range [beforeTimestamp,
        // afterTimestamp].
        long attachedTimestamp = mExif.getTimestamp();
        assertThat(attachedTimestamp).isAtLeast(beforeTimestamp);
        assertThat(attachedTimestamp).isAtMost(afterTimestamp);
    }

    @Test
    public void locationCanBeAttachedAndRemoved() {
        assertThat(mExif.getLocation()).isNull();

        Location location = new Location("TEST");
        location.setLatitude(22.3);
        location.setLongitude(114);
        location.setTime(System.currentTimeMillis() / 1000 * 1000);
        mExif.attachLocation(location);
        assertThat(location.toString()).isEqualTo(mExif.getLocation().toString());

        mExif.removeLocation();
        assertThat(mExif.getLocation()).isNull();
    }

    @Test
    public void locationWithAltitudeCanBeAttached() {
        Location location = new Location("TEST");
        location.setLatitude(22.3);
        location.setLongitude(114);
        location.setTime(System.currentTimeMillis() / 1000 * 1000);
        location.setAltitude(5.0);
        mExif.attachLocation(location);
        assertThat(location.toString()).isEqualTo(mExif.getLocation().toString());
    }

    @Test
    public void locationWithSpeedCanBeAttached() {
        Location location = new Location("TEST");
        location.setLatitude(22.3);
        location.setLongitude(114);
        location.setTime(System.currentTimeMillis() / 1000 * 1000);
        location.setSpeed(5.0f);
        mExif.attachLocation(location);
        // Location loses precision when set through attachLocation(), so check the locations are
        // roughly equal first
        Location exifLocation = mExif.getLocation();
        assertThat(location.getSpeed()).isWithin(0.01f).of(exifLocation.getSpeed());
    }

    @Test
    public void descriptionCanBeAttachedAndRemoved() {
        assertThat(mExif.getDescription()).isNull();

        mExif.setDescription("Hello World");
        assertThat(mExif.getDescription()).isEqualTo("Hello World");

        mExif.setDescription(null);
        assertThat(mExif.getDescription()).isNull();
    }

    @Test
    public void saveUpdatesLastModifiedTimestampUnlessRemoved() {
        assertThat(mExif.getLastModifiedTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);

        try {
            mExif.save();
        } catch (IOException e) {
            // expected
        }

        assertThat(mExif.getLastModifiedTimestamp()).isNotEqualTo(Exif.INVALID_TIMESTAMP);

        // removeTimestamp should also be clearing the last modified timestamp
        mExif.removeTimestamp();
        assertThat(mExif.getLastModifiedTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);

        // Even when saving again
        try {
            mExif.save();
        } catch (IOException e) {
            // expected
        }

        assertThat(mExif.getLastModifiedTimestamp()).isEqualTo(Exif.INVALID_TIMESTAMP);
    }

    @Test
    public void rotateCounterClockwiseInvertsClockwiseForAllOrientations() {
        int[] orientations = {
            ExifInterface.ORIENTATION_NORMAL,
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL,
            ExifInterface.ORIENTATION_ROTATE_180,
            ExifInterface.ORIENTATION_FLIP_VERTICAL,
            ExifInterface.ORIENTATION_TRANSPOSE,
            ExifInterface.ORIENTATION_ROTATE_90,
            ExifInterface.ORIENTATION_TRANSVERSE,
            ExifInterface.ORIENTATION_ROTATE_270,
        };
        for (int orientation : orientations) {
            mExif.setOrientation(orientation);
            mExif.rotate(90);
            mExif.rotate(-90);
            assertWithMessage("orientation=" + orientation)
                    .that(mExif.getOrientation())
                    .isEqualTo(orientation);
        }

        mExif.setOrientation(ExifInterface.ORIENTATION_ROTATE_270);
        mExif.rotate(-90);
        assertThat(mExif.getOrientation()).isEqualTo(ExifInterface.ORIENTATION_ROTATE_180);

        mExif.setOrientation(ExifInterface.ORIENTATION_UNDEFINED);
        mExif.rotate(-180);
        assertThat(mExif.getOrientation()).isEqualTo(ExifInterface.ORIENTATION_ROTATE_180);

        mExif.setOrientation(ExifInterface.ORIENTATION_UNDEFINED);
        mExif.rotate(-270);
        assertThat(mExif.getOrientation()).isEqualTo(ExifInterface.ORIENTATION_ROTATE_90);
    }

    @Test
    public void subSecondTimestampsAreZeroPaddedAndRightPadded() throws InterruptedException {
        ExifInterface exifInterface = mExif.getExifInterface();

        // SystemClock is monotonic from 100 ms in Robolectric; test negative timestamps directly.
        assertThat(Exif.formatSubSeconds(-995L)).isEqualTo("005");
        assertThat(Exif.formatSubSeconds(-1000L)).isEqualTo("000");
        assertThat(Exif.formatSubSeconds(-1L)).isEqualTo("999");
        assertThat(Exif.formatSubSeconds(Long.MIN_VALUE)).isEqualTo("192");

        // Verify DST fall-back overlap before advancing past 1700000000000L (clock is monotonic),
        // on a fresh thread so ThreadLocal DATETIME_FORMAT initializes with America/Los_Angeles.
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            for (long dstInstant : new long[] {1699173000050L, 1699176600050L}) {
                assertThat(SystemClock.setCurrentTimeMillis(dstInstant)).isTrue();
                runOnFreshThread(
                        () -> {
                            mExif.attachTimestamp();
                            assertThat(
                                            exifInterface.getAttribute(
                                                    ExifInterface.TAG_SUBSEC_TIME_ORIGINAL))
                                    .isEqualTo("050");
                        });
            }
        } finally {
            TimeZone.setDefault(previous);
        }

        long baseSeconds = 1700000000000L;
        for (int millis : new int[] {0, 5, 50, 500}) {
            long expected = baseSeconds + millis;
            String expectedSubSec = String.format(Locale.US, "%03d", millis);
            assertThat(SystemClock.setCurrentTimeMillis(expected)).isTrue();

            mExif.attachTimestamp();
            assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL))
                    .isEqualTo(expectedSubSec);
            assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBSEC_TIME_DIGITIZED))
                    .isEqualTo(expectedSubSec);
            assertThat(mExif.getTimestamp()).isEqualTo(expected);

            try {
                mExif.save();
            } catch (IOException e) {
                // expected for InputStream-backed Exif
            }
            assertThat(exifInterface.getAttribute(ExifInterface.TAG_SUBSEC_TIME))
                    .isEqualTo(expectedSubSec);
            assertThat(mExif.getLastModifiedTimestamp()).isEqualTo(expected);
        }

        long parseBaseSeconds = baseSeconds + 1000L;
        assertThat(SystemClock.setCurrentTimeMillis(parseBaseSeconds)).isTrue();
        mExif.attachTimestamp();
        try {
            mExif.save();
        } catch (IOException e) {
            // expected for InputStream-backed Exif
        }
        Map<String, Long> cases = new LinkedHashMap<>();
        cases.put(null, 0L);
        cases.put("", 0L);
        cases.put("   ", 0L);
        cases.put("5", 500L);
        cases.put(" 5", 500L);
        cases.put("5 ", 500L);
        cases.put("05", 50L);
        cases.put("005", 5L);
        cases.put("50", 500L);
        cases.put("1000", 100L);
        cases.put("123456", 123L);
        cases.put("123999", 123L);
        cases.put("99999999999999999999", 999L);
        cases.put("1 2", 0L);
        cases.put("-5", 0L);
        cases.put("+5", 0L);
        cases.put("abc", 0L);
        cases.put("12a", 0L);
        cases.put("123a", 0L);
        cases.put("\u0661\u0662\u0663", 0L);
        for (Map.Entry<String, Long> entry : cases.entrySet()) {
            exifInterface.setAttribute(ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, entry.getKey());
            exifInterface.setAttribute(ExifInterface.TAG_SUBSEC_TIME, entry.getKey());
            assertWithMessage("subSec=" + entry.getKey())
                    .that(mExif.getTimestamp())
                    .isEqualTo(parseBaseSeconds + entry.getValue());
            assertWithMessage("subSec=" + entry.getKey())
                    .that(mExif.getLastModifiedTimestamp())
                    .isEqualTo(parseBaseSeconds + entry.getValue());
        }
    }

    private static void runOnFreshThread(Runnable action) throws InterruptedException {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread =
                new Thread(
                        () -> {
                            try {
                                action.run();
                            } catch (Throwable t) {
                                failure.set(t);
                            }
                        });
        thread.start();
        thread.join();
        Throwable t = failure.get();
        if (t instanceof Error) {
            throw (Error) t;
        }
        if (t instanceof RuntimeException) {
            throw (RuntimeException) t;
        }
        if (t != null) {
            throw new AssertionError(t);
        }
    }

    @Test
    public void toStringProducesNonNullString() {
        assertThat(mExif.toString()).isNotNull();
        mExif.setDescription("Hello World");
        mExif.attachTimestamp();
        Location location = new Location("TEST");
        location.setLatitude(22.3);
        location.setLongitude(114);
        location.setTime(System.currentTimeMillis() / 1000 * 1000);
        location.setAltitude(5.0);
        mExif.attachLocation(location);
        assertThat(mExif.toString()).isNotNull();
    }
}
