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

import com.google.devtools.ksp.isOpen
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSAnnotation
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Variance
import com.squareup.kotlinpoet.javapoet.JClassName

/**
 * Resolves a Kotlin [KSType] into its [JvmType] representation for Java code generation.
 *
 * This handles three JVM-specific transformations:
 * - Expanding typealiases while preserving type and argument annotations.
 * - Rewriting Kotlin `suspend` function types into `Function(N+1)<..., Continuation<R>, Any>`.
 * - Resolving declaration-site wildcard variance following kotlinc's `TypeMappingMode` and
 *   `KotlinTypeMapper` rules
 *   (https://kotlinlang.org/docs/reference/java-to-kotlin-interop.html#variant-generics).
 *
 * Kotlin-to-Java built-in type mapping, primitive boxing, inline value class unwrapping, and
 * `JTypeName` emission happen afterward in `KSTypeJavaPoetExt.kt`.
 *
 * Note that this is only relevant for JVM type resolution. For Kotlin types, we prefer the variance
 * declared in Kotlin source.
 *
 * Note that this class will eventually be replaced when KSP provides the proper API:
 * https://github.com/google/ksp/issues/717
 */
internal class KSTypeVarianceResolver(private val resolver: Resolver) {
    /**
     * Resolves [type] into its [JvmType] representation (expanding typealiases, rewriting suspend
     * functions, and resolving declaration-site wildcards) for the given [scope].
     *
     * @param type The Kotlin type declared by the user to resolve for JVM.
     * @param scope The [KSTypeVarianceResolverScope] associated with the given type.
     */
    fun resolveJvmType(type: KSType, scope: KSTypeVarianceResolverScope?): JvmType {
        if (scope is KSTypeVarianceResolverScope.SuperType) {
            return resolveSuperType(scope)
        }
        // Convert KSType to JvmType and expand typealiases.
        return expandTypeAliases(type)
            // Rewrite suspend functions into Function(N+1)<..., Continuation<R>, Any>.
            .replaceSuspendFunctionTypes()
            // Resolve declaration-site wildcards based on scope and wildcard annotations.
            .resolveWildcards(scope)
    }

    private fun resolveSuperType(scope: KSTypeVarianceResolverScope.SuperType): JvmType {
        val declaredSuperType =
            expandTypeAliases(scope.declarationType()).replaceSuspendFunctionTypes().let {
                if (scope.needsWildcardResolution) {
                    it.resolveWildcards(TypeMappingMode.SuperType)
                } else {
                    it
                }
            }
        val asMemberOf = scope.asMemberOf ?: return declaredSuperType
        val typeArgs =
            collectAllTypeArguments(resolveJvmType(asMemberOf.originalKSType, asMemberOf.scope))
        return declaredSuperType.substituteTypeArguments(typeArgs)
    }

    /**
     * Maps each type parameter of [jvmType]'s declaration to its resolved argument in [jvmType].
     *
     * - For inner types, also includes type parameters from enclosing outer classes.
     * - For raw Java types, uses each parameter's first upper bound.
     *
     * For example, given `class Outer<A extends Number> { class Inner<B extends Runnable> {} }`:
     * - `Outer<Integer>.Inner<Thread>` -> `{B -> Thread, A -> Integer}`
     * - `Outer.Inner` -> `{B -> Runnable, A -> Number}`
     */
    private fun collectAllTypeArguments(jvmType: JvmType): Map<KSTypeParameter, JvmTypeArgument> {
        val declaration = jvmType.declaration as? KSClassDeclaration ?: return emptyMap()
        if (jvmType.isRaw) {
            // Raw Java types have empty arguments in KSP; fall back to each parameter's first upper
            // bound (e.g. `Bar` in `T extends Bar & Baz`).
            return declaration.allTypeParameters.associateWith { param ->
                JvmTypeArgument(
                    variance = Variance.INVARIANT,
                    typeParam = param,
                    type =
                        expandTypeAliases(
                                param.bounds.firstOrNull()?.resolve() ?: resolver.builtIns.anyType
                            )
                            .replaceSuspendFunctionTypes(),
                )
            }
        }
        return buildMap {
            putAll(declaration.typeParameters.zip(jvmType.arguments))
            jvmType.outerType?.let { putAll(collectAllTypeArguments(it)) }
        }
    }

