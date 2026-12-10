/*
 * Copyright (C) 2024 The Android Open Source Project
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

package androidx.ink.strokes

import androidx.annotation.FloatRange
import androidx.annotation.RestrictTo
import androidx.ink.brush.ExperimentalInkAnimationApi
import androidx.ink.brush.ExperimentalInkBarrelTwistApi
import androidx.ink.brush.InputToolType
import androidx.ink.nativeloader.InkInternalOnlyApi
import androidx.ink.nativeloader.NativePointer
import kotlin.jvm.JvmField
import kotlin.jvm.JvmOverloads

/**
 * A read-only view of an object that stores multiple [StrokeInput] values together in a more
 * memory-efficient manner than just `List<StrokeInput>`. The input points in this batch are
 * guaranteed to be consistent with one another – for example, they all have the same
 * [StrokeInput.toolType] and the same set of optional fields like pressure/tilt/orientation/twist,
 * and their timestamps are all monotonically non-decreasing. This can be an
 * [ImmutableStrokeInputBatch] for data that cannot change, or a [MutableStrokeInputBatch] for data
 * that is meant to be modified or incrementally built.
 */
@OptIn(InkInternalOnlyApi::class)
public abstract class StrokeInputBatch internal constructor(nativeAlloc: () -> Long) {

    @get:RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
    @InkInternalOnlyApi
    public val nativePointer: Long by NativePointer(nativeAlloc, StrokeInputBatchNative::free)

    /** Number of [StrokeInput] objects in the batch. */
    public val size: Int
        get() = StrokeInputBatchNative.getSize(nativePointer)

    /** `true` if there are no [StrokeInput] objects in the batch, and `false` otherwise. */
    public fun isEmpty(): Boolean = size == 0

    /**
     * How this input stream should be interpreted, as coming from a [InputToolType.MOUSE],
     * [InputToolType.TOUCH], or [InputToolType.STYLUS].
     */
    public fun getToolType(): InputToolType =
        InputToolType.fromInt(StrokeInputBatchNative.getToolType(nativePointer))

    /** The duration between the first and last input in milliseconds. */
    public fun getDurationMillis(): Long = StrokeInputBatchNative.getDurationMillis(nativePointer)

    /**
     * The physical distance in centimeters that the pointer must travel in order to produce an
     * input motion of one stroke unit. For stylus/touch, this is the real-world distance that the
     * stylus/fingertip must move in physical space; for mouse, this is the visual distance that the
     * mouse pointer must travel along the surface of the display.
     *
     * A value of [StrokeInput.NO_STROKE_UNIT_LENGTH] indicates that the relationship between stroke
     * space and physical space is unknown or ill-defined.
     */
    public fun getStrokeUnitLengthCm(): Float =
        StrokeInputBatchNative.getStrokeUnitLengthCm(nativePointer)

    /**
     * Whether [StrokeInput.strokeUnitLengthCm] has a valid value, which is something other than
     * [StrokeInput.NO_STROKE_UNIT_LENGTH].
     */
    public fun hasStrokeUnitLength(): Boolean =
        StrokeInputBatchNative.hasStrokeUnitLength(nativePointer)

    /**
     * Whether all of the individual inputs have a defined value for [StrokeInput.pressure]. If not,
     * then no input items have a pressure value.
     */
    public fun hasPressure(): Boolean = StrokeInputBatchNative.hasPressure(nativePointer)

    /**
     * Whether all of the individual inputs have a defined value for [StrokeInput.tiltRadians]. If
     * not, then no input items have a tilt value.
     */
    public fun hasTilt(): Boolean = StrokeInputBatchNative.hasTilt(nativePointer)

    /**
     * Whether all of the individual inputs have a defined value for
     * [StrokeInput.orientationRadians]. If not, then no input items have an orientation value.
     */
    public fun hasOrientation(): Boolean = StrokeInputBatchNative.hasOrientation(nativePointer)

