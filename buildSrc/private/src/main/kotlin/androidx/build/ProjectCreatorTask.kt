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

// This suppression is for usage of UserInputHandler and UserQuestions (from Gradle).
// For more information, see https://github.com/gradle/gradle/issues/28216
@file:Suppress("InternalGradleApiUsage")

package androidx.build

import com.google.common.annotations.VisibleForTesting
import java.io.File
import java.time.LocalDate
import org.gradle.api.DefaultTask
import org.gradle.api.internal.tasks.userinput.UserInputHandler
import org.gradle.api.internal.tasks.userinput.UserQuestions
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.options.Option
import org.gradle.work.DisableCachingByDefault
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.toml.TomlMapper

@DisableCachingByDefault(because = "Interactive task, must run every time")
abstract class ProjectCreatorTask : DefaultTask() {
    private val supportDir = project.getSupportRootFolder()

    @get:Input
    @get:Optional
    @get:Option(
        option = "type",
        description =
            "Type of the project to create (can be ANDROID_LIBRARY, KMP, JAVA, or TEST_APP)",
    )
    abstract val cliProjectType: Property<String>

    @get:Input
    @get:Optional
    @get:Option(
        option = "group-id",
        description =
            "Group id (must start with 'androidx', e.g. androidx.core or androidx.compose)",
    )
    abstract val cliGroupId: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "artifact-id", description = "Artifact id (e.g. core-telecom).")
    abstract val cliArtifactId: Property<String>

    @get:Input
    @get:Optional
    @get:Option(
        option = "description",
        description = "Project description (to be added in build.gradle)",
    )
    abstract val cliProjectDescription: Property<String>

    @get:Input
    @get:Optional
    @get:Option(
        option = "project-dir",
        description =
            "Directory for testapp creation. If not specified, it will be created in an integration-tests directory within the new project",
    )
    abstract val cliProjectDir: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "owners", description = "Comma-separated owner emails for OWNERS")
    abstract val cliOwners: Property<String>

    @get:Input
    @get:Optional
    @get:Option(option = "bug-component-id", description = "Child Buganizer ID under 82590")
    abstract val cliBugComponentId: Property<String>

    @TaskAction
    fun exec() {
        val spec: ProjectSpec = promptForProjectSpec()
        val catalogEditor = VersionCatalogEditor(File(supportDir, "libraryversions.toml"), spec)
        val settingsEditor = GradleSettingsEditor(File(supportDir, "settings.gradle"))
        val docsTotBuildGradleEditor =
            DocsTotBuildGradleEditor(File(supportDir, "docs-tip-of-tree/build.gradle"))
        val projectGenerator = ProjectGenerator()

        catalogEditor.updateLibraryVersionsToml()
        settingsEditor.updateSettingsGradle(spec)
        docsTotBuildGradleEditor.updateDocsTotBuildGradle(spec)
        projectGenerator.createDirectories(spec, catalogEditor.isGroupIdAtomic())

        printTodoList(spec)
    }

    @VisibleForTesting
    internal fun promptForProjectSpec(): ProjectSpec {

        // Check if the script non-interactive mode was used and fully specified
        if (
            listOf(
                    cliProjectType,
                    cliGroupId,
                    cliArtifactId,
                    cliProjectDescription,
                    cliProjectDir,
                    cliOwners,
                    cliBugComponentId,
                )
                .any { it.isPresent }
        ) {
            val projectType = cliProjectType.orNull?.let(::getAndValidateProjectType)
            val isTestApp = projectType == ProjectType.TEST_APP
            val groupId = cliGroupId.orNull
            val artifactId = cliArtifactId.orNull
            val needsOwners =
                !isTestApp &&
                    (groupId == null || !groupDir(supportDir, groupId).resolve("OWNERS").exists())
            val owners = if (isTestApp) emptyList() else parseOwners(cliOwners.orNull.orEmpty())
            val bugComponentId = if (isTestApp) "" else cliBugComponentId.orNull.orEmpty().trim()
            val missing = buildList {
                if (projectType == null) add("--type")
                if (groupId == null) add("--group-id")
                if (artifactId == null) add("--artifact-id")
                if (!isTestApp && !cliProjectDescription.isPresent) add("--description")
                if (needsOwners && owners.isEmpty()) add("--owners")
                if (needsOwners && bugComponentId.isEmpty()) add("--bug-component-id")
            }
            if (
                projectType == null || groupId == null || artifactId == null || missing.isNotEmpty()
            ) {
                error(
                    "When using non-interactive mode, the following options must be specified: " +
                        "${missing.joinToString(", ")}. For example: --type=ANDROID_LIBRARY " +
                        "--group-id=\"androidx.newlib\" --artifact-id=\"newlib-artifact\" " +
                        "--description=\"description to put in build.gradle\" " +
                        "--owners=\"alice@google.com,bob@google.com\" --bug-component-id=\"461355\""
                )
            }
            if (!isGroupIdValid(groupId)) error("Invalid --group-id: $groupId")
            if (!isArtifactIdValid(groupId, artifactId, projectType)) {
                error("Artifact ID must start with the last segment of the Group ID")
            }
            if (!isTestApp && cliProjectDir.isPresent) {
                error("--project-dir is only supported for TEST_APP")
            }
            if (bugComponentId.isNotEmpty() && !isBugComponentIdValid(bugComponentId)) {
                error("Invalid --bug-component-id: $bugComponentId")
            }
            val projectDir =
                if (isTestApp) {
                    cliProjectDir.orNull
                        ?: "${groupId.removePrefix("androidx.").replace(".", "/")}/integration-tests/$artifactId"
                } else null
            return ProjectSpec(
                groupId,
                artifactId,
                projectType,
                cliProjectDescription.orNull ?: "",
                projectDir,
                supportDir,
                owners,
                bugComponentId,
            )
        }

        // This println here is intentional, it allows any error messages from groupIdIsValid() and
        // artifactIdIsValid() to be shown right after the respective prompt. For some reason,
        // without this empty println, those printlns in the validation functions don't get flushed
        // until after the user tries the prompt for the second time.
        println()
        val userInput = services.get(UserInputHandler::class.java)

        val projectTypeName =
            userInput
                .askUser { interaction: UserQuestions ->
                    interaction.selectOption(
                        "Please choose the type of project you would like to create",
                        ProjectType.entries.map { it.description },
                        ProjectType.ANDROID_LIBRARY.description,
                    )
                }
                .get()

        val projectType = getAndValidateProjectType(projectTypeName)

        var groupId: String
        do {
            groupId =
                userInput
                    .askUser { interaction: UserQuestions ->
                        interaction.askQuestion(
                            "Enter group id (must start with 'androidx', e.g. androidx.core or androidx.compose).\n" +
                                "If this group already exists, the new project will be created within it, but if it doesn't exist, a new androidx group will be created.\n" +
                                "Group id: ",
                            "none",
                        )
                    }
                    .get()
        } while (!isGroupIdValid(groupId))

        var artifactId: String
        do {
            artifactId =
                userInput
                    .askUser { interaction: UserQuestions ->
                        interaction.askQuestion(
                            "Enter artifact id (e.g. ${if (projectType != ProjectType.TEST_APP) "core-telecom" else "testapp"})\n" +
                                "This should be a new artifact/library that doesn't already exist in the group you specified above.\n" +
                                "Artifact id:",
                            if (projectType != ProjectType.TEST_APP) "none" else "testapp",
                        )
                    }
                    .get()
        } while (!isArtifactIdValid(groupId, artifactId, projectType))

        val projectDescription =
            if (projectType != ProjectType.TEST_APP) {
                userInput
                    .askUser { interaction: UserQuestions ->
                        interaction.askQuestion(
                            "Enter project description (to be added in build.gradle):",
                            "none",
                        )
                    }
                    .get()
            } else {
                ""
            }

        var owners = emptyList<String>()
        var bugComponentId = ""
        if (
            projectType != ProjectType.TEST_APP &&
                !groupDir(supportDir, groupId).resolve("OWNERS").exists()
        ) {
            fun ask(q: String) =
                userInput.askUser { u: UserQuestions -> u.askQuestion(q, "none") }.get()
            do {
                owners = parseOwners(ask("Enter owner email(s) for OWNERS (comma-separated):"))
            } while (owners.isEmpty() || owners == listOf("none"))
            do {
                bugComponentId =
                    ask("Enter Buganizer component ID under 82590 (e.g. 461355):").trim()
            } while (!isBugComponentIdValid(bugComponentId))
        }

        val projectDir: String? =
            if (projectType == ProjectType.TEST_APP) {
                userInput
                    .askUser { interaction: UserQuestions ->
                        interaction.askQuestion(
                            "Enter directory that you want your testapp to be created in",
                            """${groupId.removePrefix("androidx.").replace(".", "/")}/integration-tests/${artifactId}""",
                        )
                    }
                    .get()
            } else {
                null
            } // if the project type is not a test app, the directory will be calculated using a
        // combination of group id and artifact id

        return ProjectSpec(
            groupId,
            artifactId,
            projectType,
            projectDescription,
            projectDir,
            supportDir,
            owners,
            bugComponentId,
        )
    }

    private fun getAndValidateProjectType(projectTypeName: String): ProjectType {
        val projectType =
            ProjectType.entries.find {
                it.description.equals(projectTypeName, ignoreCase = true) ||
                    it.name.equals(projectTypeName, ignoreCase = true)
            }

        if (projectType == null) {
            error(
                "Unknown project type: '$projectTypeName'. Valid types are: ${ProjectType.entries.joinToString { "'${it.description}'" }}"
            )
        }
        return projectType
    }

    private fun printTodoList(projectSpec: ProjectSpec) {
        val buildGradlePath = projectSpec.fullArtifactPath.resolve("build.gradle")
        if (projectSpec.projectType != ProjectType.TEST_APP) {
            val ownersFilePath =
                projectSpec.groupPath.resolve("OWNERS").takeIf(File::exists)
                    ?: projectSpec.fullArtifactPath.resolve("OWNERS")
            val packageDocsPath =
                getPackageDocumentationFileDir(projectSpec)
                    .resolve(
                        getPackageDocumentationFilename(
                            projectSpec.groupIdWithPrefix,
                            projectSpec.artifactId,
                        )
                    )

            println(
                """
            ---
            Created the project. The following TODOs need to be completed by you:

            1. Check that the OWNERS file is in the correct place. It is currently at:
               ${ownersFilePath.path}
            2. Check that the correct library version is assigned in the build.gradle:
               ${buildGradlePath.path}
            3. Fill out the project/module name in the build.gradle:
               ${buildGradlePath.path}
            4. Update the project/module package documentation:
               ${packageDocsPath.path}
            5. Check the libraryversions.toml file:
               ${supportDir.resolve("libraryversions.toml").path}
            """
                    .trimIndent()
            )
        } else {
            println(
                """
                ---
                Created the project. The following TODOs need to be completed by you:

                1. Check the namespace and compileSdk in the build.gradle of the new testapp
                2. Check the AndroidManifest.xml
                """
                    .trimIndent()
            )
        }
    }
}

