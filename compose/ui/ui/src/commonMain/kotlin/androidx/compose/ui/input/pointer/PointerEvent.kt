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

@file:Suppress("NOTHING_TO_INLINE", "KotlinRedundantDiagnosticSuppress")

package androidx.compose.ui.input.pointer

import androidx.compose.runtime.Immutable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.internal.JvmDefaultWithCompatibility
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize

/** A [Modifier.Element] that can interact with pointer input. */
@JvmDefaultWithCompatibility
public interface PointerInputModifier : Modifier.Element {
    public val pointerInputFilter: PointerInputFilter
}

/**
 * A [PointerInputFilter] represents a single entity that receives [PointerInputChange]s),
 * interprets them, and consumes the aspects of the changes that it is react to such that other
 * [PointerInputFilter]s don't also react to them.
 */
public abstract class PointerInputFilter {

    /**
     * Invoked when pointers that previously hit this [PointerInputFilter] have changed. It is
     * expected that any [PointerInputChange]s that are used during this event and should not be
     * considered valid to be used in other filters should be marked as consumed by calling
     * [PointerInputChange.consume].
     *
     * @param pointerEvent The list of [PointerInputChange]s with positions relative to this
     *   [PointerInputFilter].
     * @param pass The [PointerEventPass] in which this function is being called.
     * @param bounds The width and height associated with this [PointerInputFilter].
     * @see PointerInputChange
     * @see PointerEventPass
     */
    public abstract fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    )

    /**
     * Invoked to notify the handler that no more calls to [PointerInputFilter] will be made, until
     * at least new pointers exist. This can occur for a few reasons:
     * 1. Android dispatches `ACTION_CANCEL` to Compose.
     * 2. This [PointerInputFilter] is no longer associated with a
     *    [androidx.compose.ui.node.LayoutNode].
     * 3. This [PointerInputFilter]'s associated [androidx.compose.ui.node.LayoutNode] is no longer
     *    in the composition tree.
     */
    public abstract fun onCancel()

    internal var layoutCoordinates: LayoutCoordinates? = null

    /** The layout size assigned to this [PointerInputFilter]. */
    public val size: IntSize
        get() = layoutCoordinates?.size ?: IntSize.Zero

    internal var isAttached: Boolean = false

    /**
     * Intercept pointer input that children receive even if the pointer is out of bounds.
     *
     * If `true`, and a child has been moved out of this layout and receives an event, this will
     * receive that event. If `false`, a child receiving pointer input outside of the bounds of this
     * layout will not trigger any events in this.
     */
    public open val interceptOutOfBoundsChildEvents: Boolean
        get() = false

    /**
     * If `false`, then this [PointerInputFilter] will not allow siblings under it to respond to
     * events. If `true`, this will have the first chance to respond and the next sibling under will
     * then get a chance to respond as well. This trigger acts at the Layout level, so if any
     * [PointerInputFilter]s on a Layout has [shareWithSiblings] set to `true` then the Layout will
     * share with siblings.
     *
     * Setting this true everywhere or high in the UI tree can negatively impact performance.
     * Therefore, use it sparingly and only at the nearest shared parent of the two target UI
     * elements.
     */
    public open val shareWithSiblings: Boolean
        get() = false
}

/** Describes a pointer input change event that has occurred at a particular point in time. */
public expect class PointerEvent
internal constructor(
    changes: List<PointerInputChange>,
    internalPointerEvent: InternalPointerEvent?,
) {
    /** @param changes The changes. */
    public constructor(changes: List<PointerInputChange>)

    /** The changes. */
    public val changes: List<PointerInputChange>

    /** The state of buttons (e.g. mouse or stylus buttons) during this event. */
    public val buttons: PointerButtons

    /** The state of modifier keys during this event. */
    public val keyboardModifiers: PointerKeyboardModifiers

    /** The primary reason the [PointerEvent] was sent. */
    public var type: PointerEventType
        internal set
}

/** Contains the state of pointer buttons (e.g. mouse and stylus buttons). */
@kotlin.jvm.JvmInline public value class PointerButtons(internal val packedValue: Int = 0)

/**
 * `true` when the primary button (left mouse button) is pressed or `false` when it isn't pressed.
 */
public expect val PointerButtons.isPrimaryPressed: Boolean

/**
 * `true` when the secondary button (right mouse button) is pressed or `false` when it isn't
 * pressed.
 */
public expect val PointerButtons.isSecondaryPressed: Boolean

/**
 * `true` when the tertiary button (middle mouse button) is pressed or `false` when it isn't
 * pressed.
 */
public expect val PointerButtons.isTertiaryPressed: Boolean

/**
 * `true` when the back button (mouse back button) is pressed or `false` when it isn't pressed or
 * there is no mouse button assigned to "back."
 */
public expect val PointerButtons.isBackPressed: Boolean

/**
 * `true` when the forward button (mouse forward button) is pressed or `false` when it isn't pressed
 * or there is no button assigned to "forward."
 */
public expect val PointerButtons.isForwardPressed: Boolean

/**
 * Returns `true` when the button at [buttonIndex] is pressed and `false` when it isn't pressed.
 * This method can handle buttons that haven't been assigned a designated purpose like
 * [isPrimaryPressed] and [isSecondaryPressed].
 */
public expect fun PointerButtons.isPressed(buttonIndex: Int): Boolean

/** Returns `true` if any button is pressed or `false` if all buttons are released. */
public expect val PointerButtons.areAnyPressed: Boolean

