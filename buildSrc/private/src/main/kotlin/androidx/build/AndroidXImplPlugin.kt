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

package androidx.build

import androidx.benchmark.gradle.BenchmarkPlugin
import androidx.build.AndroidXImplPlugin.Companion.TASK_TIMEOUT_MINUTES
import androidx.build.Release.DEFAULT_PUBLISH_CONFIG
import androidx.build.buildInfo.addCreateLibraryBuildInfoFileTasks
import androidx.build.checkapi.AndroidMultiplatformApiTaskConfig
import androidx.build.checkapi.JavaApiTaskConfig
import androidx.build.checkapi.KmpJvmApiTaskConfig
import androidx.build.checkapi.KmpNoJvmApiTaskConfig
import androidx.build.checkapi.LibraryApiTaskConfig
import androidx.build.checkapi.configureProjectForApiTasks
import androidx.build.clang.AndroidXNativeExtension
import androidx.build.dependencyTracker.AffectedModuleDetector
import androidx.build.docs.CheckTipOfTreeDocsTask.Companion.setUpCheckDocsTask
import androidx.build.gitclient.getHeadShaProvider
import androidx.build.gradle.isRoot
import androidx.build.ide.ManagedIdeTask
import androidx.build.kythe.configureProjectForKzipTasks
import androidx.build.license.addLicensesToPublishedArtifacts
import androidx.build.lint.ValidateLintChecks
import androidx.build.optimization.configureKeepRulesAnalysis
import androidx.build.optimization.configureKeepRulesAnalysisForJar
import androidx.build.pinneddependencies.configureDependencyExemptionsReport
import androidx.build.resources.configurePublicResourcesStub
import androidx.build.sbom.configureSbomPublishing
import androidx.build.sbom.validateAllArchiveInputsRecognized
import androidx.build.sources.CreateRJavaTask
import androidx.build.sources.configureMultiplatformSourcesForAndroid
import androidx.build.sources.configureSourceJarForAndroid
import androidx.build.sources.configureSourceJarForJava
import androidx.build.sources.configureSourceJarForMultiplatform
import androidx.build.sources.registerValidateMultiplatformSourceSetNamingTask
import androidx.build.testConfiguration.addAppApkToTestConfigGeneration
import androidx.build.testConfiguration.addToModuleInfo
import androidx.build.testConfiguration.configureTestConfigGeneration
import androidx.build.uptodatedness.TaskUpToDateValidator
import androidx.build.uptodatedness.cacheEvenIfNoOutputs
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.attributes.BuildTypeAttr
import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.KotlinMultiplatformAndroidDeviceTestCompilation
import com.android.build.api.dsl.KotlinMultiplatformAndroidHostTestCompilation
import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.dsl.TestBuildType
import com.android.build.api.dsl.TestExtension
import com.android.build.api.variant.AarMetadata
import com.android.build.api.variant.AndroidComponentsExtension
import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.HasDeviceTests
import com.android.build.api.variant.HasUnitTestBuilder
import com.android.build.api.variant.KotlinMultiplatformAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.android.build.api.variant.LibraryVariant
import com.android.build.api.variant.LibraryVariantBuilder
import com.android.build.gradle.AppPlugin
import com.android.build.gradle.LibraryPlugin
import com.android.build.gradle.TestPlugin
import com.android.build.gradle.api.KotlinMultiplatformAndroidPlugin
import com.google.devtools.ksp.gradle.KspExtension
import com.google.devtools.ksp.gradle.KspGradleSubplugin
import com.google.protobuf.gradle.ProtobufExtension
import com.google.protobuf.gradle.ProtobufPlugin
import java.io.File
import java.lang.management.ManagementFactory
import java.time.Duration
import java.util.Locale
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.JavaVersion
import org.gradle.api.JavaVersion.VERSION_11
import org.gradle.api.JavaVersion.VERSION_17
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.artifacts.CacheableRule
import org.gradle.api.artifacts.ComponentMetadataContext
import org.gradle.api.artifacts.ComponentMetadataRule
import org.gradle.api.artifacts.Configuration
import org.gradle.api.artifacts.ExternalDependency
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.Usage
import org.gradle.api.configuration.BuildFeatures
import org.gradle.api.file.DuplicatesStrategy
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.provider.Provider
import org.gradle.api.publish.maven.plugins.MavenPublishPlugin
import org.gradle.api.tasks.Copy
import org.gradle.api.tasks.TaskProvider
import org.gradle.api.tasks.bundling.Zip
import org.gradle.api.tasks.compile.JavaCompile
import org.gradle.api.tasks.testing.AbstractTestTask
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.gradle.api.tasks.testing.logging.TestLogEvent
import org.gradle.build.event.BuildEventsListenerRegistry
import org.gradle.jvm.tasks.Jar
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.the
import org.gradle.kotlin.dsl.withModule
import org.gradle.kotlin.dsl.withType
import org.gradle.plugin.devel.plugins.JavaGradlePluginPlugin
import org.gradle.plugin.devel.tasks.ValidatePlugins
import org.gradle.process.CommandLineArgumentProvider
import org.jetbrains.kotlin.gradle.dsl.ExplicitApiMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.plugin.KotlinBaseApiPlugin
import org.jetbrains.kotlin.gradle.plugin.KotlinBasePluginWrapper
import org.jetbrains.kotlin.gradle.plugin.KotlinMultiplatformPluginWrapper
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet
import org.jetbrains.kotlin.gradle.targets.jvm.KotlinJvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

/**
 * A plugin which enables all of the Gradle customizations for AndroidX. This plugin reacts to other
 * plugins being added and adds required and optional functionality.
 */
abstract class AndroidXImplPlugin @Inject constructor() : Plugin<Project> {
    @get:Inject abstract val registry: BuildEventsListenerRegistry
    @get:Inject abstract val buildFeatures: BuildFeatures

    override fun apply(project: Project) {
        if (project.isRoot)
            throw Exception("Root project should use AndroidXRootImplPlugin instead")
        val androidXExtension = initializeAndroidXExtension(project)

        val androidXKmpExtension =
            project.extensions.create<AndroidXMultiplatformExtension>(
                AndroidXMultiplatformExtension.EXTENSION_NAME,
                project,
            )

        project.tasks.register(BUILD_ON_SERVER_TASK, DefaultTask::class.java)
        // Perform different actions based on which plugins have been applied to the project.
        // Many of the actions overlap, ex. API tracking.
        project.plugins.configureEach { plugin ->
            when (plugin) {
                is JavaGradlePluginPlugin -> configureGradlePluginPlugin(project)
                is JavaPlugin -> configureWithJavaPlugin(project, androidXExtension)
                is LibraryPlugin -> configureWithLibraryPlugin(project, androidXExtension)
                is AppPlugin -> configureWithAppPlugin(project, androidXExtension)
                is TestPlugin -> configureWithTestPlugin(project, androidXExtension)
                is KspGradleSubplugin -> configureWithKspPlugin(project)
                is KotlinMultiplatformAndroidPlugin ->
                    configureWithKotlinMultiplatformAndroidPlugin(
                        project,
                        androidXKmpExtension.agpKmpExtension,
                        androidXExtension,
                    )
                is KotlinBasePluginWrapper,
                is KotlinBaseApiPlugin ->
                    configureWithKotlinPlugin(
                        project,
                        androidXExtension,
                        plugin,
                        androidXKmpExtension,
                    )
                is ProtobufPlugin -> configureProtobufPlugin(project)
                is MavenPublishPlugin ->
                    if (!buildFeatures.isIsolatedProjectsEnabled()) {
                        project.addCreateLibraryBuildInfoFileTasks(
                            androidXExtension,
                            androidXKmpExtension,
                        )
                    }
            }
        }

        project.configureLint()
        project.configureKtfmt()
        project.configureKotlinVersion()
        project.configureJavaFormat()

        // We want to set up the check docs task for all projects. For more information, see
        // b/491430873
        project.setUpCheckDocsTask(androidXExtension)

        // Avoid conflicts between full Guava and LF-only Guava.
        project.configureGuavaUpgradeHandler()

        // Configure all Jar-packing tasks for hermetic builds.
        project.tasks.withType(Zip::class.java).configureEach { it.configureForHermeticBuild() }
        project.tasks.withType(Copy::class.java).configureEach { it.configureForHermeticBuild() }

        val allHostTests = project.tasks.register("allHostTests")
        // copy host side test results to DIST
        project.tasks.withType(AbstractTestTask::class.java) { task ->
            configureTestTask(project, task, allHostTests, androidXExtension)
        }
        project.tasks.withType(Test::class.java).configureEach { task ->
            task.javaLauncher.set(
                project.the<JavaToolchainService>().launcherFor {
                    it.languageVersion.set(JavaLanguageVersion.of(25))
                }
            )
            // Keep JDK 24+ native access warnings (e.g. sqlite) out of the build log.
            task.jvmArgs("--enable-native-access=ALL-UNNAMED")
            // Keep JDK 24+ sun.misc.Unsafe warnings (e.g. protobuf) out of the build log.
            task.systemProperty("sun.misc.unsafe.memory.access", "allow")
            task.jvmArgumentProviders.add(HostAllowlistArgumentProvider())
        }

        project.configureTaskTimeouts()
        project.configureMavenArtifactUpload(androidXExtension, androidXKmpExtension)
        project.publishInspectionArtifacts()
        project.configureProjectStructureValidation(androidXExtension)
        project.configureProjectVersionValidation(androidXExtension)
        project.validateMultiplatformPluginHasNotBeenApplied()

        project.tasks.register("printCoordinates", PrintProjectCoordinatesTask::class.java) {
            it.configureWithAndroidXExtension(androidXExtension)
        }
        project.configureConstraintsWithinGroup(androidXExtension)
        project.configureDependencyVerification(androidXExtension)
        project.validateProjectParser(androidXExtension)
        project.validateAllArchiveInputsRecognized()
        project.afterEvaluate {
            if (androidXExtension.shouldPublishSbom().get()) {
                project.configureSbomPublishing()
            }
            if (androidXExtension.shouldPublish.get()) {
                project.validatePublishedMultiplatformHasDefault()
                project.addLicensesToPublishedArtifacts(
                    androidXExtension.license,
                    androidXExtension.extraLicenses.get(),
                )
                project.registerValidateRelocatedDependenciesTask()
            }
            project.registerValidateMultiplatformSourceSetNamingTask()
            project.validateLintVersionTestExists(androidXExtension)
        }
        TaskUpToDateValidator.setup(project, registry)

        project.workaroundAndroidXDependencyResolutions()
        project.configureSamplesProject()
        project.configureMaxDepVersions(androidXExtension)
        project.configureUnzipChromeBuildService()

        project.configureDependencyAnalysisPlugin()
    }

