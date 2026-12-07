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

package androidx.compose.ui.tooling

import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.data.Group
import androidx.compose.ui.tooling.data.UiToolingDataApi
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.tooling.preview.PreviewWrapperProvider
import java.lang.reflect.Modifier
import kotlin.collections.removeLast as removeLastKt

/** Tries to find the [Class] of the [PreviewParameterProvider] corresponding to the given FQN. */
internal fun String.asPreviewProviderClass(): Class<out PreviewParameterProvider<*>>? {
    try {
        @Suppress("UNCHECKED_CAST")
        return Class.forName(this) as? Class<out PreviewParameterProvider<*>>
    } catch (e: ClassNotFoundException) {
        PreviewLogger.logError("Unable to find PreviewProvider '$this'", e)
        return null
    }
}

/**
 * Tries to find the [Class] of the [PreviewWrapperProvider] corresponding to the given FQN.
 *
 * The FQN can be either the binary name of the class (`com.example.Outer$Wrapper`) or its canonical
 * name (`com.example.Outer.Wrapper`), which is what Android Studio passes for nested classes.
 */
internal fun String.asPreviewWrapperProviderClass(): Class<out PreviewWrapperProvider>? {
    // The given name, followed by the same name with each '.' replaced by '$' from the right:
    // "com.example.Outer.Wrapper", "com.example.Outer$Wrapper", "com.example$Outer$Wrapper", ...
    val candidateNames =
        generateSequence(this) { name ->
            val lastDot = name.lastIndexOf('.')
            if (lastDot < 0) null else name.replaceRange(lastDot, lastDot + 1, "$")
        }
    val clazz = candidateNames.firstNotNullOfOrNull { it.findClassOrNull() }
    if (clazz == null) {
        PreviewLogger.logError("Unable to find PreviewWrapperProvider '$this'")
    }
    @Suppress("UNCHECKED_CAST")
    return clazz as? Class<out PreviewWrapperProvider>
}

private fun String.findClassOrNull(): Class<*>? =
    try {
        Class.forName(this)
    } catch (_: ClassNotFoundException) {
        null
    }

/**
 * Returns an array with some values of a [PreviewParameterProvider]. If the given provider class is
 * `null`, returns an empty array. Otherwise, if the given `parameterProviderIndex` is a valid
 * index, returns a single-element array containing the value corresponding to that particular index
 * in the provider's sequence. Finally, returns an array with all the values of the provider's
 * sequence if `parameterProviderIndex` is invalid, e.g. negative.
 */
internal fun getPreviewProviderParameters(
    parameterProviderClass: Class<out PreviewParameterProvider<*>>?,
    parameterProviderIndex: Int,
): Array<Any?> {
    if (parameterProviderClass != null) {
        try {
            val constructor =
                parameterProviderClass.constructors
                    .singleOrNull { it.parameterTypes.isEmpty() }
                    ?.apply { isAccessible = true }
                    ?: throw IllegalArgumentException(
                        "PreviewParameterProvider constructor can not" + " have parameters"
                    )
            val params = constructor.newInstance() as PreviewParameterProvider<*>
            if (parameterProviderIndex < 0) {
                return params.values.toArray(params.count).map { unwrapIfInline(it) }.toTypedArray()
            }
            return listOf(params.values.elementAt(parameterProviderIndex))
                .map { unwrapIfInline(it) }
                .toTypedArray()
        } catch (e: KotlinReflectionNotSupportedError) {
            // kotlin-reflect runtime dependency not found. Suggest adding it.
            throw IllegalStateException(
                "Deploying Compose Previews with PreviewParameterProvider " +
                    "arguments requires adding a dependency to the kotlin-reflect library.\n" +
                    "Consider adding 'debugImplementation " +
                    "\"org.jetbrains.kotlin:kotlin-reflect:\$kotlin_version\"' " +
                    "to the module's build.gradle."
            )
        }
    } else {
        return emptyArray()
    }
}