    /**
     * Whether all of the individual inputs have a defined value for
     * [StrokeInput.getBarrelTwistRadians]. If not, then no input items have a barrel twist value.
     */
    @ExperimentalInkBarrelTwistApi
    public fun hasBarrelTwist(): Boolean = StrokeInputBatchNative.hasBarrelTwist(nativePointer)

    /**
     * Returns the per-stroke seed value that is combined with each
     * [androidx.ink.brush.behavior.NoiseNode.seed] in the brush to seed noise generators when
     * generating or regenerating a [Stroke] from this input batch. All brush coats and behaviors in
     * a stroke share this per-stroke seed, allowing different strokes with the same brush to vary
     * while still regenerating deterministically. If no seed value has yet been set for this input
     * batch, returns the default seed of zero.
     */
    public fun getNoiseSeed(): Int = StrokeInputBatchNative.getNoiseSeed(nativePointer)

    /**
     * Returns the [0, 1) value that will determine the stroke's overall paint animation progress at
     * some arbitrary zero clock state, so that different strokes can be animated correctly relative
     * to each other.
     */
    @ExperimentalInkAnimationApi
    @FloatRange(from = 0.0, to = 1.0, toInclusive = false)
    public fun getBasePaintAnimationPhase(): Float =
        StrokeInputBatchNative.getBasePaintAnimationPhase(nativePointer)

    /**
     * Gets the value of the i-th input. Requires that [index] is non-negative and less than [size].
     *
     * In performance-sensitive code, prefer to use [populate] to pass in a pre-allocated instance
     * and reuse that instance across multiple calls to this function.
     */
    public operator fun get(index: Int): StrokeInput = populate(index, StrokeInput())

    /**
     * Gets the value of the i-th input and overwrites [outStrokeInput], which it then returns.
     * Requires that [index] is non-negative and less than [size].
     */
    public fun populate(index: Int, outStrokeInput: StrokeInput): StrokeInput {
        require(index < size && index >= 0) { "index ($index) must be in [0, size=$size)" }
        StrokeInputBatchNative.populate(nativePointer, index, outStrokeInput)
        return outStrokeInput
    }

    public abstract fun toImmutable(): ImmutableStrokeInputBatch

    // Declared as a target for extension functions.
    public companion object
}

/**
 * An immutable implementation of [StrokeInputBatch]. For a mutable alternative, see
 * [MutableStrokeInputBatch].
 */
public class ImmutableStrokeInputBatch private constructor(nativeAlloc: () -> Long) :
    StrokeInputBatch(nativeAlloc) {

    public override fun toImmutable(): ImmutableStrokeInputBatch = this

    public override fun toString(): String = "ImmutableStrokeInputBatch(size=$size)"

    public companion object {
        /** Wrap a native `ink::StrokeInputBatch` with an [ImmutableStrokeInputBatch]. */
        @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP) // NonPublicApi
        @InkInternalOnlyApi
        @Suppress("MissingJvmstatic") // Internal-only API
        public fun wrapNative(nativeAlloc: () -> Long): ImmutableStrokeInputBatch {
            return ImmutableStrokeInputBatch(nativeAlloc)
        }

        /** An empty [ImmutableStrokeInputBatch]. */
        @JvmField
        public val EMPTY: ImmutableStrokeInputBatch =
            ImmutableStrokeInputBatch(StrokeInputBatchNative::create)
    }
}

