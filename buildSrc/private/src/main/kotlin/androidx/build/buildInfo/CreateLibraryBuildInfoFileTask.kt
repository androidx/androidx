/*
 * Copyright 2022 The Android Open Source Project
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

package androidx.build.buildInfo

import androidx.build.AndroidXExtension
import androidx.build.AndroidXMultiplatformExtension
import androidx.build.PlatformGroup
import androidx.build.PlatformIdentifier
import androidx.build.addToBuildOnServer
import androidx.build.buildInfo.CreateLibraryBuildInfoFileTask.Companion.TASK_NAME
import androidx.build.coordinatesOf
import androidx.build.docs.CheckTipOfTreeDocsTask.Companion.requiresDocs
import androidx.build.getBuildInfoDirectory
import androidx.build.getProjectZipPath
import androidx.build.getSupportRootFolder
import androidx.build.gitclient.getHeadShaProvider
import androidx.build.isKlibCrossCompilationEnabled
import androidx.build.jetpad.LibraryBuildInfoFile
import androidx.build.kotlinExtensionOrNull
import com.android.build.api.variant.AndroidComponentsExtension
import com.google.common.annotations.VisibleForTesting
import com.google.gson.GsonBuilder
import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.Dependency
import org.gradle.api.artifacts.DependencyConstraint
import org.gradle.api.artifacts.ModuleVersionIdentifier
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult
import org.gradle.api.component.ComponentWithCoordinates
import org.gradle.api.component.ComponentWithVariants
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.internal.artifacts.dependencies.DefaultExternalModuleDependency
import org.gradle.api.internal.artifacts.dependencies.DefaultProjectDependencyConstraint
import org.gradle.api.internal.artifacts.ivyservice.projectmodule.ProjectComponentPublication
import org.gradle.api.internal.component.SoftwareComponentInternal
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.provider.SetProperty
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.internal.publication.MavenPublicationInternal
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.configure
import org.gradle.plugin.devel.GradlePluginDevelopmentExtension
import org.gradle.plugin.devel.plugins.JavaGradlePluginPlugin
import org.gradle.work.DisableCachingByDefault
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinSingleTargetExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinCompilation
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

/**
 * This task generates a library build information file containing the artifactId, groupId, and
 * version of public androidx dependencies and release checklist of the library for consumption by
 * the Jetpack Release Service (JetPad).
 *
 * Example: If this task is configured
 * - for a project with group name "myGroup"
 * - on a variant with artifactId "myArtifact",
 * - and root project outDir is "out"
 * - and environment variable DIST_DIR is not set
 *
 * then the build info file will be written to
 * "out/dist/build-info/myGroup_myArtifact_build_info.txt"
 */
@DisableCachingByDefault(because = "uses git sha as input")
abstract class CreateLibraryBuildInfoFileTask : DefaultTask() {
    init {
        group = "Help"
        description = "Generates a file containing library build information serialized to json"
    }

    @get:OutputFile abstract val outputFile: RegularFileProperty

    @get:Input abstract val artifactId: Property<String>

    @get:Input abstract val groupId: Property<String>

    @get:Input abstract val version: Property<String>

    @get:Optional @get:Input abstract val kotlinVersion: Property<String>

    @get:Input abstract val projectDir: Property<String>

    @get:Input abstract val commit: Property<String>

    @get:Input abstract val groupIdRequiresSameVersion: Property<Boolean>

    @get:Input abstract val projectZipPath: Property<String>

    @get:[Input Optional]
    abstract val dependencyList: ListProperty<LibraryBuildInfoFile.Dependency>

    @get:Input abstract val runtimeClasspaths: ListProperty<ResolvedComponentResult>

    @get:[Input Optional]
    abstract val dependencyConstraintList: ListProperty<LibraryBuildInfoFile.Dependency>

    @get:[Input Optional]
    abstract val testModuleNames: SetProperty<String>

    /** the local project directory without the full framework/support root directory path */
    @get:Input abstract val projectSpecificDirectory: Property<String>

