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

import com.android.adblib.DevicePropertyNames
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** Holds device metadata and preflight state read once per device serial per test run. */
internal data class DeviceFacts(
    val model: String,
    val api: Int,
    val image: String,
    val playServices: String?,
    val hasGoogleAccount: Boolean? = null,
    val hasScreenLock: Boolean? = null,
    val isE2eeAvailable: Boolean? = null,
    val currentUser: Int? = null,
    val isUserUnlocked: Boolean? = null,
)

/** Reads device metadata and formats summary attributes for [TestDetailRecord] entries. */
internal object DeviceFactsReader {

    /** First Google Play services version code that writes `auth_backup` (`25.09.30`). */
    internal const val MIN_GMS_AUTH_BACKUP_VERSION_CODE = 250_930_000L

    /** Minimum Google Play services version code recommended for testing flows (`25.22.34`). */
    internal const val MIN_GMS_TESTING_FLOWS_VERSION_CODE = 252_234_000L

    private val GENERIC_MODEL_PREFIXES =
        listOf("sdk_gphone", "sdk_", "android sdk built for", "aosp on ")

    private val AVD_API_SUFFIX = Regex("""(?i)[_-]api[_-]?\d+.*$""")
    private val WHITESPACE_OR_UNDERSCORE = Regex("""[_ ]+""")
    private val DOTTED_GMS_VERSION = Regex("""^(\d+)\.(\d{2})\.(\d{2})$""")

    /** Reads model, system image, Play services version, and preflight state from [shell]. */
    suspend fun read(shell: BackupDeviceShell, apiLevel: Int): DeviceFacts =
        read(
            shell = shell,
            apiLevel = apiLevel,
            currentUser = safeCall { shell.currentUser() },
            userState = safeCall { shell.userState(0) },
        )

    /**
     * Reads model, system image, Play services version, and preflight state from [shell], reusing
     * previously read [currentUser] and [userState] values when available.
     */
    suspend fun read(
        shell: BackupDeviceShell,
        apiLevel: Int,
        currentUser: Int?,
        userState: String?,
    ): DeviceFacts {
        val props = safeCall { shell.readonlyProperties() }.orEmpty()
        val model =
            resolveModelName(
                emuModel = props["ro.emu.model"],
                productModel = props[DevicePropertyNames.RO_PRODUCT_MODEL],
                avdName =
                    props[DevicePropertyNames.RO_BOOT_QEMU_AVD_NAME]
                        ?: props[DevicePropertyNames.RO_KERNEL_QEMU_AVD_NAME],
                fallbackSerial = shell.serialNumber,
            )

        val playServicesVersionCode = safeCall {
            shell.packageVersionCode("com.google.android.gms")
        }
        val playServices = playServicesVersionCode?.let(::gmsVersionName)
        val hasPlayStore = safeCall { shell.isPackageInstalled("com.android.vending") } == true
        val image =
            resolveImageLabel(
                flavor = props["ro.build.flavor"],
                characteristics = props[DevicePropertyNames.RO_BUILD_CHARACTERISTICS],
                tags = props[DevicePropertyNames.RO_BUILD_TAGS],
                hasPlayStore = hasPlayStore,
                hasGms = playServices != null,
            )
        val hasGoogleAccount = safeCall { shell.hasGoogleAccount() }
        val hasScreenLock = safeCall { shell.hasSecureScreenLock() }
        val isUserUnlocked =
            when (userState) {
                BackupDeviceShell.USER_STATE_RUNNING_UNLOCKED -> true
                BackupDeviceShell.USER_STATE_BOOTING,
                BackupDeviceShell.USER_STATE_RUNNING_LOCKED,
                BackupDeviceShell.USER_STATE_RUNNING_UNLOCKING -> false
                else -> null
            }
        val isE2eeAvailable =
            resolveE2eeAvailability(
                hasPlayServices = playServices != null,
                hasGoogleAccount = hasGoogleAccount,
                hasScreenLock = hasScreenLock,
                isUserUnlocked = isUserUnlocked,
            )

        return DeviceFacts(
            model = model,
            api = apiLevel,
            image = image,
            playServices = playServices,
            hasGoogleAccount = hasGoogleAccount,
            hasScreenLock = hasScreenLock,
            isE2eeAvailable = isE2eeAvailable,
            currentUser = currentUser,
            isUserUnlocked = isUserUnlocked,
        )
    }

