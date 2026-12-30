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

package androidx.build

import androidx.build.pinneddependencies.DependencyExemption
import androidx.build.pinneddependencies.EXEMPTIONS_FILE_NAME
import androidx.build.pinneddependencies.parseDependencyExemptions
import kotlin.collections.forEach
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.gradle.api.services.BuildService
import org.gradle.api.services.BuildServiceParameters
import tools.jackson.core.JacksonException
import tools.jackson.databind.JsonNode
import tools.jackson.dataformat.toml.TomlMapper

/** Loads Library groups and versions from a specified TOML file. */
abstract class LibraryVersionsService : BuildService<LibraryVersionsService.Parameters> {
    interface Parameters : BuildServiceParameters {
        val tomlFileName: Property<String>
        val tomlFileContents: Property<String>
        val dependencyExemptionsFileContents: Property<String>
        val coReleaseGroupsFileContents: Property<String>
        val allPossibleProjects: ListProperty<IncludedProject>
    }

    private val parsedTomlFile: JsonNode by lazy {
        val fileName = parameters.tomlFileName.get()
        try {
            TomlMapper().readTree(parameters.tomlFileContents.get())
        } catch (e: JacksonException) {
            val location = e.location
            val locationDesc =
                if (location != null && location.lineNr != -1) {
                    "line ${location.lineNr}, column ${location.columnNr}: "
                } else {
                    ""
                }
            throw Exception(
                "$fileName file has issues.\n" +
                    "$fileName:$locationDesc${e.originalMessage ?: e.message}",
                e,
            )
        }
    }

    /**
     * Exemptions declared in [EXEMPTIONS_FILE_NAME], parsed only if something reads them.
     *
     * An absent file parses to an empty list rather than failing, so that a checkout without it, or
     * a build that never consults it, behaves as though nothing is exempted.
     */
    private val dependencyExemptionsByLibrary: Map<String, List<DependencyExemption>> by lazy {
        parseDependencyExemptions(parameters.dependencyExemptionsFileContents.orNull).groupBy {
            it.library
        }
    }

    /** Returns only the exemptions for the library published at [libraryCoordinate]. */
    internal fun exemptionsFor(libraryCoordinate: String): List<DependencyExemption> =
        dependencyExemptionsByLibrary[libraryCoordinate] ?: emptyList()

    private val coReleaseGroupByVersionKey: Map<String, String> by lazy {
        parseCoReleaseGroups(parameters.coReleaseGroupsFileContents.orNull, libraryVersions.keys)
    }

    /** Returns the co-release group ID for [versionKey], or null if not enrolled. */
    internal fun coReleaseGroupFor(versionKey: String?): String? = versionKey?.let {
        coReleaseGroupByVersionKey[it]
    }

    private fun getTable(key: String): JsonNode {
        val table = parsedTomlFile.get(key)
        if (table == null || !table.isObject) {
            throw GradleException("Library versions toml file is missing [$key] table")
        }
        return table
    }

    // map from name of constant to Version
    val libraryVersions: Map<String, Version> by lazy {
        val versions = getTable("versions")
        versions.propertyNames().associateWith { versionName ->
            val versionValue = versions.get(versionName)!!.asString()
            Version.parseOrNull(versionValue)
                ?: throw GradleException(
                    "$versionName does not match expected format - $versionValue"
                )
        }
    }

    // map of library groups keyed by their variable name in the toml file
    val libraryGroups: Map<String, LibraryGroup> by lazy {
        val result = mutableMapOf<String, LibraryGroup>()
        for (association in libraryGroupAssociations) {
            result[association.declarationName] = association.libraryGroup
        }
        result
    }

    val mavenCoordinatesToProjectPathMap: Map<String, String> by lazy {
        val newProjectMap: MutableMap<String, String> = mutableMapOf()
        parameters.allPossibleProjects.get().forEach {
            val group =
                overrideLibraryGroupsByProjectPath[it.gradlePath]
                    ?: getLibraryGroupFromProjectPath(it.gradlePath, null)
            if (group != null) {
                newProjectMap["${group.group}:${substringAfterLastColon(it.gradlePath)}"] =
                    it.gradlePath
            }
        }
        newProjectMap
    }

