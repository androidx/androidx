/*
 * Copyright 2025 The Android Open Source Project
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

import androidx.testutils.assertThrows
import androidx.testutils.gradle.ProjectSetupRule
import com.google.common.truth.Truth.assertThat
import java.io.File
import junit.framework.TestCase.assertFalse
import junit.framework.TestCase.assertTrue
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectCreatorTaskTest {
    @get:Rule val projectSetup = ProjectSetupRule()
    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun testIsGroupIdAtomic() {
        val file = tempFolder.newFile()
        file.writeText(
            """
            [versions]
            BAR = "1.0.0-alpha01"
            FOO = "1.0.0-alpha01"

            [groups]
            BAR = { group = "androidx.bar" }
            FOO = { group = "androidx.foo", atomicGroupVersion = "versions.FOO" }
            """
                .trimIndent()
        )

        val projectSpecBar =
            ProjectSpec(
                "androidx.bar",
                "bar-foo",
                ProjectType.ANDROID_LIBRARY,
                "",
                "",
                projectSetup.rootDir,
            )
        assertFalse(VersionCatalogEditor(file, projectSpecBar).isGroupIdAtomic())

        val projectSpecFoo =
            ProjectSpec(
                "androidx.foo",
                "foo-abc",
                ProjectType.ANDROID_LIBRARY,
                "",
                "",
                projectSetup.rootDir,
            )
        assertTrue(VersionCatalogEditor(file, projectSpecFoo).isGroupIdAtomic())
    }

    @Test
    fun testUpdateLibraryVersionsToml() {
        val file = tempFolder.newFile()
        file.writeText(
            """
            [versions]
            FOO = "1.0.0-alpha01"

            [groups]
            FOO = { group = "androidx.foo", atomicGroupVersion = "versions.FOO" }
            """
                .trimIndent()
        )

        val projectSpec =
            ProjectSpec(
                "androidx.bar",
                "bar-foo",
                ProjectType.ANDROID_LIBRARY,
                "",
                "",
                projectSetup.rootDir,
            )
        val catalogEditor = VersionCatalogEditor(file, projectSpec)
        catalogEditor.updateLibraryVersionsToml()
        assertThat(file.readText())
            .isEqualTo(
                """
                [versions]
                BAR = "1.0.0-alpha01"
                FOO = "1.0.0-alpha01"

                [groups]
                BAR = { group = "androidx.bar", atomicGroupVersion = "versions.BAR" }
                FOO = { group = "androidx.foo", atomicGroupVersion = "versions.FOO" }

                """
                    .trimIndent()
            )
    }

    @Test
    fun testUpdateSettingsGradleFileAndroidProject() {
        val file = tempFolder.newFile()
        file.writeText(
            """
            // Stuff before includeProject section
            class MyClass {
            }
            // End stuff before includeProject section

            includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
            """
                .trimIndent()
        )
        val gradleSettingsEditor = GradleSettingsEditor(file)
        val projectSpec =
            ProjectSpec(
                "androidx.foo",
                "foo-bar",
                ProjectType.ANDROID_LIBRARY,
                "",
                "",
                projectSetup.rootDir,
            )
        gradleSettingsEditor.updateSettingsGradle(projectSpec)
        assertThat(file.readText())
            .isEqualTo(
                """
                // Stuff before includeProject section
                class MyClass {
                }
                // End stuff before includeProject section

                includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
                includeProject(":foo:foo-bar", [BuildType.MAIN])

                """
                    .trimIndent()
            )
    }

    @Test
    fun testUpdateSettingsGradleFileKMPProject() {
        val file = tempFolder.newFile()
        file.writeText(
            """
            // Stuff before includeProject section
            class MyClass {
            }
            // End stuff before includeProject section

            includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
            """
                .trimIndent()
        )
        val gradleSettingsEditor = GradleSettingsEditor(file)
        val projectSpec =
            ProjectSpec("androidx.foo", "foo-bar", ProjectType.KMP, "", "", projectSetup.rootDir)
        gradleSettingsEditor.updateSettingsGradle(projectSpec)
        assertThat(file.readText())
            .isEqualTo(
                """
                // Stuff before includeProject section
                class MyClass {
                }
                // End stuff before includeProject section

                includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
                includeProject(":foo:foo-bar", [BuildType.KMP])

                """
                    .trimIndent()
            )
    }

    @Test
    fun testUpdateSettingsGradleFileTestAppProject() {
        val file = tempFolder.newFile()
        file.writeText(
            """
            // Stuff before includeProject section
            class MyClass {
            }
            // End stuff before includeProject section

            includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
            """
                .trimIndent()
        )
        val gradleSettingsEditor = GradleSettingsEditor(file)
        val projectSpec =
            ProjectSpec(
                "androidx.activity",
                "testapp",
                ProjectType.TEST_APP,
                "",
                "activity/integration-tests/testapp",
                projectSetup.rootDir,
            )
        gradleSettingsEditor.updateSettingsGradle(projectSpec)
        assertThat(file.readText())
            .isEqualTo(
                """
                // Stuff before includeProject section
                class MyClass {
                }
                // End stuff before includeProject section

                includeProject(":activity:activity", [BuildType.MAIN, BuildType.FLAN, BuildType.COMPOSE])
                includeProject(":activity:integration-tests:testapp", [BuildType.MAIN])

                """
                    .trimIndent()
            )
    }

    @Test
    fun validateName_valid() {
        assertTrue(isGroupIdValid("androidx.foo"))
        assertTrue(isArtifactIdValid("androidx.foo", "foo-bar", ProjectType.KMP))
    }

    @Test
    fun validateName_invalidGroupId() {
        assertFalse(isGroupIdValid("foo"))
        assertFalse(isGroupIdValid("com.example"))
        assertFalse(isGroupIdValid("androidx.compose"))
    }

    @Test
    fun validateName_invalidArtifactId() {
        assertFalse(isArtifactIdValid("androidx.foo", "bar", ProjectType.ANDROID_LIBRARY))
    }

    @Test
    fun testGeneratePackageName() {
        assertThat(generatePackageName("androidx.foo", "foo-bar")).isEqualTo("androidx.foo.bar")
        assertThat(generatePackageName("androidx.foo.bar", "bar-qux"))
            .isEqualTo("androidx.foo.bar.qux")
        assertThat(generatePackageName("androidx.foo", "foo")).isEqualTo("androidx.foo")
    }

    @Test
    fun testGetGroupIdVersionMacro() {
        assertThat(getGroupIdVersionMacro("androidx.foo")).isEqualTo("FOO")
        assertThat(getGroupIdVersionMacro("androidx.foo.bar")).isEqualTo("FOO_BAR")
        assertThat(getGroupIdVersionMacro("androidx.compose.ui")).isEqualTo("COMPOSE_UI")
        assertThat(getGroupIdVersionMacro("androidx.compose")).isEqualTo("COMPOSE")
    }

    @Test
    fun testGetGradleProjectCoordinates() {
        val projectSpec1 =
            ProjectSpec("androidx.foo", "foo-bar", ProjectType.ANDROID_LIBRARY, "", "", File(""))
        val projectSpec2 =
            ProjectSpec(
                "androidx.foo.bar",
                "bar-qux",
                ProjectType.ANDROID_LIBRARY,
                "",
                "",
                File(""),
            )
        val projectSpec3 =
            ProjectSpec(
                "androidx.activity",
                "testapp",
                ProjectType.TEST_APP,
                "",
                "activity/integration-tests/testapp",
                File(""),
            )
        assertThat(getGradleProjectCoordinates(projectSpec1)).isEqualTo(":foo:foo-bar")
        assertThat(getGradleProjectCoordinates(projectSpec2)).isEqualTo(":foo:bar:bar-qux")
        assertThat(getGradleProjectCoordinates(projectSpec3))
            .isEqualTo(":activity:integration-tests:testapp")
    }

    @Test
    fun getLibraryType() {
        assertThat(getLibraryType("foo-sample")).isEqualTo("SAMPLES")
        assertThat(getLibraryType("foo-compiler")).isEqualTo("ANNOTATION_PROCESSOR")
        assertThat(getLibraryType("foo-lint")).isEqualTo("LINT")
        assertThat(getLibraryType("foo-inspection")).isEqualTo("IDE_PLUGIN")
        assertThat(getLibraryType("foo-bar")).isEqualTo("PUBLISHED_LIBRARY")
    }

    @Test
    fun testIsBugComponentIdValid() {
        assertTrue(isBugComponentIdValid("461355"))
        assertFalse(isBugComponentIdValid("82590"))
        assertFalse(isBugComponentIdValid("0"))
        assertFalse(isBugComponentIdValid(" 461355 "))
        assertFalse(isBugComponentIdValid("none"))
    }

    @Test
    fun testCreateDirectoriesOwnersFile() {
        val root = tempFolder.newFolder()
        val expected = "# Bug component: 461355\nalice@google.com\nbob@google.com\n"
        ProjectGenerator()
            .createDirectories(
                ProjectSpec(
                    "androidx.foo",
                    "foo-bar",
                    ProjectType.ANDROID_LIBRARY,
                    "desc",
                    null,
                    root,
                    listOf("alice@google.com", "bob@google.com"),
                    "461355",
                ),
                isGroupIdAtomic = true,
            )
        assertThat(File(root, "foo/OWNERS").readText()).isEqualTo(expected)
        assertThat(File(root, "foo/foo-bar/OWNERS").readText()).isEqualTo(expected)

        // Adding another artifact to an existing group without owners skips creating OWNERS
        ProjectGenerator()
            .createDirectories(
                ProjectSpec(
                    "androidx.foo",
                    "foo-baz",
                    ProjectType.ANDROID_LIBRARY,
                    "desc",
                    null,
                    root,
                ),
                isGroupIdAtomic = true,
            )
        assertThat(File(root, "foo/OWNERS").readText()).isEqualTo(expected)
        assertFalse(File(root, "foo/foo-baz/OWNERS").exists())

        // Existing group directory without OWNERS gets only an artifact-level OWNERS file
        File(root, "security").mkdirs()
        ProjectGenerator()
            .createDirectories(
                ProjectSpec(
                    "androidx.security",
                    "security-new",
                    ProjectType.ANDROID_LIBRARY,
                    "desc",
                    null,
                    root,
                    listOf("carol@google.com"),
                    "999999",
                ),
                isGroupIdAtomic = true,
            )
        assertFalse(File(root, "security/OWNERS").exists())
        assertThat(File(root, "security/security-new/OWNERS").readText())
            .isEqualTo("# Bug component: 999999\ncarol@google.com\n")

        ProjectGenerator()
            .createDirectories(
                ProjectSpec(
                    "androidx.bar",
                    "testapp",
                    ProjectType.TEST_APP,
                    "",
                    "bar/integration-tests/testapp",
                    root,
                ),
                isGroupIdAtomic = true,
            )
        assertFalse(File(root, "bar/OWNERS").exists())
        assertFalse(File(root, "bar/integration-tests/testapp/OWNERS").exists())
    }

    @Test
    fun testPromptForProjectSpecCliOptions() {
        val root = tempFolder.newFolder()
        fun task(configure: ProjectCreatorTask.() -> Unit) =
            ProjectBuilder.builder()
                .withProjectDir(tempFolder.newFolder())
                .build()
                .also { it.setSupportRootFolder(root) }
                .tasks
                .register("createProject", ProjectCreatorTask::class.java, configure)
                .get()

        fun libTask(configure: ProjectCreatorTask.() -> Unit = {}) = task {
            cliProjectType.set("JAVA")
            cliGroupId.set("androidx.foo")
            cliArtifactId.set("foo-bar")
            cliProjectDescription.set("desc")
            cliOwners.set("alice@google.com, bob")
            cliBugComponentId.set(" 461355 ")
            configure()
        }

        val libSpec = libTask().promptForProjectSpec()
        assertThat(libSpec.owners).containsExactly("alice@google.com", "bob").inOrder()
        assertThat(libSpec.bugComponentId).isEqualTo("461355")
        assertThat(libSpec.projectDir).isNull()

        // Existing group with OWNERS does not require --owners or --bug-component-id
        File(root, "existing/OWNERS").apply {
            parentFile.mkdirs()
            writeText("# Bug component: 461355\nalice@google.com\n")
        }
        val existingGroupSpec = task {
            cliProjectType.set("JAVA")
            cliGroupId.set("androidx.existing")
            cliArtifactId.set("existing-bar")
            cliProjectDescription.set("desc")
        }
            .promptForProjectSpec()
        assertThat(existingGroupSpec.owners).isEmpty()
        assertThat(existingGroupSpec.bugComponentId).isEmpty()

        // Existing group directory without OWNERS still requires --owners and --bug-component-id
        File(root, "noowners").mkdirs()
        val missingForDirWithoutOwners =
            assertThrows<IllegalStateException> {
                task {
                    cliProjectType.set("JAVA")
                    cliGroupId.set("androidx.noowners")
                    cliArtifactId.set("noowners-bar")
                    cliProjectDescription.set("desc")
                }
                    .promptForProjectSpec()
            }
        missingForDirWithoutOwners.hasMessageThat().contains("--owners")
        missingForDirWithoutOwners.hasMessageThat().contains("--bug-component-id")

        // Missing multiple CLI options reports all of them in one error
        val missingAll =
            assertThrows<IllegalStateException> {
                task { cliProjectType.set("ANDROID_LIBRARY") }.promptForProjectSpec()
            }
        for (flag in
            listOf(
                "--group-id",
                "--artifact-id",
                "--description",
                "--owners",
                "--bug-component-id",
            )) {
            missingAll.hasMessageThat().contains(flag)
        }

        val testAppSpec = task {
            cliProjectType.set("TEST_APP")
            cliGroupId.set("androidx.foo")
            cliArtifactId.set("testapp")
            cliProjectDir.set("foo/samples/testapp")
        }
            .promptForProjectSpec()
        assertThat(testAppSpec.projectDir).isEqualTo("foo/samples/testapp")

        for (invalid in
            listOf<ProjectCreatorTask.() -> Unit>(
                { cliOwners.set(null as String?) },
                { cliOwners.set("  ") },
                { cliBugComponentId.set(null as String?) },
                { cliBugComponentId.set("82590") },
                { cliProjectDir.set("foo/custom") },
            )) {
            assertThrows<IllegalStateException> { libTask(invalid).promptForProjectSpec() }
        }
        assertThrows<IllegalStateException> {
            task {
                cliProjectType.set("TEST_APP")
                cliGroupId.set("invalid")
                cliArtifactId.set("testapp")
            }
                .promptForProjectSpec()
        }
    }
}
