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

import androidx.build.logging.TERMINAL_RED
import androidx.build.logging.TERMINAL_RESET
import androidx.build.uptodatedness.cacheEvenIfNoOutputs
import com.autonomousapps.AbstractPostProcessingTask
import com.autonomousapps.model.ProjectAdvice
import com.autonomousapps.model.ProjectCoordinates
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File
import kotlin.text.appendLine
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Task that reports dependency analysis advice for the project. It gets advice from the dependency
 * analysis gradle plugin and checks the baselines for the advice already captured and only reports
 * if additional violations are found.
 */
@CacheableTask
abstract class ReportDependencyAnalysisAdviceTask : AbstractPostProcessingTask() {
    init {
        group = "Verification"
        description = "Task for generating advice for dependency analysis"
    }

    @get:Internal abstract val baseLineFile: RegularFileProperty

    @InputFile
    @Optional
    @PathSensitive(PathSensitivity.NONE)
    fun getDependencyAnalysisBaseline(): File? = baseLineFile.get().asFile.takeIf { it.exists() }

    @get:Internal val projectPath: String = project.path

    @TaskAction
    fun getAdvice() {
        val projectAdvice =
            this@ReportDependencyAnalysisAdviceTask.projectAdvice().toAndroidxProjectAdvice()

        val baselineAdvice =
            Gson()
                .fromJson(
                    getDependencyAnalysisBaseline()?.readText(),
                    AndroidxProjectAdvice::class.java,
                )

        val advice =
            if (baselineAdvice != null) {
                val baselineEntries = baselineAdvice.dependencyAdvice.toSet()
                getIncrementalAdvice(
                    projectAdvice.dependencyAdvice.filter { it !in baselineEntries }
                )
            } else {
                getIncrementalAdvice(projectAdvice.dependencyAdvice)
            }

        if (advice.isNotBlank()) {
            error(
                """
                    There are some new dependencies added to this change that might be misconfigured:
                    $advice
                    ********************************************************************************
                    $TERMINAL_RED
                    To get a complete list of misconfigured dependencies, please run:
                    ./gradlew $projectPath:projectHealth.
                    To update the dependency analysis baseline file, please run:
                    ./gradlew $projectPath:updateDependencyAnalysisBaseline
                    $TERMINAL_RESET
                    ********************************************************************************
                """
                    .trimIndent()
            )
        }
    }

    private fun getIncrementalAdvice(missingDependencyAdvice: List<DependencyAdvice>): String {
        val unused = mutableSetOf<String>()
        val transitive = mutableSetOf<String>()
        val advice = StringBuilder()

        missingDependencyAdvice.forEach {
            val identifier =
                if (it.coordinates.type == "project") {
                    "project(${it.coordinates.identifier})"
                } else {
                    "'${it.coordinates.identifier}'"
                }
            if (it.fromConfiguration == null && it.toConfiguration != null) {
                transitive.add("${it.toConfiguration}($identifier)")
            } else if (it.fromConfiguration != null && it.toConfiguration == null) {
                unused.add("${it.fromConfiguration}($identifier)")
            }
        }
        if (unused.isNotEmpty()) {
            advice.appendLine("Unused dependencies which should be removed:")
            advice.appendLine(unused.sorted().joinToString(separator = "\n"))
        }
        if (transitive.isNotEmpty()) {
            advice.appendLine("These transitive dependencies can be declared directly:")
            advice.appendLine(transitive.sorted().joinToString(separator = "\n"))
        }
        return advice.toString()
    }
}

/** Task to update dependency analysis baselines for the project. */
@CacheableTask
abstract class UpdateDependencyAnalysisBaseLineTask : AbstractPostProcessingTask() {
    init {
        group = "Verification"
        description = "Task for updating dependency analysis baselines"
    }

    @get:OutputFile abstract val outputFile: RegularFileProperty

    @TaskAction
    fun updateBaseLineForDependencyAnalysisAdvice() {
        val projectAdvice =
            this@UpdateDependencyAnalysisBaseLineTask.projectAdvice().toAndroidxProjectAdvice()
        val outputFile = outputFile.get()
        val gson = GsonBuilder().setPrettyPrinting().create()
        outputFile.asFile.writeText(gson.toJson(projectAdvice))
    }
}

/**
 * Configure the dependency analysis gradle plugin and register new post-processing tasks:
 * 1. Updating the baselines for advice provided by the plugin.
 * 2. Getting any incremental advice not captured in the baselines.
 */