/**
 * A mutable implementation of [StrokeInputBatch]. For an immutable alternative, see
 * [ImmutableStrokeInputBatch].
 *
 * Each appended [StrokeInput] value is validated compared to the existing batch contents. This
 * means:
 * 1) All floating point values are required to be finite and the format of all inputs must be
 *    consistent. This means all inputs must have the same set of optional member variables that
 *    hold a value. For example, every input holds a [StrokeInput.pressure] value if-and-only-if
 *    every other input holds a [StrokeInput.pressure] value. This is also true for
 *    [StrokeInput.tiltRadians], [StrokeInput.orientationRadians], and barrel twist via
 *    [StrokeInput.getBarrelTwistRadians].
 * 2) The sequence of [StrokeInput] values must not contain repeated x-y-t triplets, and the time
 *    values must be non-negative and non-decreasing.
 * 3) Values of [StrokeInput.strokeUnitLengthCm] must be finite and positive, or be
 *    [StrokeInput.NO_STROKE_UNIT_LENGTH].
 * 4) Values of [StrokeInput.pressure] must fall within the range of [0, 1] or be
 *    [StrokeInput.NO_PRESSURE]
 * 5) Values of [StrokeInput.tiltRadians] must fall within the range of [0, π/2] or be
 *    [StrokeInput.NO_TILT].
 * 6) Values of [StrokeInput.orientationRadians] must fall within the range of
 *    [0, 2π) or be [StrokeInput.NO_ORIENTATION].
 * 7) Values returned by [StrokeInput.getBarrelTwistRadians] must fall within the range of
 *    [0, 2π) or be [StrokeInput.NO_BARREL_TWIST].
 * 8) The [StrokeInput.toolType] and [StrokeInput.strokeUnitLengthCm] values must be the same across
 *    all inputs.
 */
@OptIn(
    InkInternalOnlyApi::class,
    ExperimentalInkAnimationApi::class,
    ExperimentalInkBarrelTwistApi::class,
)
public class MutableStrokeInputBatch : StrokeInputBatch(StrokeInputBatchNative::create) {

    /**
     * Clears all inputs from this batch and resets batch-level metadata, including the noise seed,
     * to their default values.
     */
    public fun clear() {
        MutableStrokeInputBatchNative.clear(nativePointer)
    }

    /**
     * Adds an [input] to the batch if valid.
     *
     * Inputs are invalid if they contain values out of the valid range, duplicate a previous input,
     * have an elapsed time before a previous input, or have a different tool type or set different
     * optional fields (pressure, tilt, orientation, or barrel twist) than the inputs already in the
     * batch.
     *
     * Returns this instance to allow call chaining.
     *
     * @param input The [StrokeInput] to add to the batch.
     * @return `this`
     * @throws IllegalArgumentException If the input is not valid. Note that this can be a common
     *   occurrence with real user input on certain devices, in particular due to duplicate or
     *   out-of-order inputs. Therefore, users should either catch and handle this exception or
     *   sanitize the input to avoid ensure validity before passing it to this function.
     */
    public fun add(input: StrokeInput): MutableStrokeInputBatch {
        return add(
            input.toolType,
            input.x,
            input.y,
            input.elapsedTimeMillis,
            input.strokeUnitLengthCm,
            input.pressure,
            input.tiltRadians,
            input.orientationRadians,
            input.getBarrelTwistRadians(),
        )
    }

