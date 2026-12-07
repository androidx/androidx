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

package androidx.build.sources

import androidx.build.LazyInputsCopyTask
import androidx.build.capitalize
import androidx.build.dackka.DokkaAnalysisPlatform
import androidx.build.dackka.docsPlatform
import androidx.build.multiplatformExtension
import androidx.build.registerAsComponentForKmpPublishing
import androidx.build.registerAsComponentForPublishing
import androidx.build.sources.SourceJarAttributeConfiguration.multiplatformUsage
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.android.build.api.variant.LibraryVariant
import com.google.gson.GsonBuilder
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.attributes.Bundling
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.DocsType
import org.gradle.api.attributes.Usage
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Jar
import org.gradle.kotlin.dsl.named
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation.Companion.MAIN_COMPILATION_NAME
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget

/**
 * Sets up a source jar task for an Android library project.
 *
 * @param generated R.java file to enable documenting Android resources
 */
fun Project.configureSourceJarForAndroid(
    libraryVariant: LibraryVariant,
    samplesProjects: Provider<Set<Project>>,
    rJavaSource: FileCollection,
) {
    val allSources =
        project.files(libraryVariant.sources.java?.all) +
            project.files(libraryVariant.sources.kotlin?.all) +
            rJavaSource
    val sourceJar =
        tasks.register("sourceJar${libraryVariant.name.capitalize()}", Jar::class.java) { task ->
            task.archiveClassifier.set("sources")
            task.from(allSources)
            task.exclude { it.file.path.contains("generated") }
            // Do not allow source files with duplicate names, information would be lost
            // otherwise.
            task.duplicatesStrategy = DuplicatesStrategy.FAIL
        }
    registerSourcesVariant(sourceJar)

    val publishingVariants =
        project.multiplatformExtension?.let {
            listOf(
                PublishingVariant.AgpLibrarySourcesElements,
                PublishingVariant.KmpSourcesElements,
            )
        } ?: listOf(PublishingVariant.SourcesElements)

    registerSamplesLibraries(samplesProjects, publishingVariants)

    configurations.whenObjectAdded {
        if (it.name == "releaseSourcesElements") {
            it.isCanBeConsumed = false
        }
    }

    val disableNames = setOf("releaseSourcesJar")
    disableUnusedSourceJarTasks(disableNames)
}

fun Project.configureMultiplatformSourcesForAndroid(samplesProjects: Provider<Set<Project>>) =
    registerSamplesLibraries(
        samplesProjects,
        listOf(PublishingVariant.KmpSourcesElements, PublishingVariant.AgpKmpSourcesElements),
    )

/** Sets up a source jar task for a Java library project. */
fun Project.configureSourceJarForJava(samplesProjects: Provider<Set<Project>>) {
    val sourceJar =
        tasks.register("sourceJar", Jar::class.java) { task ->
            task.archiveClassifier.set("sources")

            // Do not allow source files with duplicate names, information would be lost otherwise.
            // Different sourceSets in KMP should use different platform infixes, see b/203764756
            task.duplicatesStrategy = DuplicatesStrategy.FAIL

            extensions.findByType(JavaPluginExtension::class.java)?.let { javaExtension ->
                // Since KotlinPlugin applies JavaPlugin, it's possible for JavaPlugin to exist, but
                // not to have "main".  Eventually, we should stop expecting to grab sourceSets by
                // name
                // (b/235828421)
                javaExtension.sourceSets.findByName("main")?.let {
                    task.from(it.allSource.sourceDirectories)
                }
            }

            extensions.findByType(KotlinMultiplatformExtension::class.java)?.let { kmpExtension ->
                for (sourceSetName in listOf("commonMain", "jvmMain")) {
                    kmpExtension.sourceSets.findByName(sourceSetName)?.let { sourceSet ->
                        task.from(sourceSet.kotlin.sourceDirectories)
                    }
                }
            }
        }
    registerSourcesVariant(sourceJar)
    registerSamplesLibraries(samplesProjects, listOf(PublishingVariant.SourcesElements))

    val disableNames = setOf("kotlinSourcesJar")
    disableUnusedSourceJarTasks(disableNames)
}

/**
 * Sets up the source jar for a multiplatform project.
 *
 * @param rJavaSource generated R.java file to enable documenting Android resources
 */
