/*
 * Copyright 2022 The Android Open Source Project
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
import androidx.room3.compiler.processing.XType
import androidx.room3.compiler.processing.XTypeVariableType
import com.google.devtools.ksp.symbol.KSType
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.squareup.kotlinpoet.javapoet.JTypeName
import com.squareup.kotlinpoet.javapoet.KTypeName

/**
 * An [XType] representing the type var type in a function parameter, return type or class
 * declaration.
 *
 * This is different than [KspMethodTypeVariableType] because the [KSType] has as reference the
 * [KSTypeParameter] declaration.
 */
internal class KspTypeVariableType(
    env: KspProcessingEnv,
    ksType: KSType,
    scope: KSTypeVarianceResolverScope? = null,
    knownTypeName: Lazy<XTypeName>? = null,
) : KspType(env, ksType, scope, knownTypeName), XTypeVariableType {
    val ksTypeVariable: KSTypeParameter =
        this.ksType.declaration as? KSTypeParameter
            ?: error("${this.ksType} is not a type variable")

    override fun resolveJTypeName(): JTypeName {
        return ksTypeVariable.asJTypeName(env.resolver)
    }

    override fun resolveKTypeName(): KTypeName {
        return ksTypeVariable.asKTypeName(env.resolver)
    }

    override val upperBounds: List<XType> = ksTypeVariable.bounds.map(env::wrap).toList()

    override fun boxed(): KspTypeVariableType {
        return this
    }

    override fun copy(
        env: KspProcessingEnv,
        ksType: KSType,
        scope: KSTypeVarianceResolverScope?,
        knownTypeName: Lazy<XTypeName>?,
    ) = KspTypeVariableType(env, ksType, scope, knownTypeName)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        val typeVar =
            when (other) {
                is KspTypeVariableType -> other.ksTypeVariable
                is KspMethodTypeVariableType -> other.ksTypeVariable
                else -> return false
            }
        return ksTypeVariable == typeVar
    }

    override fun hashCode(): Int {
        return ksTypeVariable.hashCode()
    }
}
