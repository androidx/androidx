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

package androidx.build

import androidx.testutils.gradle.ProjectSetupRule
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.gradle.testkit.runner.GradleRunner
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectDependencyGraphTest {
    @get:Rule val projectSetup = ProjectSetupRule()

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun findConstraintReferences_includesDirectAtomicGroupSiblings() {
        val included =
            evaluateIncludedProjects(
                projects =
                    mapOf(
                        ":foo:foo-a" to "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":foo:foo-b" to "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":foo:foo-internal" to
                            "androidx { type = SoftwareType.INTERNAL_TEST_LIBRARY }",
                    ),
                requestedProjects = setOf(":foo:foo-a"),
            )

        assertThat(included).containsExactly(":foo:foo-a", ":foo:foo-b")
    }

    @Test
    fun findConstraintReferences_doesNotMatchSiblingGroupPrefixWithoutColon() {
        val included =
            evaluateIncludedProjects(
                projects =
                    mapOf(
                        ":compose:material:material" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":compose:material3:material3" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":navigation:navigation-common" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":navigation3:navigation3-runtime" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":navigationevent:navigationevent" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                    ),
                requestedProjects =
                    setOf(":compose:material:material", ":navigation:navigation-common"),
            )

        assertThat(included)
            .containsExactly(":compose:material:material", ":navigation:navigation-common")
    }

    @Test
    fun findConstraintReferences_doesNotMatchNestedSubgroups() {
        val included =
            evaluateIncludedProjects(
                projects =
                    mapOf(
                        ":window:window-core" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":window:window" to "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                        ":window:extensions:core:core" to
                            "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                    ),
                requestedProjects = setOf(":window:window-core"),
            )

        assertThat(included).containsExactly(":window:window-core", ":window:window")
    }

    @Test
    fun findConstraintReferences_excludesStubsAndExplicitMavenVersions() {
        val projects =
            mapOf(
                ":group:lib-a" to
                    """
                    androidx {
                        type = SoftwareType.PUBLISHED_LIBRARY
                        // mavenVersion = LibraryVersions.COMMENTED_OUT
                    }
                    """
                        .trimIndent(),
                ":group:lib-b" to "androidx { type = SoftwareType.PUBLISHED_LIBRARY }",
                ":group:lib-stubs" to "androidx { type = SoftwareType.STUBS }",
                ":group:lib-quarantine" to
                    """
                    androidx {
                        type = SoftwareType.PUBLISHED_LIBRARY
                        mavenVersion = LibraryVersions.QUARANTINE
                    }
                    """
                        .trimIndent(),
                ":nonAtomic:lib-x" to
                    """
                    androidx {
                        type = SoftwareType.PUBLISHED_LIBRARY
                        mavenVersion = LibraryVersions.X
                    }
                    """
                        .trimIndent(),
                ":nonAtomic:lib-y" to
                    """
                    androidx {
                        type = SoftwareType.PUBLISHED_LIBRARY
                        mavenVersion = LibraryVersions.Y
                    }
                    """
                        .trimIndent(),
            )

        assertThat(evaluateIncludedProjects(projects, setOf(":group:lib-a")))
            .containsExactly(":group:lib-a", ":group:lib-b")
        assertThat(evaluateIncludedProjects(projects, setOf(":group:lib-quarantine")))
            .containsExactly(":group:lib-quarantine")
        assertThat(evaluateIncludedProjects(projects, setOf(":nonAtomic:lib-x")))
            .containsExactly(":nonAtomic:lib-x")
    }

    private fun evaluateIncludedProjects(
        projects: Map<String, String>,
        requestedProjects: Set<String>,
        constraintsEnabled: Boolean = true,
    ): List<String> {
        val testRoot = tempFolder.newFolder()
        val scriptPath =
            File(
                    projectSetup.props.rootProjectPath,
                    "buildSrc/settingsScripts/project-dependency-graph.groovy",
                )
                .absolutePath
                .replace("\\", "/")

        val registrations = buildString {
            for ((path, buildGradleContents) in projects) {
                val relDir = path.removePrefix(":").replace(":", "/")
                val projectDir = File(testRoot, relDir)
                projectDir.mkdirs()
                File(projectDir, "build.gradle").writeText(buildGradleContents)
                appendLine("graph.addToAllProjects(\"$path\", new File(rootDir, \"$relDir\"))")
            }
        }
        val requestedLiteral = requestedProjects.joinToString(", ") { "\"$it\"" }

        File(testRoot, "settings.gradle")
            .writeText(
                """
                rootProject.name = "test"
                apply(from: "$scriptPath")
                def graph = createProjectDependencyGraph(settings, $constraintsEnabled)
                $registrations
                def included = graph.getAllProjectsWithDependencies([$requestedLiteral] as Set)
                    .collect { it.v1 }
                    .sort()
                println("INCLUDED_PROJECTS=" + included.join(","))
                """
                    .trimIndent()
            )
        File(testRoot, "build.gradle").writeText("")

        val result =
            GradleRunner.create()
                .withProjectDir(testRoot)
                .withArguments("help", "--offline", "--no-configuration-cache")
                .build()

        val line =
            result.output.lineSequence().firstOrNull { it.startsWith("INCLUDED_PROJECTS=") }
                ?: error("Missing INCLUDED_PROJECTS output:\n${result.output}")
        val value = line.removePrefix("INCLUDED_PROJECTS=")
        return if (value.isEmpty()) emptyList() else value.split(",")
    }
}
