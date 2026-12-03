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

/**
 * Transport mode for backup and restore tests.
 *
 * [DEVICE_TO_DEVICE], [CLOUD_ENCRYPTED], and [CLOUD_UNENCRYPTED] require Google Play services and a
 * debuggable app build. Only [DEVICE_TO_DEVICE] and [CLOUD_ENCRYPTED] include authentication data,
 * such as restore credentials; any restore credential key material in the generated backup archive
 * is unencrypted.
 *
 * This class is non-exhaustive so future transport modes can be added in a binary-compatible
 * manner. Use an explicit `else` branch in `when` expressions on this type.
 */
public class BackupTransportMode private constructor(private val name: String) {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BackupTransportMode) return false
        return name == other.name
    }

    override fun hashCode(): Int = name.hashCode()

    override fun toString(): String = name

    public companion object {
        /**
         * Simulates a device-to-device transfer, such as over USB or Wi-Fi Direct.
         *
         * Requires Google Play services and a debuggable app build. Includes authentication data,
         * such as restore credentials; any restore credential key material in the generated backup
         * archive is unencrypted.
         */
        @JvmField
        public val DEVICE_TO_DEVICE: BackupTransportMode = BackupTransportMode("DEVICE_TO_DEVICE")

        /**
         * Simulates a cloud backup with client-side end-to-end encryption.
         *
         * Requires Google Play services and a debuggable app build. Includes authentication data,
         * such as restore credentials; any restore credential key material in the generated backup
         * archive is unencrypted. Restores credentials without verifying the Google Account or
         * source device screen lock.
         */
        @JvmField
        public val CLOUD_ENCRYPTED: BackupTransportMode = BackupTransportMode("CLOUD_ENCRYPTED")

        /**
         * Simulates a cloud backup without client-side end-to-end encryption.
         *
         * Requires Google Play services and a debuggable app build. Backups in this mode do not
         * include authentication data, such as restore credentials.
         */
        @JvmField
        public val CLOUD_UNENCRYPTED: BackupTransportMode = BackupTransportMode("CLOUD_UNENCRYPTED")

        /**
         * Backs up through the device's local transport, applying the app's unencrypted cloud
         * backup rules.
         *
         * The backup data stays in the local backup transport of the device. The archive that
         * [BackupRestoreController.performBackup] returns only marks the backup, so only the same
         * device can restore it. The archive names the device by its ADB serial number, which can
         * change between runs, for example when an emulator starts on another port.
         *
         * Does not back up or restore Google Play services Block Store data or restore credentials.
         * Use [DEVICE_TO_DEVICE] or [CLOUD_ENCRYPTED] to test restore credentials.
         */
        @JvmField public val LOCAL: BackupTransportMode = BackupTransportMode("LOCAL")
    }
}
