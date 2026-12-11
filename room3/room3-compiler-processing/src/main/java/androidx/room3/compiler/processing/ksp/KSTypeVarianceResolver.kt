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

import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.isOpen
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Variance

/**
 * When kotlin generates java code, it has some interesting rules on how variance is handled.
 *
 * https://kotlinlang.org/docs/reference/java-to-kotlin-interop.html#variant-generics
 *
 * This helper class applies that to [KspType] following kotlinc's `TypeMappingMode` and
 * `KotlinTypeMapper` rules.
 *
 * Note that this is only relevant for JVM type resolution. For Kotlin types, we prefer the variance
 * declared in Kotlin source.
 *
 * Note that this class will eventually be replaced when KSP provides the proper API:
 * https://github.com/google/ksp/issues/717
 */
internal class KSTypeVarianceResolver(private val resolver: Resolver) {
    /**
     * @param type The Kotlin type declared by the user on which the variance will be applied.
     * @param scope The [KSTypeVarianceResolverScope] associated with the given type.
     */
    @OptIn(KspExperimental::class)
    fun applyTypeVariance(type: KSType, scope: KSTypeVarianceResolverScope?): KSType {
        if (
            type.isError || resolver.isJavaRawType(type) || scope?.needsWildcardResolution == false
        ) {
            // There's nothing to resolve in this case, so just return the original type.
            return type
        }

        // First wrap types/arguments in our own wrappers so that we can keep track of the original
        // type, which is needed to get annotations.
        return KSTypeWrapper(resolver, type)
            // Next, replace all type aliases with their resolved types
            .replaceTypeAliases()
            // Next, replace all suspend functions with their JVM types.
            .replaceSuspendFunctionTypes()
            // Next, resolve wildcards based on the scope of the type and wildcard annotations.
            .resolveWildcards(scope)
            // Finally, unwrap any delegate types. (Note: as part of resolving wildcards, we wrap
            // types/type arguments in delegates to avoid losing annotation information. However,
            // those delegates may cause issues later if KSP tries to cast the type/argument to a
            // particular implementation, so we unwrap them here.)
            .unwrap()
    }

    private fun KSTypeWrapper.replaceTypeAliases(): KSTypeWrapper {
        return if (declaration is KSTypeAlias) {
                // Note: KSP only gives us access to the type alias through the declaration. This
                // means that any type arguments on the type alias won't be resolved.
                // For example, if we have a type alias, MyAlias<T> = Foo<Bar<T>>, and a property,
                // MyAlias<Baz>, then calling KSTypeAlias#type on the property will give Foo<Bar<T>>
                // rather than Foo<Bar<Baz>>.
                val typeParamNameToTypeArgs =
                    declaration.typeParameters.indices.associate { i ->
                        declaration.typeParameters[i].name.asString() to arguments[i]
                    }
                replaceType(declaration.type.resolve())
                    .replaceTypeArgs(typeParamNameToTypeArgs)
                    .replaceTypeAliases()
            } else {
                this
            }
            .let { it.replace(it.arguments.map { typeArg -> typeArg.replaceTypeAliases() }) }
    }

    private fun KSTypeArgumentWrapper.replaceTypeAliases(): KSTypeArgumentWrapper {
        val type = type ?: return this
        return replace(type.replaceTypeAliases(), variance)
    }

    private fun KSTypeWrapper.replaceTypeArgs(
        typeArgsMap: Map<String, KSTypeArgumentWrapper>
    ): KSTypeWrapper = replace(arguments.map { it.replaceTypeArgs(typeArgsMap) })

    private fun KSTypeArgumentWrapper.replaceTypeArgs(
        typeArgsMap: Map<String, KSTypeArgumentWrapper>
    ): KSTypeArgumentWrapper {
        val type = type ?: return this
        if (type.isTypeParameter()) {
            val name = (type.declaration as KSTypeParameter).name.asString()
            if (typeArgsMap.containsKey(name)) {
                val substituted = typeArgsMap[name]!!
                return replace(
                    newType = substituted.type!!,
                    newVariance = variance,
                    extraAnnotations = substituted.annotations,
                )
            }
        }
        return replace(type.replaceTypeArgs(typeArgsMap), variance)
    }