    /** Whether the project should be included in docs-public/build.gradle. */
    @get:Input abstract val shouldPublishDocs: Property<Boolean>

    /** Whether the artifact is from a KMP project. */
    @get:Input abstract val kmp: Property<Boolean>

    /** The project's build target */
    @get:Input abstract val target: Property<String>

    /** The list of KMP artifact children */
    @get:[Input Optional]
    abstract val kmpChildren: SetProperty<String>

    /** The list Gradle plugin IDs */
    @get:[Input Optional]
    abstract val gradlePluginIds: SetProperty<String>

    private fun writeJsonToFile(info: LibraryBuildInfoFile) {
        val resolvedOutputFile: File = outputFile.get().asFile
        val outputDir = resolvedOutputFile.parentFile
        if (!outputDir.exists()) {
            if (!outputDir.mkdirs()) {
                throw RuntimeException("Failed to create output directory: $outputDir")
            }
        }
        if (!resolvedOutputFile.exists()) {
            if (!resolvedOutputFile.createNewFile()) {
                throw RuntimeException(
                    "Failed to create output dependency dump file: $resolvedOutputFile"
                )
            }
        }

        // Create json object from the artifact instance
        val gson = GsonBuilder().serializeNulls().setPrettyPrinting().create()
        val serializedInfo: String = gson.toJson(info)
        resolvedOutputFile.writeText(serializedInfo)
    }

    private fun resolveAndCollectDependencies(): LibraryBuildInfoFile {
        val libraryBuildInfoFile = LibraryBuildInfoFile()
        libraryBuildInfoFile.artifactId = artifactId.get()
        libraryBuildInfoFile.groupId = groupId.get()
        libraryBuildInfoFile.version = version.get()
        libraryBuildInfoFile.path = projectDir.get()
        libraryBuildInfoFile.sha = commit.get()
        libraryBuildInfoFile.groupIdRequiresSameVersion = groupIdRequiresSameVersion.get()
        libraryBuildInfoFile.projectZipPath = projectZipPath.get()
        libraryBuildInfoFile.kotlinVersion = kotlinVersion.orNull
        libraryBuildInfoFile.checks = ArrayList()
        libraryBuildInfoFile.dependencies =
            if (dependencyList.isPresent) ArrayList(dependencyList.get()) else ArrayList()
        libraryBuildInfoFile.allDependencies =
            ArrayList(
                runtimeClasspaths
                    .get()
                    .flatMapTo(LinkedHashSet()) { collectResolvedModules(it) }
                    .sortedWith(compareBy({ it.groupId }, { it.artifactId }, { it.version }))
            )
        libraryBuildInfoFile.dependencyConstraints =
            if (dependencyConstraintList.isPresent) ArrayList(dependencyConstraintList.get())
            else ArrayList()
        libraryBuildInfoFile.shouldPublishDocs = shouldPublishDocs.get()
        libraryBuildInfoFile.isKmp = kmp.get()
        libraryBuildInfoFile.target = target.get()
        libraryBuildInfoFile.kmpChildren =
            if (kmpChildren.isPresent) kmpChildren.get() else emptySet()
        libraryBuildInfoFile.testModuleNames =
            if (testModuleNames.isPresent) testModuleNames.get() else emptySet()
        libraryBuildInfoFile.gradlePluginIds =
            if (gradlePluginIds.isPresent) gradlePluginIds.get() else emptySet()
        return libraryBuildInfoFile
    }

    /**
     * Task: createLibraryBuildInfoFile Iterates through each configuration of the project and
     * builds the set of all dependencies. Then adds each dependency to the Artifact class as a
     * project or prebuilt dependency. Finally, writes these dependencies to a json file as a json
     * object.
     */
    @TaskAction
    fun createLibraryBuildInfoFile() {
        val resolvedArtifact = resolveAndCollectDependencies()
        writeJsonToFile(resolvedArtifact)
    }