@VisibleForTesting
internal class GradleSettingsEditor(val settingsGradleFile: File) {
    fun updateSettingsGradle(spec: ProjectSpec) {
        val settingsLines = settingsGradleFile.readLines().toMutableList()
        val newLine = getNewSettingsGradleLine(spec)

        val insertLine = settingsLines.indexOfFirst {
            it.startsWith("includeProject") && it > newLine
        }
        if (insertLine != -1) {
            settingsLines.add(insertLine, newLine)
        } else {
            settingsLines.add(newLine)
        }

        settingsGradleFile.writeText(settingsLines.joinToString("\n") + "\n")
    }

    private fun getNewSettingsGradleLine(spec: ProjectSpec): String {
        val buildType = getBuildType(spec)
        val gradlePath = getGradleProjectCoordinates(spec)
        return "includeProject(\"$gradlePath\", [BuildType.$buildType])"
    }

    private fun getBuildType(spec: ProjectSpec): String {
        return if (isComposeProject(spec.groupId, spec.artifactId)) {
            "COMPOSE"
        } else if (spec.projectType == ProjectType.KMP) {
            "KMP"
        } else {
            "MAIN"
        }
    }
}

@VisibleForTesting
internal class VersionCatalogEditor(val tomlFile: File, val spec: ProjectSpec) {

