/*
 * Copyright 2025 The Android Open Source Project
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

package androidx.compose.remote.creation.compose.state

import androidx.annotation.CheckResult
import androidx.annotation.RestrictTo
import androidx.compose.remote.core.operations.TextTransform
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression
import androidx.compose.remote.core.operations.utilities.IntegerExpressionEvaluator
import androidx.compose.remote.creation.compose.action.RemoteAction
import androidx.compose.remote.creation.compose.action.ValueChangeAction
import androidx.compose.remote.creation.compose.capture.RemoteComposeCreationState
import androidx.compose.remote.document.RemoteIntId
import androidx.compose.remote.document.RemoteStringId
import androidx.compose.remote.document.addIdList
import androidx.compose.remote.document.mvf
import androidx.compose.runtime.Stable
import androidx.compose.runtime.annotation.RememberInComposition
import kotlin.reflect.KClass

/**
 * Read-only supertype for all remote string representations.
 *
 * [RemoteString] represents a string value that may be a constant, a named variable, or a dynamic
 * expression (such as concatenation or formatting). For writable string variables, see
 * [MutableRemoteString].
 *
 * Operations on [RemoteString] are evaluated dynamically on the remote player at runtime unless all
 * inputs are known constants, in which case constant folding evaluates the result immediately at
 * creation time (see [RemoteValue]).
 *
 * Comparing [RemoteString] values with `==` checks structural equality (matching constant values or
 * expression DAGs), whereas [MutableRemoteString] instances compare by identity; see [RemoteValue].
 */
@Stable
public sealed interface RemoteString : RemoteValue<String> {
    @get:Suppress("AutoBoxing") public override val constantValueOrNull: String?

    /** The length of this [RemoteString] as a [RemoteInt]. */
    public val length: RemoteInt

    /**
     * Returns a [RemoteBoolean] that evaluates to `true` if this [RemoteString] is empty (`length
     * == 0`).
     */
    public val isEmpty: RemoteBoolean

    /**
     * Returns a [RemoteBoolean] that evaluates to `true` if this [RemoteString] is not empty
     * (`length > 0`).
     */
    public val isNotEmpty: RemoteBoolean

    /**
     * Concatenates this [RemoteString] with another [RemoteString].
     *
     * @param other The other [RemoteString] to concatenate.
     * @return A new [RemoteString] representing the concatenated string.
     */
    public operator fun plus(other: RemoteString): RemoteString

    /**
     * Returns a [RemoteString] that evaluates to a upper case version of this [RemoteString] using
     * the system default locale.
     *
     * @return A new [RemoteString] representing the upper case version of this string.
     */
    public fun uppercase(): RemoteString

    /**
     * Returns a [RemoteString] that evaluates to a lower case version of this [RemoteString] using
     * the system default locale.
     *
     * @return A new [RemoteString] representing the lower case version of this string.
     */
    public fun lowercase(): RemoteString

    /**
     * Returns a [RemoteString] that evaluates to the trimmed version of this [RemoteString] where
     * leading and trailing whitespace characters have been removed.
     *
     * @return A new [RemoteString] representing the trimmed version of this string.
     */
    public fun trim(): RemoteString

    /**
     * Returns a substring of this [RemoteString] starting at the dynamic [startIndex].
     *
     * Out-of-range indices (negative or greater than the string length) throw
     * [IndexOutOfBoundsException] — immediately when both the receiver and [startIndex] are
     * constant, or during document evaluation when dynamic.
     *
     * @param startIndex inclusive start character index
     * @return a new [RemoteString] representing the substring
     */
    public fun substring(startIndex: RemoteInt): RemoteString

    /**
     * Returns a substring of this [RemoteString] from the dynamic [startIndex] (inclusive) to the
     * dynamic [endIndex] (exclusive).
     *
     * Out-of-range indices (`startIndex < 0`, `endIndex > length`, or `startIndex > endIndex`)
     * throw [IndexOutOfBoundsException] — immediately when the receiver and indices are constant,
     * or during document evaluation when dynamic.
     *
     * @param startIndex inclusive start character index
     * @param endIndex exclusive end character index
     * @return a new [RemoteString] representing the substring
     */
    public fun substring(startIndex: RemoteInt, endIndex: RemoteInt): RemoteString