    private fun initializeAndroidXExtension(project: Project): AndroidXExtension {
        val versionService = LibraryVersionsService.registerOrGet(project).get()
        val listProjectsService = ListProjectsService.registerOrGet(project)
        return project.extensions
            .create<AndroidXExtension>(
                EXTENSION_NAME,
                project,
                versionService.libraryVersions,
                versionService.libraryGroups.values.toList(),
                versionService.mavenCoordinatesToProjectPathMap,
                listProjectsService.map { it.allPossibleProjects },
                { project.getHeadShaProvider() },
                { configurationName: String ->
                    configureAarAsJarForConfiguration(project, configurationName)
                },
                { projectPath: String, explanationBuilder: MutableList<String>? ->
                    versionService.getLibraryGroupFromProjectPath(projectPath, explanationBuilder)
                },
                project.coordinatesOf(project.path, project.buildFile),
            )
            .apply { kotlinTarget.set(KotlinTarget.DEFAULT) }
    }

    /**
     * Disables timestamps and ensures filesystem-independent archive ordering to maximize
     * cross-machine byte-for-byte reproducibility of artifacts.
     */
    private fun Zip.configureForHermeticBuild() {
        isReproducibleFileOrder = true
        isPreserveFileTimestamps = false
    }

    private fun Copy.configureForHermeticBuild() {
        duplicatesStrategy = DuplicatesStrategy.FAIL
    }

    private fun configureTestTask(
        project: Project,
        task: AbstractTestTask,
        anchorTask: TaskProvider<Task>,
        androidXExtension: AndroidXExtension,
    ) {
        anchorTask.configure { it.dependsOn(task) }
        val xmlReportDestDir = project.getHostTestResultDirectory()
        val testName = "${project.path}:${task.name}"
        project.addToModuleInfo(testName, buildFeatures.isIsolatedProjectsEnabled())
        androidXExtension.testModuleNames.add(testName)
        val archiveName = "$testName.zip"
        project.afterEvaluate {
            if (androidXExtension.usePlatformSpecificCacheForJvmTests.get()) {
                task.inputs.property("os.name", System.getProperty("os.name"))
                task.inputs.property("os.arch", System.getProperty("os.arch"))
            }
        }
        if (project.isDisplayTestOutput()) {
            // Enable tracing to see results in command line
            task.testLogging.apply {
                events =
                    hashSetOf(TestLogEvent.FAILED, TestLogEvent.SKIPPED, TestLogEvent.STANDARD_OUT)
                showExceptions = true
                showCauses = true
                showStackTraces = true
                exceptionFormat = TestExceptionFormat.FULL
            }
        } else {
            task.testLogging.apply {
                showExceptions = false
                // Disable all output, including the names of the failing tests, by specifying
                // that the minimum granularity we're interested in is this very high number
                // (which is higher than the current maximum granularity that Gradle offers (3))
                minGranularity = 1000
            }
            val testTaskName = task.name
            val capitalizedTestTaskName = testTaskName.replaceFirstChar {
                if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString()
            }
            val xmlReport = task.reports.junitXml
            if (xmlReport.required.get()) {
                val zipXmlTask =
                    project.tasks.register(
                        "zipXmlResultsOf$capitalizedTestTaskName",
                        Zip::class.java,
                    ) {
                        it.destinationDirectory.set(xmlReportDestDir)
                        it.archiveFileName.set(archiveName)
                        it.from(project.file(xmlReport.outputLocation))
                        it.include("*.xml")
                        AffectedModuleDetector.configureTaskGuard(it)
                    }
                task.finalizedBy(zipXmlTask)
            }
        }
    }

    /** Configures the project to use the Kotlin version specified by `androidx.kotlinTarget`. */
    private fun Project.configureKotlinVersion() {
        val kotlinVersionStringProvider = androidXConfiguration.kotlinBomVersion

        // Resolve unspecified Kotlin versions to the target version.
        // TODO(b/443037365): Remove when bug fixed as built-in Kotlin would handle this
        configurations.configureEach { configuration ->
            configuration.withDependencies { dependencySet ->
                dependencySet.filterIsInstance<ExternalDependency>().forEach { dependency ->
                    if (
                        dependency.group == "org.jetbrains.kotlin" &&
                            dependency.version.isNullOrEmpty()
                    ) {
                        project.dependencies.constraints.add(
                            configuration.name,
                            dependency.module.toString(),
                        ) {
                            it.version { constraint ->
                                constraint.require(kotlinVersionStringProvider.get())
                            }
                        }
                    }
                }
            }
        }

        fun Provider<String>.toKotlinVersionProvider() = map { version ->
            KotlinVersion.fromVersion(version.substringBeforeLast('.'))
        }

        // Set the Kotlin compiler's API and language version to ensure bytecode is compatible.
        val kotlinVersionProvider = kotlinVersionStringProvider.toKotlinVersionProvider()
        tasks.configureEach { task ->
            if (task is KotlinCompilationTask<*>) {
                task.compilerOptions.apiVersion.set(kotlinVersionProvider)
                task.compilerOptions.languageVersion.set(kotlinVersionProvider)
            }
        }

        // Specify coreLibrariesVersion for consumption by Kotlin Gradle Plugin. Note that KGP does
        // not explicitly support varying the version between tasks/configurations for a given
        // project, so this is not strictly correct. Picking the non-test (e.g. lower) value seems
        // to work, though.
        afterEvaluate { evaluatedProject ->
            evaluatedProject.kotlinExtensionOrNull?.let { kotlinExtension ->
                kotlinExtension.coreLibrariesVersion = kotlinVersionStringProvider.get()
            }
            if (evaluatedProject.androidXExtension.shouldPublish.get()) {
                tasks.register(
                    CheckKotlinApiTargetTask.TASK_NAME,
                    CheckKotlinApiTargetTask::class.java,
                ) {
                    it.kotlinTarget.set(kotlinVersionProvider)
                    it.outputFile.set(layout.buildDirectory.file("kotlinApiTargetCheckReport.txt"))
                }
                addToBuildOnServer(CheckKotlinApiTargetTask.TASK_NAME)
            }
        }

        // Resolve classpath conflicts caused by kotlin-stdlib-jdk7 and -jdk8 artifacts by amending
        // the kotlin-stdlib artifact metadata to add same-version constraints.
        project.dependencies {
            components { componentMetadata ->
                componentMetadata.withModule<KotlinStdlibDependenciesRule>(
                    "org.jetbrains.kotlin:kotlin-stdlib"
                )
            }
        }
    }

    @CacheableRule
    internal abstract class KotlinStdlibDependenciesRule : ComponentMetadataRule {
        override fun execute(context: ComponentMetadataContext) {
            val module = context.details.id
            val version = module.version
            context.details.allVariants { variantMetadata ->
                variantMetadata.withDependencyConstraints { constraintsMetadata ->
                    val reason = "${module.name} is in atomic group ${module.group}"
                    constraintsMetadata.add("org.jetbrains.kotlin:kotlin-stdlib-jdk7:$version") {
                        it.because(reason)
                    }
                    constraintsMetadata.add("org.jetbrains.kotlin:kotlin-stdlib-jdk8:$version") {
                        it.because(reason)
                    }
                }
            }
        }
    }

