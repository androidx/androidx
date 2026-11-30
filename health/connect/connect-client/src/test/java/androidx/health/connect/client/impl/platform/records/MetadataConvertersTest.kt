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

@file:SuppressLint("NewApi")

package androidx.health.connect.client.impl.platform.records

import android.annotation.SuppressLint
import android.os.Build
import android.os.ext.SdkExtensions
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.records.metadata.Device
import androidx.health.connect.client.records.metadata.Metadata
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.time.Instant
import java.time.ZoneOffset
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

@RunWith(AndroidJUnit4::class)
@Config(sdk = [Build.VERSION_CODES.CINNAMON_BUN])
class MetadataConvertersTest {

    private var originalUExtension: Any? = null

    @Before
    fun setUp() {
        originalUExtension =
            ReflectionHelpers.getStaticField(SdkExtensions::class.java, "U_EXTENSION_INT")
        ShadowRecordingDeviceBuilder.reset()
    }

    @After
    fun tearDown() {
        ReflectionHelpers.setStaticField(
            SdkExtensions::class.java,
            "U_EXTENSION_INT",
            originalUExtension,
        )
        ShadowRecordingDeviceBuilder.reset()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
    fun metadata_toPlatformMetadata_and_toSdkMetadata_roundTrips() {
        val metadata =
            Metadata(
                recordingMethod = Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED,
                id = "record-id",
                dataOrigin = DataOrigin("com.example.health"),
                lastModifiedTime = Instant.ofEpochMilli(1234L),
                clientRecordId = "client-id",
                clientRecordVersion = 3L,
                device =
                    Device(
                        type = Device.TYPE_WATCH,
                        manufacturer = "Google",
                        model = "Pixel Watch",
                    ),
            )

        assertThat(metadata.toPlatformMetadata().toSdkMetadata()).isEqualTo(metadata)
    }

    @Test
    @Config(shadows = [ShadowRecordingDeviceBuilder::class])
    fun toPlatformDevice_belowSdkExtension23_withNonNullUdi_skipsSetUdi() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 22)
        val device =
            Device(
                type = Device.TYPE_WATCH,
                manufacturer = "Omron",
                model = "HEM-7121",
                udi = "04015674011832",
            )

        val platformDevice = device.toPlatformDevice()