/**
 * Returns the index of first button pressed as used in [isPressed] or `-1` if no button is pressed.
 */
public expect fun PointerButtons.indexOfFirstPressed(): Int

/**
 * Returns the index of last button pressed as used in [isPressed] or `-1` if no button is pressed.
 */
public expect fun PointerButtons.indexOfLastPressed(): Int

/**
 * Contains the state of modifier keys, such as Shift, Control, and Alt, as well as the state of the
 * lock keys, such as Caps Lock and Num Lock.
 */
@kotlin.jvm.JvmInline public value class PointerKeyboardModifiers(internal val packedValue: Int = 0)

/** `true` when the Control key is pressed. */
public expect val PointerKeyboardModifiers.isCtrlPressed: Boolean

/**
 * `true` when the Meta key is pressed. This is commonly associated with the Windows or Command key
 * on some keyboards.
 */
public expect val PointerKeyboardModifiers.isMetaPressed: Boolean

/**
 * `true` when the Alt key is pressed. This is commonly associated with the Option key on some
 * keyboards.
 */
public expect val PointerKeyboardModifiers.isAltPressed: Boolean

/** `true` when the AltGraph key is pressed. */
public expect val PointerKeyboardModifiers.isAltGraphPressed: Boolean

/** `true` when the Sym key is pressed. */
public expect val PointerKeyboardModifiers.isSymPressed: Boolean

/** `true` when the Shift key is pressed. */
public expect val PointerKeyboardModifiers.isShiftPressed: Boolean

/** `true` when the Function key is pressed. */
public expect val PointerKeyboardModifiers.isFunctionPressed: Boolean

/** `true` when the keyboard's Caps Lock is on. */
public expect val PointerKeyboardModifiers.isCapsLockOn: Boolean

/** `true` when the keyboard's Scroll Lock is on. */
public expect val PointerKeyboardModifiers.isScrollLockOn: Boolean

/** `true` when the keyboard's Num Lock is on. */
public expect val PointerKeyboardModifiers.isNumLockOn: Boolean

/** The device type that produces a [PointerInputChange], such as a mouse or stylus. */
@kotlin.jvm.JvmInline
public value class PointerType private constructor(private val value: Int) {

    public override fun toString(): String =
        when (value) {
            1 -> "Touch"
            2 -> "Mouse"
            3 -> "Stylus"
            4 -> "Eraser"
            else -> "Unknown"
        }

    public companion object {
        /** An unknown device type or the device type isn't relevant. */
        public val Unknown: PointerType
            get() = PointerType(0)

        /** Touch (finger) input. */
        public val Touch: PointerType
            get() = PointerType(1)

        /** A mouse pointer. */
        public val Mouse: PointerType
            get() = PointerType(2)

        /** A stylus. */
        public val Stylus: PointerType
            get() = PointerType(3)

        /** An eraser or an inverted stylus. */
        public val Eraser: PointerType
            get() = PointerType(4)
    }
}

/** Indicates the primary reason that the [PointerEvent] was sent. */
@kotlin.jvm.JvmInline
public value class PointerEventType private constructor(internal val value: Int) {
    public companion object {
        /** An unknown reason for the event. */
        public val Unknown: PointerEventType
            get() = PointerEventType(0)

        /** A button on the device was pressed or a new pointer was detected. */
        public val Press: PointerEventType
            get() = PointerEventType(1)

        /** A button on the device was released or a pointer was raised. */
        public val Release: PointerEventType
            get() = PointerEventType(2)

        /** The cursor or one or more touch pointers was moved. */
        public val Move: PointerEventType
            get() = PointerEventType(3)

        /**
         * The cursor has entered the input region. This will only be sent after the cursor is
         * hovering when in the input region.
         *
         * For example, the user's cursor is outside the input region and presses the button prior
         * to entering the input region. The [Enter] event will be sent when the button is released
         * inside the input region.
         */
        public val Enter: PointerEventType
            get() = PointerEventType(4)

        /**
         * A cursor device or elevated stylus exited the input region. This will only follow an
         * [Enter] event, so if a cursor with the button pressed enters and exits region, neither
         * [Enter] nor [Exit] will be sent for the input region. However, if a cursor enters the
         * input region, then a button is pressed, then the cursor exits and reenters, [Enter],
         * [Exit], and [Enter] will be received.
         */
        public val Exit: PointerEventType
            get() = PointerEventType(5)

        /**
         * A scroll event was sent. This can happen, for example, due to a mouse scroll wheel. This
         * event indicates that the [PointerInputChange.scrollDelta]'s [Offset] is non-zero.
         */
        public val Scroll: PointerEventType
            get() = PointerEventType(6)

        /**
         * A scale started. This can happen, for example, due to a trackpad gesture recognized by
         * the platform. Such a gesture will start with an event of [ScaleStart], followed by some
         * number of [ScaleChange]s, and finally a [ScaleEnd].
         */
        public val ScaleStart: PointerEventType
            get() = PointerEventType(7)

        /**
         * An intermediate scale move. This can happen, for example, due to a trackpad gesture
         * recognized by the platform. This event indicates that the
         * [PointerInputChange.scaleFactor]'s [Offset] may be different from 1.
         */
        public val ScaleChange: PointerEventType
            get() = PointerEventType(8)

        /**
         * A scale ended. This can happen, for example, due to a trackpad gesture recognized by the
         * platform.
         */
        public val ScaleEnd: PointerEventType
            get() = PointerEventType(9)

        /**
         * A pan started. This can happen, for example, due to a trackpad gesture recognized by the
         * platform. Such a gesture will start with an event type of [PanStart], followed by some
         * number of [PanMove]s, and finally a [PanEnd]
         */
        public val PanStart: PointerEventType
            get() = PointerEventType(10)

        /**
         * An intermediate pan move. This can happen, for example, due to a trackpad gesture
         * recognized by the platform. This event indicates that the
         * [PointerInputChange.panOffset]'s [Offset] may be non-zero.
         */
        public val PanMove: PointerEventType
            get() = PointerEventType(11)

        /** A pan ended. This can happen, for example, due to a trackpad gesture. */
        public val PanEnd: PointerEventType
            get() = PointerEventType(12)
    }

    public override fun toString(): String =
        when (this) {
            Press -> "Press"
            Release -> "Release"
            Move -> "Move"
            Enter -> "Enter"
            Exit -> "Exit"
            Scroll -> "Scroll"
            ScaleStart -> "ScaleStart"
            ScaleChange -> "ScaleChange"
            ScaleEnd -> "ScaleFinish"
            PanStart -> "PanStart"
            PanMove -> "Pan"
            PanEnd -> "PanEnd"
            else -> "Unknown"
        }
}

