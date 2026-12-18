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

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.annotation.VisibleForTesting
import org.xmlpull.v1.XmlPullParser

/**
 * Parses `AndroidManifest.xml` to discover AppFunction v2 XML file declarations on
 * [androidx.appfunctions.AppFunctionService] components.
 *
 * Matches platform indexer behavior by only considering `<service>` elements that declare
 * [Manifest.permission.BIND_APP_FUNCTION_SERVICE] and an `<intent-filter>` with action
 * [android.app.appfunctions.AppFunctionService.SERVICE_INTERFACE].
 */
// TODO(b/595142407): Migrate to PackageManager.getProperty(...) once AndroidX upgrades to a
//  Robolectric version with ManifestProperties support (post-4.17).
// TODO(b/426219836): Support dynamic AppFunctions (<application>-level android.app.appfunctions.v2
//  property) in appfunctions-testing.
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal object AppFunctionManifestParser {
    private const val ANDROID_MANIFEST_FILE_NAME = "AndroidManifest.xml"
    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    private const val APP_FUNCTIONS_V2_PROPERTY = "android.app.appfunctions.v2"

    private const val TAG_MANIFEST = "manifest"
    private const val TAG_APPLICATION = "application"
    private const val TAG_SERVICE = "service"
    private const val TAG_INTENT_FILTER = "intent-filter"
    private const val TAG_ACTION = "action"
    private const val TAG_PROPERTY = "property"

    private const val ATTR_PACKAGE = "package"
    private const val ATTR_NAME = "name"
    private const val ATTR_PERMISSION = "permission"
    private const val ATTR_VALUE = "value"

    /**
     * Opens and parses the `AndroidManifest.xml` associated with [context], returning all valid
     * `AppFunctionService` v2 XML declarations.
     *
     * Returns an empty [ParsedAppFunctionManifest] if the manifest cannot be opened.
     */
    fun parse(context: Context): ParsedAppFunctionManifest {
        return try {
            context.assets.openXmlResourceParser(ANDROID_MANIFEST_FILE_NAME).use { parser ->
                parse(parser)
            }
        } catch (_: Exception) {
            ParsedAppFunctionManifest()
        }
    }

    /** Parses an `AndroidManifest.xml` stream from [parser]. */
    @VisibleForTesting
    internal fun parse(parser: XmlPullParser): ParsedAppFunctionManifest {
        var eventType = parser.eventType
        while (eventType != XmlPullParser.START_TAG && eventType != XmlPullParser.END_DOCUMENT) {
            eventType = parser.next()
        }
        if (eventType != XmlPullParser.START_TAG || parser.name != TAG_MANIFEST) {
            return ParsedAppFunctionManifest()
        }
        return parseManifest(parser)
    }

    private fun parseManifest(parser: XmlPullParser): ParsedAppFunctionManifest {
        val manifestPackage = parser.getAttributeValue(null, ATTR_PACKAGE) ?: ""
        val serviceToXmlFile = mutableMapOf<String, String>()
        parser.forEachChildTag { tagName ->
            if (tagName == TAG_APPLICATION) {
                parseApplication(parser, manifestPackage, serviceToXmlFile)
            }
        }
        return ParsedAppFunctionManifest(serviceToXmlFile = serviceToXmlFile)
    }

    private fun parseApplication(
        parser: XmlPullParser,
        packageName: String,
        serviceToXmlFile: MutableMap<String, String>,
    ) {
        parser.forEachChildTag { tagName ->
            if (tagName == TAG_SERVICE) {
                val parsedService = parseService(parser, packageName)
                if (parsedService != null) {
                    serviceToXmlFile[parsedService.first] = parsedService.second
                }
            }
        }
    }

    private fun parseService(parser: XmlPullParser, packageName: String): Pair<String, String>? {
        val rawName = parser.getAttributeValue(ANDROID_NAMESPACE, ATTR_NAME)
        val serviceName = resolveComponentName(packageName, rawName) ?: return null
        val permission = parser.getAttributeValue(ANDROID_NAMESPACE, ATTR_PERMISSION)
        if (permission != Manifest.permission.BIND_APP_FUNCTION_SERVICE) return null

        var hasAction = false
        var xmlFile: String? = null

        parser.forEachChildTag { tagName ->
            when (tagName) {
                TAG_INTENT_FILTER -> {
                    if (parseIntentFilter(parser)) {
                        hasAction = true
                    }
                }
                TAG_PROPERTY -> {
                    if (
                        parser.getAttributeValue(ANDROID_NAMESPACE, ATTR_NAME) ==
                            APP_FUNCTIONS_V2_PROPERTY
                    ) {
                        val value = parser.getAttributeValue(ANDROID_NAMESPACE, ATTR_VALUE)?.trim()
                        if (!value.isNullOrEmpty()) {
                            xmlFile = value
                        }
                    }
                }
            }
        }

        val resolvedXmlFile = xmlFile
        return if (hasAction && resolvedXmlFile != null) serviceName to resolvedXmlFile else null
    }

    private fun parseIntentFilter(parser: XmlPullParser): Boolean {
        var hasAction = false
        parser.forEachChildTag { tagName ->
            if (tagName == TAG_ACTION) {
                val actionName = parser.getAttributeValue(ANDROID_NAMESPACE, ATTR_NAME)
                if (actionName == AppFunctionServiceUtils.APP_FUNCTION_SERVICE_INTENT_ACTION) {
                    hasAction = true
                }
            }
        }
        return hasAction
    }

    /**
     * Iterates over direct child `START_TAG`s of the current element, automatically skipping any
     * unconsumed child subtree (ignored tags, leaf tags, or early returns) before advancing.
     */
    private inline fun XmlPullParser.forEachChildTag(onChildStartTag: (String) -> Unit) {
        val parentDepth = depth
        var eventType = next()
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.END_TAG && depth == parentDepth) {
                return
            }
            if (eventType == XmlPullParser.START_TAG) {
                val childDepth = depth
                onChildStartTag(name)
                skipToEndOf(childDepth)
            }
            eventType = next()
        }
    }

    private fun XmlPullParser.skipToEndOf(targetDepth: Int) {
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.END_TAG && depth == targetDepth) {
                return
            }
            next()
        }
    }

    private fun resolveComponentName(packageName: String, rawName: String?): String? {
        if (rawName.isNullOrBlank()) return null
        if (packageName.isBlank()) return rawName
        return when {
            rawName.startsWith(".") -> "$packageName$rawName"
            !rawName.contains(".") -> "$packageName.$rawName"
            else -> rawName
        }
    }

    /**
     * Parsed AppFunction declarations extracted from `AndroidManifest.xml`.
     *
     * @property serviceToXmlFile Maps each fully qualified `AppFunctionService` class name to the
     *   v2 AppFunction XML asset file name declared via its `android.app.appfunctions.v2` manifest
     *   property.
     */
    data class ParsedAppFunctionManifest(val serviceToXmlFile: Map<String, String> = emptyMap())
}
