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

package androidx.room3.compiler.processing.ksp

import androidx.room3.compiler.processing.XNullability
import androidx.room3.compiler.processing.rawTypeName
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSNode
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.Nullability
import com.google.devtools.ksp.symbol.Variance
import com.squareup.kotlinpoet.javapoet.JClassName

internal fun KSType.replaceSuspendFunctionTypes(resolver: Resolver): KSType? {
    if (!isSuspendFunctionType) {
        return this
    }
    // Find the JVM kotlin.jvm.function.FunctionN type that will replace the suspend function and
    // use that.
    val functionFQN =
        (declaration.asJTypeName(resolver).rawTypeName() as JClassName).canonicalName()
    val functionN = resolver.findClass(functionFQN)?.asType(emptyList())
    if (functionN == null) {
        // Couldn't find the function interface, likely not processing for a JVM target.
        return null
    }
    return functionN.replace(
        buildList {
            addAll(arguments.dropLast(1))
            val continuationTypeRef =
                resolver
                    .requireType("kotlin.coroutines.Continuation")
                    .replace(arguments.takeLast(1))
                    .createTypeReference()
            add(resolver.getTypeArgument(continuationTypeRef, Variance.INVARIANT))
            val objTypeRef = resolver.requireType("java.lang.Object").createTypeReference()
            add(resolver.getTypeArgument(objTypeRef, Variance.INVARIANT))
        }
    )
}

internal fun KSType.replaceTypeAliases(resolver: Resolver): KSType {
    return if (declaration is KSTypeAlias) {
            // Note: KSP only gives us access to the typealias through the declaration. This means
            // that any type arguments on the typealias won't be resolved so we have to do this
            // manually by creating a map from type parameter to type argument and manually
            // substituting the type parameters as we find them.
            val typeParamNameToTypeArgs =
                declaration.typeParameters.indices.associate { i ->
                    declaration.typeParameters[i].name.asString() to arguments[i]
                }
            (declaration as KSTypeAlias)
                .type
                .resolve()
                .replaceTypeArgs(resolver, typeParamNameToTypeArgs)
                .replaceTypeAliases(resolver)
        } else {
            this
        }
        .let { it.replace(it.arguments.map { typeArg -> typeArg.replaceTypeAliases(resolver) }) }
        .let {
            // if this type is nullable, carry it over
            if (nullability == Nullability.NULLABLE) {
                it.makeNullable()
            } else {
                it
            }
        }
}

private fun KSTypeArgument.replaceTypeAliases(resolver: Resolver): KSTypeArgument {
    val type = type?.resolve() ?: return this
    return resolver.getTypeArgument(
        type.replaceTypeAliases(resolver).createTypeReference(),
        variance,
    )
}

private fun KSType.replaceTypeArgs(
    resolver: Resolver,
    typeArgsMap: Map<String, KSTypeArgument>,
): KSType = replace(arguments.map { it.replaceTypeArgs(this, resolver, typeArgsMap) })

private fun KSTypeArgument.replaceTypeArgs(
    enclosingType: KSType,
    resolver: Resolver,
    typeArgsMap: Map<String, KSTypeArgument>,
): KSTypeArgument {
    val type = type?.resolve() ?: return this
    if (type == enclosingType) return this
    if (type.isTypeParameter()) {
        val name = (type.declaration as KSTypeParameter).name.asString()
        if (typeArgsMap.containsKey(name)) {
            return typeArgsMap[name]!!
        }
    }
    return resolver.getTypeArgument(
        type.replaceTypeArgs(resolver, typeArgsMap).createTypeReference(),
        variance,
    )
}

/** Root package comes as <root> instead of "" so we work around it here. */
internal fun KSDeclaration.getNormalizedPackageName(): String {
    return packageName.asString().getNormalizedPackageName()
}

internal fun String.getNormalizedPackageName(): String {
    return if (this == "<root>") {
        ""
    } else {
        this
    }
}

internal fun KSTypeArgument.requireType(): KSType {
    return checkNotNull(type?.resolve()) {
        "KSTypeArgument.type should not have been null, please file a bug. $this"
    }
}