    private fun KSTypeWrapper.replaceSuspendFunctionTypes(): KSTypeWrapper {
        val newArguments = arguments.map { it.replaceSuspendFunctionTypes() }
        if (!newType.isSuspendFunctionType) {
            return replace(newArguments)
        }
        val newKSType = newType.replaceSuspendFunctionTypes(resolver)
        if (newKSType == null) {
            return replace(newArguments)
        }
        val newType = KSTypeWrapper(resolver, newKSType)
        return replaceType(newKSType)
            .replace(
                buildList {
                    addAll(newArguments.dropLast(1))
                    val originalArg = newArguments.last()
                    val continuationArg = newType.arguments[newType.arguments.lastIndex - 1]
                    add(
                        continuationArg.replace(
                            continuationArg.type!!.replace(
                                continuationArg.type!!.arguments.map {
                                    it.replace(
                                        newType = originalArg.type!!,
                                        newVariance = originalArg.variance,
                                        extraAnnotations = originalArg.annotations,
                                    )
                                }
                            ),
                            continuationArg.variance,
                        )
                    )
                    add(newType.arguments.last())
                }
            )
    }

    private fun KSTypeArgumentWrapper.replaceSuspendFunctionTypes(): KSTypeArgumentWrapper {
        val type = type ?: return this
        return replace(type.replaceSuspendFunctionTypes(), variance)
    }

    private fun KSTypeWrapper.resolveWildcards(scope: KSTypeVarianceResolverScope?) =
        if (scope == null) {
            this
        } else if (hasTypeVariables(scope.declarationType())) {
            // If the associated declared type contains type variables that were resolved, e.g.
            // using "asMemberOf", then it has special rules about how to resolve the types.
            getJavaWildcardWithTypeVariables(
                declarationType =
                    KSTypeWrapper(resolver, scope.declarationType())
                        .replaceTypeAliases()
                        .replaceSuspendFunctionTypes()
                        .let { it.resolveWildcards(TypeMappingMode.forType(it, scope)) },
                scope = scope,
            )
        } else {
            resolveWildcards(TypeMappingMode.forType(this, scope))
        }

    private fun hasTypeVariables(type: KSType?, stack: List<KSType> = emptyList()): Boolean {
        if (type == null || type.isError || stack.contains(type)) {
            return false
        }
        return type.isTypeParameter() ||
            type.arguments.any { hasTypeVariables(it.type?.resolve(), stack + type) }
    }

    private fun KSTypeWrapper.resolveWildcards(mode: TypeMappingMode): KSTypeWrapper =
        replace(arguments.map { it.resolveWildcards(mode) })

    private fun KSTypeArgumentWrapper.resolveWildcards(
        mode: TypeMappingMode
    ): KSTypeArgumentWrapper {
        val argType = type ?: return this
        val argumentMode = mode.withOverride(wildcardOverride())
        val parameterVariance = typeParam.variance
        val resolvedVariance =
            when {
                parameterVariance == Variance.INVARIANT -> variance
                argumentMode.wildcardPolicy == WildcardPolicy.SUPPRESS -> Variance.INVARIANT
                variance != Variance.INVARIANT && variance != parameterVariance -> {
                    // Conflicting declaration-site and use-site variances (e.g. In<out X> or
                    // Out<in X>) are compile errors in valid Kotlin source; kotlinc collapses them
                    // to `*`, which its Variance enum represents as OUT_VARIANCE (COVARIANT).
                    Variance.COVARIANT
                }
                argumentMode.wildcardPolicy == WildcardPolicy.IF_NEEDED &&
                    parameterVariance == Variance.COVARIANT &&
                    !argType.canHaveSubtypesIgnoringNullability() -> Variance.INVARIANT
                argumentMode.wildcardPolicy == WildcardPolicy.IF_NEEDED &&
                    parameterVariance == Variance.CONTRAVARIANT &&
                    !argType.canHaveSupertypes() -> Variance.INVARIANT
                else -> parameterVariance
            }
        return replace(
            newType =
                argType.resolveWildcards(argumentMode.forNestedArguments(effectiveVariance())),
            newVariance = resolvedVariance,
        )
    }