    private fun JvmType.substituteTypeArguments(
        typeArgs: Map<KSTypeParameter, JvmTypeArgument>
    ): JvmType {
        if (isRaw || typeArgs.isEmpty()) {
            return this
        }
        return copy(
            arguments =
                arguments.mapIndexed { index, arg ->
                    val argType = arg.type ?: return@mapIndexed arg
                    val argDecl = argType.declaration
                    if (argDecl is KSTypeParameter) {
                        val resolvedArg = typeArgs[argDecl] ?: return@mapIndexed arg
                        resolvedArg.copy(
                            variance = arg.variance.combineWith(resolvedArg.variance),
                            typeParam = declaration.typeParameters[index],
                        )
                    } else {
                        arg.copy(type = argType.substituteTypeArguments(typeArgs))
                    }
                },
            outerType = outerType?.substituteTypeArguments(typeArgs),
        )
    }

    /** Converts [type] into an immutable [JvmType] tree while expanding typealiases. */
    private fun expandTypeAliases(
        type: KSType,
        typeAliasArgs: Map<KSTypeParameter, JvmTypeArgument> = emptyMap(),
        extraAnnotations: List<KSAnnotation> = emptyList(),
    ): JvmType {
        // Avoid KSType.replace and Resolver.getTypeArgument because those KSP APIs drop
        // annotations (such as @JvmSuppressWildcards and @JvmWildcard) needed during wildcard
        // resolution.
        val mergedAnnotations = extraAnnotations + type.annotations.toList()
        val declaration = type.declaration
        if (declaration is KSTypeAlias) {
            return expandTypeAlias(declaration, type, typeAliasArgs, mergedAnnotations)
        }
        if (declaration is KSTypeParameter) {
            typeAliasArgs[declaration]?.type?.let { substituted ->
                return substituted.withAnnotations(mergedAnnotations)
            }
        }
        val raw = type.isError || type.isRawType(resolver)
        if (raw || declaration !is KSClassDeclaration) {
            return JvmType(
                declaration = declaration,
                arguments = emptyList(),
                annotations = mergedAnnotations,
                isRaw = raw,
            )
        }
        return type
            .typeArgumentsByDeclaration(resolver)
            .entries
            .fold(null as JvmType?) { outerJvmType, (decl, args) ->
                JvmType(
                    declaration = decl,
                    arguments =
                        decl.typeParameters.zip(args).map { (param, arg) ->
                            expandTypeArgument(param, arg, typeAliasArgs)
                        },
                    annotations = emptyList(),
                    isRaw = false,
                    outerType = outerJvmType,
                )
            }!!
            .copy(
                annotations = mergedAnnotations,
                isSuspendFunctionType = type.isSuspendFunctionType,
            )
    }

    private fun expandTypeAlias(
        alias: KSTypeAlias,
        type: KSType,
        typeAliasArgs: Map<KSTypeParameter, JvmTypeArgument>,
        annotations: List<KSAnnotation>,
    ): JvmType {
        val expandedAliasArgs =
            alias.typeParameters.zip(type.arguments).associate { (param, arg) ->
                param to expandTypeArgument(param, arg, typeAliasArgs)
            }
        return expandTypeAliases(
            type = alias.type.resolve(),
            typeAliasArgs = expandedAliasArgs,
            extraAnnotations = annotations + alias.type.annotations.toList(),
        )
    }

