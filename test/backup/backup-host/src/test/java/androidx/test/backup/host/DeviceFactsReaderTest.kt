/*
 * Copyright (C) 2026 The Android Open Source Project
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

package androidx.test.backup.host

import kotlin.test.assertEquals
import kotlinx.coroutines.runBlocking
import org.junit.Test

class DeviceFactsReaderTest {

    @Test
    fun readParsesPhysicalAndEmulatorDeviceProfiles() = runBlocking {
        data class Profile(
            val label: String,
            val api: Int,
            val props: Map<String, String>,
            val gmsListOutput: String,
            val vendingPathOutput: String,
            val expectedModel: String,
            val expectedImage: String,
            val expectedPlayServices: String?,
        )

        val profiles =
            listOf(
                Profile(
                    label = "Physical Pixel 9 with Google Play",
                    api = 35,
                    props =
                        mapOf(
                            "ro.product.model" to "Pixel 9",
                            "ro.build.flavor" to "tokay-user",
                            "ro.build.characteristics" to "nosdcard",
                            "ro.build.tags" to "release-keys",
                        ),
                    gmsListOutput = "package:com.google.android.gms versionCode:263330038\n",
                    vendingPathOutput = "package:/product/priv-app/Phonesky/Phonesky.apk\n",
                    expectedModel = "Pixel 9",
                    expectedImage = "Google Play",
                    expectedPlayServices = "26.33.30",
                ),
                Profile(
                    label = "Google APIs emulator falling back to boot AVD name",
                    api = 34,
                    props =
                        mapOf(
                            "ro.product.model" to "sdk_gphone64_x86_64",
                            "ro.boot.qemu.avd_name" to "Pixel_7_Pro_API_34",
                            "ro.build.flavor" to "sdk_gphone64_x86_64-userdebug",
                            "ro.build.tags" to "dev-keys",
                        ),
                    gmsListOutput =
                        "package:com.google.android.gms.supervision versionCode:104000\n" +
                            "package:com.google.android.gms versionCode:252234038\n",
                    vendingPathOutput = "",
                    expectedModel = "Pixel 7 Pro",
                    expectedImage = "Google APIs",
                    expectedPlayServices = "25.22.34",
                ),
                Profile(
                    label = "Play Store emulator preferring ro.emu.model",
                    api = 36,
                    props =
                        mapOf(
                            "ro.emu.model" to "Pixel_9_Pro",
                            "ro.product.model" to "Pixel 8",
                            "ro.boot.qemu.avd_name" to "Fallback_AVD_API_36",
                            "ro.build.flavor" to "sdk_gphone64_x86_64-user",
                            "ro.build.tags" to "release-keys",
                        ),
                    gmsListOutput = "package:com.google.android.gms versionCode:263933038\n",
                    vendingPathOutput = "package:/system_ext/priv-app/Phonesky/Phonesky.apk\n",
                    expectedModel = "Pixel 9 Pro",
                    expectedImage = "Google Play",
                    expectedPlayServices = "26.39.33",
                ),
                Profile(
                    label = "AOSP-only emulator without Play services",
                    api = 36,
                    props =
                        mapOf(
                            "ro.product.model" to "AOSP on x86_64",
                            "ro.kernel.qemu.avd_name" to "Medium_Phone_API_36",
                            "ro.build.flavor" to "aosp_cf_x86_64_phone-userdebug",
                            "ro.build.tags" to "test-keys",
                        ),
                    gmsListOutput = "",
                    vendingPathOutput = "",
                    expectedModel = "Medium Phone",
                    expectedImage = "AOSP",
                    expectedPlayServices = null,
                ),
            )

        for (profile in profiles) {
            val device = FakeAdbDevice()
            device.stubReadonlyProperties(profile.props)
            device.onShell { command ->
                when (command) {
                    "pm list packages --show-versioncode com.google.android.gms" ->
                        shellOutput(profile.gmsListOutput)
                    "pm path com.android.vending" -> shellOutput(profile.vendingPathOutput)
                    else -> shellOutput()
                }
            }
            val shell = BackupDeviceShell(device.session, FAKE_SERIAL)

            val actual = DeviceFactsReader.read(shell, profile.api)
            assertEquals(profile.expectedModel, actual.model, profile.label)
            assertEquals(profile.api, actual.api, profile.label)
            assertEquals(profile.expectedImage, actual.image, profile.label)
            assertEquals(profile.expectedPlayServices, actual.playServices, profile.label)
        }
    }
}