/**
 * Describes a change that has occurred for a particular pointer, as well as how much of the change
 * has been consumed (meaning, used by a node in the UI).
 *
 * The [position] represents the position of the pointer relative to the element that this
 * [PointerInputChange] is being dispatched to.
 *
 * Note 1: A [PointerEvent]'s [PointerEventType] is the cause of an event and the associated
 * [PointerInputChange]'s properties reflecting that. Most of those are exclusive, in other words, a
 * Press/Release [PointerEventType] will not cause a [scrollDelta] change and a Scroll
 * [PointerEventType] will not cause a pressed or [previousPressed] change. However, either a a
 * Scroll or a Press/Release may contain a position change in its [PointerInputChange]s. (You can
 * imagine one finger moving while another is lifted up.)
 *
 * Examples of [PointerEventType] and the associated [PointerInputChange] property changes:
 * - Press -> press will change (position may change) but scroll delta will not.
 * - Release -> press will change (position may change) but scroll delta will not.
 * - Move -> position will change but press and scroll delta will not.
 * - Scroll -> scroll delta will change (position may change) but press will not.
 *
 * Note 2: The [position] values can be outside the actual bounds of the element itself meaning the
 * numbers can be negative or larger than the element bounds.
 *
 * The [previousPosition] represents the position of the pointer offset to the current position of
 * the pointer relative to the screen.
 *
 * This means that [position] and [previousPosition] can always be used to understand how much a
 * pointer has moved relative to an element, even if that element is moving along with the changes
 * to the pointer. For example, if a pointer touches a 1x1 pixel box in the middle, [position] will
 * report a position of (0, 0) when dispatched to it. If the next event moves x position 5 pixels,
 * [position] will report (5, 0) and [previousPosition] will report (0, 0). If the box moves all 5
 * pixels, and the next event represents the pointer moving along the x axis for 5 more pixels,
 * [position] will again report (5, 0) and [previousPosition] will report (0, 0).
 *
 * @param id The unique id of the pointer associated with this [PointerInputChange].
 * @param uptimeMillis The time of the current pointer event, in milliseconds. The start (`0`) time
 *   is platform-dependent
 * @param position The [Offset] of the current pointer event, relative to the containing element
 *   (values can be negative or larger than the element bounds).
 * @param pressed `true` if the pointer event is considered "pressed." For example, finger touching
 *   the screen or a mouse button is pressed [pressed] would be `true`.
 * @param pressure The pressure of the of the pointer event
 * @param previousUptimeMillis The [uptimeMillis] of the previous pointer event
 * @param previousPosition The [Offset] of the previous pointer event, offset to the [position] and
 *   relative to the containing element.
 * @param previousPressed `true` if the pointer event was considered "pressed." For example , if a
 *   finger was touching the screen or a mouse button was pressed, [previousPressed] would be
 *   `true`.
 * @param isInitiallyConsumed whether the change was consumed from the start or not. This value can
 *   change over time as change is propagated through the pointer handlers. To query the actual
 *   status of the change use [isConsumed]
 * @param type The device type that produced the event, such as [mouse][PointerType.Mouse], or
 *   [touch][PointerType.Touch].
 * @param scrollDelta The change in scroll position along the horizontal and vertical axes. Note
 *   that this value is platform-dependent and is not normalized to pixel coordinates:
 *     - **Desktop & Android**: Measured in platform-specific mouse wheel tick units.
 *     - **Web**: Raw delta values directly from the browser's `WheelEvent`.
 *     - **iOS**: Native scroll gesture delta.
 *
 *   Also consider handling [panOffset], which represents trackpad scroll gestures.
 *
 * @param scaleFactor A multiplicative scale factor indicating the amount of scale to perform as
 *   part of this pointer input change. A value of `1f` indicates no scale, a value less than `1f`
 *   indicates a scale down, commonly causing a zoom out, and a value greater than `1f` indicates a
 *   scale up, commonly causing a zoom in.
 * @param panOffset An [Offset] in pixel coordinates indicating an amount of panning. Also consider
 *   handling [scrollDelta], which represents a similar action from mouse wheels.
 */