    private fun substringBeforeLastColon(projectPath: String): String {
        val lastColonIndex = projectPath.lastIndexOf(":")
        return projectPath.substring(0, lastColonIndex)
    }

    private fun substringAfterLastColon(projectPath: String): String {
        val lastColonIndex = projectPath.lastIndexOf(":")
        return projectPath.substring(lastColonIndex + 1)
    }

    /** @return the library group from the project path, including special cases */
    fun getLibraryGroupFromProjectPath(
        projectPath: String,
        explanationBuilder: MutableList<String>? = null,
    ): LibraryGroup? {
        val overridden = overrideLibraryGroupsByProjectPath[projectPath]
        explanationBuilder?.add(
            "Library group (in libraryversions.toml) having" +
                " overrideInclude=[\"$projectPath\"] is $overridden"
        )
        if (overridden != null) return overridden

        val result = getStandardLibraryGroupFromProjectPath(projectPath, explanationBuilder)
        if (result != null) return result

        // samples are allowed to be nested deeper
        if (projectPath.contains("samples")) {
            val parentPath = substringBeforeLastColon(projectPath)
            return getLibraryGroupFromProjectPath(parentPath, explanationBuilder)
        }
        return null
    }

    // simple function to get the library group from the project path, without special cases
    private fun getStandardLibraryGroupFromProjectPath(
        projectPath: String,
        explanationBuilder: MutableList<String>?,
    ): LibraryGroup? {
        // Get the text of the library group, something like "androidx.core"
        val parentPath = substringBeforeLastColon(projectPath)

        if (parentPath == "") {
            explanationBuilder?.add("Parent path for $projectPath is empty")
            return null
        }
        // convert parent project path to groupId
        val groupIdText =
            if (projectPath.startsWith(":external")) {
                projectPath.replace(":external:", "")
            } else {
                "androidx.${parentPath.substring(1).replace(':', '.')}"
            }

        // get the library group having that text
        val result = libraryGroupsByGroupId[groupIdText]
        explanationBuilder?.add(
            "Library group (in libraryversions.toml) having group=\"$groupIdText\" is $result"
        )
        return result
    }

    // map of library groups keyed by group name
    internal val libraryGroupsByGroupId: Map<String, LibraryGroup> by lazy {
        val result = mutableMapOf<String, LibraryGroup>()
        for (association in libraryGroupAssociations) {
            // Check for duplicate groups
            val groupId = association.libraryGroup.group
            val existingAssociation = result[groupId]
            if (existingAssociation != null) {
                if (
                    existingAssociation.atomicGroupVersion != null &&
                        association.libraryGroup.atomicGroupVersion != null &&
                        existingAssociation.group !in ALLOWED_ATOMIC_GROUP_EXCEPTIONS
                ) {
                    throw GradleException(
                        "Multiple atomic groups defined with the same Maven group ID: $groupId"
                    )
                }
                if (association.overrideIncludeInProjectPaths.isEmpty()) {
                    throw GradleException(
                        "Duplicate library group $groupId defined in " +
                            "${association.declarationName} does not set overrideInclude. " +
                            "Declarations beyond the first can only have an effect if they set " +
                            "overrideInclude"
                    )
                }
            } else {
                result[groupId] = association.libraryGroup
            }
        }
        result
    }

    // map from project name to group override if applicable
    internal val overrideLibraryGroupsByProjectPath: Map<String, LibraryGroup> by lazy {
        val result = mutableMapOf<String, LibraryGroup>()
        for (association in libraryGroupAssociations) {
            val baseGroup = libraryGroupsByGroupId[association.libraryGroup.group]
            // Only mark requireSameVersion = false when the override specifies a different
            // atomicGroupVersion than the base group (as opposed to using overrideInclude to map
            // a project from another directory into a single group, or an edge case where an
            // override entry's version matches the base group's version).
            val isVersionOverride =
                baseGroup != null &&
                    association.libraryGroup.atomicGroupVersion != baseGroup.atomicGroupVersion
            val effectiveGroup =
                if (isVersionOverride) {
                    association.libraryGroup.copy(requireSameVersion = false)
                } else {
                    association.libraryGroup
                }
            for (overridePath in association.overrideIncludeInProjectPaths) {
                result[overridePath] = effectiveGroup
            }
        }
        result
    }