internal fun Project.configureDependencyAnalysisPlugin() {
    plugins.apply("com.autonomousapps.dependency-analysis")

    val isPublishedLibrary = androidXExtension.type.map { it == SoftwareType.PUBLISHED_LIBRARY }

    val updateDependencyAnalysisBaselineTask =
        tasks.register(
            "updateDependencyAnalysisBaseline",
            UpdateDependencyAnalysisBaseLineTask::class.java,
        ) { task ->
            task.outputFile.set(layout.projectDirectory.file("dependencyAnalysis-baseline.json"))
            task.cacheEvenIfNoOutputs()
            task.onlyIf { isPublishedLibrary.get() }
        }

    val reportDependencyAnalysisAdviceTask =
        tasks.register(
            "reportDependencyAnalysisAdvice",
            ReportDependencyAnalysisAdviceTask::class.java,
        ) { task ->
            task.baseLineFile.set(layout.projectDirectory.file("dependencyAnalysis-baseline.json"))
            task.cacheEvenIfNoOutputs()
            task.onlyIf { isPublishedLibrary.get() }
        }

    val dependencyAnalysisSubExtension =
        extensions.getByType(com.autonomousapps.DependencyAnalysisSubExtension::class.java)
    dependencyAnalysisSubExtension.registerPostProcessingTask(reportDependencyAnalysisAdviceTask)
    dependencyAnalysisSubExtension.registerPostProcessingTask(updateDependencyAnalysisBaselineTask)

    dependencyAnalysisSubExtension.issues { handler ->
        // Delete an "ignore" line below to turn that advice on.

        // Skips JS, Wasm and native source sets. DAGP does not support these yet.
        handler.ignoreSourceSet(
            "jsMain",
            "jsTest",
            "wasmJsMain",
            "wasmJsTest",
            "webMain",
            "webTest",
            "nativeMain",
            "nativeTest",
            "nonJvmMain",
            "nonJvmTest",
        )

        handler.onUsedTransitiveDependencies { it.severity("ignore") }
        handler.onUnusedAnnotationProcessors { it.severity("ignore") }
        handler.onIncorrectConfiguration { it.severity("ignore") }
        handler.onRuntimeOnly { it.severity("ignore") }
        handler.onCompileOnly { it.severity("ignore") }
        handler.onRedundantPlugins { it.severity("ignore") }
        handler.onModuleStructure { it.severity("ignore") }
        handler.onDuplicateClassWarnings { it.severity("ignore") }

        handler.onUnusedDependencies { issue ->
            // Mockito needs these at runtime: mock makers, ByteBuddy and opentest4j.
            issue.exclude(
                "com.linkedin.dexmaker:dexmaker-mockito",
                "org.mockito:mockito-android",
                "net.bytebuddy:byte-buddy",
                "org.opentest4j:opentest4j",
            )
            // Provides AndroidJUnitRunner, the instrumentation runner every device test uses.
            issue.exclude("androidx.test:runner")
            // Provides Dispatchers.Main through ServiceLoader.
            issue.exclude("org.jetbrains.kotlinx:kotlinx-coroutines-android")
            // Run from their manifest entries, so no code references them.
            issue.exclude(
                "androidx.compose.ui:ui-test-manifest",
                "androidx.profileinstaller:profileinstaller",
            )
            // Has no classes. Installs LeakCanary through its own dependencies.
            issue.exclude("com.squareup.leakcanary:leakcanary-android")
            // Pinned by the espressoContrib bundle to keep hamcrest compatible with espresso-core.
            issue.excludeRegex(".*:accessibility-test-framework")
        }
    }

    // Enable CI check for published libraries
    addToBuildOnServer(
        isPublishedLibrary.map { published ->
            if (published) listOf(reportDependencyAnalysisAdviceTask) else emptyList()
        }
    )
}

/**
 * Helper data classes to store the advice provided Dependency Analysis Gradle plugin in baselines.
 */
internal data class AndroidxProjectAdvice(
    val projectPath: String,
    val dependencyAdvice: List<DependencyAdvice>,
)

internal data class DependencyAdvice(
    val coordinates: Coordinates,
    val fromConfiguration: String?,
    val toConfiguration: String?,
)

internal data class Coordinates(
    val type: String,
    val identifier: String,
)

/** Returns true when CI checks and baselines this advice entry. */
private fun DependencyAdvice.isTrackedByCi(): Boolean {
    // Skip test configurations; CI checks production source sets only.
    if (fromConfiguration?.contains("test", ignoreCase = true) == true) return false
    if (toConfiguration?.contains("test", ignoreCase = true) == true) return false

    val isUnused = fromConfiguration != null && toConfiguration == null
    val isIgnoredTarget =
        toConfiguration?.endsWith("compileOnly", ignoreCase = true) == true ||
            toConfiguration?.endsWith("runtimeOnly", ignoreCase = true) == true
    val isTransitive = fromConfiguration == null && toConfiguration != null && !isIgnoredTarget
    return isUnused || isTransitive
}

/** Convert advice reported by DAGP into format suitable for storing in baselines. */
internal fun ProjectAdvice.toAndroidxProjectAdvice(): AndroidxProjectAdvice {
    return AndroidxProjectAdvice(
        projectPath = projectPath,
        dependencyAdvice =
            dependencyAdvice
                .map {
                    val type =
                        if (it.coordinates is ProjectCoordinates) {
                            "project"
                        } else {
                            "module"
                        }
                    DependencyAdvice(
                        coordinates =
                            Coordinates(type = type, identifier = it.coordinates.identifier),
                        fromConfiguration = it.fromConfiguration,
                        toConfiguration = it.toConfiguration,
                    )
                }
                .filter { it.isTrackedByCi() },
    )
}