@Immutable
public class PointerInputChange(
    public val id: PointerId,
    public val uptimeMillis: Long,
    public val position: Offset,
    public val pressed: Boolean,
    public val pressure: Float,
    public val previousUptimeMillis: Long,
    public val previousPosition: Offset,
    public val previousPressed: Boolean,
    isInitiallyConsumed: Boolean,
    public val type: PointerType = PointerType.Touch,
    public val scrollDelta: Offset = Offset.Zero,
    public val scaleFactor: Float = 1f,
    public val panOffset: Offset = Offset.Zero,
) {
    public constructor(
        id: PointerId,
        uptimeMillis: Long,
        position: Offset,
        pressed: Boolean,
        previousUptimeMillis: Long,
        previousPosition: Offset,
        previousPressed: Boolean,
        isInitiallyConsumed: Boolean,
        type: PointerType = PointerType.Touch,
        scrollDelta: Offset = Offset.Zero,
        scaleFactor: Float = 1f,
        panOffset: Offset = Offset.Zero,
    ) : this(
        id = id,
        uptimeMillis = uptimeMillis,
        position = position,
        pressed = pressed,
        pressure = 1.0f,
        previousUptimeMillis = previousUptimeMillis,
        previousPosition = previousPosition,
        previousPressed = previousPressed,
        isInitiallyConsumed = isInitiallyConsumed,
        type = type,
        scrollDelta = scrollDelta,
        scaleFactor = scaleFactor,
        panOffset = panOffset,
    )

    @Deprecated(message = "Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public constructor(
        id: PointerId,
        uptimeMillis: Long,
        position: Offset,
        pressed: Boolean,
        pressure: Float,
        previousUptimeMillis: Long,
        previousPosition: Offset,
        previousPressed: Boolean,
        isInitiallyConsumed: Boolean,
        type: PointerType = PointerType.Touch,
        scrollDelta: Offset = Offset.Zero,
    ) : this(
        id = id,
        uptimeMillis = uptimeMillis,
        position = position,
        pressed = pressed,
        pressure = pressure,
        previousUptimeMillis = previousUptimeMillis,
        previousPosition = previousPosition,
        previousPressed = previousPressed,
        isInitiallyConsumed = isInitiallyConsumed,
        type = type,
        scrollDelta = scrollDelta,
    )

    @Deprecated(message = "Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public constructor(
        id: PointerId,
        uptimeMillis: Long,
        position: Offset,
        pressed: Boolean,
        previousUptimeMillis: Long,
        previousPosition: Offset,
        previousPressed: Boolean,
        isInitiallyConsumed: Boolean,
        type: PointerType = PointerType.Touch,
        scrollDelta: Offset = Offset.Zero,
    ) : this(
        id = id,
        uptimeMillis = uptimeMillis,
        position = position,
        pressed = pressed,
        previousUptimeMillis = previousUptimeMillis,
        previousPosition = previousPosition,
        previousPressed = previousPressed,
        isInitiallyConsumed = isInitiallyConsumed,
        type = type,
        scrollDelta = scrollDelta,
    )

    @Deprecated(
        level = DeprecationLevel.HIDDEN,
        replaceWith =
            ReplaceWith(
                "this(id, uptimeMillis, position, pressed, previousUptimeMillis," +
                    " previousPosition, previousPressed," +
                    " consumed.downChange || consumed.positionChange, type, Offset.Zero)"
            ),
        message = "Use another constructor with `scrollDelta` and without `ConsumedData` instead",
    )
    @Suppress("DEPRECATION")
    public constructor(
        id: PointerId,
        uptimeMillis: Long,
        position: Offset,
        pressed: Boolean,
        previousUptimeMillis: Long,
        previousPosition: Offset,
        previousPressed: Boolean,
        consumed: ConsumedData,
        type: PointerType = PointerType.Touch,
    ) : this(
        id,
        uptimeMillis,
        position,
        pressed,
        pressure = 1.0f,
        previousUptimeMillis,
        previousPosition,
        previousPressed,
        consumed.downChange || consumed.positionChange,
        type,
        Offset.Zero,
    )

    internal constructor(
        id: PointerId,
        uptimeMillis: Long,
        position: Offset,
        pressed: Boolean,
        pressure: Float,
        previousUptimeMillis: Long,
        previousPosition: Offset,
        previousPressed: Boolean,
        isInitiallyConsumed: Boolean,
        type: PointerType,
        historical: List<HistoricalChange>,
        scrollDelta: Offset,
        scaleFactor: Float,
        panOffset: Offset,
        originalEventPosition: Offset,
    ) : this(
        id = id,
        uptimeMillis = uptimeMillis,
        position = position,
        pressed = pressed,
        pressure = pressure,
        previousUptimeMillis = previousUptimeMillis,
        previousPosition = previousPosition,
        previousPressed = previousPressed,
        isInitiallyConsumed = isInitiallyConsumed,
        type = type,
        scrollDelta = scrollDelta,
        scaleFactor = scaleFactor,
        panOffset = panOffset,
    ) {
        _historical = historical
        this.originalEventPosition = originalEventPosition
    }

    /**
     * Optional high-frequency pointer moves in between the last two dispatched events. Can be used
     * for extra accuracy when input rate exceeds framerate.
     */
    // With these experimental annotations, the API can be either cleanly removed or
    // stabilized. It doesn't appear in current.txt; and in experimental_current.txt,
    // it has the same effect as a primary constructor val.
    public val historical: List<HistoricalChange>
        get() = _historical ?: listOf()

    private var _historical: List<HistoricalChange>? = null

    internal var originalEventPosition: Offset = Offset.Zero

    /**
     * Indicates whether the change was consumed or not. Note that the change must be consumed in
     * full as there's no partial consumption system provided.
     */
    public val isConsumed: Boolean
        get() = consumedDelegate?.isConsumed ?: (downChange || positionChange)

    internal var downChange = isInitiallyConsumed
    internal var positionChange = isInitiallyConsumed
    // Used by shallow copies (see [copy]) to share the consumed state across pointer input changes
    internal var consumedDelegate: PointerInputChange? = null

    /**
     * Consume change event, claiming all the corresponding change info to the caller. This is
     * usually needed when, button, when being clicked, consumed the "up" event so no other parents
     * of this button could consume this "up" again.
     *
     * "Consumption" is just an indication of the claim and each pointer input handler
     * implementation must manually check this flag to respect it.
     */
    public fun consume() {
        if (consumedDelegate == null) {
            downChange = true
            positionChange = true
        } else {
            consumedDelegate?.consume()
        }
    }

    @Suppress("DEPRECATION") private var _consumed: ConsumedData? = null

    @Deprecated("use isConsumed and consume() pair of methods instead")
    @Suppress("DEPRECATION")
    public val consumed: ConsumedData
        get() {
            if (_consumed == null) {
                _consumed = ConsumedData(this)
            }
            return _consumed!!
        }

    @Deprecated(
        level = DeprecationLevel.HIDDEN,
        replaceWith =
            ReplaceWith(
                "copy(id,currentTime, currentPosition, currentPressed, previousTime," +
                    "previousPosition, previousPressed, consumed, type, this.scrollDelta)"
            ),
        message = "Use another copy() method with scrollDelta parameter instead",
    )
    @Suppress("DEPRECATION")
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        consumed: ConsumedData = this.consumed,
        type: PointerType = this.type,
    ): PointerInputChange =
        PointerInputChange(
                id = id,
                uptimeMillis = currentTime,
                position = currentPosition,
                pressed = currentPressed,
                pressure = this.pressure,
                previousUptimeMillis = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                isInitiallyConsumed = consumed.downChange || consumed.positionChange,
                type = type,
                historical = this.historical,
                scrollDelta = this.scrollDelta,
                scaleFactor = this.scaleFactor,
                panOffset = this.panOffset,
                originalEventPosition = this.originalEventPosition,
            )
            .also {
                // This method makes a deep copy, copy the consumed state directly without setting
                // the consumed delegate, which is used for shallow copies.
                it.positionChange = this.positionChange
                it.downChange = this.downChange
            }

    /**
     * Make a shallow copy of the [PointerInputChange]
     *
     * **NOTE:** Due to the need of the inner contract of the [PointerInputChange], this method
     * performs a shallow copy of the [PointerInputChange]. Any [consume] call between any of the
     * copies will consume any other copy automatically. Therefore, copy with the new [isConsumed]
     * is not possible. Consider creating a new [PointerInputChange]
     */
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        type: PointerType = this.type,
        scrollDelta: Offset = this.scrollDelta,
    ): PointerInputChange =
        copy(
                id = id,
                currentTime = currentTime,
                currentPosition = currentPosition,
                currentPressed = currentPressed,
                pressure = this.pressure,
                previousTime = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                type = type,
                historical = this.historical,
                scrollDelta = scrollDelta,
            )
            .also {
                // This method makes a shallow copy, copy the delegate to share the consumed state
                // across instances. The local consumed state is irrelevant since we won't look at
                // it, meaning there's no need to copy positionChange and downChange.
                it.consumedDelegate = this.consumedDelegate ?: this
            }

    @Suppress("DEPRECATION")
    @Deprecated(
        "Partial consumption has been deprecated. Use copy() instead without `consumed` " +
            "parameter to create a shallow copy or a constructor to create a new " +
            "PointerInputChange",
        replaceWith =
            ReplaceWith(
                "copy(id, currentTime, currentPosition, currentPressed, previousTime, " +
                    "previousPosition, previousPressed, type, scrollDelta)"
            ),
    )
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        consumed: ConsumedData,
        type: PointerType = this.type,
        scrollDelta: Offset = this.scrollDelta,
    ): PointerInputChange =
        PointerInputChange(
                id = id,
                uptimeMillis = currentTime,
                position = currentPosition,
                pressed = currentPressed,
                pressure = this.pressure,
                previousUptimeMillis = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                isInitiallyConsumed = consumed.downChange || consumed.positionChange,
                type = type,
                historical = this.historical,
                scrollDelta = scrollDelta,
                scaleFactor = this.scaleFactor,
                panOffset = this.panOffset,
                originalEventPosition = this.originalEventPosition,
            )
            .also {
                // This method makes a deep copy, copy the consumed state directly without setting
                // the consumed delegate, which is used for shallow copies.
                it.positionChange = this.positionChange
                it.downChange = this.downChange
            }

    /**
     * Make a shallow copy of the [PointerInputChange]
     *
     * **NOTE:** Due to the need of the inner contract of the [PointerInputChange], this method
     * performs a shallow copy of the [PointerInputChange]. Any [consume] call between any of the
     * copies will consume any other copy automatically. Therefore, copy with the new [isConsumed]
     * is not possible. Consider creating a new [PointerInputChange].
     */
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        pressure: Float = this.pressure,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        type: PointerType = this.type,
        scrollDelta: Offset = this.scrollDelta,
    ): PointerInputChange =
        PointerInputChange(
                id = id,
                uptimeMillis = currentTime,
                position = currentPosition,
                pressed = currentPressed,
                pressure = pressure,
                previousUptimeMillis = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                isInitiallyConsumed = false, // doesn't matter, we will copy the consumed booleans
                type = type,
                historical = this.historical,
                scrollDelta = scrollDelta,
                scaleFactor = this.scaleFactor,
                panOffset = this.panOffset,
                originalEventPosition = this.originalEventPosition,
            )
            .also {
                // This method makes a shallow copy, copy the delegate to share the consumed state
                // across instances. The local consumed state is irrelevant since we won't look at
                // it, meaning there's no need to copy positionChange and downChange.
                it.consumedDelegate = this.consumedDelegate ?: this
            }

    /**
     * Make a shallow copy of the [PointerInputChange]
     *
     * **NOTE:** Due to the need of the inner contract of the [PointerInputChange], this method
     * performs a shallow copy of the [PointerInputChange]. Any [consume] call between any of the
     * copies will consume any other copy automatically. Therefore, copy with the new [isConsumed]
     * is not possible. Consider creating a new [PointerInputChange].
     */
    @ExperimentalComposeUiApi
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        type: PointerType = this.type,
        historical: List<HistoricalChange>,
        scrollDelta: Offset = this.scrollDelta,
    ): PointerInputChange =
        copy(
                id = id,
                currentTime = currentTime,
                currentPosition = currentPosition,
                currentPressed = currentPressed,
                pressure = this.pressure,
                previousTime = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                type = type,
                historical = historical,
                scrollDelta = scrollDelta,
            )
            .also {
                // This method makes a shallow copy, copy the delegate to share the consumed state
                // across instances. The local consumed state is irrelevant since we won't look at
                // it, meaning there's no need to copy positionChange and downChange.
                it.consumedDelegate = this.consumedDelegate ?: this
            }

    /**
     * Make a shallow copy of the [PointerInputChange]
     *
     * **NOTE:** Due to the need of the inner contract of the [PointerInputChange], this method
     * performs a shallow copy of the [PointerInputChange]. Any [consume] call between any of the
     * copies will consume any other copy automatically. Therefore, copy with the new [isConsumed]
     * is not possible. Consider creating a new [PointerInputChange].
     */
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        pressure: Float = this.pressure,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        type: PointerType = this.type,
        historical: List<HistoricalChange> = this.historical,
        scrollDelta: Offset = this.scrollDelta,
    ): PointerInputChange =
        PointerInputChange(
                id = id,
                uptimeMillis = currentTime,
                position = currentPosition,
                pressed = currentPressed,
                pressure = pressure,
                previousUptimeMillis = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                isInitiallyConsumed = false, // doesn't matter, we will copy the consumed booleans
                type = type,
                historical = historical,
                scrollDelta = scrollDelta,
                scaleFactor = this.scaleFactor,
                panOffset = this.panOffset,
                originalEventPosition = this.originalEventPosition,
            )
            .also {
                // This method makes a shallow copy, copy the delegate to share the consumed state
                // across instances. The local consumed state is irrelevant since we won't look at
                // it, meaning there's no need to copy positionChange and downChange.
                it.consumedDelegate = this.consumedDelegate ?: this
            }

    /**
     * Make a shallow copy of the [PointerInputChange]
     *
     * **NOTE:** Due to the need of the inner contract of the [PointerInputChange], this method
     * performs a shallow copy of the [PointerInputChange]. Any [consume] call between any of the
     * copies will consume any other copy automatically. Therefore, copy with the new [isConsumed]
     * is not possible. Consider creating a new [PointerInputChange].
     */
    public fun copy(
        id: PointerId = this.id,
        currentTime: Long = this.uptimeMillis,
        currentPosition: Offset = this.position,
        currentPressed: Boolean = this.pressed,
        pressure: Float = this.pressure,
        previousTime: Long = this.previousUptimeMillis,
        previousPosition: Offset = this.previousPosition,
        previousPressed: Boolean = this.previousPressed,
        type: PointerType = this.type,
        historical: List<HistoricalChange> = this.historical,
        scrollDelta: Offset = this.scrollDelta,
        scaleFactor: Float = this.scaleFactor,
        panOffset: Offset = this.panOffset,
    ): PointerInputChange =
        PointerInputChange(
                id = id,
                uptimeMillis = currentTime,
                position = currentPosition,
                pressed = currentPressed,
                pressure = pressure,
                previousUptimeMillis = previousTime,
                previousPosition = previousPosition,
                previousPressed = previousPressed,
                isInitiallyConsumed = false, // doesn't matter, we will copy the consumed booleans
                type = type,
                historical = historical,
                scrollDelta = scrollDelta,
                scaleFactor = scaleFactor,
                panOffset = panOffset,
                originalEventPosition = this.originalEventPosition,
            )
            .also {
                // This method makes a shallow copy, copy the delegate to share the consumed state
                // across instances. The local consumed state is irrelevant since we won't look at
                // it, meaning there's no need to copy positionChange and downChange.
                it.consumedDelegate = this.consumedDelegate ?: this
            }

    override fun toString(): String {
        return "PointerInputChange(id=$id, " +
            "uptimeMillis=$uptimeMillis, " +
            "position=$position, " +
            "pressed=$pressed, " +
            "pressure=$pressure, " +
            "previousUptimeMillis=$previousUptimeMillis, " +
            "previousPosition=$previousPosition, " +
            "previousPressed=$previousPressed, " +
            "isConsumed=$isConsumed, " +
            "type=$type, " +
            "historical=$historical, " +
            "scrollDelta=$scrollDelta, " +
            "scaleFactor=$scaleFactor, " +
            "panOffset=$panOffset)"
    }
}