/**
 * Instantiates a [PreviewWrapperProvider] from the provided [Class].
 *
 * This method attempts to find a no-argument constructor on the given class and use it to creates a
 * new instance. If [previewWrapperProvider] is `null`, it returns a no-op wrapper that just passes
 * through its content.
 *
 * @param previewWrapperProvider The [Class] of the [PreviewWrapperProvider] to instantiate.
 * @return A new instance of the [PreviewWrapperProvider] or a no-op wrapper if null.
 * @throws IllegalArgumentException If the class does not have a public, no-argument constructor.
 */
internal fun instantiatePreviewWrapperProvider(
    previewWrapperProvider: Class<out PreviewWrapperProvider>?
): PreviewWrapperProvider {
    if (previewWrapperProvider == null) {
        return object : PreviewWrapperProvider {
            @Composable
            override fun Wrap(content: @Composable () -> Unit) {
                content()
            }
        }
    }

    val constructor =
        previewWrapperProvider.constructors
            .singleOrNull { it.parameterTypes.isEmpty() }
            ?.apply { isAccessible = true }
            ?: throw IllegalArgumentException(
                "PreviewWrapperProvider constructor can not" + " have parameters"
            )
    return constructor.newInstance() as PreviewWrapperProvider
}

/**
 * Checks if the object is of inlined value type. If yes, unwraps and returns the packed value If
 * not, returns the object as it is
 */
@VisibleForTesting
internal fun unwrapIfInline(classToCheck: Any?): Any? {
    // At the moment is not possible to use classToCheck::class.isValue, even if it works when
    // running tests, is not working once trying to run the Preview instead.
    // it would be possible in the future.
    // see also https://kotlinlang.org/docs/inline-classes.html
    if (classToCheck != null && classToCheck::class.java.annotations.any { it is JvmInline }) {
        // Filter out static fields (such as Companion or constants) to find the instance backing
        // field containing the packed value.
        val field =
            classToCheck::class.java.declaredFields.firstOrNull {
                !Modifier.isStatic(it.modifiers) && !it.isSynthetic
            }
        if (field != null) {
            field.isAccessible = true
            return field.get(classToCheck)
        }
    }
    return classToCheck
}

@OptIn(UiToolingDataApi::class)
internal fun Group.firstOrNull(predicate: (Group) -> Boolean): Group? {
    return findGroupsThatMatchPredicate(this, predicate, true).firstOrNull()
}

@OptIn(UiToolingDataApi::class)
internal fun Group.findAll(predicate: (Group) -> Boolean): List<Group> {
    return findGroupsThatMatchPredicate(this, predicate)
}

/**
 * Search [Group]s that match a given [predicate], starting from a given [root]. An optional boolean
 * parameter can be set if we're interested in a single occurrence. If it's set, we return early
 * after finding the first matching [Group].
 */
@OptIn(UiToolingDataApi::class)
private fun findGroupsThatMatchPredicate(
    root: Group,
    predicate: (Group) -> Boolean,
    findOnlyFirst: Boolean = false,
): List<Group> {
    val result = mutableListOf<Group>()
    val stack = mutableListOf(root)
    while (stack.isNotEmpty()) {
        val current = stack.removeLastKt()
        if (predicate(current)) {
            if (findOnlyFirst) {
                return listOf(current)
            }
            result.add(current)
        }
        stack.addAll(current.children)
    }
    return result
}

private fun Sequence<Any?>.toArray(size: Int): Array<Any?> {
    val iterator = iterator()
    return Array(size) { iterator.next() }
}

/** A simple wrapper to store and throw exception later in a thread-safe way. */
internal class ThreadSafeException {
    private var exception: Throwable? = null

    /** A lock to take to access exception. */
    private val lock = Any()

    fun set(throwable: Throwable) {
        synchronized(lock) { exception = throwable }
    }

    fun throwIfPresent() {
        synchronized(lock) {
            exception?.let {
                exception = null
                throw it
            }
        }
    }
}