    /**
     * Infers whether host-observable prerequisites for lockscreen-encrypted cloud backup (E2EE) are
     * satisfied on the device, or null when they cannot be determined.
     */
    internal fun resolveE2eeAvailability(
        hasPlayServices: Boolean,
        hasGoogleAccount: Boolean?,
        hasScreenLock: Boolean?,
        isUserUnlocked: Boolean?,
    ): Boolean? =
        when {
            !hasPlayServices -> false
            hasGoogleAccount == false || hasScreenLock == false || isUserUnlocked == false -> false
            hasGoogleAccount == true && hasScreenLock == true && isUserUnlocked != false -> true
            else -> null
        }

    /**
     * Formats one concise preflight summary log line for [serialNumber] without exposing any
     * account names or email addresses.
     */
    internal fun formatPreflightSummary(serialNumber: String, facts: DeviceFacts): String {
        val playServices = facts.playServices ?: "missing"
        return "Device preflight [$serialNumber]: api=${facts.api}, " +
            "playServices=$playServices, " +
            "googleAccount=${formatTriState(facts.hasGoogleAccount)}, " +
            "screenLock=${formatTriState(facts.hasScreenLock)}, " +
            "e2eeAvailable=${formatTriState(facts.isE2eeAvailable)}, " +
            "currentUser=${facts.currentUser ?: "unknown"}, " +
            "userUnlocked=${formatTriState(facts.isUserUnlocked)}"
    }

    /**
     * Returns upfront warnings for device configurations in [facts] that may affect backup or
     * restore test results.
     */
    internal fun preflightWarnings(serialNumber: String, facts: DeviceFacts): List<String> =
        buildList {
            if (facts.playServices == null) {
                add(
                    "Device $serialNumber has no Google Play services installed; only LOCAL " +
                        "transport mode is supported."
                )
            } else {
                val gmsVersionCode = parseGmsVersionCode(facts.playServices)
                if (gmsVersionCode != null && gmsVersionCode < MIN_GMS_AUTH_BACKUP_VERSION_CODE) {
                    add(
                        "Device $serialNumber runs Google Play services ${facts.playServices} " +
                            "(below 25.09.30); restore credentials (auth_backup) are not backed " +
                            "up and testing flows may be unreliable (recommended minimum: " +
                            "25.22.34)."
                    )
                } else if (
                    gmsVersionCode != null && gmsVersionCode < MIN_GMS_TESTING_FLOWS_VERSION_CODE
                ) {
                    add(
                        "Device $serialNumber runs Google Play services ${facts.playServices} " +
                            "(below 25.22.34); backup testing flows may have reduced compatibility."
                    )
                }
            }
            if (facts.currentUser != null && facts.currentUser != 0) {
                add(
                    "Device $serialNumber foreground user is ${facts.currentUser}; only system " +
                        "user 0 is supported."
                )
            }
            if (facts.isUserUnlocked == false) {
                add(
                    "Device $serialNumber user 0 is locked; credential-encrypted storage is " +
                        "unavailable until the device is unlocked."
                )
            }
            if (facts.playServices != null && facts.isE2eeAvailable == false) {
                val missing = buildList {
                    if (facts.hasGoogleAccount == false) add("no Google account")
                    if (facts.hasScreenLock == false) add("no secure screen lock")
                }
                val detail =
                    if (missing.isNotEmpty()) missing.joinToString(" and ")
                    else "lockscreen encryption prerequisites are not met"
                add(
                    "Device $serialNumber has $detail; lockscreen encryption (E2EE) is " +
                        "unavailable (cloud-enabled restore credentials cannot be created, and " +
                        "cloud testing flows do not enforce account or screen-lock checks)."
                )
            }
        }

    /** Formats a Google Play services [versionCode] as a dotted `XX.YY.ZZ` version string. */
    internal fun gmsVersionName(versionCode: Long): String {
        val version = versionCode / 1000L
        if (version <= 0L) return versionCode.toString()
        return String.format(
            Locale.ROOT,
            "%d.%02d.%02d",
            version / 10000L,
            version / 100L % 100L,
            version % 100L,
        )
    }