    private fun configureWithKotlinPlugin(
        project: Project,
        androidXExtension: AndroidXExtension,
        plugin: Any,
        androidXMultiplatformExtension: AndroidXMultiplatformExtension,
    ) {
        val targetsAndroid = project.provider {
            project.plugins.hasPlugin(LibraryPlugin::class.java) ||
                project.plugins.hasPlugin(AppPlugin::class.java) ||
                project.plugins.hasPlugin(TestPlugin::class.java) ||
                project.plugins.hasPlugin(KotlinMultiplatformAndroidPlugin::class.java)
        }
        val defaultJavaTargetVersion =
            androidXExtension.type.map { getDefaultTargetJavaVersion(it, project.name).toString() }
        val defaultJvmTarget = defaultJavaTargetVersion.map { JvmTarget.fromTarget(it) }
        if (plugin is KotlinMultiplatformPluginWrapper) {
            project.extensions.getByType<KotlinMultiplatformExtension>().apply {
                targets.withType<KotlinMultiplatformAndroidLibraryTarget>().configureEach { t ->
                    t.compilations.configureEach { compilation ->
                        compilation.compileTaskProvider.configure {
                            it.compilerOptions.jvmTarget.set(defaultJvmTarget)
                        }
                    }
                }
                targets.withType<KotlinJvmTarget>().configureEach { target ->
                    val resolvedJvmVersion =
                        targetsAndroid
                            .zip(defaultJavaTargetVersion) { hasAndroid, androidVer ->
                                hasAndroid to androidVer
                            }
                            .zip(androidXExtension.type) { (hasAndroid, androidVer), softwareType ->
                                val targetVer =
                                    getDefaultTargetJavaVersion(
                                        softwareType = softwareType,
                                        projectName = project.name,
                                        targetName = target.name,
                                    )
                                // Use the higher of the Android version and the target-specific
                                // version. This respects target overrides (like Desktop needing
                                // 11) while aligning with Android when Android requires a
                                // higher version.
                                if (hasAndroid && JavaVersion.toVersion(androidVer) > targetVer) {
                                    androidVer
                                } else {
                                    targetVer.toString()
                                }
                            }

                    val jvmTargetEnum = resolvedJvmVersion.map { JvmTarget.fromTarget(it) }

                    val jdkReleaseArgs = resolvedJvmVersion.map { version ->
                        listOf("-Xjdk-release=$version")
                    }

                    target.compilations.configureEach { compilation ->
                        compilation.compileJavaTaskProvider?.configure { javaCompile ->
                            javaCompile.targetCompatibility = resolvedJvmVersion.get()
                            javaCompile.sourceCompatibility = resolvedJvmVersion.get()
                        }
                        compilation.compileTaskProvider.configure { kotlinCompile ->
                            kotlinCompile.compilerOptions {
                                jvmTarget.set(jvmTargetEnum)
                                freeCompilerArgs.addAll(jdkReleaseArgs)
                            }
                        }
                    }
                }

                // Projects with an Android target will have API tasks configured through
                // `configureWithKotlinMultiplatformAndroidPlugin`, projects with a jvm target will
                // have API tasks configured through `configureWithJavaPlugin`. Configure API tasks
                // for projects with neither target here.
                project.configureProjectForApiTasks(
                    KmpNoJvmApiTaskConfig,
                    androidXExtension,
                    // Only configure API tasks if there won't already be tasks configured based on
                    // the android or jvm target.
                    shouldConfigure = targetsAndroid.map { !it && !hasJvmTarget() },
                )
            }
        } else {
            project.tasks.withType(KotlinJvmCompile::class.java).configureEach { task ->
                task.compilerOptions.jvmTarget.set(defaultJvmTarget)
                task.compilerOptions.freeCompilerArgs.addAll(
                    targetsAndroid.zip(defaultJavaTargetVersion) { targetsAndroid, version ->
                        if (targetsAndroid) {
                            emptyList<String>()
                        } else {
                            // Set jdk-release version for non-Android JVM projects
                            listOf("-Xjdk-release=$version")
                        }
                    }
                )
            }
        }
        project.tasks.withType(KotlinCompile::class.java).configureEach { task ->
            val kotlinCompilerArgs = project.provider {
                val args =
                    mutableListOf(
                        "-Xskip-metadata-version-check",
                        "-jvm-default=no-compatibility",
                        // Allow explicit APIs for projects that don't require explicit API mode
                        "-Xwarning-level=REDUNDANT_VISIBILITY_MODIFIER:disabled",
                        "-Xwarning-level=REDUNDANT_RETURN_UNIT_TYPE:disabled",
                        "-Xwarning-level=REDUNDANT_SETTER_PARAMETER_TYPE:disabled",
                        "-Xwarning-level=REDUNDANT_MODALITY_MODIFIER:disabled",
                        // This warning has frequent false positives
                        // (https://youtrack.jetbrains.com/issue/KT-85719)
                        "-Xwarning-level=CAN_BE_VAL_LATEINIT:disabled",
                        // https://youtrack.jetbrains.com/issue/KT-90674
                        "-Xwarning-level=CAN_BE_VAL:disabled",
                        "-Xwarning-level=CAN_BE_VAL_DELAYED_INITIALIZATION:disabled",
                    )
                // Below language version 2.4, Kotlin metadata only records whether a function has
                // annotations, so adding e.g. @Deprecated to an already-annotated function doesn't
                // change the classpath snapshot that dependents use as their KotlinCompile cache
                // key.
                if (androidXExtension.kotlinApiVersion.get() < KotlinVersion.KOTLIN_2_4) {
                    args += "-Xannotations-in-metadata"
                }
                val softwareType = androidXExtension.type.get()
                if (softwareType.targetsKotlinConsumersOnly) {
                    // The Kotlin Compiler adds intrinsic assertions which are only relevant
                    // when the code is consumed by Java users. Therefore we can turn this off
                    // when code is being consumed by Kotlin users.

                    // Additional Context:
                    // https://github.com/JetBrains/kotlin/blob/master/compiler/cli/cli-common/src/org/jetbrains/kotlin/cli/common/arguments/K2JVMCompilerArguments.kt#L239
                    // b/280633711
                    args +=
                        listOf(
                            "-Xno-param-assertions",
                            "-Xno-call-assertions",
                            "-Xno-receiver-assertions",
                        )
                }
                if (
                    softwareType == SoftwareType.SAMPLES || softwareType == SoftwareType.BENCHMARK
                ) {
                    // Allow unused variables in samples and benchmarks as this is a common
                    // pattern.
                    args +=
                        listOf(
                            "-Xwarning-level=UNUSED_VARIABLE:disabled",
                            "-Xwarning-level=ASSIGNED_VALUE_IS_NEVER_READ:disabled",
                            "-Xwarning-level=VARIABLE_NEVER_READ:disabled",
                            "-Xwarning-level=UNUSED_EXPRESSION:disabled",
                            "-Xwarning-level=UNUSED_ANONYMOUS_PARAMETER:disabled",
                        )
                }
                // The `commonStubsMain` source sets use a pattern of throwing an exception for
                // all unimplemented APIs which is flagged as `UNREACHABLE_CODE`.
                if (task.name.endsWith("Stubs")) {
                    args += listOf("-Xwarning-level=UNREACHABLE_CODE:disabled")
                }

                args
            }
            task.compilerOptions.freeCompilerArgs.addAll(kotlinCompilerArgs)
            task.compilerOptions.extraWarnings.set(true)
            task.compilerOptions.freeCompilerArgs.addAll(
                androidXExtension.getKotlinVersionDependentArgProvider()
            )
        }
        if (plugin is KotlinMultiplatformPluginWrapper) {
            KonanPrebuiltsSetup.configureKonanDirectory(project)
            project.afterEvaluate {
                val libraryExtension = project.extensions.findByType<LibraryExtension>()
                if (libraryExtension != null) {
                    libraryExtension.configureAndroidLibraryWithMultiplatformPluginOptions()
                } else if (!androidXMultiplatformExtension.hasAndroidMultiplatform()) {
                    // Kotlin MPP does not apply java plugin anymore, but we still want to configure
                    // all java-related tasks.
                    // We only need to do this when project does not have Android plugin, which
                    // already
                    // configures Java tasks.
                    configureWithJavaPlugin(project, androidXExtension)
                }
            }
            project.configureKmp()

            // CreateRJavaTask is set up in configureWithKotlinMultiplatformAndroidPlugin
            val rJavaSource = project.files(project.tasks.withType(CreateRJavaTask::class.java))
            project.configureSourceJarForMultiplatform(
                rJavaSource,
                buildFeatures.isIsolatedProjectsEnabled(),
            )

            // Disable any source JAR task(s) added by KotlinMultiplatformPlugin.
            // https://youtrack.jetbrains.com/issue/KT-55881
            project.tasks.withType(Jar::class.java).configureEach { jarTask ->
                if (jarTask.name == "androidSourcesJar" || jarTask.name == "jvmSourcesJar") {
                    // We can't set duplicatesStrategy directly on the Jar task since it will get
                    // overridden when the KotlinMultiplatformPlugin creates child specs, but we
                    // can set it on a per-file basis.
                    jarTask.eachFile { fileCopyDetails ->
                        fileCopyDetails.duplicatesStrategy = DuplicatesStrategy.EXCLUDE
                    }
                }
            }
        }

        project.afterEvaluate {
            val kotlinExtension = project.kotlinExtensionOrNull
            kotlinExtension?.explicitApi =
                if (androidXExtension.type.get().checkApi is RunApiTasks.Yes) {
                    ExplicitApiMode.Strict
                } else {
                    ExplicitApiMode.Disabled
                }
            if (plugin is KotlinBaseApiPlugin) {
                // TODO(b/443080559): Remove when built-in Kotlin adds kotlin-test-junit
                // automatically
                (kotlinExtension as KotlinAndroidProjectExtension)
                    .target
                    .compilations
                    .configureEach { compilation ->
                        if (!compilation.name.contains("test", ignoreCase = true))
                            return@configureEach
                        compilation.defaultSourceSet.dependencies {
                            implementation(kotlin("test-junit"))
                        }
                    }
            }
        }
    }

