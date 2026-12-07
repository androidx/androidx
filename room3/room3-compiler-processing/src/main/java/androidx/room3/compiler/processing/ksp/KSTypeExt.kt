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
import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSNode
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.Nullability
import com.google.devtools.ksp.symbol.Variance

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
 * Combines this outer variance with an [inner] substituted argument variance.
 *
 * Returns [inner] when this variance is invariant or matches [inner], this variance when [inner] is
 * invariant, and [Variance.STAR] when projections conflict or either variance is [Variance.STAR].
 */
internal fun Variance.combineWith(inner: Variance): Variance =
    when {
        this == Variance.INVARIANT || this == inner -> inner
        inner == Variance.INVARIANT -> this
        else -> Variance.STAR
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

/**
 * Returns `true` if this type is a raw Java type or an unparameterized generic type built without
 * type arguments (for example, KSP2's `KSAnnotationResolvedImpl.annotationType` and
 * `KSAnnotationJavaImpl.annotationType` call `buildClassType(classId)` without type arguments even
 * for generic Kotlin annotation classes; see https://github.com/google/ksp/issues/3364).
 */
@OptIn(KspExperimental::class)
internal fun KSType.isRawType(resolver: Resolver): Boolean =
    resolver.isJavaRawType(this) || (arguments.isEmpty() && declaration.typeParameters.isNotEmpty())

/**
 * Maps a non-raw class type's enclosing inner-class declarations and its own declaration to each
 * declaration's slice of [KSType.arguments], ordered from outermost to innermost.
 *
 * Slices [KSType.arguments] directly instead of calling `outerDecl.asType(remainingArgs)` because
 * KSP2's `asType` validates non-empty arguments against `asStarProjectedType()`, which stops at
 * `Origin.JAVA` inner classes (where `Modifier.INNER` is omitted) and returns `KSErrorType` for 3+
 * level Java source inner classes.
 *
 * Fails on error or raw types because KSP leaves [KSType.arguments] empty for raw types; callers
 * must check [KSType.isError] and [KSType.isRawType] first.
 *
 * For example, given `class Grand<A> { inner class Mid { inner class Deep<C> } }`:
 * - `Grand<String>.Mid.Deep<Int>` -> `{Grand: [String], Mid: [], Deep: [Int]}`
 * - `Grand<String>` -> `{Grand: [String]}`
 */
internal fun KSType.typeArgumentsByDeclaration(
    resolver: Resolver
): Map<KSClassDeclaration, List<KSTypeArgument>> {
    val classDecl = declaration as? KSClassDeclaration ?: return emptyMap()
    require(!isError) { "Cannot split type arguments for error type $this." }
    // KSP leaves arguments empty for raw types, so callers must handle raw types first
    // (https://github.com/google/ksp/issues/3358).
    require(!isRawType(resolver)) {
        "Cannot split type arguments for raw type $this; check isRawType() first."
    }
    val allParams = classDecl.allTypeParameters
    // TODO: Remove the `classDecl.typeParameters.size` allowance once
    // https://github.com/google/ksp/issues/3357 is fixed. `asType(emptyList())` only fills
    // `classDecl.typeParameters` and omits outer class type arguments.
    check(arguments.size == allParams.size || arguments.size == classDecl.typeParameters.size) {
        "Expected ${allParams.size} (or ${classDecl.typeParameters.size}) type arguments for " +
            "$this, got ${arguments.size}"
    }
    return buildMap { collectTypeArguments(classDecl, arguments) }
}

private fun MutableMap<KSClassDeclaration, List<KSTypeArgument>>.collectTypeArguments(
    declaration: KSClassDeclaration,
    remainingArgs: List<KSTypeArgument>,
) {
    val paramCount = declaration.typeParameters.size
    val ownArgs =
        if (remainingArgs.isEmpty() && paramCount > 0) {
            // TODO: Remove once https://github.com/google/ksp/issues/3357 is fixed.
            // `asType(emptyList())` omits outer type arguments; calling it per enclosing
            // declaration supplies its own type parameters without triggering the
            // `asStarProjectedType()` arity check.
            declaration.asType(emptyList()).innerArguments
        } else {
            remainingArgs.subList(0, paramCount)
        }
    val outerArgs =
        if (remainingArgs.isEmpty()) {
            emptyList()
        } else {
            remainingArgs.subList(paramCount, remainingArgs.size)
        }
    // Recurse before inserting so entries are ordered outermost to innermost.
    declaration.outerDeclaration?.let { collectTypeArguments(it, outerArgs) }
    put(declaration, ownArgs)
}
