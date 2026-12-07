/*
 * Copyright 2024 The Android Open Source Project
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

import androidx.build.ExtraLicense
import androidx.build.License
import androidx.build.ZipStubAarTask
import androidx.build.androidXExtension
import androidx.build.getSupportRootFolder
import androidx.build.multiplatformExtension
import java.io.File
import java.nio.file.Files
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.bundling.Zip
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.withType
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget
import org.jetbrains.kotlin.gradle.tasks.CInteropProcess

/** Adds license file to published JAR, AAR, and Klib artifacts. */
internal fun Project.addLicensesToPublishedArtifacts(
    license: License,
    extraLicenses: Collection<ExtraLicense>,
) {
    val groupSubdir = androidXExtension.mavenGroup?.group!!.replace('.', '/')
    val projectSubdir = File(groupSubdir, project.name)
    val licenseUrl = license.url.get()
    val primaryLicenseFile =
        checkNotNull(licenseUrlToLicenseFile[licenseUrl]) {
            "The license $licenseUrl being added to the project ${project.path} is not approved."
        }

    val extraLicenseFileProperties =
        extraLicenses.filter { it.licenseFile.isPresent }.map { it.licenseFile }
    val licenseFileProvider: Provider<RegularFile> =
        if (extraLicenseFileProperties.isEmpty()) {
            objects.fileProperty().fileValue(primaryLicenseFile)
        } else {
            val mergeLicensesTask =
                tasks.register("mergeLicenseFiles", MergeLicenseFilesTask::class.java) { task ->
                    task.primaryLicenseFile.set(primaryLicenseFile)
                    task.extraLicenseFiles.from(extraLicenseFileProperties)
                    // Keep outside "generated/" so SourceJarTaskHelper's exclude filter
                    // does not drop LICENSE.txt from -sources.jar.
                    task.outputLicenseFile.set(layout.buildDirectory.file("licenses/LICENSE.txt"))
                }
            mergeLicensesTask.flatMap { it.outputLicenseFile }
        }

    // Remove when Gradle creates API for adding license file and setting its location:
    // https://github.com/gradle/gradle/issues/29536
    tasks.withType<Jar>().configureEach { task ->
        task.from(licenseFileProvider) { it.into("META-INF/$projectSubdir") }
    }

    // Remove when AGP creates API for adding license file and setting its location:
    // https://issuetracker.google.com/337785420
    tasks.withType<Zip>().configureEach { task ->
        if (task.name.startsWith("bundle") && task.name.endsWith("Aar")) {
            task.from(licenseFileProvider) { it.into("META-INF/$projectSubdir") }
        }
    }

    tasks.withType<ZipStubAarTask>().configureEach { task ->
        task.from(licenseFileProvider) { it.into("META-INF/$projectSubdir") }
    }

    val kmpSubdir = "/default/licenses/$projectSubdir"
    // Remove when KMP creates API for adding license file and setting its location:
    // https://youtrack.jetbrains.com/issue/KT-69084
    tasks.withType<CInteropProcess>().configureEach { task ->
        if (extraLicenseFileProperties.isNotEmpty()) {
            task.inputs
                .file(licenseFileProvider)
                .withPropertyName("licenseFile")
                .withPathSensitivity(PathSensitivity.NONE)
        }
        task.doLast {
            val licenseDir = File(task.outputFileProvider.get(), kmpSubdir).toPath()
            Files.createDirectories(licenseDir)
            Files.write(
                licenseDir.resolve("LICENSE.txt"),
                licenseFileProvider.get().asFile.readBytes(),
            )
        }
    }

    // Remove when KMP creates API for adding license file and setting its location:
    // https://youtrack.jetbrains.com/issue/KT-69084
    multiplatformExtension?.targets?.withType<KotlinNativeTarget>()?.configureEach { target ->
        target.compilations.configureEach { compilation ->
            val compileTaskOutputFileProvider =
                compilation.compileTaskProvider.flatMap { it.outputFile }

            compilation.compileTaskProvider.configure { task ->
                if (extraLicenseFileProperties.isNotEmpty()) {
                    task.inputs
                        .file(licenseFileProvider)
                        .withPropertyName("licenseFile")
                        .withPathSensitivity(PathSensitivity.NONE)
                }
                task.doLast {
                    val licenseDir = File(compileTaskOutputFileProvider.get(), kmpSubdir).toPath()
                    Files.createDirectories(licenseDir)
                    Files.write(
                        licenseDir.resolve("LICENSE.txt"),
                        licenseFileProvider.get().asFile.readBytes(),
                    )
                }
            }
        }
    }
}

/**
 * Merges the project's primary license text with any extra third-party license files into a single
 * deterministic `LICENSE.txt`.
 */
@DisableCachingByDefault(because = "Trivial text concatenation; not worth caching")
abstract class MergeLicenseFilesTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val primaryLicenseFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val extraLicenseFiles: ConfigurableFileCollection

    @get:OutputFile abstract val outputLicenseFile: RegularFileProperty

    @TaskAction
    fun mergeLicenses() {
        val primaryText = primaryLicenseFile.get().asFile.readText(Charsets.UTF_8).trimEnd()
        val extraTexts =
            extraLicenseFiles.files
                .map { file ->
                    check(file.isFile) {
                        "Extra license file does not exist or is not a file: ${file.absolutePath}"
                    }
                    val text = file.readText(Charsets.UTF_8).trimEnd()
                    check(text.isNotBlank()) {
                        "Extra license file is empty: ${file.absolutePath}"
                    }
                    text
                }
                // PathSensitivity.NONE fingerprints ignore file order; sort for deterministic
                // output.
                .sorted()

        val divider = "\n\n" + "=".repeat(80) + "\n\n"
        val merged = buildString {
            append(primaryText)
            for (extraText in extraTexts) {
                append(divider)
                append(extraText)
            }
            append('\n')
        }
        val output = outputLicenseFile.get().asFile
        output.parentFile.mkdirs()
        output.writeText(merged, Charsets.UTF_8)
    }
}

private val Project.licenseUrlToLicenseFile: Map<String, File>
    get() {
        val allowedLicensesFolder = File(getSupportRootFolder(), "buildSrc/allowedLicenses")
        return mapOf(
            "http://www.apache.org/licenses/LICENSE-2.0.txt" to
                File("$allowedLicensesFolder/Apache-2.0/LICENSE.txt"),
            "https://opensource.org/licenses/BSD-3-Clause" to
                File("$allowedLicensesFolder/BSD-3-Clause/LICENSE.txt"),
        )
    }