    private fun configureWithAppPlugin(project: Project, androidXExtension: AndroidXExtension) {
        project.extensions.create("androidXNative", AndroidXNativeExtension::class.java, project)
        project.extensions.getByType<ApplicationExtension>().apply {
            configureAndroidBaseOptions(project, androidXExtension)
            defaultConfig.targetSdk = project.defaultAndroidConfig.targetSdk
            val debugSigningConfig = signingConfigs.getByName("debug")
            // Use a local debug keystore to avoid build server issues.
            debugSigningConfig.storeFile = project.getKeystore()
            buildTypes.configureEach { buildType ->
                // Sign all the builds (including release) with debug key
                buildType.signingConfig = debugSigningConfig
            }
            configureAndroidApplicationOptions(project, androidXExtension)
            excludeVersionFiles(packaging.resources)
        }

        project.extensions.getByType<ApplicationAndroidComponentsExtension>().apply {
            beforeVariants(selector().withBuildType("release")) { variant ->
                // Cast is needed because ApplicationAndroidComponentsExtension implements both
                // HasUnitTestBuilder and VariantBuilder, and VariantBuilder#enableUnitTest is
                // deprecated in favor of HasUnitTestBuilder#enableUnitTest.
                // Remove the cast when we upgrade to AGP 9.0.0
                (variant as HasUnitTestBuilder).enableUnitTest = false
            }
            onVariants { it.configureTests(project.getKeystore()) }
        }

        project.configureJavaCompilationWarnings(
            androidXExtension = androidXExtension,
            isTestApp = true,
        )
        project.buildOnServerDependsOnAssembleRelease()
    }

    private fun configureWithTestPlugin(project: Project, androidXExtension: AndroidXExtension) {
        project.extensions.getByType<TestExtension>().apply {
            configureAndroidBaseOptions(project, androidXExtension)
            defaultConfig.targetSdk = project.defaultAndroidConfig.targetSdk
            val debugSigningConfig = signingConfigs.getByName("debug")
            // Use a local debug keystore to avoid build server issues.
            debugSigningConfig.storeFile = project.getKeystore()
            buildTypes.configureEach { buildType ->
                // Sign all the builds (including release) with debug key
                buildType.signingConfig = debugSigningConfig
            }
            project.configureTestConfigGeneration(
                androidXExtension.isIsolatedProjectsEnabled(),
                androidXExtension,
            )
            project.addAppApkToTestConfigGeneration(androidXExtension)
            excludeVersionFiles(packaging.resources)
        }
        project.configureJavaCompilationWarnings(androidXExtension)
    }

    private fun configureWithKspPlugin(project: Project) =
        project.extensions.getByType<KspExtension>().useKsp2.set(true)

    private fun configureCommonAndroidLibrary(
        project: Project,
        androidXExtension: AndroidXExtension,
        androidComponents:
            AndroidComponentsExtension<*, out LibraryVariantBuilder, out LibraryVariant>,
    ) {
        androidComponents.onVariants { variant ->
            variant.configureTests(project.getKeystore())
            variant.enableBenchmarkInternalDefaults(project)
            project.validateKotlinModuleFiles(
                variant.name,
                variant.artifacts.get(SingleArtifact.AAR),
            )
            project.configureKeepRulesAnalysis(variant, androidXExtension)
        }

        project.disableStrictVersionConstraints()
        project.configureJavaCompilationWarnings(androidXExtension)
    }

    private fun KotlinSourceSet.includesSourceSet(otherName: String): Boolean =
        name == otherName || dependsOn.any { it.includesSourceSet(otherName) }

    private fun AarMetadata.configureMinAgpVersion() {
        @Suppress("UnstableApiUsage") // usage of minAgpVersion
        minAgpVersion.set(
            minCompileSdkVersion.map { value ->
                // Taken from
                // https://developer.android.com/build/releases/about-agp#api-level-support
                when (value.apiLevel) {
                    1 -> "7.2.0"
                    33 -> "7.2.0"
                    34 -> "8.1.1"
                    35 -> "8.6.0"
                    36 -> "8.9.1"
                    37 ->
                        when (value.minorApiLevel) {
                            0 -> "9.1.0"
                            1 -> "9.3.1"
                            2 -> "9.4.0"
                            else ->
                                throw Exception("Unknown minorApiLevel to minAgpVersion mapping")
                        }
                    else -> throw Exception("Unknown compileSdk to minAgpVersion mapping")
                }
            }
        )
    }

    private fun configureWithKotlinMultiplatformAndroidPlugin(
        project: Project,
        kotlinMultiplatformAndroidTarget: KotlinMultiplatformAndroidLibraryTarget,
        androidXExtension: AndroidXExtension,
    ) {
        val kotlinMultiplatformAndroidComponentsExtension =
            project.extensions.getByType<KotlinMultiplatformAndroidComponentsExtension>()
        kotlinMultiplatformAndroidTarget.configureAndroidBaseOptions(
            project,
            kotlinMultiplatformAndroidComponentsExtension,
            androidXExtension,
        )
        configureCommonAndroidLibrary(
            project,
            androidXExtension,
            kotlinMultiplatformAndroidComponentsExtension,
        )
        kotlinMultiplatformAndroidComponentsExtension.apply {
            finalizeDsl { it.lint.targetSdk = project.defaultAndroidConfig.targetSdk }
        }

        kotlinMultiplatformAndroidComponentsExtension.onVariants { variant ->
            project.configureProjectForApiTasks(
                AndroidMultiplatformApiTaskConfig(variant),
                androidXExtension,
            )
            project.configureProjectForKzipTasks(
                AndroidMultiplatformApiTaskConfig(variant),
                androidXExtension,
            )
            project.configurePublicResourcesStub(variant)
            project.configureMultiplatformSourcesForAndroid(androidXExtension.samplesProjects)
            project.configureVerifyELFRegionAlignment(variant)
            variant.aarMetadata.configureMinAgpVersion()
            if (kotlinMultiplatformAndroidTarget.androidResources.enable) {
                // Create R.java file for the source jar.
                CreateRJavaTask.setupTask(
                    project,
                    variant,
                    kotlinMultiplatformAndroidComponentsExtension,
                )
            }
        }

        project.configureVersionFileWriter(project.multiplatformExtension!!, androidXExtension)
        project.afterEvaluate {
            project.addToBuildOnServer("assembleAndroidMain")
            project.addToBuildOnServer("lint")
            // Created to be consumed by docs-tip-of-tree
            project.configurations.register("androidIntermediates") {
                it.isCanBeResolved = false
                it.attributes.attribute(
                    Usage.USAGE_ATTRIBUTE,
                    project.objects.named(Usage.JAVA_RUNTIME),
                )
                it.attributes.attribute(
                    Category.CATEGORY_ATTRIBUTE,
                    project.objects.named<Category>(Category.LIBRARY),
                )
                it.attributes.attribute(
                    BuildTypeAttr.ATTRIBUTE,
                    project.objects.named<BuildTypeAttr>("release"),
                )
                it.outgoing.artifact(project.tasks.named("createFullJarAndroidMain"))
            }
        }
    }

    private fun configureProtobufPlugin(project: Project) {
        project.extensions.getByType(ProtobufExtension::class.java).apply {
            protoc { it.artifact = project.getLibraryByName("protobufCompiler").toString() }
            generateProtoTasks {
                it.all().configureEach { task ->
                    // java projects have "java" output enabled, however Android projects do not
                    // so we need to create it for Android projects.
                    // https://github.com/google/protobuf-gradle-plugin?tab=readme-ov-file#default-outputs
                    val java =
                        if (
                            project.plugins.hasPlugin("com.android.library") ||
                                project.plugins.hasPlugin("com.android.application")
                        ) {
                            task.builtins.register("java")
                        } else task.builtins.named("java")
                    java.configure { options -> options.option("lite") }
                }
            }
        }
    }

    /**
     * Excludes files telling which versions of androidx libraries were used in test apks, to avoid
     * invalidating caches as often
     */
    private fun excludeVersionFiles(packaging: com.android.build.api.variant.ResourcesPackaging) {
        packaging.excludes.add("/META-INF/androidx*.version")
    }