    /**
     * Variant of [add] that takes individual parameters instead of a [StrokeInput].
     *
     * Returns this instance to allow call chaining.
     *
     * @param type The [InputToolType] to use for the input.
     * @param x The x-coordinate of the input position in stroke space.
     * @param y The y-coordinate of the input position in stroke space.
     * @param elapsedTimeMillis Non-negative number of milliseconds elapsed since the start of the
     *   stroke (usually `0` for the first input).
     * @param strokeUnitLengthCm The physical distance in centimeters that the pointer must travel
     *   in order to produce an input motion of one stroke unit. For stylus/touch, this is the
     *   real-world distance that the stylus/fingertip must move in physical space; for mouse, this
     *   is the visual distance that the mouse pointer must travel along the surface of the display.
     *   A value of [StrokeInput.NO_STROKE_UNIT_LENGTH] indicates that the relationship between
     *   stroke space and physical space is unknown or ill-defined.
     * @param pressure Must be within [0, 1] if present. Absence of [pressure] data is represented
     *   with [StrokeInput.NO_PRESSURE].
     * @param tiltRadians Must be within [0, π/2] if present. The angle in radians between a stylus
     *   and the line perpendicular to the plane of the screen. 0 is perpendicular to the screen and
     *   π/2 is flat against the drawing surface. Absence of [tiltRadians] data is represented with
     *   [StrokeInput.NO_TILT].
     * @param orientationRadians Must be within [0, 2π] if present. Indicates the direction in which
     *   the stylus is pointing in relation to the positive x axis in radians. A value of 0 means
     *   the ray from the stylus tip to the end is along positive x and values increase towards the
     *   positive y-axis. Absence of [orientationRadians] data is represented with
     *   [StrokeInput.NO_ORIENTATION].
     * @return `this`
     * @throws IllegalArgumentException If the input is not valid. Note that this can be a common
     *   occurrence with real user input on certain devices, in particular due to duplicate or
     *   out-of-order inputs. Therefore, users should either catch and handle this exception or
     *   sanitize the input to avoid ensure validity before passing it to this function.
     */
    @JvmOverloads
    public fun add(
        type: InputToolType,
        x: Float,
        y: Float,
        elapsedTimeMillis: Long,
        strokeUnitLengthCm: Float = StrokeInput.NO_STROKE_UNIT_LENGTH,
        pressure: Float = StrokeInput.NO_PRESSURE,
        tiltRadians: Float = StrokeInput.NO_TILT,
        orientationRadians: Float = StrokeInput.NO_ORIENTATION,
    ): MutableStrokeInputBatch =
        add(
            type,
            x,
            y,
            elapsedTimeMillis,
            strokeUnitLengthCm,
            pressure,
            tiltRadians,
            orientationRadians,
            StrokeInput.NO_BARREL_TWIST,
        )

    /**
     * Variant of [add] that takes individual parameters (including barrel twist) instead of a
     * [StrokeInput].
     *
     * Returns this instance to allow call chaining.
     *
     * @param type The [InputToolType] to use for the input.
     * @param x The x-coordinate of the input position in stroke space.
     * @param y The y-coordinate of the input position in stroke space.
     * @param elapsedTimeMillis Non-negative number of milliseconds elapsed since the start of the
     *   stroke (usually `0` for the first input).
     * @param strokeUnitLengthCm The physical distance in centimeters that the pointer must travel
     *   in order to produce an input motion of one stroke unit. For stylus/touch, this is the
     *   real-world distance that the stylus/fingertip must move in physical space; for mouse, this
     *   is the visual distance that the mouse pointer must travel along the surface of the display.
     *   A value of [StrokeInput.NO_STROKE_UNIT_LENGTH] indicates that the relationship between
     *   stroke space and physical space is unknown or ill-defined.
     * @param pressure Must be within [0, 1] if present. Absence of [pressure] data is represented
     *   with [StrokeInput.NO_PRESSURE].
     * @param tiltRadians Must be within [0, π/2] if present. The angle in radians between a stylus
     *   and the line perpendicular to the plane of the screen. 0 is perpendicular to the screen and
     *   π/2 is flat against the drawing surface. Absence of [tiltRadians] data is represented with
     *   [StrokeInput.NO_TILT].
     * @param orientationRadians Must be within [0, 2π] if present. Indicates the direction in which
     *   the stylus is pointing in relation to the positive x axis in radians. A value of 0 means
     *   the ray from the stylus tip to the end is along positive x and values increase towards the
     *   positive y-axis. Absence of [orientationRadians] data is represented with
     *   [StrokeInput.NO_ORIENTATION].
     * @param barrelTwistRadians Must be within [0, 2π]. Indicates the rotation of the stylus around
     *   its longitudinal axis. A value of zero means that the stylus is not rotated around its
     *   longitudinal axis, and values increase as the stylus rotates from the positive x axis
     *   towards the positive y axis (when looking down the stylus from its top towards its tip).
     *   Absence of [barrelTwistRadians] data is represented with [StrokeInput.NO_BARREL_TWIST].
     * @return `this`
     * @throws IllegalArgumentException If the input is not valid. Note that this can be a common
     *   occurrence with real user input on certain devices, in particular due to duplicate or
     *   out-of-order inputs. Therefore, users should either catch and handle this exception or
     *   sanitize the input to avoid ensure validity before passing it to this function.
     */
    @ExperimentalInkBarrelTwistApi
    @Suppress("MissingJvmstatic") // @JvmOverloads is on the non-experimental overload
    public fun add(
        type: InputToolType,
        x: Float,
        y: Float,
        elapsedTimeMillis: Long,
        strokeUnitLengthCm: Float = StrokeInput.NO_STROKE_UNIT_LENGTH,
        pressure: Float = StrokeInput.NO_PRESSURE,
        tiltRadians: Float = StrokeInput.NO_TILT,
        orientationRadians: Float = StrokeInput.NO_ORIENTATION,
        barrelTwistRadians: Float = StrokeInput.NO_BARREL_TWIST,
    ): MutableStrokeInputBatch {
        val success =
            MutableStrokeInputBatchNative.appendSingle(
                nativePointer,
                type.value,
                x,
                y,
                elapsedTimeMillis,
                strokeUnitLengthCm,
                pressure,
                tiltRadians,
                orientationRadians,
                barrelTwistRadians,
            )
        check(success) { "Should have thrown an exception if add failed." }
        return this
    }