    /**
     * Returns `true` if this type can have subtypes in Java's type system (ignoring nullability,
     * which Java generics erase). When `false`, a covariant wildcard `? extends T` is redundant and
     * simplifies to `T` (e.g. `List<? extends String>` -> `List<String>`).
     *
     * Non-class declarations (such as type parameters) and open, enum (entries can be anonymous
     * subclasses), sealed, or expect classes can have subtypes. Even a final generic class (e.g.
     * `Pair<Number, String>`) can have subtypes if a covariant argument can have subtypes or a
     * contravariant argument can have supertypes.
     */
    private fun KSTypeWrapper.canHaveSubtypesIgnoringNullability(): Boolean {
        val declaration = declaration as? KSClassDeclaration ?: return true
        if (
            declaration.isOpen() ||
                declaration.classKind == ClassKind.ENUM_CLASS ||
                declaration.modifiers.contains(Modifier.SEALED) ||
                declaration.modifiers.contains(Modifier.EXPECT)
        ) {
            return true
        }
        for (argument in arguments) {
            // Star-projected arguments can vary in subtypes.
            val argType = argument.type ?: return true
            val effectiveVariance = argument.effectiveVariance()
            if (
                effectiveVariance == Variance.COVARIANT &&
                    argType.canHaveSubtypesIgnoringNullability()
            ) {
                return true
            }
            if (effectiveVariance == Variance.CONTRAVARIANT && argType.canHaveSupertypes()) {
                return true
            }
        }
        return false
    }

    /**
     * Returns `true` if this type can have supertypes. Only `kotlin.Any` (`java.lang.Object`) has
     * no supertypes, so a contravariant wildcard `? super Object` is redundant and simplifies to
     * `Object`.
     */
    private fun KSTypeWrapper.canHaveSupertypes(): Boolean =
        declaration.qualifiedName?.asString() != "kotlin.Any"

    /**
     * Combines the type parameter's declaration-site variance and this argument's use-site
     * projection, matching kotlinc's `getEffectiveVariance`.
     */
    private fun KSTypeArgumentWrapper.effectiveVariance(): Variance =
        when {
            typeParam.variance == Variance.INVARIANT -> variance
            variance == Variance.INVARIANT -> typeParam.variance
            typeParam.variance == variance -> typeParam.variance
            // Conflicting declaration-site and use-site variances (e.g. In<out X> or Out<in X>)
            // are compile errors in valid Kotlin source; kotlinc collapses them to `*`, which
            // its Variance enum represents as OUT_VARIANCE (COVARIANT).
            else -> Variance.COVARIANT
        }