    companion object {
        const val TASK_NAME = "createLibraryBuildInfoFiles"

        fun setup(
            project: Project,
            groupIdRequiresSameVersion: Provider<Boolean>,
            variant: VariantPublishPlan,
            shaProvider: Provider<String>,
            shouldPublishDocs: Provider<Boolean>,
            isKmp: Boolean,
            target: Provider<String>,
            kmpChildren: Set<String>,
            testModuleNames: Provider<Set<String>>,
            gradlePluginIds: Set<String>,
        ): TaskProvider<CreateLibraryBuildInfoFileTask> {
            return project.tasks.register(
                TASK_NAME + variant.taskSuffix,
                CreateLibraryBuildInfoFileTask::class.java,
            ) { task ->
                val group = project.group.toString()
                val artifactId = variant.artifactId
                task.outputFile.set(
                    project.getBuildInfoDirectory().map {
                        it.file("${group}_${artifactId.get()}_build_info.txt")
                    }
                )
                task.artifactId.set(artifactId)
                task.groupId.set(group)
                task.version.set(project.version.toString())
                task.kotlinVersion.set(project.getKotlinPluginVersion())
                task.projectDir.set(
                    project.projectDir.absolutePath.removePrefix(
                        project.getSupportRootFolder().absolutePath
                    )
                )
                task.commit.set(shaProvider)
                task.groupIdRequiresSameVersion.set(groupIdRequiresSameVersion)
                task.projectZipPath.set(project.getProjectZipPath())

                // Note:
                // `project.projectDir.toString().removePrefix(project.rootDir.toString())`
                // does not work because the project rootDir is not guaranteed to be a
                // substring of the projectDir
                task.projectSpecificDirectory.set(
                    project.projectDir.absolutePath.removePrefix(
                        project.getSupportRootFolder().absolutePath
                    )
                )

                // lazily compute the task dependency list based on the variant dependencies.
                task.dependencyList.set(
                    variant.dependencies.map { it.asBuildInfoDependencies(project) }
                )
                task.dependencyConstraintList.set(
                    variant.dependencyConstraints.map { it.asBuildInfoDependencies(project) }
                )
                project.resolveRuntimeConfigurationNames(variant.name).forEach { name ->
                    task.runtimeClasspaths.add(
                        project.configurations.named(name).flatMap {
                            it.incoming.resolutionResult.rootComponent
                        }
                    )
                }
                task.shouldPublishDocs.set(shouldPublishDocs)
                task.kmp.set(isKmp)
                task.target.set(target)
                task.kmpChildren.set(kmpChildren)
                task.gradlePluginIds.set(gradlePluginIds)

                // We only want test module names for the parent build info file for Gradle projects
                // that have multiple build info files, like KMP.
                if (variant.taskSuffix.isBlank()) {
                    task.testModuleNames.set(testModuleNames)
                }
            }
        }

        fun List<Dependency>.asBuildInfoDependencies(project: Project) = mapNotNull {
            val (group, version) =
                if (it is ProjectDependency) {
                    project.coordinatesOf(it.path).let { coordinates ->
                        coordinates.group to coordinates.versionString
                    }
                } else {
                    it.group to it.version
                }
            if (!group.isAndroidXDependency()) return@mapNotNull null
            LibraryBuildInfoFile.Dependency().apply {
                this.artifactId = it.name
                this.groupId = group!!
                this.version = version!!
                this.isTipOfTree = it is ProjectDependency || it is BuildInfoVariantDependency
            }
        }
            .toHashSet()
            .sortedWith(compareBy({ it.groupId }, { it.artifactId }, { it.version }))

        @JvmName("dependencyConstraintsasBuildInfoDependencies")
        fun List<DependencyConstraint>.asBuildInfoDependencies(project: Project) = mapNotNull {
            val (group, version) =
                if (it is DefaultProjectDependencyConstraint) {
                    // Gradle has no public API for the project of a constraint:
                    // https://github.com/gradle/gradle/issues/40060
                    project.coordinatesOf(it.projectDependency.path).let { coordinates ->
                        coordinates.group to coordinates.versionString
                    }
                } else {
                    it.group to it.version
                }
            if (!group.isAndroidXDependency()) return@mapNotNull null
            LibraryBuildInfoFile.Dependency().apply {
                this.artifactId = it.name
                this.groupId = group
                this.version = version!!
                this.isTipOfTree = it is DefaultProjectDependencyConstraint
            }
        }
            .toHashSet()
            .sortedWith(compareBy({ it.groupId }, { it.artifactId }, { it.version }))

        private fun String?.isAndroidXDependency() =
            this != null &&
                startsWith("androidx.") &&
                // we are allowing androidx.test.uiautomator because of b/483359994
                // uiautomator is released with other AndroidX libraries in Jetpad so if another
                // package depends on it we need to have it in the build info file
                (startsWith("androidx.test.uiautomator") || !startsWith("androidx.test")) &&
                !startsWith("androidx.databinding") &&
                !startsWith("androidx.media3")

        private fun collectResolvedModules(
            rootComponent: ResolvedComponentResult
        ): Set<LibraryBuildInfoFile.Dependency> {
            val deps = LinkedHashSet<LibraryBuildInfoFile.Dependency>()
            rootComponent.allComponents().forEach { comp ->
                // Skip the current project itself
                if (comp == rootComponent) return@forEach
                when (val id = comp.id) {
                    is ModuleComponentIdentifier -> {
                        deps +=
                            LibraryBuildInfoFile.Dependency().apply {
                                artifactId = id.module
                                groupId = id.group
                                version = comp.moduleVersion?.version ?: id.version
                                isTipOfTree = false
                            }
                    }
                    is ProjectComponentIdentifier -> {
                        comp.moduleVersion?.let {
                            deps +=
                                LibraryBuildInfoFile.Dependency().apply {
                                    artifactId = it.name
                                    groupId = it.group
                                    version = it.version
                                    isTipOfTree = true
                                }
                        }
                    }
                }
            }
            return deps
        }

        private fun ResolvedComponentResult.allComponents(): Set<ResolvedComponentResult> {
            val seen = linkedSetOf(this)
            val queue = ArrayDeque(seen)
            while (queue.isNotEmpty()) {
                queue
                    .removeFirst()
                    .dependencies
                    .filterIsInstance<ResolvedDependencyResult>()
                    .forEach {
                        if (seen.add(it.selected)) queue.addLast(it.selected)
                    }
            }
            return seen
        }
    }
}