    /**
     * Validates and appends an [inputBatch]. Invalid [inputBatch] will result in no change. An
     * exception will be thrown for invalid additions.
     *
     * This batch's noise seed is left unchanged, even when appending an [inputBatch] with a
     * different noise seed.
     */
    public fun add(inputBatch: StrokeInputBatch): MutableStrokeInputBatch {
        val success =
            MutableStrokeInputBatchNative.appendBatch(nativePointer, inputBatch.nativePointer)
        check(success) { "Should have thrown an exception if add failed." }
        return this
    }

    /**
     * Validates and appends a collection of [StrokeInput]. Invalid [inputs] will result in no
     * change. An exception will be thrown for invalid additions.
     *
     * Returns this instance to allow call chaining.
     *
     * @param inputs [Collection] of [StrokeInput]s to add to the batch.
     * @return `this`
     * @throws IllegalArgumentException If the input is not valid. Note that this can be a common
     *   occurrence with real user input on certain devices, in particular due to duplicate or
     *   out-of-order inputs. Therefore, users should either catch and handle this exception or
     *   sanitize the input to avoid ensure validity before passing it to this function.
     */
    public fun add(inputs: Collection<StrokeInput>): MutableStrokeInputBatch {
        val tempBatchBuilder = MutableStrokeInputBatch()

        // Confirm all inputs are valid by first adding them to their own StrokeInputBatch in order
        // to
        // perform a group add operation to *this* batch.
        for (input in inputs) {
            val success =
                MutableStrokeInputBatchNative.appendSingle(
                    tempBatchBuilder.nativePointer,
                    input.toolType.value,
                    input.x,
                    input.y,
                    input.elapsedTimeMillis,
                    input.strokeUnitLengthCm,
                    input.pressure,
                    input.tiltRadians,
                    input.orientationRadians,
                    input.getBarrelTwistRadians(),
                )
            check(success) { "Should have thrown an exception if add failed." }
        }
        val success =
            MutableStrokeInputBatchNative.appendBatch(nativePointer, tempBatchBuilder.nativePointer)
        check(success) { "Should have thrown an exception if add failed." }
        return this
    }