    public companion object {
        /**
         * Creates a [RemoteString] referencing a remote ID.
         *
         * @param id The remote ID.
         * @return A [RemoteString] referencing the ID.
         */
        @JvmStatic
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
        public fun createForId(id: Int): RemoteString = MutableRemoteString.createMutableForId(id)

        /**
         * Creates a named [RemoteString] with an initial value.
         *
         * @param name A unique name to identify this state within its [domain].
         * @param defaultValue The initial [String] value for the named remote string.
         * @param domain The domain for the named state. Defaults to [RemoteValue.Domain.User].
         * @return A [RemoteString] representing the named string.
         */
        @JvmStatic
        public fun createNamedRemoteString(
            name: String,
            defaultValue: String,
            domain: RemoteValue.Domain = RemoteValue.Domain.User,
        ): RemoteString {
            return RemoteString(
                constantValueOrNull = null,
                cacheKey = RemoteNamedCacheKey(domain, name),
                object : LazyRemoteString {
                    override fun reserveTextId(creationState: RemoteComposeCreationState) =
                        creationState.document
                            .addNamedString(domain.prefixed(name), defaultValue)
                            .id

                    // Named strings can change so we can't statically determine the needed glyphs
                    override fun computeRequiredCodePointSet(
                        creationState: RemoteComposeCreationState
                    ) = null
                },
            )
        }
    }
}

internal enum class StringOperationKey(override val precedence: Int = 100) : RemoteOperation {
    Concat(3),
    Substring,
    Uppercase,
    Lowercase,
    Trim,
    SelectIfLT(0),
    SelectIfLE(0),
    SelectIfGT(0),
    SelectIfGE(0),
    Length,
    IsEmpty,
    IsNotEmpty;

    override fun toDebugString(args: List<RemoteStateCacheKey>): String {
        return when (this) {
            Concat -> args.formatOp("+", precedence)
            Substring -> {
                val obj = args[0].toOperandString(precedence)
                val params = args.joinToDebugString(startIndex = 1)
                "$obj.substring($params)"
            }
            Uppercase -> "${args[0].toOperandString(precedence)}.uppercase()"
            Lowercase -> "${args[0].toOperandString(precedence)}.lowercase()"
            Trim -> "${args[0].toOperandString(precedence)}.trim()"
            Length -> "${args[0].toOperandString(precedence)}.length"
            IsEmpty -> "${args[0].toOperandString(precedence)}.isEmpty"
            IsNotEmpty -> "${args[0].toOperandString(precedence)}.isNotEmpty"
            SelectIfLT -> args.formatSelect("<")
            SelectIfLE -> args.formatSelect("<=")
            SelectIfGT -> args.formatSelect(">")
            SelectIfGE -> args.formatSelect(">=")
        }
    }