private fun createBuildTargetProvider(
    hasApplePlatform: Boolean,
    crossCompilationEnabled: Provider<Boolean>,
): Provider<String> = crossCompilationEnabled.map { enabled ->
    computeBuildTarget(hasApplePlatform, enabled)
}

/**
 * Selects the build target for a project based on whether it targets an Apple platform and whether
 * its Apple targets can be cross-compiled on a non-Mac host.
 */
@VisibleForTesting
fun computeBuildTarget(hasApplePlatform: Boolean, crossCompilationEnabled: Boolean): String =
    if (hasApplePlatform && !crossCompilationEnabled) {
        "androidx_multiplatform_mac"
    } else {
        "androidx"
    }

// Tasks that create a json files of a project's variant's dependencies
fun Project.addCreateLibraryBuildInfoFileTasks(
    androidXExtension: AndroidXExtension,
    androidXKmpExtension: AndroidXMultiplatformExtension,
) {
    androidXExtension.ifReleasing {
        val anchorTask = tasks.register("${TASK_NAME}Anchor")
        addToBuildOnServer(anchorTask)
        configure<PublishingExtension> {

            /**
             * Select the appropriate target based on whether the project targets any Apple platform
             * and whether its Apple targets can be cross-compiled on a non-Mac host.
             *
             * A project targeting an Apple platform can only be built on the 'androidx' target when
             * it and all its dependencies do not use C-interop. For projects using C-interop, KLIB
             * cross-compilation is disabled for it via
             * `kotlin.native.enableKlibsCrossCompilation=false`
             */
            val hasApplePlatform = hasApplePlatform(androidXKmpExtension.supportedPlatforms.get())
            val buildTarget =
                createBuildTargetProvider(
                    hasApplePlatform = hasApplePlatform,
                    crossCompilationEnabled = project.isKlibCrossCompilationEnabled(),
                )

            // Unfortunately, dependency information is only available through internal API
            // (See https://github.com/gradle/gradle/issues/21345).
            publications.withType(MavenPublicationInternal::class.java).configureEach { mavenPub ->
                // java-gradle-plugin creates marker publications that are aliases of the
                // main publication.  We do not track these aliases.
                if (!mavenPub.isAlias) {
                    createTaskForComponent(
                        anchorTask = anchorTask,
                        pub = mavenPub,
                        groupIdRequiresSameVersion =
                            androidXExtension.mavenVersion
                                .map { false }
                                .orElse(androidXExtension.mavenGroup?.requireSameVersion ?: false),
                        // `mavenPub.artifactId` is a var annotated @ToBeReplacedByLazyProperty
                        // It may not yet be set to the right value at configuration time, so wrap
                        // it in a provider.
                        artifactId = project.provider { mavenPub.artifactId },
                        shouldPublishDocs = androidXExtension.requiresDocs(),
                        isKmp = androidXKmpExtension.supportedPlatforms.get().isNotEmpty(),
                        buildTarget = buildTarget,
                        kmpChildren =
                            androidXKmpExtension.supportedPlatforms.get().map { it.id }.toSet(),
                        testModuleNames = androidXExtension.testModuleNames,
                        isolatedProjectEnabled = androidXExtension.isIsolatedProjectsEnabled(),
                        variantName = mavenPub.name,
                    )
                }
            }
        }
    }
}

