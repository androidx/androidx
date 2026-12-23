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

package androidx.camera.video.internal.audio

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioRouting
import android.media.MediaRecorder
import android.media.MicrophoneDirection
import android.os.Build
import android.os.Handler
import androidx.camera.core.impl.Quirks
import androidx.camera.core.impl.utils.ContextUtil
import androidx.camera.core.impl.utils.executor.CameraXExecutors.directExecutor
import androidx.camera.video.internal.compat.quirk.AudioTimestampFramePositionIncorrectQuirk
import androidx.test.core.app.ApplicationProvider
import androidx.test.filters.SdkSuppress
import com.google.common.truth.Truth.assertThat
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.annotation.internal.DoNotInstrument
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.AudioDeviceInfoBuilder
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@DoNotInstrument
@Config(
    sdk = [Config.ALL_SDKS],
    shadows =
        [
            AudioStreamImplTest.ShadowAudioFormatBuilder::class,
            AudioStreamImplTest.ShadowAudioRecord::class,
            AudioStreamImplTest.ShadowAudioRecordBuilder::class,
        ],
)
class AudioStreamImplTest {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val AUDIO_SOURCE = MediaRecorder.AudioSource.CAMCORDER
        private const val CHANNEL_COUNT = 1
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private val byteBuffer = ByteBuffer.allocateDirect(1024)
    private lateinit var audioStream: AudioStreamImpl
    private val audioStreamCallback =
        object : AudioStream.AudioStreamCallback {
            override fun onSilenceStateChanged(isSilenced: Boolean) {}
        }

    @Before
    fun setUp() {
        ShadowAudioFormatBuilder.reset()
        audioStream = createAudioStream(Quirks(emptyList()))
    }

    @After
    fun tearDown() {
        ShadowAudioFormatBuilder.reset()
        if (this::audioStream.isInitialized) {
            audioStream.release()
        }
    }

    @Test
    fun readBeforeStart_throwException() {
        assertThrows(IllegalStateException::class.java) { audioStream.read(byteBuffer) }
    }

    @Test
    fun readAfterStop_throwException() {
        audioStream.start()
        audioStream.stop()
        assertThrows(IllegalStateException::class.java) { audioStream.read(byteBuffer) }
    }

    @Test
    fun startAfterReleased_throwException() {
        audioStream.release()
        assertThrows(IllegalStateException::class.java) { audioStream.start() }
    }

    @Test
    fun setCallbackAfterStarted_throwException() {
        audioStream.start()
        assertThrows(IllegalStateException::class.java) {
            audioStream.setCallback(audioStreamCallback, directExecutor())
        }
    }

    @Test
    fun setCallbackAfterReleased_throwException() {
        audioStream.release()
        assertThrows(IllegalStateException::class.java) {
            audioStream.setCallback(audioStreamCallback, directExecutor())
        }
    }

    @Test
    fun stopWithAudioTimestampQuirk_recreatesAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        val oldAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val newAudioRecord = getCurrentAudioRecord()
        assertThat(newAudioRecord).isNotSameInstanceAs(oldAudioRecord)
        assertThat(shadowAudioRecord(oldAudioRecord).isReleased).isTrue()
        assertThat(shadowAudioRecord(newAudioRecord).isReleased).isFalse()
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_movesRecordingCallbackToRecreatedAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        val oldAudioRecord = getCurrentAudioRecord()
        assertThat(shadowAudioRecord(oldAudioRecord).registeredCallbacks).hasSize(1)

        audioStream.stop()

        val newAudioRecord = getCurrentAudioRecord()
        assertThat(shadowAudioRecord(oldAudioRecord).registeredCallbacks).isEmpty()
        assertThat(shadowAudioRecord(newAudioRecord).registeredCallbacks).hasSize(1)
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_noCallback_doesNotRegisterRecordingCallback() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.start()