    private fun KSTypeWrapper.getJavaWildcardWithTypeVariables(
        scope: KSTypeVarianceResolverScope,
        declarationType: KSTypeWrapper?,
    ): KSTypeWrapper =
        if (declarationType?.isTypeParameter() == false) {
            replace(
                declarationType.arguments.indices.map { i ->
                    val arg = arguments[i]
                    val declArg = declarationType.arguments[i]
                    val argType = arg.type ?: return@map arg
                    val resolvedType =
                        argType.getJavaWildcardWithTypeVariables(
                            scope = scope,
                            declarationType = declArg.type,
                        )
                    val resolvedVariance =
                        if (
                            declArg.typeParam.variance != Variance.INVARIANT ||
                                declArg.variance != Variance.INVARIANT
                        ) {
                            declArg.variance
                        } else {
                            arg.variance
                        }
                    arg.replace(resolvedType, resolvedVariance)
                }
            )
        } else {
            // When resolving substituted type variables, the mode depends on how the receiver type
            // was mapped in JVM bytecode: subtypes/supertypes use ForceWildcards (matching
            // kotlinc's TypeMappingMode.GENERIC_ARGUMENT), while types coming from a different
            // member scope (e.g. a method parameter or return type) use ReturnType.
            val innerMode =
                if (scope.asMemberOfScopeOrSelf() == scope) {
                    TypeMappingMode.ForceWildcards
                } else {
                    TypeMappingMode.ReturnType
                }
            // KSP2/FIR merges annotations from the declared type parameter (e.g.
            // `fun foo(t: @JvmSuppressWildcards T)`) and the substituted type argument (e.g.
            // `Sub : Base<@JvmSuppressWildcards List<Number>>`), so `annotations` can contain
            // multiple `@JvmSuppressWildcards` entries even though it is not repeatable. In
            // JVM bytecode, only the substituted type's own annotation affects inner
            // wildcards. Because KSP2 `KSAnnotation` uses reference equality, we compare by
            // `WildcardOverride` and remove one match per inherited override (rather than all
            // matches) so an identical override on the substituted type is still preserved.
            val declOverrides =
                declarationType
                    ?.annotations
                    ?.map { it.wildcardOverride() }
                    ?.filter { it.isJvmSuppressWildcards }
                    .orEmpty()
                    .toMutableList()
            val resolvedMode =
                annotations
                    .map { it.wildcardOverride() }
                    .firstOrNull { it.isJvmSuppressWildcards && !declOverrides.remove(it) }
                    ?.let { innerMode.withOverride(it) } ?: innerMode
            resolveWildcards(resolvedMode)
        }
}

/**
 * Loosely follows kotlinc's `TypeMappingMode`
 * (https://github.com/JetBrains/kotlin/blob/master/core/compiler.common.jvm/src/org/jetbrains/kotlin/load/kotlin/TypeMappingMode.kt),
 * `TypeMappingModeExtensions`
 * (https://github.com/JetBrains/kotlin/blob/master/compiler/backend.common.jvm/src/org/jetbrains/kotlin/load/kotlin/TypeMappingModeExtensions.kt),
 * and `KotlinTypeMapper`
 * (https://github.com/JetBrains/kotlin/blob/master/compiler/backend/src/org/jetbrains/kotlin/codegen/state/KotlinTypeMapper.kt)
 * for declaration-site wildcard variance resolution.
 */
private sealed class TypeMappingMode(val wildcardPolicy: WildcardPolicy) {
    /** Val or return position: suppress wildcards unless in a contravariant argument. */
    data object ReturnType : TypeMappingMode(WildcardPolicy.SUPPRESS)

    /** Var or parameter position: emit wildcards if needed unless in an invariant argument. */
    data object ValueParameter : TypeMappingMode(WildcardPolicy.IF_NEEDED)

    /** Contravariant argument of a return type: emit wildcards if needed for the subtree. */
    data object WildcardsIfNeeded : TypeMappingMode(WildcardPolicy.IF_NEEDED)

    /** `@JvmSuppressWildcards(true)`: suppress declaration-site wildcards for the subtree. */
    data object SuppressWildcards : TypeMappingMode(WildcardPolicy.SUPPRESS)

    /**
     * `@JvmSuppressWildcards(false)` or kotlinc's `TypeMappingMode.GENERIC_ARGUMENT`: force
     * declaration-site wildcards (even on final types and `Any`).
     */
    data object ForceWildcards : TypeMappingMode(WildcardPolicy.FORCE)