    override fun reconstruct(args: List<RemoteValue<*>>): RemoteValue<*> {
        return when (this) {
            Concat -> (args[0] as RemoteString) + (args[1] as RemoteString)
            Substring -> {
                val str = args[0] as RemoteString
                if (args.size == 3) {
                    str.substring(args[1] as RemoteInt, args[2] as RemoteInt)
                } else {
                    str.substring(args[1] as RemoteInt)
                }
            }
            Uppercase -> (args[0] as RemoteString).uppercase()
            Lowercase -> (args[0] as RemoteString).lowercase()
            Trim -> (args[0] as RemoteString).trim()
            Length -> (args[0] as RemoteString).length
            IsEmpty -> (args[0] as RemoteString).isEmpty
            IsNotEmpty -> (args[0] as RemoteString).isNotEmpty
            SelectIfLT -> {
                val a = args[0]
                val b = args[1]
                if (a is RemoteInt && b is RemoteInt) {
                    selectIfLt(a, b, args[2] as RemoteString, args[3] as RemoteString)
                } else {
                    selectIfLt(
                        a as RemoteFloat,
                        b as RemoteFloat,
                        args[2] as RemoteString,
                        args[3] as RemoteString,
                    )
                }
            }
            SelectIfLE -> {
                val a = args[0]
                val b = args[1]
                if (a is RemoteInt && b is RemoteInt) {
                    selectIfLe(a, b, args[2] as RemoteString, args[3] as RemoteString)
                } else {
                    selectIfLe(
                        a as RemoteFloat,
                        b as RemoteFloat,
                        args[2] as RemoteString,
                        args[3] as RemoteString,
                    )
                }
            }
            SelectIfGT -> {
                val a = args[0]
                val b = args[1]
                if (a is RemoteInt && b is RemoteInt) {
                    selectIfGt(a, b, args[2] as RemoteString, args[3] as RemoteString)
                } else {
                    selectIfGt(
                        a as RemoteFloat,
                        b as RemoteFloat,
                        args[2] as RemoteString,
                        args[3] as RemoteString,
                    )
                }
            }
            SelectIfGE -> {
                val a = args[0]
                val b = args[1]
                if (a is RemoteInt && b is RemoteInt) {
                    selectIfGe(a, b, args[2] as RemoteString, args[3] as RemoteString)
                } else {
                    selectIfGe(
                        a as RemoteFloat,
                        b as RemoteFloat,
                        args[2] as RemoteString,
                        args[3] as RemoteString,
                    )
                }
            }
        }
    }

    override fun canFailOnOperandIndex(operandIndex: Int): Boolean =
        this == Substring && (operandIndex == 1 || operandIndex == 2)

    override val resultKind: RemoteValueKind
        get() =
            when (this) {
                Length -> RemoteValueKind.INT
                IsEmpty,
                IsNotEmpty -> RemoteValueKind.BOOLEAN
                else -> RemoteValueKind.STRING
            }
}

internal fun RemoteString(
    constantValueOrNull: String?,
    cacheKey: RemoteStateCacheKey,
    lazyRemoteString: LazyRemoteString,
): RemoteString = RemoteStringImpl(constantValueOrNull, cacheKey, lazyRemoteString)

internal val RemoteString.lazyRemoteString: LazyRemoteString
    get() = (this as BaseRemoteString).lazyRemoteString

/**
 * Attempts to compute the set of unicode code points that can occur in this string, or null if that
 * can't be statically determined (e.g. named strings rely on external state).
 *
 * This is useful if you need to compute the subset of a font that's required to render the string.
 *
 * @param creationState The [RemoteComposeCreationState] context this is being evaluated within.
 * @return The set of unicode code points that can occur in this string, or null if that can't be
 *   statically determined.
 */
internal fun RemoteString.computeRequiredCodePointSet(
    creationState: RemoteComposeCreationState
): Set<String>? = lazyRemoteString.computeRequiredCodePointSet(creationState)