    /**
     * Excludes files telling which versions of androidx libraries were used in test apks, to avoid
     * invalidating caches as often
     */
    private fun excludeVersionFiles(packaging: com.android.build.api.dsl.ResourcesPackaging) {
        packaging.excludes.add("/META-INF/androidx*.version")
    }

    private fun Project.buildOnServerDependsOnAssembleRelease() {
        project.addToBuildOnServer("assembleRelease")
    }

    private fun HasDeviceTests.configureTests(keystore: File) {
        deviceTests.forEach { (_, deviceTest) ->
            deviceTest.packaging.resources.apply {
                excludeVersionFiles(this)

                // Workaround a limitation in AGP that fails to merge these META-INF license files.
                pickFirsts.add("/META-INF/AL2.0")
                // In addition to working around the above issue, we exclude the LGPL2.1 license as
                // we're
                // approved to distribute code via AL2.0 and the only dependencies which pull in
                // LGPL2.1
                // are currently dual-licensed with AL2.0 and LGPL2.1. The affected dependencies
                // are:
                //   - net.java.dev.jna:jna:5.5.0
                excludes.add("/META-INF/LGPL2.1")

                // AGP is unable to merge these and multiple artifacts ship this files
                // e.g. org/jspecify/jspecify/1.0.0/jspecify-1.0.0.jar
                //      org/bouncycastle/bcprov-jdk18on/1.78.1/bcprov-jdk18on-1.78.1.jar
                pickFirsts.add("META-INF/versions/9/OSGI-INF/MANIFEST.MF")
            }
        }
    }

    private fun configureWithLibraryPlugin(project: Project, androidXExtension: AndroidXExtension) {
        project.extensions.create("androidXNative", AndroidXNativeExtension::class.java, project)
        val buildTypeForTests = "release"
        val libraryExtension = project.extensions.getByType<LibraryExtension>()
        libraryExtension.apply {
            publishing { singleVariant(DEFAULT_PUBLISH_CONFIG) }

            configureAndroidBaseOptions(project, androidXExtension)
            val debugSigningConfig = signingConfigs.getByName("debug")
            // Use a local debug keystore to avoid build server issues.
            debugSigningConfig.storeFile = project.getKeystore()
            buildTypes.configureEach { buildType ->
                // Sign all the builds (including release) with debug key
                buildType.signingConfig = debugSigningConfig
            }
            testBuildType = buildTypeForTests
            project.configureTestConfigGeneration(
                androidXExtension.isIsolatedProjectsEnabled(),
                androidXExtension,
            )
            project.addAppApkToTestConfigGeneration(androidXExtension)
        }

        val libraryAndroidComponentsExtension =
            project.extensions.getByType<LibraryAndroidComponentsExtension>()
        configureCommonAndroidLibrary(project, androidXExtension, libraryAndroidComponentsExtension)

        libraryAndroidComponentsExtension.apply {
            finalizeDsl {
                it.lint.targetSdk = project.defaultAndroidConfig.targetSdk
                it.testOptions.targetSdk = project.defaultAndroidConfig.targetSdk
                // Replace with a public API once available, see b/360392255
                it.buildTypes.configureEach { buildType ->
                    if (buildType.name == buildTypeForTests && !project.hasBenchmarkPlugin())
                        (buildType as TestBuildType).isDebuggable = true
                }
            }
            // Disable debug build type for Android Libraries
            beforeVariants(selector().withBuildType("debug")) { variant -> variant.enable = false }
        }

        project.configureVersionFileWriter(libraryAndroidComponentsExtension, androidXExtension)

        libraryAndroidComponentsExtension.onVariants { variant ->
            if (variant.buildType == DEFAULT_PUBLISH_CONFIG) {
                // Standard docs, resource API, and Metalava configuration for AndroidX projects.
                project.configureProjectForApiTasks(
                    LibraryApiTaskConfig(variant),
                    androidXExtension,
                )
                project.configureProjectForKzipTasks(
                    LibraryApiTaskConfig(variant),
                    androidXExtension,
                )
            }
            if (variant.name == DEFAULT_PUBLISH_CONFIG) {
                val rJavaSource =
                    CreateRJavaTask.setupTask(project, variant, libraryAndroidComponentsExtension)
                project.configureSourceJarForAndroid(
                    variant,
                    androidXExtension.samplesProjects,
                    rJavaSource,
                )
                project.configurePublicResourcesStub(variant)
            }
            project.configureVerifyELFRegionAlignment(variant)
            variant.aarMetadata.configureMinAgpVersion()
        }
        project.buildOnServerDependsOnAssembleRelease()
    }

    private fun configureGradlePluginPlugin(project: Project) {
        project.tasks.withType(ValidatePlugins::class.java).configureEach {
            it.enableStricterValidation.set(true)
            it.failOnWarning.set(true)
        }
        project.addToBuildOnServer("validatePlugins")
        SdkResourceGenerator.generateForHostTest(project)
    }

    private fun configureWithJavaPlugin(project: Project, androidXExtension: AndroidXExtension) {
        if (
            project.multiplatformExtension != null &&
                !project.multiplatformExtension!!.hasJvmTarget()
        ) {
            return
        }
        project.configureErrorProneForJava()

        // Set source- and target-compatibility for all Java libraries to the default for their
        // software type, see getDefaultTargetJavaVersion.
        val javaExtension = project.extensions.getByType<JavaPluginExtension>()
        project.afterEvaluate {
            javaExtension.apply {
                val defaultTargetJavaVersion =
                    getDefaultTargetJavaVersion(androidXExtension.type.get(), project.name)
                sourceCompatibility = defaultTargetJavaVersion
                targetCompatibility = defaultTargetJavaVersion
            }
            if (
                !project.plugins.hasPlugin(KotlinBasePluginWrapper::class.java) ||
                    !project.plugins.hasPlugin(KotlinBaseApiPlugin::class.java)
            ) {
                project.configureSourceJarForJava(androidXExtension.samplesProjects)
            }
        }

        project.configureJavaCompilationWarnings(androidXExtension)

        val apiTaskConfig =
            if (project.multiplatformExtension != null) {
                KmpJvmApiTaskConfig
            } else {
                JavaApiTaskConfig
            }

        project.configureProjectForApiTasks(apiTaskConfig, androidXExtension)
        project.configureProjectForKzipTasks(apiTaskConfig, androidXExtension)

        if (project.multiplatformExtension == null) {
            val jarTask = project.tasks.named("jar", Jar::class.java)
            project.addToBuildOnServer(jarTask)
            project.configureKeepRulesAnalysisForJar(jarTask, androidXExtension)
        } else {
            val multiplatformExtension = project.multiplatformExtension!!
            multiplatformExtension.targets.forEach {
                if (it.platformType == KotlinPlatformType.jvm) {
                    val task = project.tasks.named(it.artifactsTaskName, Jar::class.java)
                    project.addToBuildOnServer(task)
                    project.configureKeepRulesAnalysisForJar(task, androidXExtension)
                }
            }
        }
    }

    private fun Project.configureProjectStructureValidation(androidXExtension: AndroidXExtension) {
        // AndroidXExtension.mavenGroup is not readable until afterEvaluate.
        afterEvaluate {
            val mavenGroup = androidXExtension.mavenGroup
            val type = androidXExtension.type.get()
            val isProbablyPublished =
                type == SoftwareType.PUBLISHED_LIBRARY ||
                    type == SoftwareType.PUBLISHED_LIBRARY_ONLY_USED_BY_KOTLIN_CONSUMERS
            if (
                mavenGroup != null && isProbablyPublished && androidXExtension.shouldPublish.get()
            ) {
                validateProjectMavenGroup(mavenGroup.group)
                validateProjectMavenName(androidXExtension.name.get(), mavenGroup.group)
                validateProjectStructure(mavenGroup.group)
            }
        }
    }

    private fun Project.configureProjectVersionValidation(androidXExtension: AndroidXExtension) {
        // AndroidXExtension.mavenGroup is not readable until afterEvaluate.
        afterEvaluate { androidXExtension.validateMavenVersion() }
    }