private fun Project.createTaskForComponent(
    anchorTask: TaskProvider<Task>,
    pub: ProjectComponentPublication,
    groupIdRequiresSameVersion: Provider<Boolean>,
    artifactId: Provider<String>,
    shouldPublishDocs: Provider<Boolean>,
    isKmp: Boolean,
    buildTarget: Provider<String>,
    kmpChildren: Set<String>,
    testModuleNames: Provider<Set<String>>,
    isolatedProjectEnabled: Boolean,
    variantName: String,
) {
    val task =
        createBuildInfoTask(
            pub = pub,
            groupIdRequiresSameVersion = groupIdRequiresSameVersion,
            artifactId = artifactId,
            shaProvider = getHeadShaProvider(),
            shouldPublishDocs = shouldPublishDocs,
            isKmp = isKmp,
            buildTarget = buildTarget,
            kmpChildren = kmpChildren,
            testModuleNames = testModuleNames,
            variantName = variantName,
        )
    anchorTask.configure { it.dependsOn(task) }
    if (!isolatedProjectEnabled) {
        addTaskToAggregateBuildInfoFileTask(task)
    }
}

private fun Project.createBuildInfoTask(
    pub: ProjectComponentPublication,
    groupIdRequiresSameVersion: Provider<Boolean>,
    artifactId: Provider<String>,
    shaProvider: Provider<String>,
    shouldPublishDocs: Provider<Boolean>,
    isKmp: Boolean,
    buildTarget: Provider<String>,
    kmpChildren: Set<String>,
    testModuleNames: Provider<Set<String>>,
    variantName: String,
): TaskProvider<CreateLibraryBuildInfoFileTask> {
    val kmpTaskSuffix = computeTaskSuffix(variantName, isKmp)

    return CreateLibraryBuildInfoFileTask.setup(
        project = project,
        groupIdRequiresSameVersion = groupIdRequiresSameVersion,
        variant =
            VariantPublishPlan(
                name = variantName,
                artifactId = artifactId,
                taskSuffix = kmpTaskSuffix,
                dependencies =
                    pub.component.map { component ->
                        val usageDependencies =
                            component.usages.orEmpty().flatMap { it.dependencies }
                        usageDependencies + dependenciesOnKmpVariants(component)
                    },
                dependencyConstraints =
                    pub.component.map { component ->
                        component.usages.orEmpty().flatMap { it.dependencyConstraints }
                    },
            ),
        shaProvider = shaProvider,
        // There's a build_info file for each KMP platform, but only the artifact without a platform
        // suffix is listed in docs-public/build.gradle.
        shouldPublishDocs = shouldPublishDocs.map { it && kmpTaskSuffix == "" },
        isKmp = isKmp,
        target = buildTarget,
        kmpChildren = kmpChildren.map { modifyKmpChildrenForBuildInfo(it) }.toSet(),
        testModuleNames = testModuleNames,
        gradlePluginIds =
            project.extensions
                .findByType(GradlePluginDevelopmentExtension::class.java)
                ?.plugins
                ?.map { it.id }
                ?.toSet() ?: emptySet(),
    )
}