    /** `@JvmWildcard`: force a wildcard on this argument only, then revert to [fallbackMode]. */
    class JvmWildcard(val fallbackMode: TypeMappingMode) : TypeMappingMode(WildcardPolicy.FORCE)

    /** Returns the mode after applying a type argument's wildcard annotation override. */
    fun withOverride(wildcardOverride: WildcardOverride): TypeMappingMode =
        when (wildcardOverride) {
            WildcardOverride.SUPPRESS_WILDCARDS -> SuppressWildcards
            WildcardOverride.FORCE_WILDCARDS -> ForceWildcards
            WildcardOverride.JVM_WILDCARD -> JvmWildcard(fallbackMode = this)
            WildcardOverride.NONE -> this
        }

    /**
     * Returns the mode for nested type arguments inside a type argument with [effectiveVariance].
     */
    fun forNestedArguments(effectiveVariance: Variance): TypeMappingMode =
        when (this) {
            ReturnType ->
                if (effectiveVariance == Variance.CONTRAVARIANT) WildcardsIfNeeded else this
            ValueParameter -> if (effectiveVariance == Variance.INVARIANT) ReturnType else this
            is JvmWildcard -> fallbackMode
            WildcardsIfNeeded,
            SuppressWildcards,
            ForceWildcards -> this
        }

    companion object {
        fun forType(type: KSTypeWrapper, scope: KSTypeVarianceResolverScope): TypeMappingMode {
            // Fall back to the enclosing scope if the type itself has no @JvmSuppressWildcards.
            val wildcardOverride =
                type.wildcardOverride().takeIf { it.isJvmSuppressWildcards }
                    ?: scope.suppressWildcardsOverride
            return when (wildcardOverride) {
                WildcardOverride.SUPPRESS_WILDCARDS -> SuppressWildcards
                WildcardOverride.FORCE_WILDCARDS -> ForceWildcards
                // @JvmWildcard only applies to type arguments, so treat it the same as NONE here.
                WildcardOverride.JVM_WILDCARD,
                WildcardOverride.NONE ->
                    if (scope.isValOrReturnType()) ReturnType else ValueParameter
            }
        }
    }
}

private enum class WildcardPolicy {
    SUPPRESS,
    IF_NEEDED,
    FORCE,
}

/**
 * A wrapper for creating a new [KSType] that allows arguments of type [KSTypeArgumentWrapper].
 *
 * Note: This wrapper acts similar to [KSType#replace(KSTypeArgument)]. However, we can't call
 * [KSType#replace(KSTypeArgument)] directly when using [KSTypeArgumentWrapper] or we'll get an
 * [IllegalStateException] since KSP tries to cast to its own implementation of [KSTypeArgument].
 */
private class KSTypeWrapper(
    val resolver: Resolver,
    val originalType: KSType,
    val annotations: List<KSAnnotation> = originalType.annotations.toList(),
    val newType: KSType = originalType,
    val newTypeArguments: List<KSTypeArgumentWrapper>? = null,
) {
    val declaration = newType.declaration

    @OptIn(KspExperimental::class)
    val arguments: List<KSTypeArgumentWrapper> by lazy {
        if (resolver.isJavaRawType(newType)) {
            return@lazy emptyList()
        }
        newTypeArguments
            ?: newType.innerArguments.indices.map { i ->
                KSTypeArgumentWrapper(
                    originalTypeArg = newType.innerArguments[i],
                    typeParam = newType.declaration.typeParameters[i],
                    resolver = resolver,
                )
            }
    }

    fun replaceType(newType: KSType): KSTypeWrapper =
        copy(
            newType = newType,
            newTypeArguments = null,
            annotations = annotations + newType.annotations,
        )

    fun replace(newTypeArguments: List<KSTypeArgumentWrapper>) =
        copy(newTypeArguments = newTypeArguments)

    fun copy(
        originalType: KSType = this.originalType,
        annotations: List<KSAnnotation> = this.annotations,
        newType: KSType = this.newType,
        newTypeArguments: List<KSTypeArgumentWrapper>? = this.newTypeArguments,
    ) =
        KSTypeWrapper(
            resolver = resolver,
            originalType = originalType,
            annotations = annotations,
            newType = newType,
            newTypeArguments = newTypeArguments,
        )

    fun wildcardOverride(): WildcardOverride = annotations.wildcardOverride()

    fun isTypeParameter() = originalType.isTypeParameter()

    fun unwrap(): KSType {
        val newArgs = arguments.map { it.unwrap() }
        return newType.replace(
            newType.arguments.mapIndexed { index, oldArg ->
                if (index < newArgs.size) {
                    newArgs[index]
                } else {
                    oldArg
                }
            }
        )
    }

    override fun toString() = buildString {
        if (originalType.annotations.toList().isNotEmpty()) {
            append("${originalType.annotations.toList()} ")
        }
        append(newType.declaration.simpleName.asString())
        if (arguments.isNotEmpty()) {
            append("<${arguments.joinToString(", ")}>")
        }
    }
}

