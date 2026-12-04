/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.build.dackka

import androidx.build.docs.ProjectStructureMetadata
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.FileReader
import java.io.FileWriter
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.process.ExecOperations
import org.gradle.workers.WorkAction
import org.gradle.workers.WorkParameters
import org.gradle.workers.WorkerExecutor

@CacheableTask
abstract class DackkaTask
@Inject
constructor(private val workerExecutor: WorkerExecutor, private val objects: ObjectFactory) :
    DefaultTask() {

    @get:OutputFile abstract val argsJsonFile: RegularFileProperty

    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val projectStructureMetadataFile: RegularFileProperty

    // Classpath containing Dackka
    @get:Classpath abstract val dackkaClasspath: ConfigurableFileCollection

    // Classpath containing dependencies needed to resolve types for the non-KMP source set
    @get:[InputFiles Classpath]
    abstract val nonKmpDependenciesClasspath: ConfigurableFileCollection

    /**
     * A mapping from KMP target name to classpath containing dependencies needed to resolve types
     * for that target.
     *
     * This is [Internal] but [getAllKmpDependencies] lists the dependencies as [InputFiles].
     */
    @get:Internal abstract val kmpDependenciesClasspathMap: MapProperty<String, FileCollection>

    /**
     * The Android jars to be used in the classpath of the non-KMP source set as well as any
     * android/jvm KMP source sets.
     */
    @get:[InputFiles Classpath]
    abstract val androidJars: ConfigurableFileCollection

    /** File to write trace to. */
    @get:Internal abstract val traceFile: RegularFileProperty

    /** Lists all classpath files (jars and klibs) from [kmpDependenciesClasspathMap]. */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    fun getAllKmpDependencies(): Provider<FileCollection> {
        return kmpDependenciesClasspathMap.map {
            it.values.reduce { allDependencies, sourceSetClasspath ->
                sourceSetClasspath + allDependencies
            }
        }
    }

    // Directory containing the code samples from framework
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val frameworkSamplesDir: DirectoryProperty

    // Directory containing the code samples for non-KMP libraries
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val samplesJvmDir: DirectoryProperty

    // Directory containing the code samples for KMP libraries
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val samplesKmpDir: DirectoryProperty

    // Directory containing the JVM source code for Dackka to process
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val jvmSourcesDir: DirectoryProperty

    // Directory containing the multiplatform source code for Dackka to process
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val multiplatformSourcesDir: DirectoryProperty

    // Directory containing the package-lists
    @get:[InputFiles PathSensitive(PathSensitivity.RELATIVE)]
    abstract val projectListsDirectory: DirectoryProperty

    // Location of generated reference docs
    @get:OutputDirectory abstract val destinationDir: DirectoryProperty

    // Set of packages to exclude for refdoc generation for all languages
    @get:Input abstract val excludedPackages: SetProperty<String>

    // Set of packages to exclude for Java refdoc generation
    @get:Input abstract val excludedPackagesForJava: SetProperty<String>

    // Set of packages to exclude for Kotlin refdoc generation
    @get:Input abstract val excludedPackagesForKotlin: SetProperty<String>

    @get:Input abstract val annotationsNotToDisplay: ListProperty<String>

    @get:Input abstract val annotationsNotToDisplayJava: ListProperty<String>

    @get:Input abstract val annotationsNotToDisplayKotlin: ListProperty<String>

    @get:Input abstract val hidingAnnotations: ListProperty<String>

    @get:Input abstract val nullabilityAnnotations: ListProperty<String>

    // Version metadata for apiSince, only marked as @InputFiles if includeVersionMetadata is true
    @get:Internal abstract val versionMetadataFiles: ConfigurableFileCollection

    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    fun getOptionalVersionMetadataFiles(): ConfigurableFileCollection {
        return if (includeVersionMetadata) {
            versionMetadataFiles
        } else {
            objects.fileCollection()
        }
    }

    // Maps to the system variable LIBRARY_METADATA_FILE containing artifactID and other metadata
    @get:[InputFile PathSensitive(PathSensitivity.NONE)]
    abstract val libraryMetadataFile: RegularFileProperty

    // The base URLs to create source links for classes, functions, and properties, respectively, as
    // format strings with placeholders for the file path and qualified class name, function name,
    // or property name.
    @get:Input abstract val baseSourceLink: Property<String>
    @get:Input abstract val baseFunctionSourceLink: Property<String>
    @get:Input abstract val basePropertySourceLink: Property<String>

    /**
     * Option for whether to include apiSince metadata in the docs. Defaults to including metadata.
     * Run with `--no-version-metadata` to avoid running `generateApi` before `docs`.
     */
    @get:Input
    @set:Option(
        option = "version-metadata",
        description = "Include added-in/deprecated-in API version metadata",
    )
    var includeVersionMetadata: Boolean = true

    /**
     * File to write logged lines from Dackka.
     *
     * All instances of [buildDirectoryPath] in the logs are replaced with `$DOCS_DIR` for
     * consistency between machines.
     */
    @get:OutputFile abstract val loggingFile: RegularFileProperty

    /** Project build directory. Used to rewrite logs to make them consistent between machines. */
    @get:Internal abstract val buildDirectoryPath: Property<String>

    private fun sourceSets(): List<DokkaInputModels.SourceSet> {
        fun getSampleSourceFileCollection(): FileCollection {
            // Filter out non-existent directories as Dackka crashes if you pass it in b/332262321
            val dirs =
                listOf(samplesJvmDir, samplesKmpDir, frameworkSamplesDir).mapNotNull {
                    if (it.get().asFile.exists()) it else null
                }
            return objects.fileCollection().from(dirs)
        }

        val externalDocs = loadPackageLists(projectListsDirectory.get().asFile)

        val gson = DokkaUtils.createGson()
        val multiplatformSourceSets =
            projectStructureMetadataFile
                .get()
                .asFile
                .takeIf { it.exists() }
                ?.let { metadataFile ->
                    val metadata =
                        gson.fromJson(metadataFile.readText(), ProjectStructureMetadata::class.java)
                    // Sort to ensure that child sourceSets come after their parents, b/404784813
                    metadata.sourceSets
                        .sortedWith(compareBy({ it.dependencies.size }, { it.name }))
                        .mapNotNull { sourceSet ->
                            val sourceDir = sourceDirForSourceSet(sourceSet.name)
                            // The source set metadata includes source sets with no source files,
                            // skip these ones.
                            if (!sourceDir.exists()) return@mapNotNull null

                            val dependentSourceSets = buildList {
                                // Only include dependent source sets which have source files (the
                                // source set metadata includes all possible source sets, and the
                                // ones without source files are not created as dackka source sets)
                                addAll(
                                    sourceSet.dependencies.filter {
                                        sourceDirForSourceSet(it).exists()
                                    }
                                )
                                // Include a dependency on the main non-KMP source set for jvm
                                // source sets to make references from these source sets to non
                                // KMP projects resolve (b/484050995).
                                if (sourceSet.analysisPlatform.androidOrJvm()) {
                                    add("main")
                                }
                            }

                            DokkaInputModels.SourceSet(
                                id = sourceSetIdForSourceSet(sourceSet.name),
                                displayName = sourceSet.name,
                                analysisPlatform = sourceSet.analysisPlatform,
                                sourceRoots = objects.fileCollection().from(sourceDir),
                                // All KMP samples are in the common source set, where they can be
                                // accessed from other KMP source sets as well.
                                samples =
                                    if (sourceSet.name == "commonMain") {
                                        getSampleSourceFileCollection()
                                    } else {
                                        objects.fileCollection()
                                    },
                                includes = objects.fileCollection().from(includesFiles(sourceDir)),
                                classpath =
                                    classpathForSourceSet(
                                        metadata.sourceSetsDependentOn(sourceSet.name).toList(),
                                        sourceSet.analysisPlatform,
                                    ),
                                externalDocumentationLinks = externalDocs,
                                dependentSourceSets =
                                    dependentSourceSets.map { sourceSetIdForSourceSet(it) },
                                noJdkLink = !sourceSet.analysisPlatform.androidOrJvm(),
                                noAndroidSdkLink =
                                    sourceSet.analysisPlatform != DokkaAnalysisPlatform.ANDROID,
                                noStdlibLink = false,
                                // Dackka source link configuration doesn't use the Dokka version
                                sourceLinks = emptyList(),
                            )
                        }
                } ?: emptyList()
        return listOf(
            DokkaInputModels.SourceSet(
                id = sourceSetIdForSourceSet("main"),
                displayName = "main",
                analysisPlatform = DokkaAnalysisPlatform.ANDROID,
                sourceRoots = objects.fileCollection().from(jvmSourcesDir),
                // All samples are assumed to be in the common source set if there is one
                samples =
                    if (multiplatformSourceSets.isNotEmpty()) {
                        objects.fileCollection()
                    } else {
                        getSampleSourceFileCollection()
                    },
                includes = objects.fileCollection().from(includesFiles(jvmSourcesDir.get().asFile)),
                classpath = nonKmpDependenciesClasspath + androidJars,
                externalDocumentationLinks = externalDocs,
                dependentSourceSets = emptyList(),
                noJdkLink = false,
                noAndroidSdkLink = false,
                noStdlibLink = false,
                // Dackka source link configuration doesn't use the Dokka version
                sourceLinks = emptyList(),
            )
        ) + multiplatformSourceSets
    }

    /**
     * Returns the source directory for the KMP source set with [name]. The returned directory is
     * not guaranteed to exist.
     */
    private fun sourceDirForSourceSet(name: String): File {
        return multiplatformSourcesDir.get().asFile.resolve(name)
    }

    /**
     * Computes the classpath for a source set based on the [dependentSourceSets] and the
     * [analysisPlatform].
     *
     * The [dependentSourceSets] should be the names of all source sets with a depends on
     * relationship to this one. All the classpaths for [dependentSourceSets] from
     * [kmpDependenciesClasspathMap] will be included in this classpath.
     */
    private fun classpathForSourceSet(
        dependentSourceSets: List<String>,
        analysisPlatform: DokkaAnalysisPlatform,
    ): FileCollection {
        // Find the classpaths associated with any targets matching dependentSourceSets.
        val associatedClasspaths =
            kmpDependenciesClasspathMap.get().filterKeys { it in dependentSourceSets }
        // Aggregate all associated classpaths into one file collection.
        val classpath = associatedClasspaths.values.reduce { acc, files -> acc + files }

        // Also include android jars when the source set could be part of an android compilation.
        return if (
            analysisPlatform.androidOrJvm() || analysisPlatform == DokkaAnalysisPlatform.COMMON
        ) {
            classpath + androidJars
        } else {
            classpath
        }
    }

    /**
     * Creates [DokkaInputModels.GlobalDocsLink]s with the package-list file and URL for each
     * package-list in the [packageLists] directory.
     *
     * It is expected that each subdirectory of [packageLists] contains a `package-list` file and
     * `url` file, where `url` contains the URL of an external refdocs site and `package-list`
     * contains the list of packages documented at that site.
     */
    private fun loadPackageLists(packageLists: File): List<DokkaInputModels.GlobalDocsLink> {
        return packageLists.listFiles().mapNotNull { dir ->
            // Skip non-directory files like the README.
            if (!dir.isDirectory) return@mapNotNull null
            val packageList = File(dir, "package-list")
            val urlFile = File(dir, "url")
            DokkaInputModels.GlobalDocsLink(
                url = urlFile.readText().trim(),
                packageListUrl = "file://${packageList.absolutePath}",
            )
        }
    }

    // Documentation for Dackka command line usage and arguments can be found at
    // https://kotlin.github.io/dokka/1.6.0/user_guide/cli/usage/
    // Documentation for the DevsitePlugin arguments can be found at
    // https://cs.android.com/androidx/platform/tools/dokka-devsite-plugin/+/master:src/main/java/com/google/devsite/DevsiteConfiguration.kt
    private fun computeArguments(): File {
        val gson = DokkaUtils.createGson()
        val linksConfiguration = ""
        val jsonMap =
            mapOf(
                "outputDir" to destinationDir.get().asFile.path,
                "globalLinks" to linksConfiguration,
                "sourceSets" to sourceSets(),
                "offlineMode" to "true",
                "noJdkLink" to "true",
                "pluginsConfiguration" to
                    listOf(
                        mapOf(
                            "fqPluginName" to "com.google.devsite.DevsitePlugin",
                            "serializationFormat" to "JSON",
                            // values is a JSON string
                            "values" to
                                gson.toJson(
                                    mapOf(
                                        "projectPath" to "androidx",
                                        "javaDocsPath" to "",
                                        "kotlinDocsPath" to "kotlin",
                                        "excludedPackages" to excludedPackages.get(),
                                        "excludedPackagesForJava" to excludedPackagesForJava.get(),
                                        "excludedPackagesForKotlin" to
                                            excludedPackagesForKotlin.get(),
                                        "libraryMetadataFilename" to
                                            libraryMetadataFile.get().toString(),
                                        "baseSourceLink" to baseSourceLink.get(),
                                        "baseFunctionSourceLink" to baseFunctionSourceLink.get(),
                                        "basePropertySourceLink" to basePropertySourceLink.get(),
                                        "annotationsNotToDisplay" to annotationsNotToDisplay.get(),
                                        "annotationsNotToDisplayJava" to
                                            annotationsNotToDisplayJava.get(),
                                        "annotationsNotToDisplayKotlin" to
                                            annotationsNotToDisplayKotlin.get(),
                                        "hidingAnnotations" to hidingAnnotations.get(),
                                        "internalApiAnnotationsHideElements" to "true",
                                        "versionMetadataFilenames" to getVersionMetadataFiles(),
                                        "validNullabilityAnnotations" to
                                            nullabilityAnnotations.get(),
                                        "traceFile" to traceFile.get().asFile.absolutePath,
                                        "unlinkedExternalPackages" to unlinkedExternalPackages,
                                    )
                                ),
                        )
                    ),
            )

        val json = gson.toJson(jsonMap)
        return argsJsonFile.get().asFile.apply { writeText(json) }
    }

    /**
     * If version metadata shouldn't be included in the docs, returns an empty list. Otherwise,
     * returns the list of version metadata files after checking if they're all JSON. If version
     * metadata does not exist for a project, it's possible that a configuration which isn't an
     * exact match of the version metadata attributes to be selected as version metadata.
     */
    private fun getVersionMetadataFiles(): List<File> {
        val (json, nonJson) =
            getOptionalVersionMetadataFiles().files.partition { it.extension == "json" }
        if (nonJson.isNotEmpty()) {
            logger.error(
                "The following were resolved as version metadata files but are not JSON files. " +
                    "If these projects do not have API tracking enabled (e.g. compiler plugin, " +
                    "annotation processor, proto), they should not be included in the docs. " +
                    "Remove the projects from `docs-public/build.gradle` and/or " +
                    "`docs-tip-of-tree/build.gradle`.\n" +
                    nonJson.joinToString("\n")
            )
        }
        return json
    }

    @TaskAction
    fun generate() {
        val workQueue = workerExecutor.noIsolation()
        val argsFile = computeArguments()
        val tmpLoggingFile = File(temporaryDir, "tmp.log")
        workQueue.submit(DackkaWorkAction::class.java) { parameters ->
            parameters.args.set(listOf(argsFile.path, "-loggingLevel", "WARN"))
            parameters.classpath.set(dackkaClasspath)
            parameters.loggingFile.set(tmpLoggingFile)
        }

        // After Dackka has finished, rewrite the logging file to replace machine-specific paths
        workerExecutor.await()
        val buildDirectoryPath = buildDirectoryPath.get()
        BufferedWriter(FileWriter(loggingFile.get().asFile)).use { writer ->
            BufferedReader(FileReader(tmpLoggingFile)).use { reader ->
                for (line in reader.lines()) {
                    writer.write(line.replace(buildDirectoryPath, $$"$DOCS_DIR"))
                    writer.newLine()
                }
            }
        }
    }

    companion object {
        private val unlinkedExternalPackages =
            listOf(
                // Public docs don't exist
                "androidx.legacy.content",
                "androidx.viewbinding",
                "com.android.adblib",
                "com.android.extensions.appfunctions",
                "com.google.android.apps.common.testing.accessibility.framework",
                "com.google.android.apps.common.testing.accessibility.framework.integrations.espresso",
                "com.google.android.wearable.input",
                "com.google.common.util.concurrent.internal",
                "io.antmedia.rtmp_client",
                "junit.framework",
                "kotlin.internal",
                "org.junit.internal",
                "platform.CoreGraphics",
                "platform.Metal",
                "platform.UIKit",
                // References to hidden APIs (TODO b/569950872)
                "androidx.compose.foundation.text.input.internal",
                "androidx.compose.material.internal",
                "androidx.compose.material3.internal",
                "androidx.compose.material3.tokens",
                "androidx.core",
                "androidx.core.app.unusedapprestrictions",
                "androidx.leanback",
                "androidx.lifecycle.viewmodel.internal",
                "androidx.media3",
                "androidx.room3.coroutines",
                "androidx.slice.view",
                "androidx.test.internal.runner.hidden",
                "androidx.test.uiautomator.internal",
                "androidx.wear.protolayout.proto",
                "androidx.xr.projected.platform",
            )
    }
}

interface DackkaParams : WorkParameters {
    val args: ListProperty<String>
    val classpath: SetProperty<File>
    val loggingFile: RegularFileProperty
}

abstract class DackkaWorkAction @Inject constructor(private val execOperations: ExecOperations) :
    WorkAction<DackkaParams> {
    override fun execute() {
        execOperations.javaexec {
            it.mainClass.set("org.jetbrains.dokka.MainKt")
            it.args = parameters.args.get()
            // b/553124184
            it.jvmArgs = listOf("--sun-misc-unsafe-memory-access=allow")
            it.classpath(parameters.classpath.get())
            it.standardOutput = FileOutputStream(parameters.loggingFile.get().asFile)
        }
    }
}

private fun includesFiles(sourceRoot: File): List<File> {
    return sourceRoot.walkTopDown().filter { it.name.endsWith("documentation.md") }.toList()
}

private fun sourceSetIdForSourceSet(name: String): DokkaInputModels.SourceSetId {
    return DokkaInputModels.SourceSetId(scopeId = "androidx", sourceSetName = name)
}