    /**
     * Checks if a group ID is atomic using the libraryversions.toml file.
     *
     * If one already exists, then this function evaluates the group id and returns the appropriate
     * atomicity. Otherwise, it returns False.
     *
     * Example of an atomic library group: ACTIVITY = { group = "androidx.work", atomicGroupVersion
     * = "WORK" } Example of a non-atomic library group: WEAR = { group = "androidx.wear" }
     */
    fun isGroupIdAtomic(): Boolean {
        val rootNode: JsonNode = TomlMapper().readTree(tomlFile)
        val groupsTable = rootNode.get("groups") ?: return false
        val groupEntry = groupsTable.get(getGroupIdVersionMacro(spec.groupId))
        return groupEntry?.has("atomicGroupVersion") == true
    }

    fun updateLibraryVersionsToml() {
        if (spec.projectType == ProjectType.TEST_APP) {
            return
        }
        val tomlLines = tomlFile.readLines().toMutableList()
        val rootNode: JsonNode = TomlMapper().readTree(tomlFile)

        registerVersion(tomlLines, rootNode, spec.groupId)
        registerGroup(tomlLines, rootNode, spec.groupIdWithPrefix)

        tomlFile.writeText(tomlLines.joinToString("\n", postfix = "\n"))
    }

    private fun registerVersion(
        tomlLines: MutableList<String>,
        rootNode: JsonNode,
        groupId: String,
    ) {
        // Update [versions] section

        val groupIdVersionMacro = getGroupIdVersionMacro(groupId)

        val versionsTable = rootNode.get("versions")
        val versionExists = versionsTable?.has(groupIdVersionMacro) == true

        if (!versionExists) {
            val versionsBlockStart = tomlLines.indexOf("[versions]")
            val groupsBlockStart = tomlLines.indexOf("[groups]")

            val newVersionLine = "$groupIdVersionMacro = \"1.0.0-alpha01\""
            var versionInsertIndex = groupsBlockStart // Default insert point

            // Find the correct alphabetical insertion index within the [versions] block
            for (i in versionsBlockStart + 1 until groupsBlockStart) {
                val line = tomlLines[i].trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("[")) continue
                if (line > newVersionLine) {
                    versionInsertIndex = i
                    break
                }
            }
            tomlLines.add(versionInsertIndex, newVersionLine)
            println("Added version entry for '$groupIdVersionMacro' in libraryversions.toml.")
        } else {
            println(
                "Version entry for '$groupIdVersionMacro' already exists in libraryversions.toml. Skipping."
            )
        }
    }

    private fun registerGroup(tomlLines: MutableList<String>, rootNode: JsonNode, groupId: String) {
        // update [groups] section

        val groupIdVersionMacro = getGroupIdVersionMacro(groupId)

        // Re-find groupsBlockStart as tomlLines might have been modified
        val newGroupsBlockStart = tomlLines.indexOf("[groups]")

        val groupsTable = rootNode.get("groups")
        // Check if any key within [groups] has a sub-table with 'group = "$groupId"'
        val groupExists =
            groupsTable?.values()?.any { groupSpec ->
                groupSpec.get("group")?.asString() == groupId
            } == true

        if (!groupExists) {
            val newGroupLine =
                """$groupIdVersionMacro = { group = "$groupId", atomicGroupVersion = "versions.$groupIdVersionMacro" }"""
            var groupInsertIndex = tomlLines.size // Default insert at the end

            // Find the correct alphabetical insertion index within the [groups] block
            for (i in newGroupsBlockStart + 1 until tomlLines.size) {
                val line = tomlLines[i].trim()
                if (line.isEmpty() || line.startsWith("#") || line.startsWith("[")) continue
                if (line > newGroupLine) {
                    groupInsertIndex = i
                    break
                }
            }
            tomlLines.add(groupInsertIndex, newGroupLine)
            println("Added group entry for '$groupId' in libraryversions.toml.")
        } else {
            println("Group entry for '$groupId' already exists in libraryversions.toml. Skipping.")
        }
    }
}

