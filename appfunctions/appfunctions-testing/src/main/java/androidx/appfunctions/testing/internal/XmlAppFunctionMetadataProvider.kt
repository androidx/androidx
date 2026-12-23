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

package androidx.appfunctions.testing.internal

import android.content.Context
import android.os.Build
import androidx.annotation.GuardedBy
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionService
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.CompileTimeAppFunctionMetadata
import androidx.appfunctions.testing.internal.AppFunctionServiceUtils.getEnabledAppFunctionServiceClasses
import java.io.IOException
import java.io.InputStream

/**
 * Aggregates AppFunction metadata across enabled [AppFunctionService] components for testing by
 * reading `android.app.appfunctions.v2` XML declarations directly from `AndroidManifest.xml` and
 * parsing the corresponding XML files.
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class XmlAppFunctionMetadataProvider(private val context: Context) {
    private val reloadLock = Any()

    /**
     * The most recently published immutable [Snapshot] of indexed AppFunction metadata and service
     * mappings. Updated atomically by [reload].
     */
    @Volatile
    var snapshot: Snapshot = Snapshot()
        private set

    @GuardedBy("reloadLock")
    private var cachedManifest: AppFunctionManifestParser.ParsedAppFunctionManifest? = null

    @GuardedBy("reloadLock")
    private val cachedXmlByFileName: MutableMap<String, AppFunctionXmlParser.ParsedAppFunctionXml> =
        mutableMapOf()

    @GuardedBy("reloadLock") private var lastEnabledServiceClasses: Set<Class<*>>? = null

    /**
     * Rescans enabled [AppFunctionService]s, parses any uncached v2 AppFunction XML files, and
     * atomically publishes the updated [Snapshot].
     *
     * If the set of enabled [AppFunctionService] classes has not changed since the previous reload,
     * returns the existing [Snapshot] without re-aggregating.
     */
    fun reload(): Snapshot {
        synchronized(reloadLock) {
            val enabledServiceClasses = getEnabledAppFunctionServiceClasses(context).toSet()
            if (enabledServiceClasses == lastEnabledServiceClasses) {
                // No enabled services changed, so the snapshot is still valid.
                return snapshot
            }

            val parsedManifest =
                cachedManifest
                    ?: AppFunctionManifestParser.parse(context).also { cachedManifest = it }

            val newFunctionIdToServiceClass = mutableMapOf<String, Class<AppFunctionService>>()
            val newFunctionIdToMetadataMap = mutableMapOf<String, CompileTimeAppFunctionMetadata>()
            val newDataTypes = mutableMapOf<String, AppFunctionDataTypeMetadata>()

            for (serviceClass in enabledServiceClasses) {
                if (!AppFunctionService::class.java.isAssignableFrom(serviceClass)) {
                    continue
                }
                @Suppress("UNCHECKED_CAST")
                val appFunctionServiceClass = serviceClass as Class<AppFunctionService>

                val xmlFileName = parsedManifest.serviceToXmlFile[serviceClass.name] ?: continue

                val parsedXml =
                    cachedXmlByFileName.getOrPut(xmlFileName) { loadAndParseXml(xmlFileName) }
                for (functionMetadata in parsedXml.functions) {
                    newFunctionIdToMetadataMap[functionMetadata.id] = functionMetadata
                    newFunctionIdToServiceClass[functionMetadata.id] = appFunctionServiceClass
                }
                newDataTypes.putAll(parsedXml.components.dataTypes)
            }

            val newSnapshot =
                Snapshot(
                    functionIdToServiceClass = newFunctionIdToServiceClass.toMap(),
                    functionIdToMetadataMap = newFunctionIdToMetadataMap.toMap(),
                    componentsMetadata = AppFunctionComponentsMetadata(newDataTypes.toMap()),
                )
            lastEnabledServiceClasses = enabledServiceClasses
            snapshot = newSnapshot
            return newSnapshot
        }
    }

    /**
     * Returns the [AppFunctionService] class containing the function for [functionIdentifier].
     *
     * @param functionIdentifier the identifier of the function to look up
     * @return the corresponding [AppFunctionService] class, or `null` if not found
     */
    fun getServiceClassForFunction(functionIdentifier: String): Class<AppFunctionService>? {
        return snapshot.functionIdToServiceClass[functionIdentifier]
    }

    private fun loadAndParseXml(xmlFileName: String): AppFunctionXmlParser.ParsedAppFunctionXml {
        val stream =
            openXmlStream(xmlFileName)
                ?: throw IllegalStateException(
                    "Unable to locate AppFunction XML asset: $xmlFileName"
                )
        return stream.use { AppFunctionXmlParser.parse(it) }
    }

    private fun openXmlStream(xmlFileName: String): InputStream? {
        // Real Android assets (src/main/assets or src/test/assets) are packaged into AssetManager.
        try {
            return context.assets.open(xmlFileName)
        } catch (_: IOException) {
            // Fall through to classpath lookup.
        }
        // KSP-generated XMLs are emitted to Java resources (assets/<fileName>) and placed on the
        // unit test JVM classpath in Robolectric rather than AssetManager.
        return context.classLoader.getResourceAsStream("assets/$xmlFileName")
    }

    /**
     * An immutable, atomically published snapshot of all indexed AppFunction metadata and service
     * mappings for the currently enabled [AppFunctionService] components.
     */
    data class Snapshot(
        val functionIdToServiceClass: Map<String, Class<AppFunctionService>> = emptyMap(),
        val functionIdToMetadataMap: Map<String, CompileTimeAppFunctionMetadata> = emptyMap(),
        val componentsMetadata: AppFunctionComponentsMetadata = AppFunctionComponentsMetadata(),
    )
}