/**
 * A wrapper for creating a new [KSTypeArgument] that delegates to the original argument for
 * annotations.
 *
 * Note: This wrapper acts similar to [Resolver#getTypeArgument(KSTypeReference, Variance)].
 * However, we can't call [Resolver#getTypeArgument(KSTypeReference, Variance)] directly because
 * we'll lose information about annotations (e.g. `@JvmSuppressWildcards`) that were on the original
 * type argument.
 */
private class KSTypeArgumentWrapper(
    val originalTypeArg: KSTypeArgument,
    val annotations: List<KSAnnotation> =
        originalTypeArg.annotations.toList() +
            (originalTypeArg.type?.annotations?.toList() ?: emptyList()),
    val newType: KSTypeWrapper? = null,
    val resolver: Resolver,
    val typeParam: KSTypeParameter,
    val variance: Variance = originalTypeArg.variance,
) {
    val type: KSTypeWrapper? by lazy {
        if (variance == Variance.STAR || originalTypeArg.type == null) {
            // Return null for star projections, otherwise we'll end up in an infinite loop.
            return@lazy null
        }
        newType ?: KSTypeWrapper(resolver, originalTypeArg.type!!.resolve())
    }

    fun replace(
        newType: KSTypeWrapper,
        newVariance: Variance,
        extraAnnotations: List<KSAnnotation> = emptyList(),
    ) =
        copy(
            newType = newType,
            variance = newVariance,
            annotations = annotations + extraAnnotations + newType.annotations,
        )

    fun copy(
        originalTypeArg: KSTypeArgument = this.originalTypeArg,
        annotations: List<KSAnnotation> = this.annotations,
        newType: KSTypeWrapper? = this.newType,
        typeParam: KSTypeParameter = this.typeParam,
        variance: Variance = this.variance,
    ) =
        KSTypeArgumentWrapper(
            resolver = resolver,
            originalTypeArg = originalTypeArg,
            annotations = annotations,
            newType = newType,
            typeParam = typeParam,
            variance = variance,
        )

    fun wildcardOverride(): WildcardOverride =
        (annotations + (type?.annotations ?: emptyList())).wildcardOverride()

    fun unwrap(): KSTypeArgument {
        val unwrappedType = type?.unwrap()
        return if (unwrappedType == null || unwrappedType.isError) {
            originalTypeArg
        } else {
            resolver.getTypeArgument(unwrappedType.createTypeReference(), variance)
        }
    }

    override fun toString() = buildString {
        if (originalTypeArg.annotations.toList().isNotEmpty()) {
            append("${originalTypeArg.annotations.toList()} ")
        }
        append(
            when (variance) {
                Variance.INVARIANT -> "$type"
                Variance.CONTRAVARIANT -> "in $type"
                Variance.COVARIANT -> "out $type"
                Variance.STAR -> "*"
            }
        )
    }
}