    private fun expandTypeArgument(
        param: KSTypeParameter,
        arg: KSTypeArgument,
        typeAliasArgs: Map<KSTypeParameter, JvmTypeArgument>,
    ): JvmTypeArgument {
        if (arg.variance == Variance.STAR) {
            return JvmTypeArgument.STAR
        }
        val argAnnotations = arg.annotations.toList() + arg.type?.annotations.orEmpty()
        val resolved = arg.type?.resolve()
        val substituted = (resolved?.declaration as? KSTypeParameter)?.let { typeAliasArgs[it] }
        return substituted?.copy(
            variance = arg.variance.takeIf { it != Variance.INVARIANT } ?: substituted.variance,
            typeParam = param,
            type = substituted.type?.withAnnotations(argAnnotations + resolved.annotations),
        )
            ?: JvmTypeArgument(
                variance = arg.variance,
                typeParam = param,
                type = resolved?.let { expandTypeAliases(it, typeAliasArgs, argAnnotations) },
            )
    }

    private fun JvmType.replaceSuspendFunctionTypes(): JvmType {
        if (isRaw) {
            return this
        }
        val newArgs = arguments.map { arg ->
            arg.type?.let { arg.copy(type = it.replaceSuspendFunctionTypes()) } ?: arg
        }
        val newOuter = outerType?.replaceSuspendFunctionTypes()
        if (isSuspendFunctionType && newArgs.isNotEmpty()) {
            expandSuspendFunctionType(declaration, newArgs, annotations)?.let {
                return it
            }
        }
        return copy(arguments = newArgs, outerType = newOuter)
    }

    /**
     * Rewrites a Kotlin `suspend` function type `(P1, ..., Pn) -> R` into its JVM
     * `Function(N+1)<P1, ..., Pn, Continuation<R>, Any>` [JvmType] while preserving annotations on
     * the return type argument for wildcard resolution.
     *
     * Returns `null` if the JVM `Function` or `Continuation` declaration cannot be resolved (for
     * example, on non-JVM targets).
     */
    private fun expandSuspendFunctionType(
        declaration: KSDeclaration,
        innerArgs: List<JvmTypeArgument>,
        annotations: List<KSAnnotation>,
    ): JvmType? {
        val classDeclaration = declaration as? KSClassDeclaration ?: return null
        val functionFQN =
            (classDeclaration.asJTypeName(resolver) as? JClassName)?.canonicalName() ?: return null
        val functionDecl = resolver.findClass(functionFQN) ?: return null
        val continuationDecl = resolver.findClass("kotlin.coroutines.Continuation") ?: return null
        if (
            functionDecl.typeParameters.size != innerArgs.size + 1 ||
                continuationDecl.typeParameters.size != 1
        ) {
            return null
        }
        val anyType =
            JvmType(
                declaration = resolver.builtIns.anyType.declaration,
                arguments = emptyList(),
                annotations = emptyList(),
                isRaw = false,
            )
        // Match kotlinc's AbstractTypeMapper.mapSuspendFunctionType: each suspend argument is
        // passed as INVARIANT (replacing star projections with Any?) to Function(N+1) and
        // Continuation<in T>.
        val continuationArg =
            JvmTypeArgument(
                variance = Variance.INVARIANT,
                typeParam = continuationDecl.typeParameters.single(),
                type = innerArgs.last().type ?: anyType,
            )
        val continuationType =
            JvmType(
                declaration = continuationDecl,
                arguments = listOf(continuationArg),
                annotations = emptyList(),
                isRaw = false,
            )
        val newArgs = buildList {
            innerArgs.dropLast(1).forEachIndexed { i, arg ->
                add(
                    JvmTypeArgument(
                        variance = Variance.INVARIANT,
                        typeParam = functionDecl.typeParameters[i],
                        type = arg.type ?: anyType,
                    )
                )
            }
            add(
                JvmTypeArgument(
                    variance = Variance.INVARIANT,
                    typeParam = functionDecl.typeParameters[innerArgs.size - 1],
                    type = continuationType,
                )
            )
            add(
                JvmTypeArgument(
                    variance = Variance.INVARIANT,
                    typeParam = functionDecl.typeParameters[innerArgs.size],
                    type = anyType,
                )
            )
        }
        return JvmType(
            declaration = functionDecl,
            arguments = newArgs,
            annotations = annotations,
            isRaw = false,
        )
    }