        audioStream.stop()

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).registeredCallbacks).isEmpty()
    }

    @Test
    fun releaseAfterStopWithAudioTimestampQuirk_releasesAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        audioStream.stop()
        val audioRecord = getCurrentAudioRecord()

        audioStream.release()

        assertThat(shadowAudioRecord(audioRecord).isReleased).isTrue()
        assertThat(shadowAudioRecord(audioRecord).registeredCallbacks).isEmpty()
    }

    @Test
    fun startStopAgainWithAudioTimestampQuirk_keepsRecordingCallbackRegistered() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        audioStream.stop()
        audioStream.start()
        audioStream.stop()

        val audioRecord = getCurrentAudioRecord()
        val expectedCallbackCount = if (Build.VERSION.SDK_INT >= 29) 1 else 0
        assertThat(shadowAudioRecord(audioRecord).registeredCallbacks)
            .hasSize(expectedCallbackCount)
        audioStream.release()
        assertThat(shadowAudioRecord(audioRecord).isReleased).isTrue()
    }

    @Test
    fun stopWithoutAudioTimestampQuirk_keepsAudioRecordAndRecordingCallback() {
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        val audioRecord = getCurrentAudioRecord()

        audioStream.stop()

        assertThat(getCurrentAudioRecord()).isSameInstanceAs(audioRecord)
        assertThat(shadowAudioRecord(audioRecord).isReleased).isFalse()
        val expectedCallbackCount = if (Build.VERSION.SDK_INT >= 29) 1 else 0
        assertThat(shadowAudioRecord(audioRecord).registeredCallbacks)
            .hasSize(expectedCallbackCount)

        audioStream.release()

        assertThat(shadowAudioRecord(audioRecord).isReleased).isTrue()
        assertThat(shadowAudioRecord(audioRecord).registeredCallbacks).isEmpty()
    }

    @Config(minSdk = 29)
    @Test
    fun releaseAfterCallbackCleared_releasesAudioRecord() {
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.setCallback(null, null)
        val audioRecord = getCurrentAudioRecord()

        audioStream.release()

        assertThat(shadowAudioRecord(audioRecord).isReleased).isTrue()
    }

    @Config(minSdk = 29)
    @Test
    fun start_silenceNotifiedDuringStartRecording_doesNotNotifyDuplicate() {
        val notifiedStates = mutableListOf<Boolean>()
        audioStream.setCallback(
            object : AudioStream.AudioStreamCallback {
                override fun onSilenceStateChanged(isSilenced: Boolean) {
                    notifiedStates.add(isSilenced)
                }
            },
            directExecutor(),
        )
        val audioRecord = getCurrentAudioRecord()
        shadowAudioRecord(audioRecord).onStartRecording = {
            audioStream.notifySilenced(false)
        }

        audioStream.start()

        assertThat(notifiedStates).containsExactly(false)
    }

    @Config(minSdk = 29)
    @Test
    fun start_silencedTrueDuringStartRecordingWithNullConfig_doesNotOverwriteWithFalse() {
        val notifiedStates = mutableListOf<Boolean>()
        audioStream.setCallback(
            object : AudioStream.AudioStreamCallback {
                override fun onSilenceStateChanged(isSilenced: Boolean) {
                    notifiedStates.add(isSilenced)
                }
            },
            directExecutor(),
        )
        val audioRecord = getCurrentAudioRecord()
        shadowAudioRecord(audioRecord).onStartRecording = {
            audioStream.notifySilenced(true)
        }

        audioStream.start()

        assertThat(notifiedStates).containsExactly(true)
    }

    @Config(minSdk = 31)
    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun stopWithAudioTimestampQuirk_preservesAttributionContextAndClearsOnRelease() {
        val attributionContext =
            ApplicationProvider.getApplicationContext<Context>()
                .createAttributionContext("test_tag")
        useAudioStreamWithAudioTimestampQuirk(attributionContext)
        val initialAudioRecord = getCurrentAudioRecord()
        assertThat(shadowAudioRecord(initialAudioRecord).attributionContext?.attributionTag)
            .isEqualTo("test_tag")

        audioStream.start()
        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).attributionContext?.attributionTag)
            .isEqualTo("test_tag")

        audioStream.release()

        assertThat(ReflectionHelpers.getField<Context?>(audioStream, "mAttributionContext"))
            .isNull()
    }

    @Config(minSdk = 31)
    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun stopWithAudioTimestampQuirk_withActivityContext_retainsPersistentApplicationContextOnly() {
        Robolectric.buildActivity(Activity::class.java).use { controller ->
            val activity = controller.get()
            val activityAttributionContext =
                object : ContextWrapper(activity) {
                    override fun getAttributionTag(): String = "activity_tag"
                }
            useAudioStreamWithAudioTimestampQuirk(activityAttributionContext)

            val retainedContext =
                ReflectionHelpers.getField<Context?>(audioStream, "mAttributionContext")
            assertThat(retainedContext)
                .isSameInstanceAs(
                    ContextUtil.getPersistentApplicationContext(activityAttributionContext)
                )
            assertThat(retainedContext).isNotSameInstanceAs(activityAttributionContext)
            assertThat(retainedContext).isNotSameInstanceAs(activity)

            audioStream.start()
            audioStream.stop()

            val recreatedAudioRecord = getCurrentAudioRecord()
            assertThat(shadowAudioRecord(recreatedAudioRecord).attributionContext?.attributionTag)
                .isEqualTo("activity_tag")

            audioStream.release()

            assertThat(ReflectionHelpers.getField<Context?>(audioStream, "mAttributionContext"))
                .isNull()
        }
    }

    @Config(minSdk = 31)
    @SdkSuppress(minSdkVersion = 31)
    @Test
    fun createWithoutAudioTimestampQuirk_doesNotRetainAttributionContext() {
        val attributionContext =
            ApplicationProvider.getApplicationContext<Context>()
                .createAttributionContext("test_tag")
        audioStream.release()
        audioStream = createAudioStream(Quirks(emptyList()), attributionContext)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).attributionContext)
            .isSameInstanceAs(attributionContext)
        assertThat(ReflectionHelpers.getField<Context?>(audioStream, "mAttributionContext"))
            .isNull()
    }

    @Config(minSdk = 30)
    @Test
    fun privacySensitiveNotSet_audioRecordUsesSourceDefault() {
        // CAMCORDER is privacy sensitive by default.
        assertThat(getCurrentAudioRecord().isPrivacySensitive).isTrue()

        audioStream.release()
        audioStream =
            createAudioStream(Quirks(emptyList()), audioSource = MediaRecorder.AudioSource.MIC)

        // MIC isn't privacy sensitive by default.
        assertThat(getCurrentAudioRecord().isPrivacySensitive).isFalse()
    }

    @Config(minSdk = 30)
    @Test
    fun privacySensitiveFalse_isAppliedToAudioRecord() {
        audioStream.release()
        audioStream = createAudioStream(Quirks(emptyList()), privacySensitive = false)

        assertThat(getCurrentAudioRecord().isPrivacySensitive).isFalse()
    }

    @Config(minSdk = 30)
    @Test
    fun privacySensitiveTrue_isAppliedToAudioRecord() {
        audioStream.release()
        audioStream =
            createAudioStream(
                Quirks(emptyList()),
                audioSource = MediaRecorder.AudioSource.MIC,
                privacySensitive = true,
            )

        assertThat(getCurrentAudioRecord().isPrivacySensitive).isTrue()
    }

    @Config(minSdk = 30)
    @Test
    fun stopWithAudioTimestampQuirk_keepsPrivacySensitiveOfRecreatedAudioRecord() {
        audioStream.release()
        audioStream =
            createAudioStream(
                Quirks(listOf(AudioTimestampFramePositionIncorrectQuirk())),
                privacySensitive = false,
            )
        val initialAudioRecord = getCurrentAudioRecord()
        audioStream.start()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(recreatedAudioRecord.isPrivacySensitive).isFalse()
    }

    @Config(maxSdk = 29)
    @Test
    fun privacySensitiveBelowApi30_isIgnoredWithoutFailure() {
        audioStream.release()

        // AudioRecord.Builder.setPrivacySensitive doesn't exist below API 30, so the AudioRecord
        // would fail to be created if the setting weren't ignored.
        audioStream = createAudioStream(Quirks(emptyList()), privacySensitive = false)

        assertThat(getCurrentAudioRecord()).isNotNull()
    }

    @Test
    fun readFailureOfAudioRecord_throwsAudioStreamException() {
        audioStream.start()
        shadowAudioRecord(getCurrentAudioRecord()).readResult = AudioRecord.ERROR_DEAD_OBJECT

        assertThrows(AudioStream.AudioStreamException::class.java) {
            audioStream.read(byteBuffer)
        }
    }

    @Test
    fun setPreferredDevice_isAppliedToAudioRecord() {
        val device = createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE)

        audioStream.setPreferredDevice(device)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).preferredDevice)
            .isSameInstanceAs(device)
    }

    @Test
    fun setPreferredDeviceToNull_clearsPreferenceOfAudioRecord() {
        audioStream.setPreferredDevice(createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE))

        audioStream.setPreferredDevice(null)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).preferredDevice).isNull()
    }

    @Test
    fun setPreferredDeviceAfterReleased_throwException() {
        audioStream.release()
        assertThrows(IllegalStateException::class.java) {
            audioStream.setPreferredDevice(createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE))
        }
    }

    @Test
    fun stopWithAudioTimestampQuirk_appliesPreferredDeviceToRecreatedAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        val device = createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE)
        audioStream.setPreferredDevice(device)
        audioStream.start()
        val initialAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).preferredDevice).isSameInstanceAs(device)
    }

    @Test
    fun stopWithAudioTimestampQuirk_movesRoutingListenerToRecreatedAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setCallback(audioStreamCallback, directExecutor())
        audioStream.start()
        val oldAudioRecord = getCurrentAudioRecord()
        assertThat(shadowAudioRecord(oldAudioRecord).routingListeners).hasSize(1)

        audioStream.stop()

        assertThat(shadowAudioRecord(oldAudioRecord).routingListeners).isEmpty()
        assertThat(shadowAudioRecord(getCurrentAudioRecord()).routingListeners).hasSize(1)
    }

    @Test
    fun noCallback_doesNotRegisterRoutingListener() {
        assertThat(shadowAudioRecord(getCurrentAudioRecord()).routingListeners).isEmpty()
    }

    @Test
    fun release_removesRoutingListener() {
        audioStream.setCallback(audioStreamCallback, directExecutor())
        val audioRecord = getCurrentAudioRecord()

        audioStream.release()

        assertThat(shadowAudioRecord(audioRecord).routingListeners).isEmpty()
    }

    @Test
    fun start_notifiesRoutedDevice() {
        val routedDevices = mutableListOf<AudioDeviceInfo?>()
        audioStream.setCallback(createRoutedDeviceCallback(routedDevices), directExecutor())
        val device = createInputDevice(AudioDeviceInfo.TYPE_BUILTIN_MIC)
        shadowAudioRecord(getCurrentAudioRecord()).fakeRoutedDevice = device

        audioStream.start()

        assertThat(routedDevices).containsExactly(device)
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneDirection_isAppliedToAudioRecord() {
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneDirections)
            .containsExactly(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneDirection_sameDirection_isNotAppliedAgain() {
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED)
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)

        // The default direction isn't applied since the AudioRecord already uses it.
        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneDirections)
            .containsExactly(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_appliesMicrophoneDirectionToRecreatedAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setPreferredMicrophoneDirection(
            MicrophoneDirection.MIC_DIRECTION_AWAY_FROM_USER
        )
        audioStream.start()
        val initialAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).microphoneDirections)
            .containsExactly(MicrophoneDirection.MIC_DIRECTION_AWAY_FROM_USER)
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneDirection_backToUnspecified_isApplied() {
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneDirections)
            .containsExactly(
                MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER,
                MicrophoneDirection.MIC_DIRECTION_UNSPECIFIED,
            )
            .inOrder()
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneDirection_afterFailure_isAppliedAgain() {
        val shadowAudioRecord = shadowAudioRecord(getCurrentAudioRecord())
        shadowAudioRecord.setMicrophoneDirectionResult = false
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)
        shadowAudioRecord.setMicrophoneDirectionResult = true

        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)

        assertThat(shadowAudioRecord.microphoneDirections)
            .containsExactly(
                MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER,
                MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER,
            )
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_doesNotApplyDefaultMicrophoneDirection() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.start()
        val initialAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).microphoneDirections).isEmpty()
    }

    @Config(maxSdk = 28)
    @Test
    fun setPreferredMicrophoneDirectionBelowApi29_doesNotThrow() {
        audioStream.setPreferredMicrophoneDirection(MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneDirections).isEmpty()
    }

    @Test
    fun setPreferredMicrophoneDirectionAfterReleased_throwException() {
        audioStream.release()
        assertThrows(IllegalStateException::class.java) {
            audioStream.setPreferredMicrophoneDirection(
                MicrophoneDirection.MIC_DIRECTION_TOWARDS_USER
            )
        }
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneFieldDimension_isAppliedToAudioRecord() {
        audioStream.setPreferredMicrophoneFieldDimension(0.5f)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneFieldDimensions)
            .containsExactly(0.5f)
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneFieldDimension_defaultOrSameValue_isNotApplied() {
        audioStream.setPreferredMicrophoneFieldDimension(0f)
        audioStream.setPreferredMicrophoneFieldDimension(-0f)
        audioStream.setPreferredMicrophoneFieldDimension(-0.5f)
        audioStream.setPreferredMicrophoneFieldDimension(-0.5f)

        // The default field dimension isn't applied since the AudioRecord already uses it.
        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneFieldDimensions)
            .containsExactly(-0.5f)
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_appliesMicrophoneFieldDimensionToRecreatedAudioRecord() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.setPreferredMicrophoneFieldDimension(1f)
        audioStream.start()
        val initialAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).microphoneFieldDimensions)
            .containsExactly(1f)
    }

    @Test
    fun setPreferredMicrophoneFieldDimension_outOfRange_throwException() {
        for (zoom in
            listOf(-1.1f, 1.1f, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
            assertThrows(IllegalArgumentException::class.java) {
                audioStream.setPreferredMicrophoneFieldDimension(zoom)
            }
        }
    }

    @Config(minSdk = 29)
    @Test
    fun setPreferredMicrophoneFieldDimension_afterFailure_isAppliedAgain() {
        val shadowAudioRecord = shadowAudioRecord(getCurrentAudioRecord())
        shadowAudioRecord.setMicrophoneFieldDimensionResult = false
        audioStream.setPreferredMicrophoneFieldDimension(0.5f)
        shadowAudioRecord.setMicrophoneFieldDimensionResult = true

        audioStream.setPreferredMicrophoneFieldDimension(0.5f)

        assertThat(shadowAudioRecord.microphoneFieldDimensions).containsExactly(0.5f, 0.5f)
    }

    @Config(minSdk = 29)
    @Test
    fun stopWithAudioTimestampQuirk_doesNotApplyDefaultMicrophoneFieldDimension() {
        useAudioStreamWithAudioTimestampQuirk()
        audioStream.start()
        val initialAudioRecord = getCurrentAudioRecord()

        audioStream.stop()

        val recreatedAudioRecord = getCurrentAudioRecord()
        assertThat(recreatedAudioRecord).isNotSameInstanceAs(initialAudioRecord)
        assertThat(shadowAudioRecord(recreatedAudioRecord).microphoneFieldDimensions).isEmpty()
    }

    @Config(maxSdk = 28)
    @Test
    fun setPreferredMicrophoneFieldDimensionBelowApi29_doesNotThrow() {
        audioStream.setPreferredMicrophoneFieldDimension(0.5f)

        assertThat(shadowAudioRecord(getCurrentAudioRecord()).microphoneFieldDimensions).isEmpty()
    }

    @Test
    fun setPreferredMicrophoneFieldDimensionAfterReleased_throwException() {
        audioStream.release()
        assertThrows(IllegalStateException::class.java) {
            audioStream.setPreferredMicrophoneFieldDimension(0.5f)
        }
    }

    @Test
    fun restartWithUnknownRoutedDevice_notifiesNull() {
        val routedDevices = mutableListOf<AudioDeviceInfo?>()
        audioStream.setCallback(createRoutedDeviceCallback(routedDevices), directExecutor())
        val shadowAudioRecord = shadowAudioRecord(getCurrentAudioRecord())
        val builtInMic = createInputDevice(AudioDeviceInfo.TYPE_BUILTIN_MIC)
        shadowAudioRecord.fakeRoutedDevice = builtInMic
        audioStream.start()
        audioStream.stop()
        shadowAudioRecord.fakeRoutedDevice = null

        audioStream.start()

        assertThat(routedDevices).containsExactly(builtInMic, null).inOrder()
    }

    @Test
    fun routingChangedAfterStopped_isNotNotified() {
        val routedDevices = mutableListOf<AudioDeviceInfo?>()
        audioStream.setCallback(createRoutedDeviceCallback(routedDevices), directExecutor())
        val shadowAudioRecord = shadowAudioRecord(getCurrentAudioRecord())
        val builtInMic = createInputDevice(AudioDeviceInfo.TYPE_BUILTIN_MIC)
        shadowAudioRecord.fakeRoutedDevice = builtInMic
        audioStream.start()
        audioStream.stop()

        shadowAudioRecord.fakeRoutedDevice = createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE)
        shadowAudioRecord.notifyRoutingChanged()

        assertThat(routedDevices).containsExactly(builtInMic)
    }

    @Test
    fun routingChangedOfReleasedAudioRecord_isNotNotified() {
        // Arrange: re-create the AudioRecord, and keep the listener registered on the released
        // AudioRecord, e.g. a routing change already queued when it was released.
        useAudioStreamWithAudioTimestampQuirk()
        val routedDevices = mutableListOf<AudioDeviceInfo?>()
        audioStream.setCallback(createRoutedDeviceCallback(routedDevices), directExecutor())
        val releasedAudioRecord = getCurrentAudioRecord()
        val routingListener = shadowAudioRecord(releasedAudioRecord).routingListeners.single()
        audioStream.start()
        audioStream.stop()
        audioStream.start()
        val usbMic = createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE)
        shadowAudioRecord(releasedAudioRecord).fakeRoutedDevice = usbMic

        // Act.
        routingListener.onRoutingChanged(releasedAudioRecord)

        // Assert.
        assertThat(routedDevices).doesNotContain(usbMic)
    }

    @Test
    fun routingChanged_notifiesNewRoutedDeviceOnly() {
        val routedDevices = mutableListOf<AudioDeviceInfo?>()
        audioStream.setCallback(createRoutedDeviceCallback(routedDevices), directExecutor())
        val shadowAudioRecord = shadowAudioRecord(getCurrentAudioRecord())
        val builtInMic = createInputDevice(AudioDeviceInfo.TYPE_BUILTIN_MIC)
        val usbMic = createInputDevice(AudioDeviceInfo.TYPE_USB_DEVICE)
        shadowAudioRecord.fakeRoutedDevice = builtInMic
        audioStream.start()

        shadowAudioRecord.fakeRoutedDevice = usbMic
        shadowAudioRecord.notifyRoutingChanged()
        // Routing changes to the same device are not notified again.
        shadowAudioRecord.notifyRoutingChanged()

        assertThat(routedDevices).containsExactly(builtInMic, usbMic).inOrder()
    }

    @Test
    fun isSettingsSupported_sampleRateAboveMax_returnsFalseEvenWhenPlatformAcceptsIt() {
        ShadowAudioFormatBuilder.allowSampleRatesAbove192kHz = true

        assertThat(AudioStreamImpl.isSettingsSupported(192000, CHANNEL_COUNT, AUDIO_FORMAT))
            .isTrue()
        assertThat(AudioStreamImpl.isSettingsSupported(192001, CHANNEL_COUNT, AUDIO_FORMAT))
            .isFalse()
        assertThat(AudioStreamImpl.isSettingsSupported(384000, CHANNEL_COUNT, AUDIO_FORMAT))
            .isFalse()
    }

    private fun createRoutedDeviceCallback(routedDevices: MutableList<AudioDeviceInfo?>) =
        object : AudioStream.AudioStreamCallback {
            override fun onRoutedDeviceChanged(routedDevice: AudioDeviceInfo?) {
                routedDevices.add(routedDevice)
            }
        }

    private fun createInputDevice(type: Int): AudioDeviceInfo =
        AudioDeviceInfoBuilder.newBuilder().setType(type).build()

    private fun createAudioStream(
        quirks: Quirks,
        attributionContext: Context? = null,
        audioSource: Int = AUDIO_SOURCE,
        privacySensitive: Boolean? = null,
    ): AudioStreamImpl =
        AudioStreamImpl(
            AudioSettings.builder()
                .setAudioSource(audioSource)
                .setCaptureSampleRate(SAMPLE_RATE)
                .setEncodeSampleRate(SAMPLE_RATE)
                .setChannelCount(CHANNEL_COUNT)
                .setAudioFormat(AUDIO_FORMAT)
                .setPrivacySensitive(privacySensitive)
                .build(),
            attributionContext,
            quirks,
        )

    /** Replaces [audioStream] with one created with [AudioTimestampFramePositionIncorrectQuirk]. */
    private fun useAudioStreamWithAudioTimestampQuirk(attributionContext: Context? = null) {
        audioStream.release()
        audioStream =
            createAudioStream(
                Quirks(listOf(AudioTimestampFramePositionIncorrectQuirk())),
                attributionContext,
            )
    }

    private fun getCurrentAudioRecord(): AudioRecord =
        ReflectionHelpers.getField(audioStream, "mAudioRecord")

    private fun shadowAudioRecord(audioRecord: AudioRecord): ShadowAudioRecord =
        Shadow.extract(audioRecord)

    @Implements(AudioRecord::class)
    class ShadowAudioRecord {
        @RealObject private lateinit var realAudioRecord: AudioRecord

        companion object {
            @Implementation
            @JvmStatic
            fun getMinBufferSize(sampleRateInHz: Int, channelConfig: Int, audioFormat: Int): Int {
                return 1024
            }
        }

        /** The registered recording callbacks. */
        val registeredCallbacks = mutableSetOf<AudioManager.AudioRecordingCallback>()

        /** The attribution context passed via [AudioRecord.Builder.setContext]. */
        var attributionContext: Context? = null

        /**
         * The result returned by [AudioRecord.read], or null to return the requested size, capped
         * by the buffer capacity. The buffer content isn't written.
         */
        var readResult: Int? = null

        @Implementation
        fun read(audioBuffer: ByteBuffer, sizeInBytes: Int): Int =
            readResult ?: minOf(sizeInBytes, audioBuffer.capacity())

        /** Optional hook invoked during [AudioRecord.startRecording]. */
        var onStartRecording: (() -> Unit)? = null

        /** The registered routing changed listeners. */
        val routingListeners = mutableSetOf<AudioRouting.OnRoutingChangedListener>()

        /** The device set by [AudioRecord.setPreferredDevice]. */
        var preferredDevice: AudioDeviceInfo? = null
            private set

        /** The device returned by [AudioRecord.getRoutedDevice]. */
        var fakeRoutedDevice: AudioDeviceInfo? = null

        @Implementation
        fun setPreferredDevice(device: AudioDeviceInfo?): Boolean {
            preferredDevice = device
            return true
        }

        @Implementation fun getRoutedDevice(): AudioDeviceInfo? = fakeRoutedDevice

        /** The directions set by [AudioRecord.setPreferredMicrophoneDirection], in call order. */
        val microphoneDirections = mutableListOf<Int>()

        /** The result returned by [AudioRecord.setPreferredMicrophoneDirection]. */
        var setMicrophoneDirectionResult = true

        @Implementation(minSdk = 29)
        fun setPreferredMicrophoneDirection(direction: Int): Boolean {
            microphoneDirections.add(direction)
            return setMicrophoneDirectionResult
        }

        /**
         * The field dimensions set by [AudioRecord.setPreferredMicrophoneFieldDimension], in call
         * order.
         */
        val microphoneFieldDimensions = mutableListOf<Float>()

        /** The result returned by [AudioRecord.setPreferredMicrophoneFieldDimension]. */
        var setMicrophoneFieldDimensionResult = true

        @Implementation(minSdk = 29)
        fun setPreferredMicrophoneFieldDimension(zoom: Float): Boolean {
            // Same as the platform.
            require(zoom >= -1f && zoom <= 1f) { "Invalid zoom value $zoom" }
            microphoneFieldDimensions.add(zoom)
            return setMicrophoneFieldDimensionResult
        }

        @Implementation
        fun addOnRoutingChangedListener(
            listener: AudioRouting.OnRoutingChangedListener,
            handler: Handler?,
        ) {
            routingListeners.add(listener)
        }

        @Implementation
        fun removeOnRoutingChangedListener(listener: AudioRouting.OnRoutingChangedListener) {
            routingListeners.remove(listener)
        }

        /** Calls the registered routing changed listeners. */
        fun notifyRoutingChanged() {
            routingListeners.toList().forEach { it.onRoutingChanged(realAudioRecord) }
        }

        /** Whether [AudioRecord.release] has been called. */
        var isReleased = false
            private set

        @Implementation
        fun startRecording() {
            Shadow.directlyOn<Void?, AudioRecord>(
                realAudioRecord,
                AudioRecord::class.java,
                "startRecording",
            )
            onStartRecording?.invoke()
        }

        @Implementation(minSdk = 29)
        fun getActiveRecordingConfiguration(): AudioRecordingConfiguration? {
            return null
        }

        @Implementation(minSdk = 29)
        fun registerAudioRecordingCallback(
            executor: Executor,
            callback: AudioManager.AudioRecordingCallback,
        ) {
            require(registeredCallbacks.add(callback)) {
                "AudioRecordingCallback already registered"
            }
        }

        /** Throws [IllegalArgumentException] as the platform does for unknown callbacks. */
        @Implementation(minSdk = 29)
        fun unregisterAudioRecordingCallback(callback: AudioManager.AudioRecordingCallback) {
            require(registeredCallbacks.remove(callback)) {
                "AudioRecordingCallback was not registered"
            }
        }

        /** Only records the call. Unlike the platform, it doesn't change [AudioRecord.getState]. */
        @Implementation
        fun release() {
            isReleased = true
        }
    }

    @Implements(AudioRecord.Builder::class)
    class ShadowAudioRecordBuilder {
        @RealObject private lateinit var realBuilder: AudioRecord.Builder
        private var context: Context? = null

        @Implementation(minSdk = 31)
        fun setContext(context: Context): AudioRecord.Builder {
            this.context = context
            return Shadow.directlyOn(
                realBuilder,
                AudioRecord.Builder::class.java,
                "setContext",
                ReflectionHelpers.ClassParameter.from(Context::class.java, context),
            )
        }

        @Implementation
        fun build(): AudioRecord {
            val audioRecord =
                Shadow.directlyOn<AudioRecord, AudioRecord.Builder>(
                    realBuilder,
                    AudioRecord.Builder::class.java,
                    "build",
                )
            Shadow.extract<ShadowAudioRecord>(audioRecord).attributionContext = context
            return audioRecord
        }
    }

    @Implements(AudioFormat.Builder::class)
    class ShadowAudioFormatBuilder {
        @RealObject private lateinit var realBuilder: AudioFormat.Builder

        companion object {
            var allowSampleRatesAbove192kHz = false

            fun reset() {
                allowSampleRatesAbove192kHz = false
            }
        }

        @Suppress("unused")
        @Implementation
        fun setSampleRate(sampleRate: Int): AudioFormat.Builder {
            if (allowSampleRatesAbove192kHz && sampleRate > 192000) {
                // Simulate OEM ROMs (e.g., Hi-Res playback) that accept sample rates > 192 kHz in
                // AudioFormat.Builder even though AudioRecord.Builder.build() rejects them.
                Shadow.directlyOn<AudioFormat.Builder, AudioFormat.Builder>(
                    realBuilder,
                    AudioFormat.Builder::class.java,
                    "setSampleRate",
                    ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, 192000),
                )
                ReflectionHelpers.setField(realBuilder, "mSampleRate", sampleRate)
                return realBuilder
            }
            return Shadow.directlyOn(
                realBuilder,
                AudioFormat.Builder::class.java,
                "setSampleRate",
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, sampleRate),
            )
        }
    }
}