    private fun Any.configureAndroidBaseOptions(
        project: Project,
        androidXExtension: AndroidXExtension,
    ) {
        // Workaround to avoid specifying the parametrized types of CommonExtension explicitly
        // So we can clean up the parameters in AGP
        // The compiler can infer that this is CommonExtension from these checks
        if (this !is ApplicationExtension && this !is LibraryExtension && this !is TestExtension) {
            throw IllegalArgumentException("Unexpected extension: $this")
        }
        compileOptions.apply {
            sourceCompatibility = VERSION_11
            targetCompatibility = VERSION_11
        }

        val defaultMinSdk = project.defaultAndroidConfig.minSdk

        // Suppress output of android:compileSdkVersion and related attributes (b/277836549).
        androidResources.additionalParameters += "--no-compile-sdk-metadata"

        val minor = project.defaultAndroidConfig.minorApiLevel
        if (minor != null) {
            compileSdk {
                version = release(project.defaultAndroidConfig.compileSdk) { minorApiLevel = minor }
            }
        } else {
            compileSdk { version = release(project.defaultAndroidConfig.compileSdk) }
        }

        buildToolsVersion = project.defaultAndroidConfig.buildToolsVersion

        defaultConfig.ndk.abiFilters.addAll(SUPPORTED_BUILD_ABIS)
        defaultConfig.minSdk { version = release(defaultMinSdk) }
        defaultConfig.testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        testOptions.animationsDisabled = !project.isMacrobenchmark()

        project.afterEvaluate {
            check(
                !androidXExtension.shouldPublish.get() ||
                    !compileOptions.isCoreLibraryDesugaringEnabled
            ) {
                "AndroidX libraries are not permitted to use core library desugaring as it " +
                    "forces library users to also enable core library desugaring."
            }

            val minSdkVersion = defaultConfig.minSdk!!
            check(minSdkVersion >= defaultMinSdk) {
                "minSdkVersion $minSdkVersion lower than the default of $defaultMinSdk"
            }
            project.enforceBanOnVersionRanges()

            if (androidXExtension.type.get().compilationTarget != CompilationTarget.DEVICE) {
                throw IllegalStateException(
                    "${androidXExtension.type.get().name} libraries cannot apply the android plugin, as" +
                        " they do not target android devices"
                )
            }
        }

        project.configureErrorProneForAndroid()

        // workaround for b/120487939
        project.configurations.configureEach { configuration ->
            // Gradle seems to crash on androidtest configurations
            // preferring project modules...
            if (!configuration.name.lowercase(Locale.US).contains("androidtest")) {
                configuration.resolutionStrategy.preferProjectModules()
            }
        }

        val componentsExtension =
            project.extensions.getByType(AndroidComponentsExtension::class.java)
        project.configureFtlRunner(componentsExtension)
        project.configureDdpRunner(componentsExtension)

        // If a dependency is missing a debug variant, use release instead.
        buildTypes.getByName("debug").matchingFallbacks.add("release")

        // AGP warns if we use the project's build directory (or subdirs) for CMake's generated
        // build files (ninja build files, CMakeCache.txt, etc.). Use a staging directory that
        // lives alongside the project's build directory.
        externalNativeBuild.cmake.buildStagingDirectory =
            File(project.layout.buildDirectory.get().asFile, "../nativeBuildStaging")

        // Align the ELF region of native shared libs 16kb boundary
        defaultConfig.externalNativeBuild.cmake.arguments.add(
            "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384"
        )
    }

    private fun KotlinMultiplatformAndroidLibraryTarget.configureAndroidBaseOptions(
        project: Project,
        componentsExtension: KotlinMultiplatformAndroidComponentsExtension,
        androidXExtension: AndroidXExtension,
    ) {
        val defaultMinSdkVersion = project.defaultAndroidConfig.minSdk
        val minor = project.defaultAndroidConfig.minorApiLevel
        if (minor != null) {
            compileSdk {
                version = release(project.defaultAndroidConfig.compileSdk) { minorApiLevel = minor }
            }
        } else {
            compileSdk { version = release(project.defaultAndroidConfig.compileSdk) }
        }
        buildToolsVersion = project.defaultAndroidConfig.buildToolsVersion
        minSdk { version = release(defaultMinSdkVersion) }

        lint.targetSdk = project.defaultAndroidConfig.targetSdk
        compilations
            .withType(KotlinMultiplatformAndroidDeviceTestCompilation::class.java)
            .configureEach {
                it.instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
                it.animationsDisabled = true
            }

        withHostTestBuilder {} // enable Android host tests
        withDeviceTestBuilder { sourceSetTreeName = "test" }
            .configure { signing.storeFile = project.getKeystore() }
        configureTargetSdkForTests(project.defaultAndroidConfig.targetSdk)

        // validate that SDK versions haven't been altered during evaluation
        project.afterEvaluate {
            val minSdkVersion = minSdk!!
            check(minSdkVersion >= defaultMinSdkVersion) {
                "minSdkVersion $minSdkVersion lower than the default of $defaultMinSdkVersion"
            }
            project.enforceBanOnVersionRanges()
        }

        project.configureTestConfigGeneration(
            buildFeatures.isIsolatedProjectsEnabled(),
            androidXExtension,
        )
        project.configureFtlRunner(componentsExtension)
        project.configureDdpRunner(componentsExtension)
    }

    // TODO(b/425976012): Set targetSdkForTests to project.defaultAndroidConfig.targetSdk
    private fun KotlinMultiplatformAndroidLibraryTarget.configureTargetSdkForTests(version: Int?) {
        checkNotNull(version) {
            "version must be set for tests. call `configureTargetSdkForTests` in the `finalizeDsl` block"
        }
        compilations
            .withType(KotlinMultiplatformAndroidDeviceTestCompilation::class.java)
            .configureEach { it.targetSdk { this.version = release(version) } }

        compilations
            .withType(KotlinMultiplatformAndroidHostTestCompilation::class.java)
            .configureEach { it.targetSdk { this.version = release(version.coerceAtMost(35)) } }
    }

    /**
     * Adds a module handler replacement rule that treats full Guava (of any version) as an upgrade
     * to ListenableFuture-only Guava. This prevents irreconcilable versioning conflicts and/or
     * class duplication issues.
     */
    private fun Project.configureGuavaUpgradeHandler() {
        // The full Guava artifact is very large, so they split off a special artifact containing a
        // standalone version of the commonly-used ListenableFuture interface. However, they also
        // structured the artifacts in a way that causes dependency resolution conflicts:
        // - `com.google.guava:listenablefuture:1.0` contains only ListenableFuture
        // - `com.google.guava:listenablefuture:9999.0` contains nothing
        // - `com.google.guava:guava` contains all of Guava, including ListenableFuture
        // If a transitive dependency includes `guava` as implementation-type and we have a direct
        // API-type dependency on `listenablefuture:1.0`, then we'll get `listenablefuture:9999.0`
        // on the compilation classpath -- which does not have the ListenableFuture class. However,
        // if we tell Gradle to upgrade all LF dependencies to Guava then we'll get `guava` as an
        // API-type dependency. See b/274621238 for more details.
        project.dependencies {
            modules { moduleHandler ->
                moduleHandler.module("com.google.guava:listenablefuture") { module ->
                    module.replacedBy("com.google.guava:guava")
                }
            }
        }
    }

    private fun Project.disableStrictVersionConstraints() {
        // Gradle inserts strict version constraints to ensure that dependency versions are
        // identical across main and test source sets. For normal projects, this ensures
        // that test bytecode is binary- and behavior-compatible with the main source set's
        // bytecode. For AndroidX, though, we require backward compatibility and therefore
        // don't need to enforce such constraints.
        project.configurations.configureEach { configuration ->
            if (!configuration.isTest()) return@configureEach

            configuration.dependencyConstraints.configureEach { dependencyConstraint ->
                val strictVersion = dependencyConstraint.versionConstraint.strictVersion
                if (strictVersion != "") {
                    // Migrate strict-type version constraints to required-type to allow upgrades.
                    dependencyConstraint.version { versionConstraint ->
                        versionConstraint.strictly("")
                        versionConstraint.require(strictVersion)
                    }
                }
            }
        }
    }

    private fun LibraryExtension.configureAndroidLibraryWithMultiplatformPluginOptions() {
        sourceSets.findByName("main")!!.manifest.srcFile("src/androidMain/AndroidManifest.xml")
        sourceSets
            .findByName("androidTest")!!
            .manifest
            .srcFile("src/androidDeviceTest/AndroidManifest.xml")
    }

    private fun Project.configureKmp() {
        val kmpExtension =
            checkNotNull(project.extensions.findByType<KotlinMultiplatformExtension>()) {
                """
            Project ${project.path} applies kotlin multiplatform plugin but we cannot find the
            KotlinMultiplatformExtension.
            """
                    .trimIndent()
            }

        kmpExtension.compilerOptions {
            // Configure all KMP targets to allow expect/actual classes that are not stable.
            // (see https://youtrack.jetbrains.com/issue/KT-61573)
            freeCompilerArgs.add("-Xexpect-actual-classes")
            freeCompilerArgs.addAll(androidXExtension.getKotlinVersionDependentArgProvider())

            apiVersion.set(androidXConfiguration.kotlinApiVersion)
            languageVersion.set(androidXConfiguration.kotlinApiVersion)
        }
    }

    private fun ApplicationExtension.configureAndroidApplicationOptions(
        project: Project,
        androidXExtension: AndroidXExtension,
    ) {
        defaultConfig.apply {
            versionCode = 1
            versionName = "1.0"
        }

        project.configureTestConfigGeneration(
            androidXExtension.isIsolatedProjectsEnabled(),
            androidXExtension,
        )
        project.addAppApkToTestConfigGeneration(androidXExtension)
        project.addAppApkToFtlRunner()
        project.addAppApkToDdpRunner()
    }

    private fun Project.configureDependencyVerification(androidXExtension: AndroidXExtension) =
        afterEvaluate {
            if (
                androidXExtension.shouldPublish.get() &&
                    androidXExtension.type.get() != SoftwareType.SAMPLES
            ) {
                val versionService = LibraryVersionsService.registerOrGet(project)
                project.createVerifyDependencyVersionsTask(versionService)
                project.configureDependencyExemptionsReport(versionService)
            }
        }

