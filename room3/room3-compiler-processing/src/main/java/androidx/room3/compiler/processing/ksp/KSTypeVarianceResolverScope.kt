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

import androidx.room3.compiler.processing.ksp.synthetic.KspSyntheticPropertyMethodElement
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSNode
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeReference
import com.google.devtools.ksp.symbol.Origin

/** Provides KSType resolution scope for a type. */
internal sealed class KSTypeVarianceResolverScope(
    val annotated: KSAnnotated,
    private val container: KSDeclaration?,
    internal val asMemberOf: KspType?,
) {
    /**
     * Checks whether we need wildcard resolution at all. It is only necessary if either the method
     * parameter is in kotlin or the containing class, which inherited the method, is in kotlin.
     */
    val needsWildcardResolution: Boolean by lazy {
        annotated.isInKotlinCode() || container?.isInKotlinCode() == true
    }

    val suppressWildcardsOverride: WildcardOverride by lazy {
        val nodeForSuppressionCheck =
            when (this) {
                // Class-level @JvmSuppressWildcards does not affect supertypes in kotlinc/KAPT.
                is SuperType -> null
                // kotlinc applies property-level @JvmSuppressWildcards to the backing IrField,
                // not its synthetic getter/setter methods, so skip KSPropertyDeclaration and start
                // at the enclosing class to match KAPT.
                is PropertySetterParameterType,
                is PropertyGetterMethodReturnType -> annotated.parent?.parent
                else -> annotated
            }
        nodeForSuppressionCheck?.findSuppressWildcardsOverrideInHierarchy() ?: WildcardOverride.NONE
    }

    private fun KSAnnotated.isInKotlinCode(): Boolean {
        // find the true origin by skipping synthetics.
        var current: KSNode? = this
        while (current != null) {
            val origin = current.origin
            if (origin != Origin.SYNTHETIC) {
                return origin == Origin.KOTLIN || origin == Origin.KOTLIN_LIB
            }
            current = current.parent
        }
        return false
    }

    /** Finds the [KSType] from the declaration. */
    abstract fun declarationType(): KSType

    /** Returns `true` if this scope represents a val property or a return type. */
    abstract fun isValOrReturnType(): Boolean

    /** Returns the scope of the `asMemberOf` container type. */
    fun asMemberOfScopeOrSelf(): KSTypeVarianceResolverScope {
        // SuperType scopes do not affect member variance inheritance when resolving asMemberOf.
        return asMemberOf?.scope?.takeUnless { it is SuperType } ?: this
    }

    internal class MethodParameter(
        private val kspExecutableElement: KspExecutableElement,
        private val parameterIndex: Int,
        annotated: KSAnnotated,
        container: KSDeclaration?,
        asMemberOf: KspType?,
    ) : KSTypeVarianceResolverScope(annotated, container, asMemberOf) {
        override fun declarationType() =
            (kspExecutableElement.parameters[parameterIndex].type as KspType).originalKSType

        override fun isValOrReturnType() = false
    }

    internal class PropertySetterParameterType(
        private val setterMethod: KspSyntheticPropertyMethodElement.Setter,
        asMemberOf: KspType?,
    ) :
        KSTypeVarianceResolverScope(
            annotated = setterMethod.accessor,
            container = setterMethod.prop.enclosingElement.declaration,
            asMemberOf = asMemberOf,
        ) {
        override fun declarationType(): KSType {
            // We return the declaration from the setter, not the field because the setter parameter
            // will have a different type in jvm (due to jvm wildcard resolution)
            return (setterMethod.parameters.single().type as KspType).originalKSType
        }

        override fun isValOrReturnType() = false
    }

    internal class PropertyGetterMethodReturnType(
        private val getterMethod: KspSyntheticPropertyMethodElement.Getter,
        asMemberOf: KspType?,
    ) :
        KSTypeVarianceResolverScope(
            annotated = getterMethod.accessor,
            container = getterMethod.prop.enclosingElement.declaration,
            asMemberOf = asMemberOf,
        ) {
        override fun declarationType(): KSType {
            // We return the declaration from the getter, not the field because the getter return
            // type will have a different type in jvm (due to jvm wildcard resolution)
            return (getterMethod.returnType as KspType).originalKSType
        }

        override fun isValOrReturnType() = true
    }

    internal class PropertyType(val prop: KspPropertyElement, asMemberOf: KspType?) :
        KSTypeVarianceResolverScope(
            annotated = prop.declaration,
            container = prop.enclosingElement.declaration,
            asMemberOf = asMemberOf,
        ) {
        override fun declarationType() = prop.type.originalKSType

        override fun isValOrReturnType() = prop.isFinal()
    }

    internal class MethodReturnType(val method: KspMethodElement, asMemberOf: KspType?) :
        KSTypeVarianceResolverScope(
            annotated = method.declaration,
            container = method.enclosingElement.declaration,
            asMemberOf = asMemberOf,
        ) {
        override fun declarationType() = method.returnType.originalKSType

        override fun isValOrReturnType() = true
    }

    internal class SuperType(
        subDeclaration: KSClassDeclaration,
        private val superTypeRef: KSTypeReference,
        asMemberOf: KspType? = null,
    ) :
        KSTypeVarianceResolverScope(
            annotated = subDeclaration,
            container = subDeclaration,
            asMemberOf = asMemberOf?.takeIf { subDeclaration.allTypeParameters.isNotEmpty() },
        ) {
        override fun declarationType() = superTypeRef.resolve()

        override fun isValOrReturnType() = false
    }
}