private abstract class BaseRemoteString(
    override val constantValueOrNull: String?,
    cacheKey: RemoteStateCacheKey,
    val lazyRemoteString: LazyRemoteString,
    isMutable: Boolean = false,
) : BaseRemoteValue<String>(cacheKey, isMutable), RemoteString {
    override val equalityType: KClass<*>
        get() = RemoteString::class

    override val valueKind: RemoteValueKind
        get() = RemoteValueKind.STRING

    override val length: RemoteInt
        get() {
            constantValueOrNull?.let {
                return RemoteInt(it.length)
            }
            StringPeepholes.trySimplifyLength(this)?.let {
                return it
            }

            return RemoteInt(
                constantValueOrNull = null,
                cacheKey = RemoteOperationCacheKey.create(StringOperationKey.Length, this),
            ) { creationState ->
                longArrayOf(
                    0x100000000L +
                        creationState.document
                            .textLength(RemoteStringId(getId(creationState)))
                            .id
                            .toLong()
                )
            }
        }

    override val isEmpty: RemoteBoolean
        get() {
            constantValueOrNull?.let {
                return RemoteBoolean(it.isEmpty())
            }
            StringPeepholes.trySimplifyEmptiness(this, negated = false)?.let {
                return it
            }

            val boolKey = RemoteOperationCacheKey.create(StringOperationKey.IsEmpty, this)
            return RemoteBoolean(
                intValue =
                    RemoteInt(
                        constantValueOrNull = null,
                        cacheKey =
                            RemoteOperationCacheKey(
                                BooleanOperationKey.ToRemoteInt,
                                listOf(boolKey),
                            ),
                    ) { creationState ->
                        longArrayOf(
                            1,
                            0,
                            0x100000000L +
                                creationState.document
                                    .textLength(RemoteStringId(getId(creationState)))
                                    .id
                                    .toLong(),
                            0x100000000L + IntegerExpressionEvaluator.I_IFELSE,
                        )
                    },
                cacheKey = boolKey,
            )
        }

    override val isNotEmpty: RemoteBoolean
        get() {
            constantValueOrNull?.let {
                return RemoteBoolean(it.isNotEmpty())
            }
            StringPeepholes.trySimplifyEmptiness(this, negated = true)?.let {
                return it
            }

            val boolKey = RemoteOperationCacheKey.create(StringOperationKey.IsNotEmpty, this)
            return RemoteBoolean(
                intValue =
                    RemoteInt(
                        constantValueOrNull = null,
                        cacheKey =
                            RemoteOperationCacheKey(
                                BooleanOperationKey.ToRemoteInt,
                                listOf(boolKey),
                            ),
                    ) { creationState ->
                        longArrayOf(
                            0,
                            1,
                            0x100000000L +
                                creationState.document
                                    .textLength(RemoteStringId(getId(creationState)))
                                    .id
                                    .toLong(),
                            0x100000000L + IntegerExpressionEvaluator.I_IFELSE,
                        )
                    },
                cacheKey = boolKey,
            )
        }

    override fun plus(other: RemoteString): RemoteString {
        if (constantValueOrNull != null && other.constantValueOrNull != null) {
            return RemoteString(constantValueOrNull!! + other.constantValueOrNull!!)
        }
        StringPeepholes.trySimplifyConcat(this, other)?.let {
            return it
        }

        return RemoteString(
            constantValueOrNull = null,
            cacheKey = RemoteOperationCacheKey.create(StringOperationKey.Concat, this, other),
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) =
                    creationState.document
                        .textMerge(
                            RemoteStringId(getId(creationState)),
                            RemoteStringId(creationState.getId(other)),
                        )
                        .id

                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) =
                    mergeSets(
                        this@BaseRemoteString.computeRequiredCodePointSet(creationState),
                        other.computeRequiredCodePointSet(creationState),
                    )
            },
        )
    }

    override fun uppercase(): RemoteString {
        constantValueOrNull?.let {
            return RemoteString(it.uppercase())
        }
        StringPeepholes.trySimplifyIdempotentTransform(StringOperationKey.Uppercase, this)?.let {
            return it
        }

        return RemoteString(
            constantValueOrNull = null,
            cacheKey = RemoteOperationCacheKey.create(StringOperationKey.Uppercase, this),
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState): Int {
                    // If the computed code points for this string are already invariant under
                    // uppercase (e.g. digits, symbols, or uppercase characters), then the
                    // transform is a NOP and can be safely elided.
                    val codePoints =
                        this@BaseRemoteString.computeRequiredCodePointSet(creationState)
                    if (codePoints != null && codePoints.all { it.uppercase() == it }) {
                        return this@BaseRemoteString.getId(creationState)
                    }
                    return creationState.document
                        .textTransform(
                            RemoteStringId(getId(creationState)),
                            0f.mvf,
                            (-1f).mvf,
                            TextTransform.TEXT_TO_UPPERCASE,
                        )
                        .id
                }

                // Is this correct in all locales?
                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) =
                    this@BaseRemoteString.computeRequiredCodePointSet(creationState)?.mapTo(
                        HashSet()
                    ) {
                        it.uppercase()
                    }
            },
        )
    }

    override fun lowercase(): RemoteString {
        constantValueOrNull?.let {
            return RemoteString(it.lowercase())
        }
        StringPeepholes.trySimplifyIdempotentTransform(StringOperationKey.Lowercase, this)?.let {
            return it
        }

        return RemoteString(
            constantValueOrNull = null,
            cacheKey = RemoteOperationCacheKey.create(StringOperationKey.Lowercase, this),
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState): Int {
                    // If the computed code points for this string are already invariant under
                    // lowercase (e.g. digits, symbols, or lowercase characters), then the
                    // transform is a NOP and can be safely elided.
                    val codePoints =
                        this@BaseRemoteString.computeRequiredCodePointSet(creationState)
                    if (codePoints != null && codePoints.all { it.lowercase() == it }) {
                        return this@BaseRemoteString.getId(creationState)
                    }
                    return creationState.document
                        .textTransform(
                            RemoteStringId(getId(creationState)),
                            0f.mvf,
                            (-1f).mvf,
                            TextTransform.TEXT_TO_LOWERCASE,
                        )
                        .id
                }

                // Is this correct in all locales?
                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) =
                    this@BaseRemoteString.computeRequiredCodePointSet(creationState)?.mapTo(
                        HashSet()
                    ) {
                        it.lowercase()
                    }
            },
        )
    }

    override fun trim(): RemoteString {
        constantValueOrNull?.let {
            return RemoteString(it.trim())
        }
        StringPeepholes.trySimplifyIdempotentTransform(StringOperationKey.Trim, this)?.let {
            return it
        }

        return RemoteString(
            constantValueOrNull = null,
            cacheKey = RemoteOperationCacheKey.create(StringOperationKey.Trim, this),
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) =
                    creationState.document
                        .textTransform(
                            RemoteStringId(getId(creationState)),
                            0f.mvf,
                            (-1f).mvf,
                            TextTransform.TEXT_TRIM,
                        )
                        .id

                // This is likely an overestimate, but whitespace glyphs are typically encoded as
                // a space so optimizing doesn't seem worthwhile.
                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) = this@BaseRemoteString.computeRequiredCodePointSet(creationState)
            },
        )
    }

    override fun substring(startIndex: RemoteInt): RemoteString {
        val constV = constantValueOrNull
        val constStart = startIndex.constantValueOrNull
        if (constV != null && constStart != null) {
            return RemoteString(constV.substring(constStart))
        }
        if (constStart == 0) return this

        return RemoteString(
            constantValueOrNull = null,
            cacheKey =
                RemoteOperationCacheKey.create(StringOperationKey.Substring, this, startIndex),
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) =
                    creationState.document
                        .textSubtext(
                            RemoteStringId(getId(creationState)),
                            constStart?.toFloat()?.mvf
                                ?: creationState.getMaybeVariableFloat(startIndex),
                            (-1f).mvf,
                        )
                        .id

                // TODO(b/): This is probably overestimate, consider refactoring.
                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) = this@BaseRemoteString.computeRequiredCodePointSet(creationState)
            },
        )
    }

    override fun substring(startIndex: RemoteInt, endIndex: RemoteInt): RemoteString {
        val constV = constantValueOrNull
        val constStart = startIndex.constantValueOrNull
        val constEnd = endIndex.constantValueOrNull
        if (constV != null && constStart != null && constEnd != null) {
            return RemoteString(constV.substring(constStart, constEnd))
        }
        if (constStart == 0 && constEnd == 0 && cacheKey.isDeterministic()) return RemoteString("")

        return RemoteString(
            constantValueOrNull = null,
            cacheKey =
                RemoteOperationCacheKey.create(
                    StringOperationKey.Substring,
                    this,
                    startIndex,
                    endIndex,
                ),
            lazyRemoteString =
                object : LazyRemoteString {
                    override fun reserveTextId(creationState: RemoteComposeCreationState): Int {
                        val rawLength = endIndex - startIndex
                        // TextSubtext treats length == -1 as "to end of string"; remap -1 to -2 so
                        // endIndex == startIndex - 1 throws IndexOutOfBoundsException at runtime.
                        val length = rawLength.isEqualTo((-1).ri).select((-2).ri, rawLength)
                        return creationState.document
                            .textSubtext(
                                RemoteStringId(getId(creationState)),
                                constStart?.toFloat()?.mvf
                                    ?: creationState.getMaybeVariableFloat(startIndex),
                                length.constantValueOrNull?.toFloat()?.mvf
                                    ?: creationState.getMaybeVariableFloat(length),
                            )
                            .id
                    }

                    // TODO(b/): This is probably overestimate, consider refactoring.
                    override fun computeRequiredCodePointSet(
                        creationState: RemoteComposeCreationState
                    ) = this@BaseRemoteString.computeRequiredCodePointSet(creationState)
                },
        )
    }

    override fun writeToDocument(creationState: RemoteComposeCreationState): Int =
        lazyRemoteString.reserveTextId(creationState)
}

