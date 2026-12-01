/*
 * Copyright 2020 The Android Open Source Project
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

import androidx.inspection.gradle.GenerateInspectionPlatformVersionTask
import androidx.inspection.gradle.InspectionExtension
import androidx.inspection.gradle.InspectionPlugin
import androidx.inspection.gradle.createConsumeInspectionConfiguration
import org.gradle.api.Project
import org.gradle.api.artifacts.Configuration
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.withType

/** Copies artifacts prepared by InspectionPlugin into $destDir/inspection */
fun Project.publishInspectionArtifacts() {
    project.afterEvaluate {
        if (project.plugins.hasPlugin(InspectionPlugin::class.java)) {
            publishInspectionConfiguration(
                "copyInspectionArtifacts",
                createConsumeInspectionConfiguration(),
                "inspection",
            )
            tasks.withType<GenerateInspectionPlatformVersionTask>().configureEach {
                it.inspectionProjectVersion.set(
                    extensions
                        .getByType<AndroidXExtension>()
                        .LibraryVersions["INSPECTION"]
                        .toString()
                )
            }
        }
    }
}

internal fun Project.publishInspectionConfiguration(
    name: String,
    configuration: Configuration,
    dirName: String,
) {
    project.dependencies.add(
        configuration.name,
        dependencyFactory.createProjectDependency(project.path),
    )
    val sync =
        tasks.register(name, SingleFileCopy::class.java) { task ->
            task.sourceFile.fileProvider(configuration.elements.map { it.single().asFile })
            val extension = project.extensions.getByType(InspectionExtension::class.java)
            val fileName = extension.name ?: "${project.name}.jar"
            task.destinationFile.set(getDistributionDirectory().file("$dirName/$fileName"))
        }
    addToBuildOnServer(sync)
}