    /**
     * Sets the per-stroke seed value that is combined with each
     * [androidx.ink.brush.behavior.NoiseNode.seed] when generating or regenerating a [Stroke] from
     * this input batch.
     *
     * Note that [InProgressStroke.enqueueInputs] ignores the noise seed on incoming batches; pass
     * the per-stroke seed to [InProgressStroke.start] instead.
     */
    public fun setNoiseSeed(seed: Int) {
        MutableStrokeInputBatchNative.setNoiseSeed(nativePointer, seed)
    }

    /**
     * Sets the stroke's base paint animation phase at clock state zero.
     *
     * This value determines the `[0, 1)` paint animation progress returned by
     * [getBasePaintAnimationPhase]; finite values outside that range are wrapped modulo 1. For
     * newly-drawn strokes, this value should generally be computed with
     * [StrokePaintAnimationClock.calculateBasePaintAnimationPhaseForNewStroke] so that the stroke
     * starts at paint animation progress 0 at the current clock state for its first input.
     *
     * Note that it doesn't especially matter what clock is being used by the environment creating
     * the stroke, since this value only matters for capturing the relative paint animation phases
     * between multiple strokes created in the same environment: if such strokes are serialized and
     * later loaded in a different environment with a different clock that uses a different zero
     * point, they will still maintain the same relative phases.
     *
     * @param phase The finite paint animation progress at clock state zero, in `[0, 1)` (wrapped
     *   modulo 1 if outside that range).
     * @throws IllegalArgumentException If [phase] is not finite.
     */
    @ExperimentalInkAnimationApi
    public fun setBasePaintAnimationPhase(
        @FloatRange(from = 0.0, to = 1.0, toInclusive = false) phase: Float
    ) {
        require(phase.isFinite()) { "Base paint animation phase must be finite, got $phase." }
        MutableStrokeInputBatchNative.setBasePaintAnimationPhase(nativePointer, phase)
    }

    /** Create [ImmutableStrokeInputBatch] with the accumulated StrokeInputs. */
    public override fun toImmutable(): ImmutableStrokeInputBatch =
        if (isEmpty() && getNoiseSeed() == 0 && getBasePaintAnimationPhase() == 0.0f) {
            ImmutableStrokeInputBatch.EMPTY
        } else {
            val currentPointer = nativePointer
            ImmutableStrokeInputBatch.wrapNative {
                MutableStrokeInputBatchNative.newCopy(currentPointer)
            }
        }

    public override fun toString(): String = "MutableStrokeInputBatch(size=$size)"
}

expect internal object StrokeInputBatchNative {
    fun create(): Long

    fun free(nativePointer: Long)

    fun getSize(nativePointer: Long): Int

    fun getToolType(nativePointer: Long): Int

    fun getDurationMillis(nativePointer: Long): Long

    fun getStrokeUnitLengthCm(nativePointer: Long): Float

    fun hasStrokeUnitLength(nativePointer: Long): Boolean

    fun hasPressure(nativePointer: Long): Boolean

    fun hasTilt(nativePointer: Long): Boolean

    fun hasOrientation(nativePointer: Long): Boolean

    fun hasBarrelTwist(nativePointer: Long): Boolean

    fun getNoiseSeed(nativePointer: Long): Int

    fun getBasePaintAnimationPhase(nativePointer: Long): Float

    fun populate(nativePointer: Long, index: Int, input: StrokeInput)
}

expect internal object MutableStrokeInputBatchNative {
    fun clear(nativePointer: Long)

    fun appendSingle(
        nativePointer: Long,
        type: Int,
        x: Float,
        y: Float,
        elapsedTimeMillis: Long,
        strokeUnitLengthCm: Float,
        pressure: Float,
        tilt: Float,
        orientation: Float,
        barrelTwist: Float,
    ): Boolean

    fun appendBatch(nativePointer: Long, addedNativePointer: Long): Boolean

    fun newCopy(nativePointer: Long): Long

    fun setNoiseSeed(nativePointer: Long, seed: Int)

    fun setBasePaintAnimationPhase(nativePointer: Long, phase: Float)
}