fun Project.configureSourceJarForMultiplatform(
    rJavaSource: FileCollection,
    isolatedProjectEnabled: Boolean,
) {
    val kmpExtension =
        multiplatformExtension
            ?: throw GradleException(
                "Unable to find multiplatform extension while configuring multiplatform source JAR"
            )
    val metadataFile = layout.buildDirectory.file(PROJECT_STRUCTURE_METADATA_FILEPATH)
    val multiplatformMetadataTask =
        tasks.register("createMultiplatformMetadata", CreateMultiplatformMetadata::class.java) {
            it.metadataFile.set(metadataFile)
            it.sourceSetMetadata = project.provider {
                createSourceSetMetadata(kmpExtension, isolatedProjectEnabled)
            }
        }
    val sourceJar =
        tasks.register("multiplatformSourceJar", Jar::class.java) { task ->
            task.dependsOn(multiplatformMetadataTask)
            task.archiveClassifier.set("multiplatform-sources")

            // Do not allow source files with duplicate names, information would be lost otherwise.
            // Different sourceSets in KMP should use different platform infixes, see b/203764756
            task.duplicatesStrategy = DuplicatesStrategy.FAIL
            kmpExtension.targets
                // Filter out sources from stub targets as they are not intended to be documented
                .filterNot { it.name in setOfStubTargets }
                .flatMap { it.mainCompilation().allKotlinSourceSets }
                .toSet()
                // Sort sourceSets to ensure child sourceSets come after their parents, b/404784813
                .sortedWith(compareBy({ it.dependsOn.size }, { it.name }))
                .forEach { sourceSet ->
                    task.from(sourceSet.kotlin.srcDirs) { copySpec ->
                        copySpec.into(sourceSet.name)
                    }
                }
            task.metaInf.from(metadataFile)
            // Set R.java (if it exists) as being part of the android source set.
            task.from(rJavaSource) { copySpec -> copySpec.into("androidMain") }
        }
    registerMultiplatformSourcesVariant(sourceJar)

    val disableNames = setOf("kotlinSourcesJar")
    disableUnusedSourceJarTasks(disableNames)
}

fun Project.disableUnusedSourceJarTasks(disableNames: Set<String>) {
    project.tasks.configureEach { task ->
        if (disableNames.contains(task.name)) {
            task.enabled = false
        }
    }
}

private fun Project.registerMultiplatformSourcesVariant(sourceJar: TaskProvider<Jar>) =
    registerSourcesVariant(PublishingVariant.KmpSourcesElements.name, sourceJar, multiplatformUsage)
        .also { registerAsComponentForKmpPublishing(it) }

private fun Project.registerSourcesVariant(sourceJar: TaskProvider<Jar>) =
    registerSourcesVariant(
        PublishingVariant.SourcesElements.name,
        sourceJar,
        objects.named(Usage.JAVA_RUNTIME),
    )

private fun Project.registerSourcesVariant(
    configurationName: String,
    sourceJar: TaskProvider<Jar>,
    usage: Usage,
) =
    configurations.create(configurationName) { gradleVariant ->
        gradleVariant.isCanBeResolved = false
        gradleVariant.attributes.attribute(Usage.USAGE_ATTRIBUTE, usage)
        gradleVariant.attributes.attribute(
            Category.CATEGORY_ATTRIBUTE,
            objects.named<Category>(Category.DOCUMENTATION),
        )
        gradleVariant.attributes.attribute(
            Bundling.BUNDLING_ATTRIBUTE,
            objects.named<Bundling>(Bundling.EXTERNAL),
        )
        gradleVariant.attributes.attribute(
            DocsType.DOCS_TYPE_ATTRIBUTE,
            objects.named<DocsType>(DocsType.SOURCES),
        )
        gradleVariant.outgoing.artifact(sourceJar)
        registerAsComponentForPublishing(gradleVariant)
    }

/**
 * Finds the main compilation for a source set, usually called 'main' but for android we need to
 * search for 'release' instead.
 */
private fun KotlinTarget.mainCompilation() =
    compilations.findByName(MAIN_COMPILATION_NAME) ?: compilations.getByName("release")

/**
 * Writes a metadata file to the given [metadataFile] location for all multiplatform Kotlin source
 * sets including their dependencies and analysisPlatform. This is consumed when we are reading
 * source JARs so that we can pass the correct inputs to Dackka.
 */
@CacheableTask
abstract class CreateMultiplatformMetadata : DefaultTask() {
    @Input lateinit var sourceSetMetadata: Provider<Map<String, Any>>

    @get:OutputFile abstract val metadataFile: RegularFileProperty

    @TaskAction
    fun execute() {
        metadataFile.get().asFile.apply {
            parentFile.mkdirs()
            createNewFile()
            val gson = GsonBuilder().setPrettyPrinting().create()
            writeText(gson.toJson(sourceSetMetadata.get()))
        }
    }
}