/**
 * Data structure for "historical" pointer moves.
 *
 * Optional high-frequency pointer moves in between the last two dispatched events: can be used for
 * extra accuracy when input rate exceeds framerate.
 *
 * @param uptimeMillis The time of the historical pointer event, in milliseconds. In between the
 *   current and previous pointer event times.
 * @param position The [Offset] of the historical pointer event, relative to the containing element.
 * @param scaleFactor A multiplicative scale factor indicating the amount of scale to perform as
 *   part of this pointer input change. A value of `1f` indicates no scale, a value less than `1f`
 *   indicates a scale down, commonly causing a zoom out, and a value greater than `1f` indicates a
 *   scale up, commonly causing a zoom in.
 * @param panOffset An [Offset] in pixel coordinates indicating an amount of scrolling.
 */
@Immutable
public class HistoricalChange(
    public val uptimeMillis: Long,
    public val position: Offset,
    public val scaleFactor: Float = 1f,
    public val panOffset: Offset = Offset.Zero,
) {
    internal var originalEventPosition: Offset = Offset.Zero
        private set

    @Deprecated(message = "Maintained for binary compatibility", level = DeprecationLevel.HIDDEN)
    public constructor(
        uptimeMillis: Long,
        position: Offset,
    ) : this(
        uptimeMillis = uptimeMillis,
        position = position,
        scaleFactor = 1f,
        panOffset = Offset.Zero,
    )

    internal constructor(
        uptimeMillis: Long,
        position: Offset,
        scaleFactor: Float,
        panOffset: Offset,
        originalEventPosition: Offset,
    ) : this(uptimeMillis, position, scaleFactor, panOffset) {
        this.originalEventPosition = originalEventPosition
    }

    public override fun toString(): String {
        return "HistoricalChange(uptimeMillis=$uptimeMillis, " +
            "position=$position, " +
            "scaleFactor=$scaleFactor, " +
            "panOffset=$panOffset)"
    }
}