    private fun JvmType.resolveWildcards(scope: KSTypeVarianceResolverScope?): JvmType {
        if (isRaw || scope == null || !scope.needsWildcardResolution) {
            return this
        }
        return if (hasTypeVariables(scope.declarationType())) {
            // If the associated declared type contains type variables that were resolved, e.g.
            // using "asMemberOf", then it has special rules about how to resolve the types.
            val declType = expandTypeAliases(scope.declarationType()).replaceSuspendFunctionTypes()
            getJavaWildcardWithTypeVariables(
                declarationType =
                    declType.resolveWildcards(TypeMappingMode.forType(declType, scope)),
                scope = scope,
            )
        } else {
            resolveWildcards(TypeMappingMode.forType(this, scope))
        }
    }

    private fun hasTypeVariables(type: KSType?, stack: List<KSType> = emptyList()): Boolean {
        if (type == null || type.isError || stack.contains(type)) {
            return false
        }
        return type.isTypeParameter() ||
            type.arguments.any { hasTypeVariables(it.type?.resolve(), stack + type) }
    }

    private fun JvmType.resolveWildcards(mode: TypeMappingMode): JvmType =
        copy(
            arguments = arguments.map { it.resolveWildcards(mode) },
            outerType = outerType?.resolveWildcards(mode),
        )