fun createSourceSetMetadata(
    kmpExtension: KotlinMultiplatformExtension,
    isolatedProjectEnabled: Boolean,
): Map<String, Any> {
    // Build a mapping from each source set to the analysis platform for that source set. If a
    // source set is used by several targets, the analysis platform is found by merging the
    // platforms from all targets.
    val sourceSetToPlatforms = mutableMapOf<String, DokkaAnalysisPlatform>()
    kmpExtension.targets.forEach { target ->
        val platform = target.docsPlatform()
        // Skip the metadata compilation.
        if (platform == DokkaAnalysisPlatform.COMMON) return@forEach
        // Add or update each source set in the mapping.
        for (sourceSet in target.mainCompilation().allKotlinSourceSets) {
            val current = sourceSetToPlatforms[sourceSet.name]
            sourceSetToPlatforms[sourceSet.name] = platform.merge(current)
        }
    }

    val sourceSetsByName = mutableMapOf<String, Map<String, Any>>()
    kmpExtension.targets.forEach { target ->
        // Skip adding entries for stub targets are they are not intended to be documented
        if (target.name in setOfStubTargets) return@forEach
        target.mainCompilation().allKotlinSourceSets.forEach {
            if (it.name !in sourceSetsByName) {
                sourceSetsByName[it.name] =
                    mapOf(
                        "name" to it.name,
                        "dependencies" to it.transitiveDependsOn().map { it.name }.sorted(),
                        "analysisPlatform" to
                            (sourceSetToPlatforms[it.name]?.jsonName
                                ?: if (isolatedProjectEnabled) DokkaAnalysisPlatform.JS.jsonName
                                // https://youtrack.jetbrains.com/projects/KT/issues/KT-80311
                                else throw Exception("Missing sourceSet mapping")),
                    )
            }
        }
    }
    return mapOf("sourceSets" to sourceSetsByName.keys.sorted().map { sourceSetsByName[it] })
}

private fun KotlinSourceSet.transitiveDependsOn(): Set<KotlinSourceSet> {
    val directDependencies = this.dependsOn
    return directDependencies + directDependencies.flatMap { it.transitiveDependsOn() }
}

private fun Project.registerSamplesLibraries(
    samplesProjects: Provider<Set<Project>>,
    publishingVariants: List<PublishingVariant>,
) =
    samplesProjects.get().forEach { sampleProject ->
        dependencies.add("samples", dependencyFactory.createProjectDependency(sampleProject.path))
        updateCopySampleSourceJarsTaskWithVariant(publishingVariants.map { it.name })
    }

/**
 * Updates the published variants with the output of [LazyInputsCopyTask]. This function must be
 * called in the stack of [LibraryAndroidComponentsExtension.onVariants] as at that stage,
 * [AndroidXExtension.samplesProjects] would be populated.
 */
private fun Project.updateCopySampleSourceJarsTaskWithVariant(publishingVariants: List<String>) {
    val copySampleJarTask = tasks.named("copySampleSourceJars", LazyInputsCopyTask::class.java)
    val configuredVariants = mutableListOf<String>()
    configurations.configureEach { config ->
        if (config.name in publishingVariants) {
            // Register the sample source jar as an outgoing artifact of the publishing variant
            config.outgoing.artifact(copySampleJarTask.flatMap { it.destinationJar }) {
                // The only place where this classifier is load-bearing is when we filter sample
                // source jars out in our AndroidXDocsImplPlugin.configureUnzipJvmSourcesTasks
                it.classifier = "samples-sources"
            }
            configuredVariants.add(config.name)
        }
    }
    // Check that all the variants are configured because we only configure when the name matches
    // and could fail silently if we never see a matching configuration
    gradle.taskGraph.whenReady {
        if (!configuredVariants.containsAll(publishingVariants)) {
            val unconfiguredVariants =
                (publishingVariants.toSet() - configuredVariants.toSet()).joinToString(", ")
            throw GradleException(
                "Sample source jar tasks were not configured for $unconfiguredVariants"
            )
        }
    }
}

/**
 * Set of targets are there to serve as stubs, but are not expected to be consumed by library
 * consumers.
 */
private val setOfStubTargets = setOf("commonStubs", "jvmStubs", "linuxx64Stubs")

internal const val PROJECT_STRUCTURE_METADATA_FILENAME = "kotlin-project-structure-metadata.json"

private const val PROJECT_STRUCTURE_METADATA_FILEPATH =
    "project_structure_metadata/$PROJECT_STRUCTURE_METADATA_FILENAME"

internal sealed class PublishingVariant(val name: String) {
    data object SourcesElements : PublishingVariant("sourcesElements")

    data object AgpKmpSourcesElements : PublishingVariant("androidSourcesElements-published")

    data object AgpLibrarySourcesElements : PublishingVariant("releaseSourcesElements")

    data object KmpSourcesElements : PublishingVariant("androidxSourcesElements")
}
