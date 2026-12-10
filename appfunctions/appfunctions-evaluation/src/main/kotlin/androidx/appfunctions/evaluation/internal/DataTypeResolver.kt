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

package androidx.appfunctions.evaluation.internal

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.appfunctions.AppFunctionData
import androidx.appfunctions.metadata.AppFunctionAllOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionArrayTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBooleanTypeMetadata
import androidx.appfunctions.metadata.AppFunctionBytesTypeMetadata
import androidx.appfunctions.metadata.AppFunctionComponentsMetadata
import androidx.appfunctions.metadata.AppFunctionDataTypeMetadata
import androidx.appfunctions.metadata.AppFunctionDoubleTypeMetadata
import androidx.appfunctions.metadata.AppFunctionFloatTypeMetadata
import androidx.appfunctions.metadata.AppFunctionIntTypeMetadata
import androidx.appfunctions.metadata.AppFunctionLongTypeMetadata
import androidx.appfunctions.metadata.AppFunctionObjectTypeMetadata
import androidx.appfunctions.metadata.AppFunctionOneOfTypeMetadata
import androidx.appfunctions.metadata.AppFunctionParcelableTypeMetadata
import androidx.appfunctions.metadata.AppFunctionReferenceTypeMetadata
import androidx.appfunctions.metadata.AppFunctionStringTypeMetadata

/**
 * Resolves the data types of one app, whose shared types are in [components].
 *
 * @property components shared data types that an [AppFunctionReferenceTypeMetadata] refers to
 */
@RequiresApi(Build.VERSION_CODES.BAKLAVA)
internal class DataTypeResolver(val components: AppFunctionComponentsMetadata) {

    /**
     * Resolves [type].
     *
     * @param useSiteDescription description of the parameter that has this type, or empty
     * @param enclosingTypes names of the shared types of the objects that contain the value
     */
    fun resolve(
        type: AppFunctionDataTypeMetadata,
        useSiteDescription: String = "",
        enclosingTypes: Set<String> = emptySet(),
    ): ResolvedDataType =
        resolve(
            type = type,
            isNullable = type.isNullable,
            description = useSiteDescription.ifEmpty { type.description },
            enclosingTypes = enclosingTypes,
            followedReferences = emptySet(),
        )

    /** Resolves the shared type [qualifiedName] if it is an object, or returns null. */
    fun resolveObject(qualifiedName: String): ResolvedDataType.ObjectType? =
        components.dataTypes[qualifiedName]?.let { resolve(it) as? ResolvedDataType.ObjectType }

    /**
     * Resolves [type] as used at a place that declares [isNullable] and [description].
     *
     * * A reference keeps the nullability of the place that uses it: the compiler emits every
     *   shared type as nullable.
     *
     * @param enclosingTypes names of the shared types of the objects that contain the value
     * @param followedReferences names of the references followed from that place to get to [type]
     */
    private fun resolve(
        type: AppFunctionDataTypeMetadata,
        isNullable: Boolean,
        description: String,
        enclosingTypes: Set<String>,
        followedReferences: Set<String>,
    ): ResolvedDataType =
        when (type) {
            is AppFunctionReferenceTypeMetadata -> {
                val name = type.referenceDataType
                val target = components.dataTypes[name]
                when {
                    target == null ->
                        ResolvedDataType.UnsupportedType(
                            isNullable,
                            description,
                            reason = "has the type $name, which the metadata doesn't define",
                        )
                    name in followedReferences ->
                        ResolvedDataType.UnsupportedType(
                            isNullable,
                            description,
                            reason = "has the type $name, whose definition leads back to itself",
                        )
                    else ->
                        resolve(
                            type = target,
                            isNullable = isNullable,
                            description = description.ifEmpty { target.description },
                            enclosingTypes = enclosingTypes,
                            followedReferences = followedReferences + name,
                        )
                }
            }
            is AppFunctionAllOfTypeMetadata -> {
                val merged = mergeAllOf(type, followedReferences)
                objectType(
                    metadata = merged,
                    isNullable = isNullable,
                    description = description,
                    enclosingTypes = enclosingTypes,
                    followedReferences = followedReferences,
                    buildProblem = findBuildProblem(type, merged),
                )
            }
            is AppFunctionObjectTypeMetadata ->
                objectType(
                    metadata = type,
                    isNullable = isNullable,
                    description = description,
                    enclosingTypes = enclosingTypes,
                    followedReferences = followedReferences,
                    buildProblem = null,
                )
            is AppFunctionOneOfTypeMetadata ->
                ResolvedDataType.OneOfType(
                    isNullable,
                    description,
                    alternatives =
                        type.matchOneOf.mapNotNull { alternative ->
                            resolveNested(alternative, enclosingTypes, followedReferences)
                                as? ResolvedDataType.ObjectType
                        },
                    resolver = this,
                )
            is AppFunctionArrayTypeMetadata ->
                ResolvedDataType.ArrayType(
                    isNullable,
                    description,
                    itemType = resolveNested(type.itemType, enclosingTypes, followedReferences),
                )
            is AppFunctionStringTypeMetadata ->
                ResolvedDataType.StringType(isNullable, description, type.enumValues?.toList())
            is AppFunctionIntTypeMetadata ->
                ResolvedDataType.IntType(isNullable, description, type.enumValues?.toList())
            is AppFunctionLongTypeMetadata -> ResolvedDataType.LongType(isNullable, description)
            is AppFunctionFloatTypeMetadata -> ResolvedDataType.FloatType(isNullable, description)
            is AppFunctionDoubleTypeMetadata -> ResolvedDataType.DoubleType(isNullable, description)
            is AppFunctionBooleanTypeMetadata ->
                ResolvedDataType.BooleanType(isNullable, description)
            is AppFunctionBytesTypeMetadata -> ResolvedDataType.BytesType(isNullable, description)
            is AppFunctionParcelableTypeMetadata ->
                ResolvedDataType.ParcelableType(isNullable, description, type.qualifiedName)
            else ->
                ResolvedDataType.UnsupportedType(
                    isNullable,
                    description,
                    reason = "has a type that this library doesn't convert",
                )
        }

