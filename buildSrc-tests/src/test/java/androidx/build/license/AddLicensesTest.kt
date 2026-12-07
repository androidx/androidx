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

package androidx.build.license

import androidx.build.AndroidXExtension
import androidx.build.AndroidXImplPlugin
import androidx.build.IncludedProject
import androidx.build.LibraryGroup
import androidx.build.ProjectCoordinates
import androidx.build.Version
import androidx.build.ZipStubAarTask
import androidx.build.setSupportRootFolder
import androidx.testutils.assertThrows
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.gradle.api.Project
import org.gradle.api.tasks.bundling.Zip
import org.gradle.jvm.tasks.Jar
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class AddLicensesTest {
    @get:Rule val tempDir = TemporaryFolder()

    @Test
    fun mergeLicenseFiles_mergesPrimaryAndExtraVerbatim() {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.newFolder("project")).build()
        val primaryFile =
            tempDir.newFile("primary.txt").apply {
                writeText("Apache License\nVersion 2.0, January 2004\n")
            }
        val extraText =
            "Copyright 2011 The LibYuv Project Authors. All rights reserved.\n\n" +
                "Redistribution and use in source and binary forms..."
        val extraFile = tempDir.newFile("libyuv-LICENSE").apply { writeText(extraText) }
        val outputFile = File(project.layout.buildDirectory.asFile.get(), "licenses/LICENSE.txt")

        val task =
            project.tasks
                .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                    it.primaryLicenseFile.set(primaryFile)
                    it.extraLicenseFiles.from(extraFile)
                    it.outputLicenseFile.set(outputFile)
                }
                .get()

        task.mergeLicenses()

        val expected =
            "Apache License\nVersion 2.0, January 2004\n\n" +
                "=".repeat(80) +
                "\n\n" +
                extraText +
                "\n"
        assertThat(outputFile.readText(Charsets.UTF_8)).isEqualTo(expected)
    }

    @Test
    fun mergeLicenseFiles_deterministicOrderingAcrossMultipleExtraFiles() {
        val projectDirA = tempDir.newFolder("projectA")
        val projectDirB = tempDir.newFolder("projectB")
        val projectA = ProjectBuilder.builder().withProjectDir(projectDirA).build()
        val projectB = ProjectBuilder.builder().withProjectDir(projectDirB).build()

        val primaryFile = tempDir.newFile("primary.txt").apply { writeText("Apache License 2.0\n") }
        val extraZ = tempDir.newFile("z.txt").apply { writeText("Z license notice\n") }
        val extraA = tempDir.newFile("a.txt").apply { writeText("A license notice\n") }

        val outputA = File(projectDirA, "out/LICENSE.txt")
        val outputB = File(projectDirB, "out/LICENSE.txt")

        projectA.tasks
            .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                it.primaryLicenseFile.set(primaryFile)
                it.extraLicenseFiles.from(extraZ, extraA)
                it.outputLicenseFile.set(outputA)
            }
            .get()
            .mergeLicenses()

        projectB.tasks
            .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                it.primaryLicenseFile.set(primaryFile)
                it.extraLicenseFiles.from(extraA, extraZ)
                it.outputLicenseFile.set(outputB)
            }
            .get()
            .mergeLicenses()

        assertThat(outputA.readText(Charsets.UTF_8)).isEqualTo(outputB.readText(Charsets.UTF_8))
        assertThat(outputA.readText(Charsets.UTF_8))
            .isEqualTo(
                "Apache License 2.0\n\n" +
                    "=".repeat(80) +
                    "\n\nA license notice\n\n" +
                    "=".repeat(80) +
                    "\n\nZ license notice\n"
            )
    }

    @Test
    fun mergeLicenseFiles_missingExtraLicenseFile_throws() {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.newFolder("project")).build()
        val primaryFile = tempDir.newFile("primary.txt").apply { writeText("Apache License 2.0\n") }
        val missingFile = File(tempDir.root, "does-not-exist/LICENSE")
        val outputFile = File(tempDir.root, "out/LICENSE.txt")

        val task =
            project.tasks
                .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                    it.primaryLicenseFile.set(primaryFile)
                    it.extraLicenseFiles.from(missingFile)
                    it.outputLicenseFile.set(outputFile)
                }
                .get()

        assertThrows<IllegalStateException> { task.mergeLicenses() }
            .hasMessageThat()
            .contains("Extra license file does not exist")
    }

    @Test
    fun mergeLicenseFiles_directoryAsExtraLicenseFile_throws() {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.newFolder("project")).build()
        val primaryFile = tempDir.newFile("primary.txt").apply { writeText("Apache License 2.0\n") }
        val dirInput = tempDir.newFolder("licenseDir")
        val outputFile = File(tempDir.root, "out/LICENSE.txt")

        val task =
            project.tasks
                .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                    it.primaryLicenseFile.set(primaryFile)
                    it.extraLicenseFiles.from(dirInput)
                    it.outputLicenseFile.set(outputFile)
                }
                .get()

        assertThrows<IllegalStateException> { task.mergeLicenses() }
            .hasMessageThat()
            .contains("is not a file")
    }

    @Test
    fun mergeLicenseFiles_blankExtraLicenseFile_throws() {
        val project = ProjectBuilder.builder().withProjectDir(tempDir.newFolder("project")).build()
        val primaryFile = tempDir.newFile("primary.txt").apply { writeText("Apache License 2.0\n") }
        val emptyFile = tempDir.newFile("empty-LICENSE").apply { writeText("   \n  ") }
        val outputFile = File(tempDir.root, "out/LICENSE.txt")

        val task =
            project.tasks
                .register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) {
                    it.primaryLicenseFile.set(primaryFile)
                    it.extraLicenseFiles.from(emptyFile)
                    it.outputLicenseFile.set(outputFile)
                }
                .get()

        assertThrows<IllegalStateException> { task.mergeLicenses() }
            .hasMessageThat()
            .contains("Extra license file is empty")
    }

    @Test
    fun addLicensesToPublishedArtifacts_withoutExtraLicenseFiles_skipsMergeTask() {
        val supportRoot = createSupportRootWithPrimaryLicense()
        val project = createConfiguredProject(supportRoot, "camera-core")
        val jarTask = project.tasks.register("jar", Jar::class.java).get()
        val bundleAarTask = project.tasks.register("bundleReleaseAar", Zip::class.java).get()

        val extension = project.extensions.getByType(AndroidXExtension::class.java)
        val _ = extension.extraLicense {
            it.name.set("BSD-3-Clause")
            it.url.set("https://opensource.org/licenses/BSD-3-Clause")
        }

        project.addLicensesToPublishedArtifacts(extension.license, extension.extraLicenses.get())

        assertThat(project.tasks.findByName("mergeLicenseFiles")).isNull()
        val expectedPrimary = File(supportRoot, "buildSrc/allowedLicenses/Apache-2.0/LICENSE.txt")
        assertThat(jarTask.inputs.files.files).contains(expectedPrimary)
        assertThat(bundleAarTask.inputs.files.files).contains(expectedPrimary)
    }

    @Test
    fun addLicensesToPublishedArtifacts_withExtraLicenseFile_registersAndWiresMergeTask() {
        val supportRoot = createSupportRootWithPrimaryLicense()
        val project = createConfiguredProject(supportRoot, "camera-core")
        val jarTask = project.tasks.register("jar", Jar::class.java).get()
        val bundleAarTask = project.tasks.register("bundleReleaseAar", Zip::class.java).get()
        val zipStubAarTask = project.tasks.register("zipStubAar", ZipStubAarTask::class.java).get()
        val extraFile =
            tempDir.newFile("libyuv-LICENSE").apply {
                writeText("Copyright 2011 The LibYuv Project Authors. All rights reserved.\n")
            }

        val extension = project.extensions.getByType(AndroidXExtension::class.java)
        val _ = extension.extraLicense {
            it.name.set("MetadataOnly")
            it.url.set("https://example.org/license")
        }
        val _ = extension.extraLicense {
            it.name.set("BSD-3-Clause")
            it.url.set("https://opensource.org/licenses/BSD-3-Clause")
            it.licenseFile.set(extraFile)
        }

        project.addLicensesToPublishedArtifacts(extension.license, extension.extraLicenses.get())

        val mergeTask =
            requireNotNull(
                project.tasks.findByName("mergeLicenseFiles") as? MergeLicenseFilesTask
            ) {
                "Expected mergeLicenseFiles task to be registered"
            }
        val expectedOutputFile =
            project.layout.buildDirectory.file("licenses/LICENSE.txt").get().asFile
        assertThat(mergeTask.outputLicenseFile.get().asFile).isEqualTo(expectedOutputFile)
        assertThat(expectedOutputFile.path).doesNotContain("generated")
        assertThat(jarTask.taskDependencies.getDependencies(jarTask)).contains(mergeTask)
        assertThat(bundleAarTask.taskDependencies.getDependencies(bundleAarTask))
            .contains(mergeTask)
        assertThat(zipStubAarTask.taskDependencies.getDependencies(zipStubAarTask))
            .contains(mergeTask)

        mergeTask.mergeLicenses()
        val mergedText = mergeTask.outputLicenseFile.get().asFile.readText(Charsets.UTF_8)
        assertThat(mergedText).contains("Apache License, Version 2.0")
        assertThat(mergedText)
            .contains("Copyright 2011 The LibYuv Project Authors. All rights reserved.")
    }

    private fun createSupportRootWithPrimaryLicense(): File {
        val supportRoot = tempDir.newFolder("support")
        val apacheDir = File(supportRoot, "buildSrc/allowedLicenses/Apache-2.0")
        apacheDir.mkdirs()
        File(apacheDir, "LICENSE.txt").writeText("Apache License, Version 2.0\n")
        return supportRoot
    }

    private fun createConfiguredProject(supportRoot: File, name: String): Project {
        val project =
            ProjectBuilder.builder().withProjectDir(tempDir.newFolder(name)).withName(name).build()
        project.setSupportRootFolder(supportRoot)
        val group = LibraryGroup("androidx.camera", null)
        project.extensions.create(
            AndroidXImplPlugin.EXTENSION_NAME,
            AndroidXExtension::class.java,
            project,
            emptyMap<String, Version>(),
            listOf(group),
            emptyMap<String, String>(),
            project.provider { emptyList<IncludedProject>() },
            { project.provider { "deadbeef" } },
            { _: String -> },
            { _: String, _: MutableList<String>? -> group },
            ProjectCoordinates.Unversioned(group, group.group),
        )
        return project
    }
}
