/*
 * Copyright 2019 The Android Open Source Project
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

package androidx.compose.ui.res

import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.util.TypedValue
import android.util.Xml
import androidx.annotation.DrawableRes
import androidx.annotation.VisibleForTesting
import androidx.collection.MutableScatterMap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.compat.AndroidVectorParser
import androidx.compose.ui.graphics.vector.compat.createVectorImageBuilder
import androidx.compose.ui.graphics.vector.compat.isAtEnd
import androidx.compose.ui.graphics.vector.compat.parseCurrentVectorNode
import androidx.compose.ui.graphics.vector.compat.seekToStartTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import java.lang.ref.WeakReference
import org.xmlpull.v1.XmlPullParserException

/**
 * Load an [ImageVector] from a vector resource.
 *
 * This function is intended to be used for when low-level ImageVector-specific functionality is
 * required. For simply displaying onscreen, the vector/bitmap-agnostic [painterResource] is
 * recommended instead.
 *
 * @param id the resource identifier
 * @return the vector data associated with the resource
 */
@Composable
public fun ImageVector.Companion.vectorResource(@DrawableRes id: Int): ImageVector {
    val context = LocalContext.current
    val res = LocalResources.current
    val theme = context.theme

    return remember(id, res, theme, res.configuration) { vectorResource(theme, res, id) }
}

@Throws(XmlPullParserException::class)
public fun ImageVector.Companion.vectorResource(
    theme: Resources.Theme? = null,
    res: Resources,
    resId: Int,
): ImageVector {
    val value = TypedValue()
    res.getValue(resId, value, true)

    return loadVectorResourceInner(
        theme,
        res,
        res.getXml(resId).apply { seekToStartTag() },
        value.changingConfigurations,
    )
}

/**
 * Helper method that parses a vector asset from the given [XmlResourceParser] position. This method
 * assumes the parser has already been positioned to the start tag.
 */
@Throws(XmlPullParserException::class)
internal fun loadVectorResourceInner(
    theme: Resources.Theme? = null,
    res: Resources,
    parser: XmlResourceParser,
    changingConfigurations: Int,
): ImageVector =
    parseVectorResource(theme, res, parser, changingConfigurations) { imageVector, _ ->
        imageVector
    }

/**
 * Helper method that parses a vector asset from the given [XmlResourceParser] position and stores
 * it in [imageVectorCache] under [key]. This method assumes the parser has already been positioned
 * to the start tag.
 */
@Throws(XmlPullParserException::class)
internal fun loadVectorResourceIntoCache(
    res: Resources,
    parser: XmlResourceParser,
    changingConfigurations: Int,
    imageVectorCache: ImageVectorCache,
    key: ImageVectorCache.Key,
): ImageVector =
    parseVectorResource(key.theme, res, parser, changingConfigurations) { imageVector, configFlags
        ->
        imageVectorCache.put(key, imageVector, configFlags)
        imageVector
    }

@Throws(XmlPullParserException::class)
private inline fun parseVectorResource(
    theme: Resources.Theme?,
    res: Resources,
    parser: XmlResourceParser,
    changingConfigurations: Int,
    onParsed: (imageVector: ImageVector, configFlags: Int) -> ImageVector,
): ImageVector {
    val attrs = Xml.asAttributeSet(parser)
    val resourceParser = AndroidVectorParser(parser)
    val builder = resourceParser.createVectorImageBuilder(res, theme, attrs)

    var nestedGroups = 0
    while (!parser.isAtEnd()) {
        nestedGroups =
            resourceParser.parseCurrentVectorNode(res, attrs, theme, builder, nestedGroups)
        parser.next()
    }
    return onParsed(builder.build(), changingConfigurations or resourceParser.config)
}

/**
 * Object responsible for caching [ImageVector] instances based on the given theme and drawable
 * resource identifier
 */
internal class ImageVectorCache {

    /** Key that binds the corresponding theme with the resource identifier for the vector asset */
    data class Key(val theme: Resources.Theme, val id: Int)

    /**
     * Weak reference to an [ImageVector] along with the corresponding configuration flags that the
     * [ImageVector] depends on. That is if there is a configuration change that updates the
     * parameters in the flag, this vector should be regenerated from the current configuration.
     */
    private class ImageVectorEntry(imageVector: ImageVector, val configFlags: Int) :
        WeakReference<ImageVector>(imageVector)

    private val map = MutableScatterMap<Key, ImageVectorEntry>()

    @VisibleForTesting
    val size: Int
        get() = synchronized(this) { map.size }

    operator fun get(key: Key): ImageVector? {
        synchronized(this) {
            val entry = map[key] ?: return null
            val imageVector = entry.get()
            if (imageVector == null) {
                map.remove(key)
            }
            return imageVector
        }
    }

    fun prune(configChanges: Int) {
        synchronized(this) {
            map.removeIf { _, entry ->
                entry.get() == null ||
                    Configuration.needNewResources(configChanges, entry.configFlags)
            }
        }
    }

    fun put(key: Key, imageVector: ImageVector, configFlags: Int) {
        synchronized(this) { map[key] = ImageVectorEntry(imageVector, configFlags) }
    }

    fun clear() {
        synchronized(this) { map.clear() }
    }
}