    /**
     * Resolves [type], the item type of a list or an alternative of a oneOf type that is being
     * resolved.
     *
     * * These are resolved right away, unlike the properties of an object, so [followedReferences]
     *   carries over: a shared list type whose items have that same type resolves to a list of
     *   [ResolvedDataType.UnsupportedType] items instead of never ending.
     */
    private fun resolveNested(
        type: AppFunctionDataTypeMetadata,
        enclosingTypes: Set<String>,
        followedReferences: Set<String>,
    ): ResolvedDataType =
        resolve(type, type.isNullable, type.description, enclosingTypes, followedReferences)

    private fun objectType(
        metadata: AppFunctionObjectTypeMetadata,
        isNullable: Boolean,
        description: String,
        enclosingTypes: Set<String>,
        followedReferences: Set<String>,
        buildProblem: String?,
    ): ResolvedDataType.ObjectType =
        ResolvedDataType.ObjectType(
            isNullable = isNullable,
            description = description,
            metadata = metadata,
            resolver = this,
            enclosingTypes = enclosingTypes + followedReferences,
            isRecursive = followedReferences.any { it in enclosingTypes },
            buildProblem = buildProblem,
        )

    /**
     * Returns why [AppFunctionData.Builder] can't build an object with the properties of [merged]
     * for [allOf], or null if it can.
     *
     * * The builder checks a value against its own merge of [allOf], which leaves out a part that
     *   refers to another allOf type and fails on a reference it can't resolve. A value of such a
     *   type can be read, but a call can't pass one.
     */
    private fun findBuildProblem(
        allOf: AppFunctionAllOfTypeMetadata,
        merged: AppFunctionObjectTypeMetadata,
    ): String? {
        val builderProperties =
            try {
                allOf.getPseudoObjectTypeMetadata(components).properties.keys
            } catch (_: IllegalStateException) {
                return "combines a type that the metadata doesn't define"
            }
        return if (builderProperties == merged.properties.keys) {
            null
        } else {
            "AppFunctionData can't build: it combines a type that combines other types, as a " +
                "class does whose superclass has a superclass"
        }
    }

    /**
     * Returns one object with the properties of every part of [allOf].
     *
     * * A part is an object, another allOf type, or a reference to either; the compiler emits a
     *   reference to an allOf type for a class whose superclass has a superclass.
     * * Any other part, and a reference that can't be resolved, is left out.
     */
    private fun mergeAllOf(
        allOf: AppFunctionAllOfTypeMetadata,
        followedReferences: Set<String>,
    ): AppFunctionObjectTypeMetadata {
        val properties = LinkedHashMap<String, AppFunctionDataTypeMetadata>()
        val required = LinkedHashSet<String>()
        for (part in allOf.matchAll) {
            val objectPart = objectOf(part, followedReferences) ?: continue
            properties.putAll(objectPart.properties)
            required.addAll(objectPart.required)
        }
        return AppFunctionObjectTypeMetadata(
            properties = properties,
            required = required.toList(),
            qualifiedName = allOf.qualifiedName,
            isNullable = allOf.isNullable,
            description = allOf.description,
        )
    }

    /** Returns the object that [type] is, merges, or refers to, or null if it is none of these. */
    private fun objectOf(
        type: AppFunctionDataTypeMetadata,
        followedReferences: Set<String>,
    ): AppFunctionObjectTypeMetadata? =
        when (type) {
            is AppFunctionObjectTypeMetadata -> type
            is AppFunctionAllOfTypeMetadata -> mergeAllOf(type, followedReferences)
            is AppFunctionReferenceTypeMetadata -> {
                val name = type.referenceDataType
                if (name in followedReferences) {
                    null
                } else {
                    components.dataTypes[name]?.let { objectOf(it, followedReferences + name) }
                }
            }
            else -> null
        }
}