/**
 * An ID for a given pointer.
 *
 * @param value The actual value of the id.
 */
@kotlin.jvm.JvmInline public value class PointerId(public val value: Long)

/**
 * Describes what aspects of a change has been consumed.
 *
 * @param positionChange True if a position change in this event has been consumed.
 * @param downChange True if a change to down or up has been consumed.
 */
@Deprecated("Use PointerInputChange.isConsumed and PointerInputChange.consume() instead")
public class ConsumedData(positionChange: Boolean = false, downChange: Boolean = false) {
    private var change: PointerInputChange? = null

    internal constructor(
        change: PointerInputChange
    ) : this(change.positionChange, change.downChange) {
        this.change = change
    }

    @Suppress("GetterSetterNames")
    @get:Suppress("GetterSetterNames")
    @Deprecated(
        "Partial consumption was deprecated. Use PointerEvent.isConsumed " +
            "and PointerEvent.consume() instead."
    )
    public var positionChange: Boolean = positionChange
        get() = change?.consumedDelegate?.positionChange ?: (change?.positionChange ?: field)
        set(value) {
            change?.consumedDelegate?.positionChange = value
            change?.positionChange = value
            field = value
        }

    @Suppress("GetterSetterNames")
    @get:Suppress("GetterSetterNames")
    @Deprecated(
        "Partial consumption was deprecated. Use PointerEvent.isConsumed " +
            "and PointerEvent.consume() instead."
    )
    public var downChange: Boolean = downChange
        get() = change?.consumedDelegate?.downChange ?: (change?.downChange ?: field)
        set(value) {
            change?.consumedDelegate?.downChange = value
            change?.downChange = value
            field = value
        }
}

