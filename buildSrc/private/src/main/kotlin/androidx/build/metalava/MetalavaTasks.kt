/*
 * Copyright 2018 The Android Open Source Project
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

package androidx.build.metalava

import androidx.build.AndroidXExtension
import androidx.build.addFilterableTasks
import androidx.build.addToBuildOnServer
import androidx.build.addToCheckTask
import androidx.build.checkapi.AndroidMultiplatformApiTaskConfig
import androidx.build.checkapi.ApiBaselinesLocation
import androidx.build.checkapi.ApiLocation
import androidx.build.checkapi.ApiTaskConfig
import androidx.build.checkapi.CompilationInputs
import androidx.build.checkapi.KmpNoJvmApiTaskConfig
import androidx.build.checkapi.LibraryApiTaskConfig
import androidx.build.checkapi.MultiplatformCompilationInputs
import androidx.build.checkapi.SourceSetInputs
import androidx.build.checkapi.getRequiredCompatibilityApiLocation
import androidx.build.getLibraryClasspath
import androidx.build.uptodatedness.cacheEvenIfNoOutputs
import androidx.build.version
import org.gradle.api.Project
import org.gradle.api.file.FileCollection
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.gradle.api.tasks.TaskProvider
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

internal object MetalavaTasks {

    fun setupProject(
        project: Project,
        compilationInputs: CompilationInputs,
        generateApiDependencies: FileCollection,
        extension: AndroidXExtension,
        androidManifest: Provider<RegularFile>?,
        baselinesApiLocation: ApiBaselinesLocation,
        builtApiLocation: Provider<ApiLocation>,
        outputApiLocations: List<ApiLocation>,
        config: ApiTaskConfig,
    ) {
        val metalavaClasspath = project.getMetalavaClasspath()
        val version = project.version()

        // Policy: If the artifact belongs to an atomic (e.g. same-version) group, we don't enforce
        // binary compatibility for APIs annotated with @RestrictTo(LIBRARY_GROUP). This is
        // implemented by excluding APIs with this annotation from the restricted API file.
        val generateRestrictToLibraryGroupAPIs = !extension.mavenGroup!!.requireSameVersion
        val kotlinSourceLevel: Provider<KotlinVersion> = extension.kotlinApiVersion
        val targetsJavaConsumers = extension.type.map { !it.targetsKotlinConsumersOnly }
        val includeReceiverKeyword: Provider<Boolean> = extension.metalavaIncludeReceiverKeyword
        val multiplatform = compilationInputs is MultiplatformCompilationInputs
        val hasJvmOrAndroidTarget = config !is KmpNoJvmApiTaskConfig
        val hasAndroidTarget =
            config is LibraryApiTaskConfig || config is AndroidMultiplatformApiTaskConfig

        val generateApi =
            project.tasks.register("generateApi", GenerateApiTask::class.java) { task ->
                task.group = "API"
                task.description = "Generates API files from source"
                task.apiLocation.set(builtApiLocation)
                task.metalavaClasspath.from(metalavaClasspath)
                task.generateRestrictToLibraryGroupAPIs.set(generateRestrictToLibraryGroupAPIs)
                task.baselines.set(baselinesApiLocation)
                task.targetsJavaConsumers.set(targetsJavaConsumers)
                task.kotlinSourceLevel.set(kotlinSourceLevel)
                task.multiplatform.set(multiplatform)
                task.hasJvmOrAndroidTarget.set(hasJvmOrAndroidTarget)
                task.includeReceiverKeyword.set(includeReceiverKeyword)

                // Arguments needed for generating the API levels JSON
                task.projectApiDirectory.set(project.layout.projectDirectory.dir("api"))
                task.currentVersion.set(version)

                applyInputs(compilationInputs, task, generateApiDependencies, androidManifest)
                // If we will be updating the api lint baselines, then we should do that before
                // using it to validate the generated api
                task.mustRunAfter("updateApiLintBaseline")
            }
        // TODO(b/491425901): KMP version metadata isn't generated
        if (hasJvmOrAndroidTarget) {
            project.registerVersionMetadataComponent(generateApi)
        }

        // Policy: If the artifact has previously been released, e.g. has a beta or later API file
        // checked in, then we must verify "release compatibility" against the work-in-progress
        // API file.
        var checkApiRelease: TaskProvider<CheckApiCompatibilityTask>? = null
        var ignoreApiChanges: TaskProvider<IgnoreApiChangesTask>? = null
        var regenerateCompatApi: TaskProvider<RegenerateCompatibilityApiTask>? = null
        project.getRequiredCompatibilityApiLocation()?.let { lastReleasedApiFile ->
            checkApiRelease =
                project.tasks.register("checkApiRelease", CheckApiCompatibilityTask::class.java) {
                    task ->
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.referenceApi.set(lastReleasedApiFile)
                    task.baselines.set(baselinesApiLocation)
                    task.api.set(builtApiLocation)
                    task.version.set(version)
                    task.dependencyClasspath.from(compilationInputs.dependencyClasspath)
                    task.bootClasspath.from(compilationInputs.bootClasspath)
                    task.targetsJavaConsumers.set(targetsJavaConsumers)
                    task.cacheEvenIfNoOutputs()
                    task.dependsOn(generateApi)
                }

            ignoreApiChanges =
                project.tasks.register("ignoreApiChanges", IgnoreApiChangesTask::class.java) { task
                    ->
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.referenceApi.set(checkApiRelease.flatMap { it.referenceApi })
                    task.baselines.set(checkApiRelease.flatMap { it.baselines })
                    task.api.set(builtApiLocation)
                    task.version.set(version)
                    task.dependencyClasspath.from(compilationInputs.dependencyClasspath)
                    task.bootClasspath.from(compilationInputs.bootClasspath)
                    task.targetsJavaConsumers.set(targetsJavaConsumers)
                    task.dependsOn(generateApi)
                }

            regenerateCompatApi =
                RegenerateCompatibilityApiTask.configureTask(
                    project,
                    lastReleasedApiFile,
                    kotlinSourceLevel,
                    generateRestrictToLibraryGroupAPIs,
                    metalavaClasspath,
                    hasAndroidTarget,
                    hasJvmOrAndroidTarget,
                    multiplatform,
                    targetsJavaConsumers,
                    includeReceiverKeyword,
                    compilationInputs.bootClasspath,
                )

            if (regenerateCompatApi != null) {
                // ignoreApiChanges depends on the output of this task for the "last released" API
                // surface. Make sure it always runs *after* the regenerateOldApis task.
                ignoreApiChanges.configure { it.mustRunAfter(regenerateCompatApi!!) }

                // checkApiRelease validates the output of this task, so make sure it always runs
                // *after* the regenerateOldApis task.
                checkApiRelease.configure { it.mustRunAfter(regenerateCompatApi!!) }
            }
        }

        val updateApiLintBaseline =
            project.tasks.register(
                "updateApiLintBaseline",
                UpdateApiLintBaselineTask::class.java,
            ) { task ->
                task.metalavaClasspath.from(metalavaClasspath)
                task.baselines.set(baselinesApiLocation)
                task.targetsJavaConsumers.set(targetsJavaConsumers)
                task.kotlinSourceLevel.set(kotlinSourceLevel)
                task.multiplatform.set(multiplatform)
                task.hasJvmOrAndroidTarget.set(hasJvmOrAndroidTarget)
                task.includeReceiverKeyword.set(includeReceiverKeyword)
                applyInputs(compilationInputs, task, generateApiDependencies, androidManifest)
            }

        // Policy: All changes to API surfaces for which compatibility is enforced must be
        // explicitly confirmed by running the updateApi task. To enforce this, the implementation
        // checks the "work-in-progress" built API file against the checked in current API file.
        val checkApi =
            project.tasks.register("checkApi", CheckApiEquivalenceTask::class.java) { task ->
                task.group = "API"
                task.description =
                    "Checks that the API generated from source code matches the " +
                        "checked in API file"
                task.builtApi.set(generateApi.flatMap { it.apiLocation })
                task.cacheEvenIfNoOutputs()
                task.checkedInApis.set(outputApiLocations)
                task.dependsOn(generateApi)
                checkApiRelease?.let { task.dependsOn(checkApiRelease) }
            }

        val updateApi =
            project.tasks.register("updateApi", UpdateApiTask::class.java) { task ->
                task.group = "API"
                task.description = "Updates the checked in API files to match source code API"
                task.inputApiLocation.set(generateApi.flatMap { it.apiLocation })
                task.outputApiLocations.set(checkApi.flatMap { it.checkedInApis })
                task.dependsOn(generateApi)

                // If a developer (accidentally) makes a non-backwards compatible change to an API,
                // the developer will want to be informed of it as soon as possible. So, whenever a
                // developer updates an API, if backwards compatibility checks are enabled in the
                // library, then we want to check that the changes are backwards compatible.
                checkApiRelease?.let { task.dependsOn(it) }
            }

        // ignoreApiChanges depends on the output of this task for the "current" API surface.
        // Make sure it always runs *after* the updateApi task.
        ignoreApiChanges?.configure { it.mustRunAfter(updateApi) }

        val regenerateApis =
            project.tasks.register("regenerateApis") { task ->
                task.group = "API"
                task.description =
                    "Regenerates current and historic API .txt files using the corresponding " +
                        "prebuilt and the latest Metalava, then updates API ignore files"
                regenerateCompatApi?.let { task.dependsOn(it) }
                task.dependsOn(updateApi)
                ignoreApiChanges?.let { task.dependsOn(it) }
            }

        project.addToCheckTask(checkApi)
        project.addToBuildOnServer(checkApi)
        project.addFilterableTasks(
            ignoreApiChanges,
            updateApiLintBaseline,
            checkApi,
            regenerateCompatApi,
            updateApi,
            regenerateApis,
            generateApi,
        )
    }

    private fun applyInputs(
        inputs: CompilationInputs,
        task: SourceMetalavaTask,
        generateApiDependencies: FileCollection?,
        androidManifest: Provider<RegularFile>?,
    ) {
        task.sourcePaths.from(inputs.sourcePaths)
        task.compiledSources.from(generateApiDependencies)
        task.bootClasspath.from(inputs.bootClasspath)
        androidManifest?.let { task.manifestPath.set(it) }
        if (inputs is MultiplatformCompilationInputs) {
            task.dependencyClasspath.from(inputs.allSourceSetsDependencyClasspath)
            task.sourceSets.set(inputs.sourceSets)
        } else {
            task.dependencyClasspath.from(inputs.dependencyClasspath)
            // Represent a non-multiplatform project as one source set.
            task.sourceSets.set(
                listOf(
                    SourceSetInputs(
                        sourceSetName = "main",
                        dependsOnSourceSets = emptyList(),
                        sourcePaths = inputs.sourcePaths,
                        dependencyClasspath = inputs.dependencyClasspath,
                        kotlinPlatforms = setOf(KotlinPlatformType.androidJvm),
                    )
                )
            )
        }
    }
}

fun Project.getMetalavaClasspath(): FileCollection = getLibraryClasspath("metalava")