internal class DocsTotBuildGradleEditor(val docsTotBuildGradleFile: File) {
    fun updateDocsTotBuildGradle(spec: ProjectSpec) {
        if (spec.projectType == ProjectType.TEST_APP) {
            return
        }
        if (
            ("test" in spec.groupId ||
                "test" in spec.artifactId ||
                "benchmark" in spec.groupId ||
                "benchmark" in spec.artifactId)
        ) {
            println(
                "Skipping docs-tip-of-tree update for test/benchmark library " +
                    "$spec.groupId:$spec.artifactId. Please add manually if needed."
            )
            return
        }

        val newLine = spec.getNewDocsTotBuildGradleLine() ?: return
        val docLines = docsTotBuildGradleFile.readLines().toMutableList()

        val dependenciesBlockStart = docLines.indexOfFirst {
            it.trim().startsWith("dependencies {")
        }
        if (dependenciesBlockStart == -1) {
            error("Error: Could not find 'dependencies {' block in " + docsTotBuildGradleFile.path)
        }

        val newProjectPart = newLine.split("project")[1]
        val insertLine = docLines.indexOfFirst {
            it.contains("project") && it.substringAfter("project") >= newProjectPart
        }

        if (insertLine != -1) {
            docLines.add(insertLine, newLine)
        } else {
            docLines.add(dependenciesBlockStart + 1, newLine)
        }

        docsTotBuildGradleFile.writeText(docLines.joinToString("\n", postfix = "\n"))
    }

