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

import org.gradle.api.GradleException
import org.gradle.api.Project

/** Maven group and version of a project, from libraryversions.toml and its build file. */
sealed class ProjectCoordinates {
    /** Library group in libraryversions.toml that contains the project, if any. */
    abstract val libraryGroup: LibraryGroup?
    /** Maven group, e.g. `androidx.core`. */
    abstract val group: String
    /** Version from libraryversions.toml, or null if the project has none. */
    abstract val version: Version?

    /** [version] with a `SNAPSHOT` pre-release label in snapshot builds. */
    val publishedVersion: Version?
        get() = version?.let { if (isSnapshotBuild()) it.copy(preRelease = "SNAPSHOT") else it }

    /** [publishedVersion] as a string, or [Project.DEFAULT_VERSION] if there is none. */
    val versionString: String
        get() = publishedVersion?.toString() ?: Project.DEFAULT_VERSION

    /** Project without a version. Its [group] comes from its path. */
    data class Unversioned(override val libraryGroup: LibraryGroup?, override val group: String) :
        ProjectCoordinates() {
        override val version: Version?
            get() = null
    }

    /** Project that uses the atomic version of its [libraryGroup]. */
    data class VersionedByLibraryGroup(
        override val libraryGroup: LibraryGroup,
        override val version: Version,
    ) : ProjectCoordinates() {
        override val group: String
            get() = libraryGroup.group
    }

    /** Project whose build file sets [version] with `mavenVersion = LibraryVersions.X`. */
    data class VersionedByBuildFile(
        override val libraryGroup: LibraryGroup?,
        override val group: String,
        override val version: Version,
    ) : ProjectCoordinates()

    companion object {
        /**
         * Computes the coordinates of the project at [projectPath].
         *
         * - [mavenVersion] overrides the atomic version of [libraryGroup]. Only 1.0.0 alphas may do
         *   that, and only with a version that differs from the atomic one.
         * - A project without a version gets a group from [projectPath], e.g. `androidx.core` for
         *   `:core:core-ktx`.
         */
        fun of(
            projectPath: String,
            libraryGroup: LibraryGroup?,
            mavenVersion: Version?,
        ): ProjectCoordinates {
            val groupVersion = libraryGroup?.atomicGroupVersion
            return when {
                mavenVersion != null -> {
                    if (groupVersion != null && !isGroupVersionOverrideAllowed(mavenVersion)) {
                        throw GradleException(
                            "Cannot set mavenVersion ($mavenVersion) for a project ($projectPath) " +
                                "whose mavenGroup already specifies forcedVersion ($groupVersion)"
                        )
                    }
                    if (libraryGroup != null && mavenVersion == groupVersion) {
                        throw GradleException(
                            """
                            Unnecessary override of same-group library version

                            Version of $projectPath is already set to $groupVersion by same-version
                            group ${libraryGroup.group}.

                            To fix this error, remove "mavenVersion = ..." from its build.gradle
                            configuration.
                            """
                                .trimIndent()
                        )
                    }
                    verifyVersionFormat(mavenVersion)
                    VersionedByBuildFile(
                        libraryGroup = libraryGroup,
                        group = libraryGroup?.group ?: defaultGroupOf(projectPath),
                        version = mavenVersion,
                    )
                }
                libraryGroup != null && groupVersion != null -> {
                    verifyVersionFormat(groupVersion)
                    VersionedByLibraryGroup(libraryGroup, groupVersion)
                }
                else -> Unversioned(libraryGroup, defaultGroupOf(projectPath))
            }
        }
    }
}

/**
 * Returns `androidx.` plus the parent path of [projectPath].
 *
 * Gradle's default group differs between the main and playground builds. See b/302183954.
 */
private fun defaultGroupOf(projectPath: String): String =
    projectPath
        .split(":")
        .filter { it.isNotEmpty() }
        .dropLast(1)
        .joinToString(separator = ".", prefix = "androidx.")

/**
 * Returns whether [mavenVersion] may override an atomic group version.
 *
 * Only 1.0.0 alphas may, so that new libraries can iterate before shipping a stable API.
 */
private fun isGroupVersionOverrideAllowed(mavenVersion: Version): Boolean =
    mavenVersion.major == 1 &&
        mavenVersion.minor == 0 &&
        mavenVersion.patch == 0 &&
        mavenVersion.isAlpha()

private fun verifyVersionFormat(version: Version) {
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