private class RemoteStringImpl(
    constantValueOrNull: String?,
    cacheKey: RemoteStateCacheKey,
    lazyRemoteString: LazyRemoteString,
) : BaseRemoteString(constantValueOrNull, cacheKey, lazyRemoteString)

private class SelectFloatImpl(
    val a: RemoteFloat,
    val b: RemoteFloat,
    val ifTrue: RemoteString,
    val ifFalse: RemoteString,
) : LazyRemoteString {
    override fun reserveTextId(creationState: RemoteComposeCreationState): Int {
        val select =
            RemoteFloat(
                constantValueOrNull = null,
                cacheKey = RemoteOperationCacheKey.create(StringOperationKey.SelectIfLT, a, b),
            ) { creationState2 ->
                floatArrayOf(
                    1f,
                    0f,
                    creationState2.getFloatId(a),
                    creationState2.getFloatId(b),
                    AnimatedFloatExpression.SUB,
                    AnimatedFloatExpression.IFELSE,
                )
            }
        val listId =
            creationState.document.addIdList(
                creationState.getId(ifFalse),
                creationState.getId(ifTrue),
            )
        return creationState.document
            .textLookup(listId, RemoteIntId(creationState.getId(select)))
            .id
    }

    override fun computeRequiredCodePointSet(
        creationState: RemoteComposeCreationState
    ): Set<String>? {
        if (a.hasConstantValue && b.hasConstantValue) {
            val selected = if (a.constantValue < b.constantValue) ifTrue else ifFalse
            return selected.computeRequiredCodePointSet(creationState)
        }
        return mergeSets(
            ifTrue.computeRequiredCodePointSet(creationState),
            ifFalse.computeRequiredCodePointSet(creationState),
        )
    }
}