/**
 * The enumeration of passes where [PointerInputChange] traverses up and down the UI tree.
 *
 * [PointerInputChange]s traverse throw the hierarchy in the following passes:
 * 1. [Initial]: Down the tree from ancestor to descendant.
 * 2. [Main]: Up the tree from descendant to ancestor.
 * 3. [Final]: Down the tree from ancestor to descendant.
 *
 * These passes serve the following purposes:
 * 1. Initial: Allows ancestors to consume aspects of [PointerInputChange] before descendants. This
 *    is where, for example, a scroller may block buttons from getting tapped by other fingers once
 *    scrolling has started.
 * 2. Main: The primary pass where gesture filters should react to and consume aspects of
 *    [PointerInputChange]s. This is the primary path where descendants will interact with
 *    [PointerInputChange]s before parents. This allows for buttons to respond to a tap before a
 *    container of the bottom to respond to a tap.
 * 3. Final: This pass is where children can learn what aspects of [PointerInputChange]s were
 *    consumed by parents during the [Main] pass. For example, this is how a button determines that
 *    it should no longer respond to fingers lifting off of it because a parent scroller has
 *    consumed movement in a [PointerInputChange].
 */
public enum class PointerEventPass {
    Initial,
    Main,
    Final,
}

/**
 * True if this [PointerInputChange] represents a pointer coming in contact with the screen and that
 * change has not been consumed.
 */
