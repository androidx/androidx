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

import com.google.devtools.ksp.symbol.ClassKind
import com.google.devtools.ksp.symbol.KSClassDeclaration
import com.google.devtools.ksp.symbol.Modifier
import com.google.devtools.ksp.symbol.Origin

internal fun KSClassDeclaration.findCompanionObject(): KSClassDeclaration? {
    return declarations.firstOrNull { it is KSClassDeclaration && it.isCompanionObject }
        as? KSClassDeclaration
}

/**
 * Returns the enclosing class declaration if this is an inner class (capturing type parameters from
 * its enclosing declaration), or `null` otherwise.
 *
 * For example, given `class Outer { inner class Inner; class Nested }`:
 * - `Outer.Inner` -> `Outer`
 * - `Outer.Nested` -> `null`
 * - `Outer` -> `null`
 */
internal val KSClassDeclaration.outerDeclaration: KSClassDeclaration?
    get() {
        val parent = parentDeclaration as? KSClassDeclaration ?: return null
        val isInner =
            if (origin == Origin.JAVA) {
                // KSP's `modifiers` only reports explicit source modifiers, so we manually
                // calculate implicit inner classes (e.g. non-static nested classes outside
                // interfaces and annotations).
                classKind == ClassKind.CLASS &&
                    !isJavaStatic() &&
                    parent.classKind != ClassKind.INTERFACE &&
                    parent.classKind != ClassKind.ANNOTATION_CLASS
            } else {
                Modifier.INNER in modifiers
            }
        return if (isInner) parent else null
    }