    /**
     * Name of the set of libraries that share a version, keyed by Maven group id.
     *
     * This is the group's `atomicGroupVersion` reference when it has one, and null when it does not
     * (meaning libraries in the group version independently). Deliberately the *reference* name
     * rather than the resolved version: several groups reference `versions.COMPOSE` and so always
     * ship together, while two unrelated groups that happen to both sit at 1.0.0-alpha01 do not.
     */
    private val versionGroupByGroupId: Map<String, String?> by lazy {
        val result = mutableMapOf<String, String?>()
        for (association in libraryGroupAssociations) {
            if (association.overrideIncludeInProjectPaths.isNotEmpty()) continue
            result[association.libraryGroup.group] = association.versionGroupName
        }
        result
    }

    /** Version group names for projects whose group is set by `overrideInclude`. */
    private val versionGroupByProjectPath: Map<String, String?> by lazy {
        val result = mutableMapOf<String, String?>()
        for (association in libraryGroupAssociations) {
            for (path in association.overrideIncludeInProjectPaths) {
                result[path] = association.versionGroupName
            }
        }
        result
    }

    /**
     * The version group [projectPath] belongs to, or null if it versions on its own schedule.
     *
     * [mavenVersionGroup] wins, because a project's own `mavenVersion` overrides its group's. Next,
     * `overrideInclude` wins over the group id, because it exists precisely to put a project in a
     * different version group from the rest of its Maven group.
     */
    fun versionGroupFor(
        projectPath: String,
        groupId: String?,
        mavenVersionGroup: String?,
    ): String? =
        mavenVersionGroup
            ?: versionGroupByProjectPath[projectPath]
            ?: groupId?.let { versionGroupByGroupId[it] }

    private val libraryGroupAssociations: List<LibraryGroupAssociation> by lazy {
        val groups = getTable("groups")

        fun readGroupVersion(groupDefinition: JsonNode, groupName: String, key: String): Version? {
            val versionRef = groupDefinition.get(key)?.asString() ?: return null
            if (!versionRef.startsWith(VersionReferencePrefix)) {
                throw GradleException(
                    "Group entry $key is expected to start with $VersionReferencePrefix"
                )
            }
            // name without `versions.`
            val atomicGroupVersionName = versionRef.removePrefix(VersionReferencePrefix)
            return libraryVersions[atomicGroupVersionName]
                ?: error(
                    "Group entry $groupName specifies $atomicGroupVersionName, but such version " +
                        "doesn't exist"
                )
        }
        groups.propertyNames().sorted().map { name ->
            // get group name
            val groupDefinition = groups.get(name)!!
            val groupName =
                groupDefinition.get("group")?.asString()
                    ?: throw GradleException("Group entry $name is missing 'group' field")

            // get group version, if any
            val atomicGroupVersion =
                readGroupVersion(
                    groupDefinition = groupDefinition,
                    groupName = groupName,
                    key = AtomicGroupVersion,
                )
            val overrideApplyToProjects =
                groupDefinition.get("overrideInclude")?.values()?.map { it.asString() }
                    ?: emptyList()

            val group = LibraryGroup(groupName, atomicGroupVersion)
            val atomicGroupVersionName =
                groupDefinition
                    .get(AtomicGroupVersion)
                    ?.asString()
                    ?.removePrefix(VersionReferencePrefix)
            LibraryGroupAssociation(
                declarationName = name,
                libraryGroup = group,
                overrideIncludeInProjectPaths = overrideApplyToProjects,
                versionGroupName = atomicGroupVersionName,
            )
        }
    }