public fun PointerInputChange.changedToDown(): Boolean = !isConsumed && !previousPressed && pressed

/**
 * True if this [PointerInputChange] represents a pointer coming in contact with the screen, whether
 * or not that change has been consumed.
 */
public fun PointerInputChange.changedToDownIgnoreConsumed(): Boolean = !previousPressed && pressed

/**
 * True if this [PointerInputChange] represents a pointer breaking contact with the screen and that
 * change has not been consumed.
 */
public fun PointerInputChange.changedToUp(): Boolean = !isConsumed && previousPressed && !pressed

/**
 * True if this [PointerInputChange] represents a pointer breaking contact with the screen, whether
 * or not that change has been consumed.
 */
public fun PointerInputChange.changedToUpIgnoreConsumed(): Boolean = previousPressed && !pressed

/**
 * True if this [PointerInputChange] represents a pointer moving on the screen and some of that
 * movement has not been consumed.
 */
public fun PointerInputChange.positionChanged(): Boolean =
    this.positionChangeInternal(false) != Offset.Zero

/**
 * True if this [PointerInputChange] represents a pointer moving on the screen ignoring how much of
 * that movement may have been consumed.
 */
public fun PointerInputChange.positionChangedIgnoreConsumed(): Boolean =
    this.positionChangeInternal(true) != Offset.Zero

/**
 * The distance that the pointer has moved on the screen minus any distance that has been consumed.
 */
public fun PointerInputChange.positionChange(): Offset = this.positionChangeInternal(false)

/**
 * The distance that the pointer has moved on the screen, ignoring the fact that it might have been
 * consumed.
 */
public fun PointerInputChange.positionChangeIgnoreConsumed(): Offset =
    this.positionChangeInternal(true)

private fun PointerInputChange.positionChangeInternal(ignoreConsumed: Boolean = false): Offset {
    val previousPosition = previousPosition
    val currentPosition = position

    val offset = currentPosition - previousPosition

    return if (!ignoreConsumed && isConsumed) Offset.Zero else offset
}

/** True if this [PointerInputChange]'s movement has been consumed. */
@Deprecated(
    "Partial consumption has been deprecated. Use isConsumed instead",
    replaceWith = ReplaceWith("isConsumed"),
)
public fun PointerInputChange.positionChangeConsumed(): Boolean = isConsumed

/** True if any aspect of this [PointerInputChange] has been consumed. */
@Deprecated(
    "Partial consumption has been deprecated. Use isConsumed instead",
    replaceWith = ReplaceWith("isConsumed"),
)
public fun PointerInputChange.anyChangeConsumed(): Boolean = isConsumed

/**
 * Consume the up or down change of this [PointerInputChange] if there is an up or down change to
 * consume.
 */
@Deprecated(
    "Partial consumption has been deprecated. Use consume() instead.",
    replaceWith = ReplaceWith("if (pressed != previousPressed) consume()"),
)
public fun PointerInputChange.consumeDownChange() {
    if (pressed != previousPressed) {
        consume()
    }
}

/** Consume position change if there is any */
@Deprecated(
    "Partial consumption has been deprecated. Use consume() instead.",
    replaceWith = ReplaceWith("if (positionChange() != Offset.Zero) consume()"),
)
public fun PointerInputChange.consumePositionChange() {
    if (positionChange() != Offset.Zero) {
        consume()
    }
}

/** Consumes all changes associated with the [PointerInputChange] */
@Deprecated("Use consume() instead", replaceWith = ReplaceWith("consume()"))
public fun PointerInputChange.consumeAllChanges() {
    consume()
}

/**
 * Returns `true` if the pointer has moved outside of the region of `(0, 0, size.width,
 * size.height)` or `false` if the current pointer is up or it is inside the given bounds.
 */
@Deprecated(
    message = "Use isOutOfBounds() that supports minimum touch target",
    replaceWith = ReplaceWith("this.isOutOfBounds(size, extendedTouchPadding)"),
)
public fun PointerInputChange.isOutOfBounds(size: IntSize): Boolean {
    val position = position
    val x = position.x
    val y = position.y
    val width = size.width
    val height = size.height
    // Branch-less
    return (x < 0f) or (x > width) or (y < 0f) or (y > height)
}

/**
 * Returns `true` if the pointer has moved outside of the pointer region. For Touch events, this is
 * `(-extendedTouchPadding.width, -extendedTouchPadding.height, size.width +
 * extendedTouchPadding.width, size.height + extendedTouchPadding.height)` and for other events,
 * this is `(0, 0, size.width, size.height)`. Returns`false` if the current pointer is up or it is
 * inside the pointer region.
 */
public fun PointerInputChange.isOutOfBounds(size: IntSize, extendedTouchPadding: Size): Boolean {
    // Set to 1 when the pointer type is touch, 0 otherwise
    // No-op at the CPU level
    val isTouch = (type == PointerType.Touch).toInt()

    val position = position
    val x = position.x
    val y = position.y

    // Set extentX to 0 when the pointer type is *not* touch
    val extentX = extendedTouchPadding.width * isTouch
    val maxX = size.width + extentX

    // Set extentY to 0 when the pointer type is *not* touch
    val extentY = extendedTouchPadding.height * isTouch
    val maxY = size.height + extentY

    // Don't branch
    return (x < -extentX) or (x > maxX) or (y < -extentY) or (y > maxY)
}

private inline fun Boolean.toInt() = if (this) 1 else 0
