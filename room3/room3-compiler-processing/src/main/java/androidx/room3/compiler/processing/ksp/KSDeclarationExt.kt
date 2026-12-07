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

import androidx.room3.compiler.processing.ksp.synthetic.KspSyntheticFileMemberContainer
import com.google.devtools.ksp.KspExperimental
import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.KSDeclaration
import com.google.devtools.ksp.symbol.KSFunctionDeclaration
import com.google.devtools.ksp.symbol.KSPropertyAccessor
import com.google.devtools.ksp.symbol.KSPropertyDeclaration
import com.google.devtools.ksp.symbol.KSTypeAlias
import com.google.devtools.ksp.symbol.KSTypeParameter
import com.google.devtools.ksp.symbol.Modifier

/**
 * Finds the class that contains this declaration and throws [IllegalStateException] if it cannot be
 * found.
 *
 * @see [findEnclosingAncestorClassDeclaration]
 */
internal fun KSDeclaration.requireEnclosingMemberContainer(
    env: KspProcessingEnv
): KspMemberContainer {
    return checkNotNull(findEnclosingMemberContainer(env)) {
        "Cannot find required enclosing type for $this"
    }
}

/**
 * Find the class that contains this declaration.
 *
 * Node that this is not necessarily the parent declaration. e.g. when a property is declared in a
 * constructor, its containing type is actual two levels up.
 */
@OptIn(KspExperimental::class)
internal fun KSDeclaration.findEnclosingMemberContainer(
    env: KspProcessingEnv
): KspMemberContainer? {
    val memberContainer =
        findEnclosingAncestorClassDeclaration()?.let { env.wrapClassDeclarationForNonEnumEntry(it) }
            ?: this.containingFile?.let { env.wrapKSFile(it) }
    memberContainer?.let {
        return it
    }
    // in compiled files, we may not find it. Try using the binary name

    val ownerJvmClassName =
        when (this) {
            is KSPropertyDeclaration -> env.resolver.getOwnerJvmClassName(this)
            is KSFunctionDeclaration -> env.resolver.getOwnerJvmClassName(this)
            else -> null
        } ?: return null
    // Binary name of a top level type is its canonical name. So we just load it directly by
    // that value
    env.findTypeElement(ownerJvmClassName)?.let {
        return it
    }
    // When a top level function/property is compiled, its containing class does not exist in KSP,
    // neither the file. So instead, we synthesize one
    return KspSyntheticFileMemberContainer(env, ownerJvmClassName)
}

private fun KSDeclaration.findEnclosingAncestorClassDeclaration(): KSClassDeclaration? {
    var parent = parentDeclaration
    while (parent != null && parent !is KSClassDeclaration) {
        parent = parent.parentDeclaration
    }
    return parent
}

internal fun KSDeclaration.isEnclosedInCompanionObject(): Boolean {
    return parentDeclaration?.isCompanionObject ?: false
}

internal fun KSDeclaration.isEnclosedInObject(): Boolean {
    return parentDeclaration?.isObject ?: false
}

internal fun KSDeclaration.isEnclosedInNamedObject(): Boolean {
    return parentDeclaration?.isNamedObject ?: false
}

internal val KSDeclaration.isCompanionObject: Boolean
    get() = this is KSClassDeclaration && isCompanionObject

internal val KSDeclaration.isObject: Boolean
    get() = this is KSClassDeclaration && classKind == ClassKind.OBJECT

internal val KSDeclaration.isNamedObject: Boolean
    get() = this is KSClassDeclaration && isObject && !isCompanionObject

internal fun KSDeclaration.isTopLevel(): Boolean =
    when (this) {
        is KSPropertyAccessor -> this.receiver.findEnclosingAncestorClassDeclaration() == null
        else -> this.findEnclosingAncestorClassDeclaration() == null
    }

internal fun KSDeclaration.isJavaStatic(): Boolean = modifiers.contains(Modifier.JAVA_STATIC)

internal fun KSDeclaration.isTransient(): Boolean {
    return modifiers.contains(Modifier.JAVA_TRANSIENT) || hasJvmTransientAnnotation()
}

// The inline modifier for inline classes is deprecated in Kotlin but we still include it
// in this check.
internal fun KSDeclaration.isValueClass(): Boolean =
    this is KSClassDeclaration && modifiers.any { it == Modifier.VALUE || it == Modifier.INLINE }

internal fun KSDeclaration.replaceTypeAliases(): KSDeclaration {
    return if (this is KSTypeAlias) {
        this.type.resolve().declaration.replaceTypeAliases()
    } else {
        this
    }
}

/**
 * Returns [typeParameters] followed by [outerTypeParameters] (innermost first, matching
 * [com.google.devtools.ksp.symbol.KSType.arguments]).
 *
 * For example, given `class Outer<A> { inner class Inner<B> }`, returns `[B, A]`.
 */
internal val KSDeclaration.allTypeParameters: List<KSTypeParameter>
    get() = outerTypeParameters.let { if (it.isEmpty()) typeParameters else typeParameters + it }

/**
 * Returns type parameters captured from enclosing outer classes (innermost first), or an empty list
 * if this declaration does not capture outer type parameters.
 *
 * Only supported for type declarations ([KSClassDeclaration], [KSTypeAlias], [KSTypeParameter]).
 *
 * For example, given `class Outer<A> { inner class Inner<B> }`, returns `[A]`.
 */
private val KSDeclaration.outerTypeParameters: List<KSTypeParameter>
    get() =
        when (this) {
            is KSClassDeclaration -> outerDeclaration?.allTypeParameters.orEmpty()
            is KSTypeAlias,
            is KSTypeParameter -> emptyList()
            else -> error("outerTypeParameters is only supported for type declarations: $this")
        }
