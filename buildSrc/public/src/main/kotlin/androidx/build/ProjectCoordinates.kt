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

package androidx.build

/**
 * Returns a group for the project based on its path. This ensures we always use a known value for
 * the project group instead of what Gradle assigns by default. Furthermore, it also helps make them
 * consistent between the main build and the playground builds.
 */
internal fun defaultGroupOf(projectPath: String): String =
    projectPath
        .split(":")
        .filter { it.isNotEmpty() }
        .dropLast(1)
        .joinToString(separator = ".", prefix = "androidx.")

internal fun isGroupVersionOverrideAllowed(mavenVersion: Version?): Boolean {
    // Grant an exception to the same-version-group policy for artifacts that haven't shipped a
    // stable API surface, e.g. 1.0.0-alphaXX, to allow for rapid early-stage development.
    val version = mavenVersion
    return version != null &&
        version.major == 1 &&
        version.minor == 0 &&
        version.patch == 0 &&
        version.isAlpha()
}

internal fun verifyVersionFormat(version: Version) {
    val ALLOWED_PRERELEASE_PREFIXES = listOf("alpha", "beta", "rc", "dev")
    if (version.buildMetadata != null) {
        throw IllegalArgumentException(
            "Version $version is not a proper version, " +
                "explicitly specifying metadata is not allowed"
        )
    }
    val preRelease = version.preRelease
    if (preRelease == null || version.isSnapshot()) {
        return
    }
    if (ALLOWED_PRERELEASE_PREFIXES.any { preRelease.startsWith(it) }) {
        for (potentialPrefix in ALLOWED_PRERELEASE_PREFIXES) {
            if (preRelease.startsWith(potentialPrefix)) {
                val secondExtraPart = preRelease.removePrefix(potentialPrefix)
                if (secondExtraPart.toIntOrNull() == null) {
                    throw IllegalArgumentException(
                        "Version $version is not" +
                            " a properly formatted version, please ensure that " +
                            "$potentialPrefix is followed by a number only"
                    )
                }
            }
        }
    } else {
        throw IllegalArgumentException(
            "Version $version is not a proper " +
                "version, version suffixes following major.minor.patch should " +
                "be one of ${ALLOWED_PRERELEASE_PREFIXES.joinToString(", ")}"
        )
    }
}