    private fun ProjectSpec.getNewDocsTotBuildGradleLine(): String? {
        if ("sample" in artifactId) {
            println(
                "Auto-detected sample project. Please add the sample dependency to the " +
                    "androidx block of the library's build.gradle file."
            )
            return null
        }
        val gradlePath = getGradleProjectCoordinates(this)
        val config =
            when {
                "stub" in artifactId -> "stubs"
                projectType == ProjectType.KMP -> "kmpDocs"
                else -> "docs"
            }
        return """    $config(project("$gradlePath"))"""
    }
}

@VisibleForTesting
internal class ProjectGenerator {
    fun createDirectories(spec: ProjectSpec, isGroupIdAtomic: Boolean) {
        val groupExisted = spec.groupPath.exists()
        spec.fullArtifactPath.mkdirs()

        // create src dir
        createSrcDir(spec)

        if (spec.projectType != ProjectType.TEST_APP) {
            // create OWNERS files when owners or bug component ID are provided
            val ownersLines = buildList {
                if (spec.bugComponentId.isNotEmpty()) add("# Bug component: ${spec.bugComponentId}")
                addAll(spec.owners)
            }
            if (ownersLines.isNotEmpty()) {
                val ownersText = ownersLines.joinToString("\n", postfix = "\n")
                File(spec.fullArtifactPath, "OWNERS").writeText(ownersText)
                if (!groupExisted) {
                    File(spec.groupPath, "OWNERS").writeText(ownersText)
                }
            }

            // Write current.txt, res-current.txt, and restricted_current.txt
            for (signatureFileName: String in
                listOf("current", "res-current", "restricted_current")) {
                val txtFile = File(spec.fullArtifactPath, "api/$signatureFileName.txt")
                txtFile.parentFile.mkdirs()
                txtFile.writeText(
                    if (signatureFileName != "res-current") "// Signature format: 4.0\n" else ""
                )
            }
        }

        // create build.gradle file
        val buildGradleFile = File(spec.fullArtifactPath, "build.gradle")
        buildGradleFile.writeText(spec.getBuildGradleText(isGroupIdAtomic))
    }