    internal fun resolveModelName(
        emuModel: String?,
        productModel: String?,
        avdName: String?,
        fallbackSerial: String,
    ): String {
        emuModel
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !isGenericSdkModel(it) }
            ?.let {
                return cleanDisplayName(it)
            }
        productModel
            ?.trim()
            ?.takeIf { it.isNotEmpty() && !isGenericSdkModel(it) }
            ?.let {
                return it
            }
        avdName
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { rawAvd ->
                val stripped = rawAvd.replace(AVD_API_SUFFIX, "")
                val cleaned = cleanDisplayName(stripped)
                if (cleaned.isNotEmpty()) return cleaned
            }
        return productModel?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackSerial
    }

    internal fun resolveImageLabel(
        flavor: String?,
        characteristics: String?,
        tags: String?,
        hasPlayStore: Boolean,
        hasGms: Boolean,
    ): String {
        val hint =
            listOfNotNull(flavor, characteristics, tags).joinToString(" ").lowercase(Locale.ROOT)
        return when {
            hasPlayStore || "playstore" in hint || "google_play" in hint -> "Google Play"
            hasGms || "google_apis" in hint -> "Google APIs"
            else -> "AOSP"
        }
    }

    internal fun transportDisplayValue(mode: BackupTransportMode): String =
        when (mode) {
            BackupTransportMode.LOCAL -> "Local"
            BackupTransportMode.DEVICE_TO_DEVICE -> "Device to device"
            BackupTransportMode.CLOUD_ENCRYPTED -> "Cloud (encrypted)"
            BackupTransportMode.CLOUD_UNENCRYPTED -> "Cloud (unencrypted)"
            else -> mode.toString()
        }

    internal fun buildSummaryAttributes(
        transportMode: BackupTransportMode?,
        actors: List<TestDetailRecord.ActorRecord>,
    ): List<TestDetailRecord.SummaryAttribute> = buildList {
        if (transportMode != null) {
            add(
                TestDetailRecord.SummaryAttribute(
                    key = "transport",
                    label = "Transport",
                    value = transportMode.toString(),
                    displayValue = transportDisplayValue(transportMode),
                    filterable = true,
                )
            )
        }
        if (actors.isNotEmpty()) {
            val devicesValue = actors.joinToString(" -> ") { "${it.name} (API ${it.api})" }
            add(
                TestDetailRecord.SummaryAttribute(
                    key = "devices",
                    label = "Devices",
                    value = devicesValue,
                    displayValue = devicesValue,
                    filterable = true,
                )
            )
            val preflightEntries = actors.mapNotNull { actor ->
                val parts = buildList {
                    actor.currentUser?.let { add("user=$it") }
                    actor.userUnlocked?.let { add("unlocked=$it") }
                    actor.googleAccount?.let { add("account=$it") }
                    actor.screenLock?.let { add("lock=$it") }
                    actor.e2eeAvailable?.let { add("e2ee=$it") }
                }
                when {
                    parts.isEmpty() -> null
                    actors.size > 1 -> "${actor.id}: ${parts.joinToString(", ")}"
                    else -> parts.joinToString(", ")
                }
            }
            if (preflightEntries.isNotEmpty()) {
                val preflightValue = preflightEntries.joinToString("; ")
                add(
                    TestDetailRecord.SummaryAttribute(
                        key = "preflight",
                        label = "Preflight",
                        value = preflightValue,
                        displayValue = preflightValue,
                        filterable = false,
                    )
                )
            }
        }
    }

    private fun formatTriState(value: Boolean?): String = value?.toString() ?: "unknown"

    private fun parseGmsVersionCode(versionName: String?): Long? {
        val match = versionName?.let(DOTTED_GMS_VERSION::matchEntire) ?: return null
        val major = match.groupValues[1].toLongOrNull() ?: return null
        val minor = match.groupValues[2].toLongOrNull() ?: return null
        val patch = match.groupValues[3].toLongOrNull() ?: return null
        return (major * 10_000L + minor * 100L + patch) * 1_000L
    }

    private fun isGenericSdkModel(value: String): Boolean {
        val lower = value.lowercase(Locale.ROOT)
        return GENERIC_MODEL_PREFIXES.any { lower.startsWith(it) }
    }

    private fun cleanDisplayName(raw: String): String =
        raw.replace(WHITESPACE_OR_UNDERSCORE, " ").trim()

    private inline fun <T> safeCall(block: () -> T): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