        assertThat(ShadowRecordingDeviceBuilder.setUdiValues).isEmpty()
        assertThat(platformDevice.type).isEqualTo(PlatformDevice.DEVICE_TYPE_WATCH)
        assertThat(platformDevice.udi).isNull()
    }

    @Test
    @Config(shadows = [ShadowRecordingDeviceBuilder::class, ShadowDeviceUdiEnabledFlags::class])
    fun toPlatformDevice_sdkExtension23_udiIsNull_skipsSetUdi() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val device =
            Device(
                type = Device.TYPE_WATCH,
                manufacturer = "Google",
                model = "Pixel Watch",
                displayName = "Pixel Watch 3",
                udi = null,
            )

        val platformDevice = device.toPlatformDevice()

        assertThat(ShadowRecordingDeviceBuilder.setUdiValues).isEmpty()
        assertThat(platformDevice.type).isEqualTo(PlatformDevice.DEVICE_TYPE_WATCH)
        assertThat(platformDevice.manufacturer).isEqualTo("Google")
        assertThat(platformDevice.model).isEqualTo("Pixel Watch")
        assertThat(platformDevice.displayName).isEqualTo("Pixel Watch 3")
        assertThat(platformDevice.udi).isNull()
    }

    @Test
    @Config(shadows = [ShadowRecordingDeviceBuilder::class, ShadowDeviceUdiEnabledFlags::class])
    fun toPlatformDevice_sdkExtension23_withNonNullUdi_setsUdi() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val device =
            Device(
                type = Device.TYPE_WATCH,
                manufacturer = "Omron",
                model = "HEM-7121",
                udi = "04015674011832",
            )

        val platformDevice = device.toPlatformDevice()

        assertThat(ShadowRecordingDeviceBuilder.setUdiValues).containsExactly("04015674011832")
        assertThat(platformDevice.type).isEqualTo(PlatformDevice.DEVICE_TYPE_WATCH)
        assertThat(platformDevice.manufacturer).isEqualTo("Omron")
        assertThat(platformDevice.model).isEqualTo("HEM-7121")
        assertThat(platformDevice.udi).isEqualTo("04015674011832")
    }

    @Test
    @Config(shadows = [ShadowThrowingNoSuchMethodDeviceBuilder::class])
    fun toPlatformDevice_sdkExtension23FlagSkew_udiIsNull_convertsAndConstructsRecord() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val device =
            Device(
                type = Device.TYPE_WATCH,
                manufacturer = "Google",
                model = "Pixel Watch",
                displayName = "Pixel Watch 3",
                udi = null,
            )

        val platformDevice = device.toPlatformDevice()
        val record =
            StepsRecord(
                startTime = Instant.ofEpochSecond(100),
                startZoneOffset = ZoneOffset.UTC,
                endTime = Instant.ofEpochSecond(200),
                endZoneOffset = ZoneOffset.UTC,
                count = 42,
                metadata = Metadata.autoRecorded(device = device),
            )

        assertThat(platformDevice.type).isEqualTo(PlatformDevice.DEVICE_TYPE_WATCH)
        assertThat(platformDevice.manufacturer).isEqualTo("Google")
        assertThat(platformDevice.model).isEqualTo("Pixel Watch")
        assertThat(platformDevice.displayName).isEqualTo("Pixel Watch 3")
        assertThat(platformDevice.udi).isNull()
        assertThat(record.metadata.device).isEqualTo(device)
    }

    @Test
    @Config(shadows = [ShadowThrowingNoSuchMethodDeviceBuilder::class])
    fun toPlatformDevice_sdkExtension23FlagSkew_withNonNullUdi_catchesNoSuchMethodError() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val device =
            Device(
                type = Device.TYPE_WATCH,
                manufacturer = "Omron",
                model = "HEM-7121",
                displayName = "Arm Monitor",
                udi = "04015674011832",
            )

        val platformDevice = device.toPlatformDevice()
        val record =
            StepsRecord(
                startTime = Instant.ofEpochSecond(100),
                startZoneOffset = ZoneOffset.UTC,
                endTime = Instant.ofEpochSecond(200),
                endZoneOffset = ZoneOffset.UTC,
                count = 42,
                metadata = Metadata.autoRecorded(device = device),
            )

        assertThat(platformDevice.type).isEqualTo(PlatformDevice.DEVICE_TYPE_WATCH)
        assertThat(platformDevice.manufacturer).isEqualTo("Omron")
        assertThat(platformDevice.model).isEqualTo("HEM-7121")
        assertThat(platformDevice.displayName).isEqualTo("Arm Monitor")
        assertThat(platformDevice.udi).isNull()
        assertThat(record.metadata.device).isEqualTo(device)
    }

    @Test
    fun toSdkDevice_defaultPlatformDevice_returnsNull() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)

        assertThat(PlatformDeviceBuilder().build().toSdkDevice()).isNull()
    }

    @Test
    @Config(shadows = [ShadowDeviceUdiEnabledFlags::class])
    fun toSdkDevice_sdkExtension23_convertsUdi() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val platformDevice =
            PlatformDeviceBuilder()
                .setType(PlatformDevice.DEVICE_TYPE_WATCH)
                .setManufacturer("Omron")
                .setModel("HEM-7121")
                .setUdi("04015674011832")
                .build()

        assertThat(platformDevice.toSdkDevice())
            .isEqualTo(
                Device(
                    type = Device.TYPE_WATCH,
                    manufacturer = "Omron",
                    model = "HEM-7121",
                    udi = "04015674011832",
                )
            )
    }

    @Test
    @Config(shadows = [ShadowDeviceUdiEnabledFlags::class])
    fun toSdkDevice_sdkExtension23_onlyUdiSet_isNotNull() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val platformDevice = PlatformDeviceBuilder().setUdi("04015674011832").build()

        assertThat(platformDevice.toSdkDevice())
            .isEqualTo(
                Device(
                    type = Device.TYPE_UNKNOWN,
                    udi = "04015674011832",
                )
            )
    }

    @Test
    fun toSdkDevice_belowSdkExtension23_dropsUdi() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 22)
        val platformDevice =
            PlatformDeviceBuilder().setType(PlatformDevice.DEVICE_TYPE_WATCH).build()
        ReflectionHelpers.setField(platformDevice, "mUdi", "04015674011832")

        assertThat(platformDevice.toSdkDevice()).isEqualTo(Device(type = Device.TYPE_WATCH))
    }

    @Test
    @Config(shadows = [ShadowThrowingNoSuchMethodPlatformDevice::class])
    fun toSdkDevice_sdkExtension23FlagSkew_realPlatformDevice_catchesNoSuchMethodError() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val platformDevice =
            PlatformDeviceBuilder()
                .setType(PlatformDevice.DEVICE_TYPE_WATCH)
                .setManufacturer("Google")
                .setModel("Pixel Watch")
                .setDisplayName("Pixel Watch 3")
                .build()

        assertThat(platformDevice.toSdkDevice())
            .isEqualTo(
                Device(
                    type = Device.TYPE_WATCH,
                    manufacturer = "Google",
                    model = "Pixel Watch",
                    displayName = "Pixel Watch 3",
                    udi = null,
                )
            )
    }

    @Test
    fun toSdkDevice_sdkExtension23FlagSkew_mockPlatformDevice_catchesNoSuchMethodError() {
        ReflectionHelpers.setStaticField(SdkExtensions::class.java, "U_EXTENSION_INT", 23)
        val platformDevice = mock(PlatformDevice::class.java)
        `when`(platformDevice.type).thenReturn(PlatformDevice.DEVICE_TYPE_WATCH)
        `when`(platformDevice.displayName).thenReturn("Pixel Watch 3")
        `when`(platformDevice.udi).thenThrow(NoSuchMethodError("getUdi"))

        assertThat(platformDevice.toSdkDevice())
            .isEqualTo(
                Device(
                    type = Device.TYPE_WATCH,
                    displayName = "Pixel Watch 3",
                    udi = null,
                )
            )
    }

    @Implements(PlatformDeviceBuilder::class)
    class ShadowRecordingDeviceBuilder {
        @RealObject private lateinit var realBuilder: PlatformDeviceBuilder

        @Implementation
        fun setUdi(udi: String?): PlatformDeviceBuilder {
            setUdiValues.add(udi)
            return Shadow.directlyOn(
                realBuilder,
                PlatformDeviceBuilder::class.java,
                "setUdi",
                ClassParameter.from(String::class.java, udi),
            )
        }

        companion object {
            val setUdiValues = mutableListOf<String?>()

            fun reset() {
                setUdiValues.clear()
            }
        }
    }

    @Implements(PlatformDeviceBuilder::class)
    class ShadowThrowingNoSuchMethodDeviceBuilder {
        @Implementation
        fun setUdi(udi: String?): PlatformDeviceBuilder {
            throw NoSuchMethodError("setUdi")
        }
    }

    @Implements(PlatformDevice::class)
    class ShadowThrowingNoSuchMethodPlatformDevice {
        @Implementation
        fun getUdi(): String? {
            throw NoSuchMethodError("getUdi")
        }
    }

    @Implements(className = "com.android.healthfitness.flags.Flags", isInAndroidSdk = false)
    object ShadowDeviceUdiEnabledFlags {
        @JvmStatic @Implementation fun deviceUdi(): Boolean = true
    }
}