    private fun createSrcDir(spec: ProjectSpec) {
        val basePath = if (spec.projectType == ProjectType.KMP) "src/commonMain" else "src/main"
        val fullPath =
            "$basePath/${spec.projectType.getLanguage()}/androidx/${
                spec.groupId.replace(
                    ".",
                    "/",
                )
            }"

        if (spec.projectType != ProjectType.TEST_APP) {
            val docFile =
                File(
                    spec.fullArtifactPath,
                    "$fullPath/${getPackageDocumentationFilename(spec.groupId, spec.artifactId)}",
                )
            docFile.parentFile.mkdirs()
            docFile.writeText(spec.toPackageDocsText())
        }

        if (spec.projectType == ProjectType.JAVA) {
            val packageInfoFile = File(spec.fullArtifactPath, "$fullPath/package-info.java")

            packageInfoFile.writeText(spec.getPackageInfoFileText())
        }

        if (spec.projectType == ProjectType.KMP) {
            val testFile =
                File(
                    spec.fullArtifactPath,
                    "${fullPath.replace("commonMain", "commonTest")}/Test.kt",
                )
            testFile.parentFile.mkdirs()
            testFile.writeText(spec.createTestFileText())
        }

        if (spec.projectType == ProjectType.TEST_APP) {
            val mainActivityFile = File(spec.fullArtifactPath, """${fullPath}/MainActivity.kt""")
            mainActivityFile.parentFile.mkdirs()
            mainActivityFile.writeText(spec.getTestAppMainActivityFile())

            val androidManifestFile =
                File(spec.fullArtifactPath, """${basePath}/AndroidManifest.xml""")
            androidManifestFile.parentFile.mkdirs()
            androidManifestFile.writeText(getAndroidManifestXmlFile())
        }
    }

    private fun getAndroidManifestXmlFile(): String {
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <!--
            ${getAOSPHeader()}
            -->
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">

                <application android:name=".TestAppApplication" >
                    <activity android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>

            </manifest>
        """
            .trimIndent()
    }

    private fun ProjectSpec.getTestAppMainActivityFile(): String {
        return """
            ${getAOSPHeader()}

            package ${groupIdWithPrefix}.${artifactId}

            import android.app.Activity
            import android.os.Bundle

            class MainActivity : Activity() {

                override fun onCreate(savedInstanceState: Bundle?) {
                    super.onCreate(savedInstanceState)
                }
            }
        """
            .trimIndent()
    }

    private fun ProjectSpec.getPackageInfoFileText(): String {
        return """
            ${getAOSPHeader()}

            package androidx.${groupId}.${artifactId.removePrefix(groupId.split(".").last()).removePrefix("-").replace("-", ".")}
        """
            .trimIndent()
    }

    private fun getAOSPHeader(): String {
        return """
            /*
             * Copyright ${getYear()} The Android Open Source Project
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
        """
    }

    private fun ProjectSpec.createTestFileText(): String {
        return """
            ${getAOSPHeader()}
            package androidx.${groupId}

            class Test {
            }
        """
            .trimIndent()
    }

    private fun ProjectSpec.toPackageDocsText(): String {
        return """
            # Module root

            $groupId $artifactId

            # Package ${generatePackageName(groupId, artifactId)}

            Insert package level documentation here
        """
            .trimIndent()
    }

    private fun ProjectSpec.getBuildGradleText(isGroupIdAtomic: Boolean): String {
        return """
            ${getAOSPHeader()}

            /**
             * This file was created using the `createProject` gradle task (./gradlew createProject)
             *
             * Please use the task when creating a new project, rather than copying an existing project and
             * modifying its settings.
             */
            ${if (projectType != ProjectType.TEST_APP) "import androidx.build.SoftwareType" else ""}
            ${if (projectType == ProjectType.KMP) "import androidx.build.PlatformIdentifier" else ""}

            plugins {
                id("AndroidXPlugin")
                ${getGradlePlugin()}
            }

            dependencies {
                // Add dependencies here
            }

            ${
            when (projectType) {
                ProjectType.KMP -> """
            androidXMultiplatform {
                ${getMultiplatformBuildGradleText()}
            }
                    """
                ProjectType.ANDROID_LIBRARY, ProjectType.TEST_APP -> """
            android {
                namespace = "${generatePackageName(groupId, artifactId)}"
            }
                    """
                ProjectType.JAVA -> """
            java {
                sourceCompatibility = JavaVersion.VERSION_1_8
                targetCompatibility = JavaVersion.VERSION_1_8
            }
                    """
            }
            }
            ${
            if (projectType != ProjectType.TEST_APP) {
            """
            androidx {
                name = "${groupId}:${artifactId}"
                type = SoftwareType.${getLibraryType(artifactId)}
                ${if (isGroupIdAtomic) "" else "mavenVersion = LibraryVersions.${getGroupIdVersionMacro(groupId)}"}
                inceptionYear = "${getYear()}"
                description = "$description"
            }
            """
            } else {""}
            }
        """
            .trimIndent()
    }

    private fun ProjectSpec.getMultiplatformBuildGradleText(): String {
        return """
            ${
            if (isComposeProject(groupId, artifactId)) {
                """
                androidLibrary {
                    namespace = "androidx.compose.${artifactId.removePrefix("compose-").replace("-", ".")}"
                    compileSdk { version = release(35) }
                }
                jvmStubs()
                linuxX64Stubs()

                defaultPlatform(PlatformIdentifier.ANDROID)
                """
            } else {
                """
                ios()
                js()
                jvm()
                linux()
                mac()
                mingwX64()
                tvos()
                wasmJs()
                watchos()

                defaultPlatform(PlatformIdentifier.JVM)
                """
            }
        }

                sourceSets {
                    commonMain.dependencies {
                    }

                    commonTest.dependencies {
                    }
                    ${if (isComposeProject(groupId, artifactId)) {
            """

                    commonStubsMain.dependsOn(commonMain)
                    jvmStubsMain.dependsOn(commonStubsMain)
                    linuxx64StubsMain.dependsOn(commonStubsMain)
                    """
        } else { "" }}
                }
            """
    }

    private fun ProjectSpec.getGradlePlugin(): String {
        if (isComposeProject(groupId, artifactId)) {
            return """id("AndroidXComposePlugin")"""
        }
        return when (this.projectType) {
            ProjectType.ANDROID_LIBRARY -> """id("com.android.library")"""
            ProjectType.KMP -> ""
            ProjectType.JAVA -> """id("java-library")"""
            ProjectType.TEST_APP -> """id("com.android.application")"""
        }
    }

    private fun ProjectType.getLanguage(): String {
        return when (this) {
            ProjectType.ANDROID_LIBRARY -> "kotlin"
            ProjectType.KMP -> "kotlin"
            ProjectType.JAVA -> "java"
            ProjectType.TEST_APP -> "kotlin"
        }
    }

    private fun getYear(): String = LocalDate.now().year.toString()
}

private fun getPackageDocumentationFileDir(spec: ProjectSpec): File {
    val subPath =
        when (spec.projectType) {
            ProjectType.ANDROID_LIBRARY -> {
                "src/main/kotlin/"
            }
            ProjectType.KMP -> {
                "src/commonMain/kotlin/"
            }
            ProjectType.JAVA -> {
                "src/main/java/"
            }
            ProjectType.TEST_APP -> error("Test apps don't have package documentation")
        } + spec.groupIdWithPrefix.replace('.', '/')
    return File(spec.fullArtifactPath, subPath)
}

@VisibleForTesting
internal enum class ProjectType(val description: String) {
    ANDROID_LIBRARY("Android (AAR)"),
    KMP("KMP (All platforms) (AAR)"),
    JAVA("Java (JVM - JAR)"),
    TEST_APP("Test app"),
}

@VisibleForTesting
internal data class ProjectSpec(
    val groupIdWithPrefix: String,
    val artifactId: String,
    val projectType: ProjectType,
    val description: String,
    val projectDir: String?, // used for testapps
    val supportRoot: File,
    val owners: List<String> = emptyList(),
    val bugComponentId: String = "",
) {
    val groupId = groupIdWithPrefix.removePrefix("androidx.")
    val groupPath = groupDir(supportRoot, groupIdWithPrefix)

    val fullArtifactPath =
        if (projectDir != null && projectType == ProjectType.TEST_APP) {
            File(supportRoot, projectDir)
        } else {
            groupPath.resolve(artifactId.removePrefix("compose-"))
        }
}

private fun groupDir(supportRoot: File, groupIdWithPrefix: String) =
    File(supportRoot, groupIdWithPrefix.removePrefix("androidx.").replace('.', '/'))

private fun parseOwners(raw: String): List<String> =
    raw.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.distinct()

@VisibleForTesting
internal fun isBugComponentIdValid(id: String): Boolean =
    (Regex("^[1-9][0-9]*$").matches(id) && id != "82590").also { valid ->
        if (!valid) println("Enter a child Buganizer component ID under 82590 (e.g. 461355).")
    }

@VisibleForTesting
internal fun isGroupIdValid(groupId: String): Boolean {
    if (!groupId.startsWith("androidx.")) {
        println("Group ID must start with 'androidx'.")
        return false
    } else if (
        listOf("compose", "wear", "xr").any { it == groupId.split(".")[1] } &&
            groupId.split(".").size == 2
    ) {
        println(
            "New ${groupId.split(".")[1]} projects must be nested inside an existing sub-project"
        )
        return false
    } else {
        return true
    }
}

@VisibleForTesting
internal fun isArtifactIdValid(
    groupId: String,
    artifactId: String,
    projectType: ProjectType,
): Boolean {
    // test apps don't need artifact id validation, most of the time they will just be called
    // "testapp"
    if (projectType == ProjectType.TEST_APP) {
        return true
    }
    val finalGroupWord = groupId.substringAfterLast('.')
    if (!artifactId.startsWith(finalGroupWord)) {
        println("Artifact ID must start with the last segment of the Group ID ($finalGroupWord).")
        return false
    }
    return true
}

private fun isComposeProject(groupId: String, artifactId: String): Boolean =
    "compose" in groupId || "compose" in artifactId

internal fun generatePackageName(groupId: String, artifactId: String): String {
    val groupLast = groupId.split('.').last()

    val suffix = artifactId.removePrefix(groupLast).replace('-', '.').trim('.')

    return if (suffix.isEmpty()) groupId else "$groupId.$suffix"
}

internal fun getGroupIdVersionMacro(groupId: String): String {
    return groupId.removePrefix("androidx.").replace(".", "_").uppercase()
}

internal fun getGradleProjectCoordinates(spec: ProjectSpec): String {
    if (spec.projectType == ProjectType.TEST_APP && spec.projectDir != null) {
        return ":" + spec.projectDir.replace("/", ":")
    }
    return ":${spec.groupId.replace(".", ":")}:${spec.artifactId.removePrefix("compose-")}"
}

internal fun getLibraryType(artifactId: String): String =
    when {
        "sample" in artifactId -> "SAMPLES"
        "stub" in artifactId -> "STUBS"
        "compiler" in artifactId -> "ANNOTATION_PROCESSOR"
        "lint" in artifactId -> "LINT"
        "inspection" in artifactId -> "IDE_PLUGIN"
        else -> "PUBLISHED_LIBRARY"
    }

internal fun getPackageDocumentationFilename(groupId: String, artifactId: String): String {
    return "androidx-${groupId.replace('.', '-')}-$artifactId-documentation.md"
}