private fun Project.resolveRuntimeConfigurationNames(variantName: String): List<String> {
    val kotlinExt = kotlinExtensionOrNull
    return when {
        // Kotlin-only or Kotlin-enabled Android project
        kotlinExt is KotlinSingleTargetExtension<*> -> {
            kotlinExt.target.compilations.classpathConfigs()
        }
        // KMP Project
        kotlinExt is KotlinMultiplatformExtension -> {
            kotlinExt.targets.findByName(variantName)?.compilations?.classpathConfigs().orEmpty()
        }
        // Java-only Android project
        extensions.findByType(AndroidComponentsExtension::class.java) != null -> {
            listOf("releaseRuntimeClasspath")
        }
        // Standard Java or Gradle Java plugin project
        plugins.hasPlugin(JavaPlugin::class.java) ||
            plugins.hasPlugin(JavaGradlePluginPlugin::class.java) -> {
            listOf("runtimeClasspath")
        }
        else -> {
            throw IllegalStateException(
                "Project $path is not a known project type to get runtime dependencies from."
            )
        }
    }
}

private fun Iterable<KotlinCompilation<*>>.classpathConfigs(): List<String> =
    asSequence()
        .filterNot { it.name.contains("test", ignoreCase = true) }
        .mapNotNull {
            it.runtimeDependencyConfigurationName ?: it.compileDependencyConfigurationName
        }
        .toList()

private fun modifyKmpChildrenForBuildInfo(kmpChild: String): String {
    // Jetbrains converts the "wasmJs" target to "wasm-js", which does not match the convention
    // for other KMP targets. This is tracked in https://youtrack.jetbrains.com/issue/KT-70072
    // For now, handle this case separately.
    val specialMapping = mapOf("wasmJs" to "wasm-js")
    return specialMapping[kmpChild] ?: kmpChild.lowercase()
}

private fun dependenciesOnKmpVariants(component: SoftwareComponentInternal) =
    (component as? ComponentWithVariants)?.variants.orEmpty().mapNotNull {
        (it as? ComponentWithCoordinates)?.coordinates?.asDependency()
    }

private fun ModuleVersionIdentifier.asDependency() =
    BuildInfoVariantDependency(group, name, version)

class BuildInfoVariantDependency(group: String, name: String, version: String) :
    DefaultExternalModuleDependency(group, name, version)

/**
 * Returns the suffix which should be used for a build info file task name.
 *
 * For a non-KMP project, this is an empty string.
 *
 * For a KMP project, there is one build info task for each variant published, so to disambiguate
 * the tasks each gets a suffix based on the name of the variant. For the main anchor publication
 * (variant "kotlinMultiplatform") the suffix will be empty, for all other variants it will be based
 * on the variant name.
 *
 * For examples, see CreateLibraryBuildInfoFileTaskTest
 */
@VisibleForTesting
fun computeTaskSuffix(variantName: String, isKmp: Boolean) =
    if (isKmp && variantName != "kotlinMultiplatform") {
        variantName.split("-").joinToString("") { word -> word.replaceFirstChar { it.uppercase() } }
    } else {
        ""
    }

/**
 * Indicates if any of the given [PlatformIdentifier]s targets an Apple platform
 *
 * @param supportedPlatforms the set of [PlatformIdentifier] to examine
 * @return true if any [PlatformIdentifier]s targets an Apple platform, false otherwise
 */
@VisibleForTesting
fun hasApplePlatform(supportedPlatforms: Set<PlatformIdentifier>) = supportedPlatforms.any {
    it.group == PlatformGroup.MAC
}