    private fun JvmTypeArgument.resolveWildcards(mode: TypeMappingMode): JvmTypeArgument {
        val argType = type ?: return this
        val argumentMode = mode.withOverride(argType.wildcardOverride())
        val resolvedVariance =
            when {
                typeParamVariance == Variance.INVARIANT -> variance
                argumentMode.wildcardPolicy == WildcardPolicy.SUPPRESS -> Variance.INVARIANT
                variance != Variance.INVARIANT && variance != typeParamVariance -> {
                    // Conflicting declaration-site and use-site variances (e.g. In<out X> or
                    // Out<in X>) are compile errors in valid Kotlin source; kotlinc collapses them
                    // to `*`, which its Variance enum represents as OUT_VARIANCE (COVARIANT).
                    Variance.COVARIANT
                }
                argumentMode.wildcardPolicy == WildcardPolicy.IF_NEEDED &&
                    typeParamVariance == Variance.COVARIANT &&
                    !argType.canHaveSubtypesIgnoringNullability() -> Variance.INVARIANT
                argumentMode.wildcardPolicy == WildcardPolicy.IF_NEEDED &&
                    typeParamVariance == Variance.CONTRAVARIANT &&
                    !argType.canHaveSupertypes() -> Variance.INVARIANT
                else -> typeParamVariance
            }
        return copy(
            type = argType.resolveWildcards(argumentMode.forNestedArguments(effectiveVariance())),
            variance = resolvedVariance,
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
    private fun JvmType.canHaveSubtypesIgnoringNullability(): Boolean {
        val declaration = declaration as? KSClassDeclaration ?: return true
        if (
            declaration.isOpen() ||
                declaration.classKind == ClassKind.ENUM_CLASS ||
                declaration.modifiers.contains(Modifier.SEALED) ||
                declaration.modifiers.contains(Modifier.EXPECT)
        ) {
            return true
        }
        for (argument in generateSequence(this) { it.outerType }.flatMap { it.arguments }) {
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
    private fun JvmType.canHaveSupertypes(): Boolean =
        declaration.qualifiedName?.asString() != "kotlin.Any"

    /**
     * Combines the type parameter's declaration-site variance and this argument's use-site
     * projection, matching kotlinc's `getEffectiveVariance`.
     */
    private fun JvmTypeArgument.effectiveVariance(): Variance =
        when {
            typeParamVariance == Variance.INVARIANT -> variance
            variance == Variance.INVARIANT -> typeParamVariance
            typeParamVariance == variance -> typeParamVariance
            // Conflicting declaration-site and use-site variances (e.g. In<out X> or Out<in X>)
            // are compile errors in valid Kotlin source; kotlinc collapses them to `*`, which
            // its Variance enum represents as OUT_VARIANCE (COVARIANT).
            else -> Variance.COVARIANT
        }

    private fun JvmType.getJavaWildcardWithTypeVariables(
        scope: KSTypeVarianceResolverScope,
        declarationType: JvmType?,
    ): JvmType =
        if (declarationType?.isTypeParameter() == false) {
            copy(
                arguments =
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
                                declArg.typeParamVariance != Variance.INVARIANT ||
                                    declArg.variance != Variance.INVARIANT
                            ) {
                                declArg.variance
                            } else {
                                arg.variance
                            }
                        arg.copy(type = resolvedType, variance = resolvedVariance)
                    },
                outerType =
                    outerType?.getJavaWildcardWithTypeVariables(
                        scope = scope,
                        declarationType = declarationType.outerType,
                    ),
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

    /**
     * Supertype position (matching kotlinc's `TypeMappingMode.SUPER_TYPE`): suppress
     * declaration-site wildcards on immediate type arguments, then force wildcards on nested
     * arguments (matching `TypeMappingMode.GENERIC_ARGUMENT`).
     */
    data object SuperType : TypeMappingMode(WildcardPolicy.SUPPRESS)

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
            SuperType -> ForceWildcards
            is JvmWildcard -> fallbackMode
            WildcardsIfNeeded,
            SuppressWildcards,
            ForceWildcards -> this
        }

    companion object {
        fun forType(type: JvmType, scope: KSTypeVarianceResolverScope): TypeMappingMode {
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
 * Immutable JVM-resolved representation of a [KSType] (with typealiases expanded, suspend functions
 * rewritten, and JVM wildcard variances applied) used as input to JavaPoet `JTypeName` conversion.
 */
internal data class JvmType(
    val declaration: KSDeclaration,
    val arguments: List<JvmTypeArgument>,
    val annotations: List<KSAnnotation>,
    val isRaw: Boolean,
    val isSuspendFunctionType: Boolean = false,
    val outerType: JvmType? = null,
) {
    fun withAnnotations(extra: List<KSAnnotation>): JvmType =
        if (extra.isEmpty()) this else copy(annotations = extra + annotations)

    fun wildcardOverride(): WildcardOverride = annotations.wildcardOverride()

    fun isTypeParameter(): Boolean = declaration is KSTypeParameter
}

internal class JvmTypeArgument
private constructor(
    val variance: Variance,
    val typeParamVariance: Variance,
    val type: JvmType?,
) {
    fun copy(
        variance: Variance = this.variance,
        typeParam: KSTypeParameter? = null,
        type: JvmType? = this.type,
    ): JvmTypeArgument =
        if (this === STAR) {
            STAR
        } else {
            create(
                variance = variance,
                typeParamVariance = typeParam?.variance ?: this.typeParamVariance,
                type = type,
            )
        }

    companion object {
        val STAR =
            JvmTypeArgument(
                variance = Variance.STAR,
                typeParamVariance = Variance.STAR,
                type = null,
            )

        operator fun invoke(
            variance: Variance,
            typeParam: KSTypeParameter,
            type: JvmType?,
        ): JvmTypeArgument =
            create(
                variance = variance,
                typeParamVariance = typeParam.variance,
                type = type,
            )

        private fun create(
            variance: Variance,
            typeParamVariance: Variance,
            type: JvmType?,
        ): JvmTypeArgument =
            if (variance == Variance.STAR) {
                STAR
            } else {
                require(typeParamVariance != Variance.STAR) {
                    "Non-star JvmTypeArgument cannot have Variance.STAR typeParamVariance."
                }
                JvmTypeArgument(
                    variance = variance,
                    typeParamVariance = typeParamVariance,
                    type = type,
                )
            }
    }
}