internal fun KSTypeReference.isTypeParameterReference(): Boolean {
    return this.resolve().isTypeParameter()
}

internal fun KSType.isTypeParameter(): Boolean {
    return declaration is KSTypeParameter
}

internal fun KSType.withNullability(nullability: XNullability) =
    when (nullability) {
        XNullability.NULLABLE -> makeNullable()
        XNullability.NONNULL -> makeNotNullable()
        else -> throw IllegalArgumentException("Cannot set KSType nullability to platform")
    }

internal enum class WildcardOverride {
    /** `@JvmSuppressWildcards` or `@JvmSuppressWildcards(true)`. */
    SUPPRESS_WILDCARDS,
    /** `@JvmSuppressWildcards(false)`. */
    FORCE_WILDCARDS,
    /** `@JvmWildcard`. */
    JVM_WILDCARD,
    /** Neither `@JvmSuppressWildcards` nor `@JvmWildcard` is present. */
    NONE;

    val isJvmSuppressWildcards: Boolean
        get() = this == SUPPRESS_WILDCARDS || this == FORCE_WILDCARDS
}

internal fun KSAnnotation.hasQualifiedNameOrAlias(qName: String): Boolean {
    return annotationType.resolve().hasQualifiedNameOrAlias(qName)
}

private fun KSType.hasQualifiedNameOrAlias(qName: String): Boolean {
    return declaration.qualifiedName?.asString() == qName ||
        (declaration as? KSTypeAlias)?.type?.resolve()?.hasQualifiedNameOrAlias(qName) ?: false
}

internal fun KSAnnotated.hasJvmWildcardAnnotation(): Boolean = annotations.any {
    it.isJvmWildcardAnnotation()
}

private fun KSAnnotation.isJvmWildcardAnnotation(): Boolean =
    hasQualifiedNameOrAlias(JvmWildcard::class.java.canonicalName!!)

private fun KSAnnotation.isJvmSuppressWildcardsAnnotation(): Boolean =
    hasQualifiedNameOrAlias(JvmSuppressWildcards::class.java.canonicalName!!)

internal fun Sequence<KSAnnotation>.wildcardOverride(): WildcardOverride =
    asIterable().wildcardOverride()

internal fun Iterable<KSAnnotation>.wildcardOverride(): WildcardOverride {
    var result = WildcardOverride.NONE
    for (ksAnnotation in this) {
        val wildcardOverride = ksAnnotation.wildcardOverride()
        if (wildcardOverride.isJvmSuppressWildcards) {
            return wildcardOverride
        }
        if (wildcardOverride == WildcardOverride.JVM_WILDCARD) {
            result = wildcardOverride
        }
    }
    return result
}

internal fun KSAnnotation.wildcardOverride(): WildcardOverride =
    when {
        isJvmSuppressWildcardsAnnotation() -> {
            val suppress =
                (arguments.firstOrNull { it.name?.asString() == "suppress" }?.value as? Boolean)
                    ?: (arguments.firstOrNull()?.value as? Boolean)
                    ?: true
            if (suppress) {
                WildcardOverride.SUPPRESS_WILDCARDS
            } else {
                WildcardOverride.FORCE_WILDCARDS
            }
        }
        isJvmWildcardAnnotation() -> WildcardOverride.JVM_WILDCARD
        else -> WildcardOverride.NONE
    }

internal fun KSNode.findSuppressWildcardsOverrideInHierarchy(): WildcardOverride {
    val wildcardOverride = (this as? KSAnnotated)?.annotations?.wildcardOverride()
    if (wildcardOverride != null && wildcardOverride.isJvmSuppressWildcards) {
        return wildcardOverride
    }
    return parent?.findSuppressWildcardsOverrideInHierarchy() ?: WildcardOverride.NONE
}

/**
 * Returns the inner arguments for this type.
 *
 * Specifically it excludes outer type args when this type is an inner type.
 *
 * Needed due to https://github.com/google/ksp/issues/2065
 */
val KSType.innerArguments: List<KSTypeArgument>
    get() =
        if (arguments.isNotEmpty()) {
            arguments.subList(0, declaration.typeParameters.size)
        } else {
            emptyList()
        }