private class SelectIntImpl(
    val a: RemoteInt,
    val b: RemoteInt,
    val ifTrue: RemoteString,
    val ifFalse: RemoteString,
) : LazyRemoteString {
    override fun reserveTextId(creationState: RemoteComposeCreationState): Int {
        val select =
            RemoteInt(
                constantValueOrNull = null,
                cacheKey = RemoteOperationCacheKey.create(StringOperationKey.SelectIfLT, a, b),
            ) { creationState2 ->
                lowerIntOrderedComparison(creationState2, a, b, IntComparisonOp.GT)
            }
        val listId =
            creationState.document.addIdList(
                creationState.getId(ifTrue),
                creationState.getId(ifFalse),
            )
        return creationState.document
            .textLookup(listId, RemoteIntId(creationState.getId(select)))
            .id
    }

    override fun computeRequiredCodePointSet(
        creationState: RemoteComposeCreationState
    ): Set<String>? {
        if (a.hasConstantValue && b.hasConstantValue) {
            val selected = if (a.constantValue < b.constantValue) ifTrue else ifFalse
            return selected.computeRequiredCodePointSet(creationState)
        }
        return mergeSets(
            ifTrue.computeRequiredCodePointSet(creationState),
            ifFalse.computeRequiredCodePointSet(creationState),
        )
    }
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is less than [b], otherwise returns
 * [ifFalse].
 *
 * @param a The left-hand side [RemoteFloat] for the less-than comparison.
 * @param b The right-hand side [RemoteFloat] for the less-than comparison.
 * @param ifTrue The [RemoteString] expression to return if `a < b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a < b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfLt(
    a: RemoteFloat,
    b: RemoteFloat,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA < constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyFloatSelect(a, b, FloatComparisonOp.LT, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfLT, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectFloatImpl(b, a, ifFalse, ifTrue),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is less than [b], otherwise returns
 * [ifFalse].
 *
 * @param a The left-hand side [RemoteInt] for the less-than comparison.
 * @param b The right-hand side [RemoteInt] for the less-than comparison.
 * @param ifTrue The [RemoteString] expression to return if `a < b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a < b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfLt(
    a: RemoteInt,
    b: RemoteInt,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA < constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyIntSelect(a, b, IntComparisonOp.LT, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfLT, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectIntImpl(b, a, ifFalse, ifTrue),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is less than or equal to [b],
 * otherwise returns [ifFalse].
 *
 * @param a The left-hand side [RemoteFloat] for the comparison.
 * @param b The right-hand side [RemoteFloat] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a <= b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a <= b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfLe(
    a: RemoteFloat,
    b: RemoteFloat,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA <= constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyFloatSelect(a, b, FloatComparisonOp.LE, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfLE, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectFloatImpl(a, b, ifTrue, ifFalse),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is less than or equal to [b],
 * otherwise returns [ifFalse].
 *
 * @param a The left-hand side [RemoteInt] for the comparison.
 * @param b The right-hand side [RemoteInt] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a <= b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a <= b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfLe(
    a: RemoteInt,
    b: RemoteInt,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA <= constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyIntSelect(a, b, IntComparisonOp.LE, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfLE, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectIntImpl(a, b, ifTrue, ifFalse),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is greater than [b], otherwise returns
 * [ifFalse].
 *
 * @param a The left-hand side [RemoteFloat] for the comparison.
 * @param b The right-hand side [RemoteFloat] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a > b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a > b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfGt(
    a: RemoteFloat,
    b: RemoteFloat,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA > constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyFloatSelect(a, b, FloatComparisonOp.GT, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfGT, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectFloatImpl(a, b, ifFalse, ifTrue),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is greater than [b], otherwise returns
 * [ifFalse].
 *
 * @param a The left-hand side [RemoteInt] for the comparison.
 * @param b The right-hand side [RemoteInt] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a > b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a > b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfGt(
    a: RemoteInt,
    b: RemoteInt,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA > constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyIntSelect(a, b, IntComparisonOp.GT, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfGT, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectIntImpl(a, b, ifFalse, ifTrue),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is greater than or equal to [b],
 * otherwise returns [ifFalse].
 *
 * @param a The left-hand side [RemoteFloat] for the comparison.
 * @param b The right-hand side [RemoteFloat] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a >= b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a >= b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfGe(
    a: RemoteFloat,
    b: RemoteFloat,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA >= constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyFloatSelect(a, b, FloatComparisonOp.GE, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfGE, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectFloatImpl(b, a, ifTrue, ifFalse),
    )
}

/**
 * Returns a [RemoteString] that evaluates to [ifTrue] if [a] is greater than or equal to [b],
 * otherwise returns [ifFalse].
 *
 * @param a The left-hand side [RemoteInt] for the comparison.
 * @param b The right-hand side [RemoteInt] for the comparison.
 * @param ifTrue The [RemoteString] expression to return if `a >= b` evaluates to true.
 * @param ifFalse The [RemoteString] expression to return if `a >= b` evaluates to false.
 * @return A new [RemoteString] representing the selected value, evaluated remotely.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public fun selectIfGe(
    a: RemoteInt,
    b: RemoteInt,
    ifTrue: RemoteString,
    ifFalse: RemoteString,
): RemoteString {
    val constA = a.constantValueOrNull
    val constB = b.constantValueOrNull
    if (constA != null && constB != null) {
        return if (constA >= constB) ifTrue else ifFalse
    }
    StringPeepholes.trySimplifyIntSelect(a, b, IntComparisonOp.GE, ifTrue, ifFalse)?.let {
        return it
    }

    return RemoteString(
        constantValueOrNull = null,
        cacheKey =
            RemoteOperationCacheKey.create(StringOperationKey.SelectIfGE, a, b, ifTrue, ifFalse),
        lazyRemoteString = SelectIntImpl(b, a, ifTrue, ifFalse),
    )
}

internal interface LazyRemoteString {
    /**
     * @return The text ID for the RemoteString within the provided [RemoteComposeCreationState].
     */
    public fun reserveTextId(creationState: RemoteComposeCreationState): Int

    /**
     * @return The set of unicode code points needed to render this string, or null if that can\'t
     *   be statically determined.
     */
    public fun computeRequiredCodePointSet(creationState: RemoteComposeCreationState): Set<String>?
}

/** @return The string split up into a set of unicode code points. */
internal fun String.toCodePointSet(): Set<String> {
    val s = HashSet<String>()
    for (cPoint in codePoints()) {
        s.add(StringBuilder().appendCodePoint(cPoint).toString())
    }
    return s
}

internal fun mergeSets(a: Set<String>?, b: Set<String>?): Set<String>? {
    if (a == null || b == null) {
        return null
    }
    return a + b
}

/**
 * A mutable implementation of [RemoteString] whose value can be updated at runtime (for example,
 * via [setValueAction]).
 *
 * Distinct [MutableRemoteString] instances represent separate mutable variables and compare by
 * identity with `==`.
 */
@Stable
public sealed interface MutableRemoteString : RemoteString {
    /**
     * Creates a [RemoteAction] that updates this [MutableRemoteString] to [updatedValue] when
     * executed.
     *
     * The returned [RemoteAction] must be attached to an event handler to take effect.
     *
     * @sample androidx.compose.remote.creation.compose.samples.SetValueActionSample
     * @param updatedValue The new [RemoteString] value to assign when the action runs.
     * @return A [RemoteAction] representing the value change.
     */
    @CheckResult @Stable public fun setValueAction(updatedValue: RemoteString): RemoteAction

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public companion object {
        /**
         * Maps an existing mutable ID to a state instance.
         *
         * @param id The existing mutable ID.
         * @return A [MutableRemoteString] instance mapping to the ID.
         */
        internal fun createMutableForId(id: Int): MutableRemoteString = MutableRemoteStringImpl(id)
    }
}

private class MutableRemoteStringImpl(
    cacheKey: RemoteStateCacheKey,
    lazyRemoteString: LazyRemoteString,
) : BaseRemoteString(null, cacheKey, lazyRemoteString, isMutable = true), MutableRemoteString {
    override fun setValueAction(updatedValue: RemoteString): RemoteAction =
        ValueChangeAction(this, updatedValue)

    /** Create a MutableRemoteString from an existing id. */
    constructor(
        id: Int
    ) : this(
        cacheKey = RemoteStateIdKey(id),
        lazyRemoteString =
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) = id

                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) = null
            },
    )

    override fun adaptToType(candidate: RemoteValue<*>): RemoteValue<*> =
        if (candidate is MutableRemoteString) candidate else this
}

/**
 * Creates a [RemoteString] from a constant [String] [value].
 *
 * @param value The constant [String] value.
 * @return A [RemoteString] representing the constant string.
 */
public fun RemoteString(value: String): RemoteString =
    RemoteString(
        constantValueOrNull = value,
        cacheKey = RemoteConstantCacheKey(value, retainState = false),
        lazyRemoteString =
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) =
                    creationState.document.addText(value).id

                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) = value.toCodePointSet()
            },
    )

/**
 * Creates a [MutableRemoteString] initialized with [initialValue].
 *
 * @param initialValue The initial [String] value.
 * @return A [MutableRemoteString] initialized with [initialValue].
 */
@RememberInComposition
public fun MutableRemoteString(initialValue: String): MutableRemoteString =
    MutableRemoteStringImpl(
        cacheKey = RemoteStateInstanceKey(),
        lazyRemoteString =
            object : LazyRemoteString {
                override fun reserveTextId(creationState: RemoteComposeCreationState) =
                    creationState.document.addMutableText(initialValue).id

                override fun computeRequiredCodePointSet(
                    creationState: RemoteComposeCreationState
                ) = null
            },
    )

/** Extension property to convert a [String] to a [RemoteString]. */
public val String.rs: RemoteString
    get() {
        return RemoteString(this)
    }
