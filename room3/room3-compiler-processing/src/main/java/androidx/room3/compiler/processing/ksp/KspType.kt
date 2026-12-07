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

import androidx.room3.compiler.codegen.XTypeName
import androidx.room3.compiler.processing.XEquality
import androidx.room3.compiler.processing.XNullability
import androidx.room3.compiler.processing.XType
import androidx.room3.compiler.processing.XTypeArgument
import androidx.room3.compiler.processing.isArray
import androidx.room3.compiler.processing.tryBox
import androidx.room3.compiler.processing.tryUnbox
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeArgument
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.Nullability
import com.google.devtools.ksp.symbol.Variance
import com.squareup.javapoet.TypeName
import com.squareup.kotlinpoet.javapoet.JTypeName
import com.squareup.kotlinpoet.javapoet.KTypeName
import kotlin.reflect.KClass

/**
 * XType implementation for KSP type.
 *
 * It might be initialized with a [KSTypeReference] or [KSType] depending on the call point.
 *
 * We don't necessarily have a [KSTypeReference] (e.g. if we are getting it from an element).
 * Similarly, we may not be able to get a [KSType] (e.g. if it resolves to error).
 */
internal abstract class KspType(
    env: KspProcessingEnv,
    /** The original KSType (can be a type alias). */
    val originalKSType: KSType,
    /** Type resolver to convert KSType into its JVM representation. */
    val scope: KSTypeVarianceResolverScope?,
    val knownTypeName: Lazy<XTypeName>? = null,
) : KspAnnotated(env), XType, XEquality {
    val ksType by lazy {
        if (originalKSType.declaration is KSTypeAlias) {
            originalKSType.replaceTypeAliases(env.resolver)
        } else {
            originalKSType
        }
    }

    override val rawType by lazy { KspRawType(this) }

    final override val typeName: TypeName by lazy { asTypeName().java }

    override fun asTypeName() = knownTypeName?.value ?: xTypeName

    /**
     * A Kotlin type might have a slightly different type in JVM vs Kotlin due to wildcards. The
     * [XTypeName] represents those differences as [JTypeName] and [KTypeName], respectively.
     */
    private val xTypeName: XTypeName by lazy {
        XTypeName(resolveJTypeName(), resolveKTypeName(), nullability)
    }

    protected open fun resolveJTypeName(): JTypeName =
        originalKSType.asJTypeName(env.resolver, scope)

    protected open fun resolveKTypeName() = ksType.asKTypeName(env.resolver)

    override val nullability by lazy {
        when (ksType.nullability) {
            Nullability.NULLABLE -> XNullability.NULLABLE
            Nullability.NOT_NULL -> XNullability.NONNULL
            else -> XNullability.UNKNOWN
        }
    }

    override val superTypes: List<XType> by lazy {
        val declaration = ksType.declaration as? KSClassDeclaration
        val resolvedTypeArguments = collectAllTypeArguments(ksType)
        val superTypes =
            declaration
                ?.superTypes
                ?.map {
                    env.wrap(
                            ksType = resolveTypeArguments(it.resolve(), resolvedTypeArguments),
                            allowPrimitives = false,
                        )
                        .copyWithScope(
                            KSTypeVarianceResolverScope.SuperType(
                                subDeclaration = declaration,
                                superTypeRef = it,
                                asMemberOf = this,
                            )
                        )
                        .makeNonNullable()
                }
                ?.toList() ?: emptyList()
        val (errorSuperTypes, validSuperTypes) = superTypes.partition { it.isError() }
        val (validSuperClasses, validSuperInterfaces) =
            validSuperTypes.partition { it.typeElement?.isClass() == true }
        val superClass =
            when (validSuperClasses.size) {
                0 -> {
                    val anyTypeElement = env.requireTypeElement(Any::class)
                    if (typeElement == anyTypeElement) {
                        // The only case where we don't have a superclass is if the current type is
                        // Any / Object.
                        null
                    } else if (typeElement?.isClass() == true && errorSuperTypes.isNotEmpty()) {
                        // If this is a class with no valid superclass, use the first error type as
                        // the super class to match javac's Types#directSupertypes() implementation.
                        // (Technically, we can't guarantee that the first error type is actually a
                        // super class, but it's as good as we can get until
                        // https://github.com/google/ksp/issues/1443 is fixed).
                        errorSuperTypes.first()
                    } else {
                        // Return Any / Object when there's no explicit super class specified on the
                        // class/interface and no error types. This matches javac's
                        // Types#directSupertypes().
                        anyTypeElement.type
                    }
                }
                1 -> validSuperClasses.single()
                else ->
                    error(
                        "There are multiple valid super classes defined in " +
                            "${typeElement?.qualifiedName}: " +
                            "${validSuperClasses.map { it.typeElement?.qualifiedName }}"
                    )
            }
        buildList {
            // Per documentation, always return the class before the interfaces.
            superClass?.let { add(it) }
            addAll(validSuperInterfaces)
        }
    }

    /**
     * Maps each type parameter of [type]'s declaration to its resolved type argument in [type].
     *
     * - For inner types, also includes type parameters from enclosing outer classes.
     * - For raw Java types, uses each parameter's first upper bound.
     *
     * For example, given `class Outer<A extends Number> { class Inner<B extends Runnable> {} }`:
     * - `Outer<Integer>.Inner<Thread>` -> `{B -> Thread, A -> Integer}`
     * - `Outer.Inner` -> `{B -> Runnable, A -> Number}`
     */
    private fun collectAllTypeArguments(type: KSType): Map<KSTypeParameter, KSTypeArgument> {
        val declaration = type.declaration as? KSClassDeclaration ?: return emptyMap()
        val allTypeParameters = declaration.allTypeParameters
        if (type.isRawType(env.resolver)) {
            // Raw Java types have empty arguments in KSP; fall back to each parameter's first upper
            // bound (e.g. `Bar` in `T extends Bar & Baz`).
            return allTypeParameters.associateWith { parameter ->
                env.resolver.getTypeArgument(
                    parameter.bounds.firstOrNull()
                        ?: env.resolver.builtIns.anyType.createTypeReference(),
                    Variance.INVARIANT,
                )
            }
        }
        // TODO: Remove the `declaration.typeParameters.size` allowance once
        // https://github.com/google/ksp/issues/3357 is fixed. Unlike resolved KSTypes and
        // `asStarProjectedType()`, `asType(emptyList())` builds a KSType whose `arguments` only
        // contain `declaration.typeParameters` and omit outer type parameters, leaving outer
        // parameters unmapped (self-referencing).
        check(
            type.arguments.size == allTypeParameters.size ||
                type.arguments.size == declaration.typeParameters.size
        ) {
            "Expected ${allTypeParameters.size} (or ${declaration.typeParameters.size}) type " +
                "arguments for $type, got ${type.arguments.size}"
        }
        return allTypeParameters.zip(type.arguments).toMap()
    }

    /**
     * Substitutes this type's resolved arguments into an unsubstituted supertype.
     *
     * KSP only exposes [KSClassDeclaration.superTypes], which contains type variables (e.g. the
     * supertype of `class Foo<T> : Bar<T>` is `Bar<T>`). Because KSP has no API for resolved
     * supertypes on a [KSType] (e.g. the supertype of a resolved type `Foo<String>` should return
     * `Bar<String>`), this method computes the resolved supertype manually.
     */
    private fun resolveTypeArguments(
        type: KSType,
        resolvedTypeArguments: Map<KSTypeParameter, KSTypeArgument>,
        stack: List<KSType> = emptyList(),
    ): KSType {
        // Return early when `type.arguments` is empty: KSP2's `KSType.replace(emptyList())`
        // rebuilds a regular class type and drops Java rawness (flipping `isJavaRawType` to false),
        // and non-generic types need no substitution.
        if (resolvedTypeArguments.isEmpty() || type.arguments.isEmpty()) {
            return type
        }
        // Use KSDeclaration.allTypeParameters to align with KSType.arguments, which flattens inner
        // and outer arguments into a single list.
        val typeParameters = type.declaration.allTypeParameters
        return type.replace(
            type.arguments
                .mapIndexed { index, argument ->
                    val argType = argument.type?.resolve() ?: return@mapIndexed argument
                    val argDeclaration = argType.declaration
                    if (argDeclaration is KSTypeParameter) {
                        // If this is a type parameter, replace it with the resolved type argument.
                        val resolvedArg =
                            resolvedTypeArguments[argDeclaration] ?: return@mapIndexed argument
                        // Combine any use-site projection on the supertype with the substituted
                        // argument's projection, then normalize against the target parameter's
                        // declaration-site variance (conflicting projections collapse to `*`, and
                        // redundant matching projections like `List<out String>` collapse to
                        // invariant `List<String>`). Reuse `resolvedArg` when its variance is
                        // unchanged to avoid unnecessary wrapping.
                        val declVariance =
                            typeParameters.getOrNull(index)?.variance ?: Variance.INVARIANT
                        val combinedVariance =
                            argument.variance.combineWith(resolvedArg.variance).let { combined ->
                                when {
                                    declVariance.combineWith(combined) == Variance.STAR ->
                                        Variance.STAR
                                    declVariance == combined -> Variance.INVARIANT
                                    else -> combined
                                }
                            }
                        if (combinedVariance == resolvedArg.variance) {
                            resolvedArg
                        } else {
                            env.resolver.getTypeArgument(
                                typeRef = resolvedArg.type ?: argument.type!!,
                                variance = combinedVariance,
                            )
                        }
                    } else if (argType.arguments.isNotEmpty() && !stack.contains(argType)) {
                        // If this is a type with arguments, the arguments may contain a type
                        // parameter, e.g. Foo<T>, so try to resolve the type and then convert to a
                        // type argument.
                        env.resolver.getTypeArgument(
                            typeRef =
                                resolveTypeArguments(
                                        type = argType,
                                        resolvedTypeArguments = resolvedTypeArguments,
                                        stack = stack + argType,
                                    )
                                    .createTypeReference(),
                            variance = argument.variance,
                        )
                    } else {
                        argument
                    }
                }
                .toList()
        )
    }

    override val typeElement by lazy {
        // Array types don't have an associated type element (only the componentType does), so
        // return null.
        if (isArray()) {
            return@lazy null
        }

        // If this is a primitive, return null for consistency since primitives normally imply
        // that there isn't an associated type element.
        if (this is KspPrimitiveType) {
            return@lazy null
        }

        val declaration = ksType.declaration as? KSClassDeclaration
        declaration?.let { env.wrapClassDeclarationForNonEnumEntry(it) }
    }

    override val typeArguments: List<XTypeArgument> by lazy {
        if (ksType.isRawType(env.resolver)) {
            emptyList()
        } else {
            val typeArguments = ksType.innerArguments.map { env.wrap(it) }
            if (ksType.isSuspendFunctionType || typeElement?.isValueClass() == true) {
                // For inline value and suspend function types the Java and Kotlin TypeName isn't
                // guaranteed to be the same shape. For example, SuspendFunction1<P1, R> translates
                // to Function2<P1, Continuation<R>, Object> in Java. Similarly, an inline value
                // class, e.g. Foo<T>, can map to many types with different shapes, e.g. T. In these
                // cases we just avoid calculating and setting the knownTypeName.
                return@lazy typeArguments
            }
            val typeArgumentNames = asTypeName().typeArguments
            checkNotNull(typeArgumentNames) {
                """
                The TypeName for Java and Kotlin have mismatching type argument sizes:
                    XTypeName: ${asTypeName()}.
                """
                    .trimIndent()
            }
            check(typeArgumentNames.size == typeArguments.size) {
                """
                The KSType and XTypeName have mismatching type argument sizes:
                    KSType (${typeArguments.size}): $typeArguments
                    XTypeName (${typeArgumentNames.size}): $typeArgumentNames
                """
                    .trimIndent()
            }
            typeArguments.mapIndexed { index, typeArgument ->
                typeArgument.copyWithKnownTypeName { typeArgumentNames[index] }
            }
        }
    }

    override fun isAssignableFrom(other: XType): Boolean {
        check(other is KspType)
        return ksType.isAssignableFrom(other.ksType)
    }

    override fun isError(): Boolean {
        return ksType.isError
    }

    override fun defaultValue(): String {
        // NOTE: this does not match the java implementation though it is probably more correct for
        // kotlin.
        if (ksType.nullability == Nullability.NULLABLE) {
            return "null"
        }
        val builtIns = env.resolver.builtIns
        return when (ksType) {
            builtIns.booleanType -> "false"
            builtIns.byteType,
            builtIns.shortType,
            builtIns.intType,
            builtIns.charType -> "0"
            builtIns.longType -> "0L"
            builtIns.floatType -> "0f"
            builtIns.doubleType -> "0.0"
            else -> "null"
        }
    }

    override val ksAnnotations = ksType.annotations

    override fun isNone(): Boolean {
        // even void is converted to Unit so we don't have none type in KSP
        // see: KspTypeTest.noneType
        return false
    }

    override fun isTypeOf(other: KClass<*>): Boolean {
        // closest to what MoreTypes#isTypeOf does.
        // accept both boxed and unboxed because KClass.java for primitives wrappers will always
        // give the primitive (e.g. kotlin.Int::class.java is int)
        return rawType.typeName.tryBox().toString() == other.java.canonicalName ||
            rawType.typeName.tryUnbox().toString() == other.java.canonicalName
    }

    override fun isSameType(other: XType): Boolean {
        check(other is KspType)
        if (nullability == XNullability.UNKNOWN || other.nullability == XNullability.UNKNOWN) {
            // if one the nullabilities is unknown, it is coming from java source code or .class.
            // for those cases, use java platform type equality (via typename)
            return asTypeName().java == other.asTypeName().java
        }
        // NOTE: this is inconsistent with java where nullability is ignored.
        // it is intentional but might be reversed if it happens to break use cases.
        return ksType == other.ksType
    }

    override val equalityItems: Array<out Any?> by lazy { arrayOf(ksType) }

    override fun equals(other: Any?): Boolean {
        return XEquality.equals(this, other)
    }

    override fun hashCode(): Int {
        return XEquality.hashCode(equalityItems)
    }

    override fun toString(): String {
        return ksType.toString()
    }

    abstract override fun boxed(): KspType

    abstract fun copy(
        env: KspProcessingEnv,
        ksType: KSType,
        scope: KSTypeVarianceResolverScope?,
        knownTypeName: Lazy<XTypeName>? = this.knownTypeName,
    ): KspType

    fun copyWithScope(scope: KSTypeVarianceResolverScope) = copy(env, originalKSType, scope)

    fun copyWithKnownTypeName(knownTypeName: () -> XTypeName): KspType =
        copy(
            env = env,
            ksType = originalKSType,
            scope = scope,
            knownTypeName = lazy { knownTypeName() },
        )

    private fun copyWithNullability(nullability: XNullability): KspType =
        boxed()
            .copy(
                env = env,
                ksType = originalKSType.withNullability(nullability),
                scope = scope,
                knownTypeName =
                    knownTypeName?.let {
                        lazy { it.value.copy(nullable = nullability == XNullability.NULLABLE) }
                    },
            )

    final override fun makeNullable(): KspType {
        if (nullability == XNullability.NULLABLE) {
            return this
        }
        return copyWithNullability(XNullability.NULLABLE)
    }

    final override fun makeNonNullable(): KspType {
        if (nullability == XNullability.NONNULL) {
            return this
        }
        return copyWithNullability(XNullability.NONNULL)
    }
}
