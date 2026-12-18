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

import com.google.common.truth.Truth.assertThat
import org.gradle.api.GradleException
import org.junit.Assert.assertThrows
import org.junit.Test

class ProjectCoordinatesTest {
    private val atomicGroup = LibraryGroup("androidx.atomic", Version.parse("1.2.0-alpha01"))
    private val nonAtomicGroup = LibraryGroup("androidx.other", atomicGroupVersion = null)

    @Test
    fun noVersion() {
        assertThat(ProjectCoordinates.of(":foo:foo-bar", libraryGroup = null, mavenVersion = null))
            .isEqualTo(ProjectCoordinates.Unversioned(libraryGroup = null, group = "androidx.foo"))
        assertThat(ProjectCoordinates.of(":other:other", nonAtomicGroup, mavenVersion = null))
            .isEqualTo(ProjectCoordinates.Unversioned(nonAtomicGroup, group = "androidx.other"))
    }

    @Test
    fun versionFromLibraryGroup() {
        assertThat(ProjectCoordinates.of(":atomic:atomic", atomicGroup, mavenVersion = null))
            .isEqualTo(
                ProjectCoordinates.VersionedByLibraryGroup(
                    atomicGroup,
                    Version.parse("1.2.0-alpha01"),
                )
            )
    }

    @Test
    fun versionFromBuildFile() {
        val version = Version.parse("1.1.0-beta01")
        assertThat(ProjectCoordinates.of(":other:other", nonAtomicGroup, version))
            .isEqualTo(
                ProjectCoordinates.VersionedByBuildFile(nonAtomicGroup, "androidx.other", version)
            )
        assertThat(ProjectCoordinates.of(":foo:foo", libraryGroup = null, version))
            .isEqualTo(ProjectCoordinates.VersionedByBuildFile(null, "androidx.foo", version))
    }

    @Test
    fun versionFromBuildFile_overridesAtomicGroupVersionOnlyFor100Alpha() {
        val alpha = Version.parse("1.0.0-alpha01")
        assertThat(ProjectCoordinates.of(":atomic:atomic-new", atomicGroup, alpha))
            .isEqualTo(
                ProjectCoordinates.VersionedByBuildFile(atomicGroup, "androidx.atomic", alpha)
            )
        assertThrows(GradleException::class.java) {
            ProjectCoordinates.of(":atomic:atomic", atomicGroup, Version.parse("1.3.0"))
        }
    }

    @Test
    fun versionFromBuildFile_sameAsAtomicGroupVersionThrows() {
        val alpha = Version.parse("1.0.0-alpha01")
        val alphaGroup = LibraryGroup("androidx.alpha", alpha)
        val exception =
            assertThrows(GradleException::class.java) {
                ProjectCoordinates.of(":alpha:alpha", alphaGroup, alpha)
            }
        assertThat(exception)
            .hasMessageThat()
            .contains("Unnecessary override of same-group library version")
        assertThat(exception).hasMessageThat().contains(":alpha:alpha is already set to $alpha")
    }
}