    // If this project wants other project in the same group to have the same version,
    // this function configures those constraints.
    private fun Project.configureConstraintsWithinGroup(androidXExtension: AndroidXExtension) {
        if (
            !project.shouldAddGroupConstraints().get() || buildFeatures.isIsolatedProjectsEnabled()
        ) {
            return
        }
        project.afterEvaluate {
            // make sure that the project has a group
            val projectGroup = androidXExtension.mavenGroup ?: return@afterEvaluate
            // make sure that this group is configured to use a single version
            projectGroup.atomicGroupVersion ?: return@afterEvaluate

            // Under certain circumstances, a project is allowed to override its
            // version see ( isGroupVersionOverrideAllowed ), in which case it's
            // not participating in the versioning policy yet,
            // and we don't assign it any version constraints
            if (androidXExtension.mavenVersion.isPresent) {
                return@afterEvaluate
            }

            // We don't want to emit the same constraint into our .module file more than once,
            // and we don't want to try to apply a constraint to a configuration that doesn't accept
            // them,
            // so we create a configuration to hold the constraints and make each other constraint
            // extend it
            val constraintConfiguration = project.configurations.create("groupConstraints")
            project.configurations.configureEach { configuration ->
                if (configuration != constraintConfiguration)
                    configuration.extendsFrom(constraintConfiguration)
            }

            val otherProjectsInSameGroup = androidXExtension.getOtherProjectsInSameGroup()
            val constraints = project.dependencies.constraints
            val allProjectsExist = buildContainsAllStandardProjects()
            for (otherProject in otherProjectsInSameGroup) {
                val otherGradlePath = otherProject.gradlePath
                // We only enable constraints for builds that we intend to be able to publish from.
                //   If a project isn't included in a build we intend to be able to publish from,
                //   the project isn't going to be published.
                // Sometimes this can happen when a project subset is enabled:
                //   The KMP project subset enabled by androidx_multiplatform_mac.sh contains
                //   :benchmark:benchmark-common but not :benchmark:benchmark-benchmark
                //   This is ok because we don't intend to publish that artifact from that build
                val otherProjectShouldExist =
                    allProjectsExist || findProject(otherGradlePath) != null
                if (!otherProjectShouldExist) {
                    continue
                }
                // We only emit constraints referring to projects that will release
                val otherFilepath =
                    getSupportRootFolder().resolve(File(otherProject.filePath, "build.gradle"))
                val parsed =
                    if (otherFilepath.exists()) {
                        parseBuildFile(otherFilepath)
                    } else {
                        parseBuildFile(
                            getSupportRootFolder()
                                .resolve(File(otherProject.filePath, "build.gradle.kts"))
                        )
                    }
                if (!parsed.shouldRelease()) {
                    continue
                }
                if (
                    parsed.softwareType == SoftwareType.SAMPLES ||
                        parsed.softwareType == SoftwareType.STUBS
                ) {
                    // SAMPLES/STUBS project knows how to publish, but we don't intend to actually
                    // publish it
                    continue
                }
                // Under certain circumstances, a project is allowed to override its
                // version see ( isGroupVersionOverrideAllowed ), in which case it's
                // not participating in the versioning policy yet and we don't emit
                // version constraints referencing it
                if (parsed.specifiesVersion) {
                    continue
                }
                constraints.add(
                    constraintConfiguration.name,
                    dependencyFactory.createProjectDependency(otherGradlePath),
                ) {
                    it.because("${project.name} is in atomic group ${projectGroup.group}")
                }
            }

            // disallow duplicate constraints
            project.configurations.configureEach { config ->
                // Allow duplicate constraints in test configurations. This is partially a
                // workaround for duplication due to downgrading strict-type dependencies to
                // required-type, but also we don't care if tests have duplicate constraints.
                if (config.isTest()) return@configureEach

                // find all constraints contributed by this Configuration and its ancestors
                val configurationConstraints: MutableSet<String> = mutableSetOf()
                config.hierarchy.forEach { parentConfig ->
                    parentConfig.dependencyConstraints.configureEach { dependencyConstraint ->
                        dependencyConstraint.apply {
                            if (
                                versionConstraint.requiredVersion != "" &&
                                    versionConstraint.requiredVersion != "unspecified"
                            ) {
                                val key =
                                    "${dependencyConstraint.group}:${dependencyConstraint.name}"
                                if (configurationConstraints.contains(key)) {
                                    throw GradleException(
                                        "Constraint on $key was added multiple times in " +
                                            "$config (version = " +
                                            "${versionConstraint.requiredVersion}).\n\n" +
                                            "This is unnecessary and can also trigger " +
                                            "https://github.com/gradle/gradle/issues/24037 in " +
                                            "builds trying to use the resulting artifacts."
                                    )
                                }
                                configurationConstraints.add(key)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun Project.configureVerifyELFRegionAlignment(variant: LibraryVariant) {
        val verifyELFRegionAlignmentTaskProvider =
            project.tasks.register(
                variant.name + "VerifyELFRegionAlignment",
                VerifyELFRegionAlignmentTask::class.java,
            ) { task ->
                task.mergedNativeLibs.set(variant.artifacts.get(SingleArtifact.MERGED_NATIVE_LIBS))
                task.cacheEvenIfNoOutputs()
            }
        project.addToBuildOnServer(verifyELFRegionAlignmentTaskProvider)
    }

    /**
     * Tells whether this build contains the usual set of all projects (`./gradlew projects`)
     * Sometimes developers request to include fewer projects because this may run more quickly
     */
    private fun Project.buildContainsAllStandardProjects(): Boolean {
        if (getProjectSubset() != null) return false
        if (providers.environmentVariable(BuildEnvironment.PROJECT_PREFIX).isPresent) return false
        if (ProjectLayoutType.isPlayground(this)) return false
        return true
    }

    companion object {
        const val FINALIZE_TEST_CONFIGS_WITH_APKS_TASK = "finalizeTestConfigsWithApks"
        const val ZIP_TEST_CONFIGS_WITH_APKS_TASK = "zipTestConfigsWithApks"
        const val UPLOAD_TEST_APKS_TO_GCS_TASK = "uploadTestApksToGcs"

        const val TASK_GROUP_API = "API"

        const val EXTENSION_NAME = "androidx"

        // b/366238650
        val SUPPORTED_BUILD_ABIS = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

        /** Fail the build if a non-Studio task runs longer than expected */
        const val TASK_TIMEOUT_MINUTES = 60L
    }
}

internal fun getDefaultTargetJavaVersion(
    softwareType: SoftwareType,
    projectName: String? = null,
    targetName: String? = null,
): JavaVersion {
    return when {
        // TODO(b/353328300): Move room-compiler-processing to Java 17 once Dagger is ready.
        projectName != null && projectName.contains("room3-compiler-processing") -> VERSION_11
        projectName != null && projectName.contains("desktop") -> VERSION_11
        targetName != null && (targetName == "desktop" || targetName == "jvmStubs") -> VERSION_11
        softwareType.compilationTarget == CompilationTarget.HOST -> VERSION_17
        else -> VERSION_11
    }
}

private fun Project.validateLintVersionTestExists(androidXExtension: AndroidXExtension) {
    if (!androidXExtension.type.get().isLint()) {
        return
    }
    kotlinExtensionOrNull?.let { extension ->
        val validateLintChecks =
            tasks.register("validateLintChecks", ValidateLintChecks::class.java) { task ->
                task.cacheEvenIfNoOutputs()
                task.sourceDirectories.from(
                    extension.sourceSets.flatMap { it.kotlin.sourceDirectories }
                )
            }
        addToBuildOnServer(validateLintChecks)
    }
}

/** Returns whether the configuration is used for testing. */
private fun Configuration.isTest(): Boolean = name.lowercase().contains("test")

/** Returns whether the configuration is part of publication. */
internal fun Configuration.isPublished(): Boolean =
    !isTest() && !name.lowercase().contains("metadata") && !name.endsWith("CInterop")

internal val Project.multiplatformAndroidExtension: AndroidComponentsExtension<*, *, *>
    get() =
        extensions.findByType<KotlinMultiplatformAndroidComponentsExtension>()
            ?: throw IllegalArgumentException("Failed to find any registered Android extension")

internal val Project.androidExtension: AndroidComponentsExtension<*, *, *>
    get() =
        extensions.findByType(AndroidComponentsExtension::class.java)
            ?: throw IllegalArgumentException("Failed to find any registered Android extension")

val Project.multiplatformExtension
    get() = extensions.findByType(KotlinMultiplatformExtension::class.java)

val Project.kotlinExtensionOrNull: KotlinProjectExtension?
    get() = extensions.findByType()

val Project.androidXExtension: AndroidXExtension
    get() = extensions.getByType()

/**
 * Configures all non-Studio tasks in a project (see b/153193718 for background) to time out after
 * [TASK_TIMEOUT_MINUTES].
 */
internal fun Project.configureTaskTimeouts() {
    tasks.configureEach { t ->
        // skip adding a timeout for some tasks that both take a long time and
        // that we can count on the user to monitor
        if (t !is ManagedIdeTask) {
            t.timeout.set(Duration.ofMinutes(TASK_TIMEOUT_MINUTES))
        }
    }
}

private class JavaCompileArgumentProvider(
    private val isTestApp: Boolean,
    private val failOnDeprecationWarnings: Provider<Boolean>,
    private val usingMaxDepVersions: Provider<Boolean>,
) : CommandLineArgumentProvider {
    override fun asArguments(): List<String> {
        // JDK 21 considers Java 8 an obsolete source and target value. Disable this warning.
        val args = mutableListOf("-Xlint:-options")
        // If we're running a hypothetical test build confirming that tip-of-tree versions
        // are compatible, then we're not concerned about warnings
        if (!usingMaxDepVersions.get() && !isTestApp) {
            args.add("-Xlint:unchecked")
            if (failOnDeprecationWarnings.get()) {
                args.add("-Xlint:deprecation")
            }
        }
        return args
    }
}

/** Gives host tests the host allowlist agent that gradlew loads into the Gradle daemon. */
private class HostAllowlistArgumentProvider : CommandLineArgumentProvider {
    override fun asArguments(): List<String> =
        ManagementFactory.getRuntimeMXBean().inputArguments.filter {
            it.startsWith("-javaagent:") && File(it).name.startsWith("host-allowlist-")
        }
}

private fun Project.configureJavaCompilationWarnings(
    androidXExtension: AndroidXExtension,
    isTestApp: Boolean = false,
) {
    project.tasks.withType(JavaCompile::class.java).configureEach { task ->
        task.options.compilerArgumentProviders.add(
            JavaCompileArgumentProvider(
                isTestApp = isTestApp,
                failOnDeprecationWarnings = androidXExtension.failOnDeprecationWarnings,
                usingMaxDepVersions = usingMaxDepVersions(),
            )
        )
    }
}

fun Project.hasBenchmarkPlugin(): Boolean {
    return this.plugins.hasPlugin(BenchmarkPlugin::class.java)
}

fun Project.isMacrobenchmark(): Boolean {
    return this.path.endsWith("macrobenchmark")
}

/**
 * Returns a string that is a valid filename and loosely based on the project name The value
 * returned for each project will be distinct
 */
fun String.asFilenamePrefix(): String {
    return this.substring(1).replace(':', '-')
}

/**
 * Sets the specified [task] as a dependency of the top-level `check` task, ensuring that it runs as
 * part of `./gradlew check`.
 */
fun <T : Task> Project.addToCheckTask(task: TaskProvider<T>) {
    project.tasks.named("check").configure { it.dependsOn(task) }
}

/** Sets the specified [dependencyProvider] as a dependency of the top-level `check` task. */
fun Project.addToCheckTask(dependencyProvider: Provider<*>) {
    project.tasks.named("check").configure { it.dependsOn(dependencyProvider) }
}

fun Project.validateMultiplatformPluginHasNotBeenApplied() {
    if (plugins.hasPlugin(KotlinMultiplatformPluginWrapper::class.java)) {
        throw GradleException(
            "The Kotlin multiplatform plugin should only be applied by the AndroidX plugin."
        )
    }
}

/** Verifies that ProjectParser computes the correct values for this project */
fun Project.validateProjectParser(androidXExtension: AndroidXExtension) {
    // If configuration fails, we don't want to validate the ProjectParser
    // (otherwise it could report a confusing, unnecessary error)
    project.gradle.taskGraph.whenReady {
        val parsed = project.parse()
        val errorPrefix = "ProjectParser error parsing ${project.path}."
        check(parsed.singleQuoteViolations.isEmpty()) {
            "$errorPrefix Single quote (') found in ${project.buildFile}. " +
                "AndroidX requires double quotes (\") instead:\n" +
                parsed.singleQuoteViolations.joinToString("\n") { "  $it" }
        }
        check(androidXExtension.type.get() == parsed.softwareType) {
            "$errorPrefix Incorrectly computed libraryType = ${parsed.softwareType} " +
                "instead of ${androidXExtension.type.get()}"
        }
        check(androidXExtension.shouldPublish.get() == parsed.shouldPublish()) {
            "$errorPrefix Incorrectly computed shouldPublish() = ${parsed.shouldPublish()} " +
                "instead of ${androidXExtension.shouldPublish.get()}"
        }
        check(androidXExtension.shouldRelease.get() == parsed.shouldRelease()) {
            "$errorPrefix Incorrectly computed shouldRelease() = ${parsed.shouldRelease()} " +
                "instead of ${androidXExtension.shouldRelease.get()}"
        }
        val parsedMavenVersion =
            parsed.mavenVersionGroup?.let { androidXExtension.LibraryVersions[it] }
        check(androidXExtension.mavenVersion.orNull == parsedMavenVersion) {
            "$errorPrefix Incorrectly computed mavenVersion = $parsedMavenVersion " +
                "(from ${parsed.mavenVersionGroup}) instead of ${androidXExtension.mavenVersion.orNull}"
        }
    }
}

/** Validates the Maven version against Jetpack guidelines. */
fun AndroidXExtension.validateMavenVersion() {
    val mavenGroup = mavenGroup
    val mavenVersion = mavenVersion.orNull
    val forcedVersion = mavenGroup?.atomicGroupVersion
    if (forcedVersion != null && forcedVersion == mavenVersion) {
        throw GradleException(
            """
            Unnecessary override of same-group library version

            Project version is already set to $forcedVersion by same-version group
            ${mavenGroup.group}.

            To fix this error, remove "mavenVersion = ..." from your build.gradle
            configuration.
            """
                .trimIndent()
        )
    }
}

/** Workarounds for configuration resolution */
fun Project.workaroundAndroidXDependencyResolutions() {
    project.configurations.configureEach { configuration ->
        // https://github.com/gradle/gradle/issues/27407
        configuration.resolutionStrategy.preferProjectModules()

        // https://github.com/gradle/gradle/issues/7594
        configuration.resolutionStrategy.eachDependency { dependency ->
            if (dependency.requested.group.startsWith("androidx.")) {
                // Drop aar classifier that comes from <type>aar</type> in POM files
                // as it causes a bug in Gradle. Gradle does not actually need the
                // classifiers for Android libraries for them to work correctly.
                dependency.artifactSelection { it.withoutArtifactSelectors() }
            }
        }
    }
}

private fun Project.configureUnzipChromeBuildService() {
    if (ProjectLayoutType.isPlayground(this)) {
        return
    }
    gradle.sharedServices.registerIfAbsent("unzipChrome", UnzipChromeBuildService::class.java) {
        it.parameters.browserDir.set(File(getPrebuiltsRoot(), "androidx/chrome-for-testing/"))
        it.parameters.unzipToDir.set(getOutDirectory().resolve("chrome-bin"))
    }
}

private fun Project.enforceBanOnVersionRanges() {
    configurations.configureEach { configuration ->
        configuration.resolutionStrategy.eachDependency { dep ->
            val target = dep.target
            val version = target.version
            // Enforce the ban on declaring dependencies with version ranges.
            // Note: In playground, this ban is exempted to allow unresolvable prebuilts
            // to automatically get bumped to snapshot versions via version range
            // substitution.
            if (
                version != null &&
                    Version.isDependencyRange(version) &&
                    project.rootProject.rootDir == project.getSupportRootFolder()
            ) {
                throw IllegalArgumentException(
                    "Dependency ${dep.target} declares its version as " +
                        "version range ${dep.target.version} however the use of " +
                        "version ranges is not allowed, please update the " +
                        "dependency to list a fixed version."
                )
            }
        }
    }
}

internal fun Project.hasAndroidMultiplatformPlugin(): Boolean =
    extensions.findByType(AndroidXMultiplatformExtension::class.java)?.hasAndroidMultiplatform()
        ?: false

internal fun KotlinMultiplatformExtension.hasJvmTarget(): Boolean =
    targets.withType(KotlinJvmTarget::class.java).isEmpty().not()

internal fun KotlinMultiplatformExtension.hasAndroidTarget(): Boolean =
    targets.withType(KotlinMultiplatformAndroidLibraryTarget::class.java).isEmpty().not()

internal fun String.camelCase() = replaceFirstChar {
    if (it.isLowerCase()) it.titlecase() else it.toString()
}

private fun AndroidXExtension.getKotlinVersionDependentArgProvider(): Provider<List<String>> {
    return kotlinApiVersion.map { version ->
        buildList {
            if (version < KotlinVersion.KOTLIN_2_4) {
                // Apply constructor property annotations to param + property.
                // https://youtrack.jetbrains.com/issue/KT-73255
                add("-Xannotation-default-target=param-property")
            }
            if (version < KotlinVersion.KOTLIN_2_5) {
                // Check ignored return values on marked APIs (no ABI/metadata change).
                // https://youtrack.jetbrains.com/issue/KT-12719
                add("-Xreturn-value-checker=check")
            }
        }
    }
}