    companion object {
        internal fun registerOrGet(project: Project): Provider<LibraryVersionsService> {
            val tomlFileName = "libraryversions.toml"
            val toml = project.lazyReadFile(tomlFileName)
            val exemptions = project.lazyReadFile(EXEMPTIONS_FILE_NAME)
            val coReleaseGroups = project.lazyReadFile(CO_RELEASE_GROUPS_FILE_NAME)
            val listProjectsService = ListProjectsService.registerOrGet(project)

            return project.gradle.sharedServices.registerIfAbsent(
                "libraryVersionsService",
                LibraryVersionsService::class.java,
            ) { spec ->
                spec.parameters.tomlFileName.set(tomlFileName)
                spec.parameters.tomlFileContents.set(toml)
                spec.parameters.dependencyExemptionsFileContents.set(exemptions)
                spec.parameters.coReleaseGroupsFileContents.set(coReleaseGroups)
                spec.parameters.allPossibleProjects.set(
                    listProjectsService.map { it.allPossibleProjects }
                )
            }
        }
    }
}

internal const val CO_RELEASE_GROUPS_FILE_NAME = "co-release-groups.toml"

/** Parses [CO_RELEASE_GROUPS_FILE_NAME] into a `versionKey -> coReleaseGroupId` map. */
internal fun parseCoReleaseGroups(
    tomlContents: String?,
    availableVersionKeys: Set<String>,
    fileName: String = CO_RELEASE_GROUPS_FILE_NAME,
): Map<String, String> {
    if (tomlContents.isNullOrBlank()) return emptyMap()
    val parsed =
        try {
            TomlMapper().readTree(tomlContents)
        } catch (e: JacksonException) {
            throw GradleException("$fileName has issues.\n${e.originalMessage ?: e.message}", e)
        }
    val entries = parsed.get("coReleaseGroup") ?: return emptyMap()
    if (!entries.isArray) throw GradleException("$fileName: coReleaseGroup must be an array")
    val seenIds = mutableSetOf<String>()
    val result = mutableMapOf<String, String>()
    entries.forEachIndexed { i, table ->
        val id =
            table.get("id")?.takeIf { it.isString }?.asString()
                ?: throw GradleException("$fileName: coReleaseGroup[$i] missing string \"id\"")
        if (!seenIds.add(id)) throw GradleException("$fileName: duplicate id \"$id\"")
        val versions =
            table.get("versions")?.takeIf { it.isArray }
                ?: throw GradleException("$fileName: coReleaseGroup \"$id\" missing \"versions\"")
        val keys =
            versions.values().map {
                it.takeIf { it.isString }?.asString()
                    ?: throw GradleException("$fileName: coReleaseGroup \"$id\" has non-string key")
            }
        if (keys.size < 2 || keys.distinct().size != keys.size) {
            throw GradleException("$fileName: coReleaseGroup \"$id\" needs >= 2 distinct keys")
        }
        for (key in keys) {
            if (key !in availableVersionKeys) {
                throw GradleException("$fileName: coReleaseGroup \"$id\" has unknown key \"$key\"")
            }
            result.put(key, id)?.let { prev ->
                throw GradleException("$fileName: key \"$key\" is in both \"$prev\" and \"$id\"")
            }
        }
    }
    return result
}

// a LibraryGroupSpec knows how to associate a LibraryGroup with the appropriate projects
private data class LibraryGroupAssociation(
    // the name of the variable to which it is assigned in the toml file
    val declarationName: String,
    // the group
    val libraryGroup: LibraryGroup,
    // the paths of any additional projects that this group should be assigned to
    val overrideIncludeInProjectPaths: List<String>,
    // the name identifying the set of libraries that release together with this group
    val versionGroupName: String?,
)

private const val VersionReferencePrefix = "versions."
private const val AtomicGroupVersion = "atomicGroupVersion"

// Maven groups that should be skipped for atomic duplication checks. Do not add further entries.
// TODO(b/401002936, b/401000219, b/401003097, b/401005632): Remove groups from this list
private val ALLOWED_ATOMIC_GROUP_EXCEPTIONS =
    listOf(
        "androidx.camera",
        "androidx.compose.material3",
        "androidx.lifecycle",
        "androidx.tracing",
    )
