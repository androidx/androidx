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

package androidx.compose.foundation.style

import androidx.collection.MutableScatterSet
import androidx.collection.mutableScatterSetOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.annotation.RememberInComposition
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotId
import androidx.compose.runtime.snapshots.StateObject
import androidx.compose.runtime.snapshots.StateRecord
import androidx.compose.runtime.snapshots.readable
import androidx.compose.runtime.snapshots.withCurrent
import androidx.compose.runtime.snapshots.writable
import androidx.compose.ui.state.ToggleableState

private const val PressedStateMask = 1 shl 0
private const val HoveredStateMask = 1 shl 1
private const val FocusedStateMask = 1 shl 2
private const val SelectedStateMask = 1 shl 3
private const val EnabledStateMask = 1 shl 4

private const val ToggleStateShift = 5
private const val ToggleStateOff = 0 shl ToggleStateShift
private const val ToggleStateOn = 1 shl ToggleStateShift
private const val ToggleStateIndeterminate = 2 shl ToggleStateShift
private const val ToggleStateMask = 3 shl ToggleStateShift

/**
 * The key to a [StyleState] value. A [StyleState] is a map from [StyleStateKey] to the current
 * value of the style state and the current value can be retrieved from a [StyleState] using array
 * index syntax or calling [StyleState.get] directly.
 *
 * A [StyleStateKey] can be used to create a custom value that can be used in a [CustomStyle] to
 * provide properties based on the state of the value.
 *
 * There are a set of predefined states that are expected to be commonly provided by elements that
 * are styleable, [StyleStateKey.Pressed], [StyleStateKey.Hovered], [StyleStateKey.Toggle],
 * [StyleStateKey.Enabled], and [StyleStateKey.Selected]. The [StyleState] provides helper
 * properties for these states, [StyleState.isPressed], [StyleState.isHovered], etc.
 *
 * It is recommended that any new [StyleStateKey] be a constant with at least the same accessibility
 * as the component that uses it. It is also recommended to have a corresponding extension functions
 * for [StyleState] to allow a style to more easily access the state. For example, if a
 * [StyleStateKey] is added for a "playing" state, such as `var PlayingStateKey =
 * styleStateKey(false)` then it is recommended for a `val StyleState.isPlaying =
 * this.get(PlayingStateKey)` to be declared.
 *
 * It is also recommended that an extension function for [StyleStateScope] also be created that
 * allows the style `fun StyleStateScope.playing(block: () -> Unit)` be declared that will only call
 * `block` when the `StyleState.isPlaying` is `true`.
 *
 * @sample androidx.compose.foundation.samples.StyleStateKeySample
 */
@ExperimentalFoundationStyleApi
public open class StyleStateKey<T>(internal val defaultValue: T) {
    /**
     * Called when an interaction is received on [MutableStyleState.interactionSource] when this key
     * is included in the style state.
     *
     * If a composable function uses an
     * [androidx.compose.foundation.interaction.MutableInteractionSource] to send notifications of
     * interactions, this method can be overridden to update the [styleState] to reflect the state
     * implied by the interactions.
     */
    protected open suspend fun processInteraction(
        interaction: Interaction,
        styleState: MutableStyleState,
    ) {}

    // Internal access. Allows calling [processInteraction] from inside this module.
    internal suspend fun processInteractionAccess(
        interaction: Interaction,
        styleState: MutableStyleState,
    ) {
        processInteraction(interaction, styleState)
    }

    // Overridden by [PredefinedKey] derived types to read the predefined state.
    internal open fun getValueFrom(state: MutableStyleState): T {
        return state.getCustomValue(this)
    }

    // Overridden by [PredefinedKey] derived types to update the predefined state.
    internal open fun setValueTo(value: T, state: MutableStyleState) {
        state.setCustomValue(this, value)
    }

    public companion object {
        /**
         * The style state key for the pressed state of a state.
         *
         * This state is `true` when the style component is pressed
         *
         * @see MutableStyleState
         * @see StyleState
         * @see clickable
         */
        public val Pressed: StyleStateKey<Boolean> =
            BooleanPredefinedKey("Pressed", PressedStateMask)

        /**
         * The style state key for the hovered state of a style.
         *
         * @see MutableStyleState
         * @see StyleState
         * @see androidx.compose.ui.Modifier.hoverable
         */
        public val Hovered: StyleStateKey<Boolean> =
            BooleanPredefinedKey("Hovered", HoveredStateMask)

        /**
         * The style state key for the focused state of a style.
         *
         * @see MutableStyleState
         * @see StyleState
         * @see androidx.compose.ui.Modifier.focusable
         */
        public val Focused: StyleStateKey<Boolean> =
            BooleanPredefinedKey("Focused", FocusedStateMask)

        /**
         * The style state key for the selected state of a style.
         *
         * @see MutableStyleState
         * @see StyleState
         */
        public val Selected: StyleStateKey<Boolean> =
            BooleanPredefinedKey("Selected", SelectedStateMask)

        /**
         * The style state key for the enabled state of a style.
         *
         * @see StyleState
         */
        public val Enabled: StyleStateKey<Boolean> =
            BooleanPredefinedKey("Enabled", mask = EnabledStateMask, defaultValue = true)

        /**
         * The style state key for the hovered state of a style.
         *
         * @see StyleState
         */
        public val Toggle: StyleStateKey<ToggleableState>
            get() = PredefinedToggleStateKey
    }
}

internal interface PredefinedKey

/** [StyleStateKey] for boolean values that are stored in [MutableStyleState.predefinedState] */
@ExperimentalFoundationStyleApi
internal class BooleanPredefinedKey(
    val name: String,
    val mask: Int,
    defaultValue: Boolean = false,
) : StyleStateKey<Boolean>(defaultValue), PredefinedKey {
    override fun getValueFrom(state: MutableStyleState): Boolean =
        state.predefinedState.getFlag(mask)

    override fun setValueTo(value: Boolean, state: MutableStyleState) {
        state.predefinedState.updateFlag(mask, value)
    }

    override fun toString(): String = "$name style key"
}

/**
 * The [StyleStateKey] for [ToggleableState] which is stored in the
 * [MutableStyleState.predefinedState].
 */
@ExperimentalFoundationStyleApi
internal object PredefinedToggleStateKey :
    StyleStateKey<ToggleableState>(ToggleableState.Off), PredefinedKey {
    override fun getValueFrom(state: MutableStyleState): ToggleableState =
        when (state.predefinedState.flags and ToggleStateMask) {
            ToggleStateOn -> ToggleableState.On
            ToggleStateOff -> ToggleableState.Off
            else -> ToggleableState.Indeterminate
        }

    override fun setValueTo(value: ToggleableState, state: MutableStyleState) {
        state.predefinedState.updateFlags(
            ToggleStateMask,
            when (value) {
                ToggleableState.On -> ToggleStateOn
                ToggleableState.Off -> ToggleStateOff
                else -> ToggleStateIndeterminate
            },
        )
    }
}

/**
 * The state a style can use to select property values depending on the state of the component is a
 * style for.
 *
 * @sample androidx.compose.foundation.samples.StyleStateSample
 * @see StyleStateScope.pressed
 * @see StyleStateScope.focused
 * @see StyleStateScope.hovered
 */
@ExperimentalFoundationStyleApi
public sealed class StyleState {
    /**
     * [isEnabled] is `true` when the stylable component is enabled.
     *
     * Elements that can be enabled and disabled will set value when they are called.
     *
     * The [StyleState.isEnabled] function will only execute its `block` parameter when this
     * [isEnabled] is true.
     *
     * [androidx.compose.foundation.text.BasicTextField], for example, sets this value to the value
     * of the `enabled` parameter.
     */
    public abstract val isEnabled: Boolean

    /**
     * [isFocused] is `true` when the stylable component is focused.
     *
     * Elements that are focusable will set this state to `true` when are focused.
     *
     * The [StyleStateScope.focused] function reads this state and will only set the properties set
     * in its `block` parameter when [isFocused] is true.
     *
     * For example, [focusable] will send [FocusInteraction.Focus] and [FocusInteraction.Unfocus]
     * interactions when the component receives focus or loses focus. When the style state is
     * watching an [InteractionSource] this state will be updated when the focus interactions are
     * received in the [InteractionSource].
     */
    public abstract val isFocused: Boolean

    /**
     * [isHovered] is `true` when the stylable component is hovered.
     *
     * Elements that are hoverable will set this state to `true` when they are hovered.
     *
     * The [StyleStateScope.hovered] function reads this state and will only set the properties set
     * in its `block` parameter when [isHovered] is true.
     *
     * For example, [hoverable] will send [HoverInteraction.Enter] and [HoverInteraction.Exit]
     * interactions when a mouse enters or exits the component. When the style state is watching an
     * [InteractionSource] this state will be updated when the focus interactions are received in
     * the [InteractionSource].
     */
    public abstract val isHovered: Boolean

    /**
     * [isPressed] is `true` when the stylable component is pressed.
     *
     * Elements that are pressable will set this state to `true` when they are pressed.
     *
     * The [StyleStateScope.pressed] function reads this state and will only set the properties set
     * in its `block` parameter when [isPressed] is `true`.
     *
     * For example, [clickable] will send [PressInteraction.Press] and [PressInteraction.Release]
     * interactions when the component is pressed and released. When the style state is watching an
     * [InteractionSource] it will update this state.
     */
    public abstract val isPressed: Boolean

    /**
     * [isSelected] is `true` when the stylable component is selected.
     *
     * Elements that are selectable will set this property to `true` when they are selected.
     *
     * The [StyleStateScope.selected] function reads this state and will only set the properties in
     * its `block` parameter when [isSelected] is `true`.
     */
    public abstract val isSelected: Boolean

    /**
     * [isChecked] is `true` when the stylable component is checked.
     *
     * Elements that are toggleable will set this property to `true` when they are checked.
     *
     * For example, components that use [toggleable] set [isChecked] to the value of the `checked`
     * parameter.
     *
     * The [StyleStateScope.checked] function reads this state and will only set the properties in
     * its `block` parameter when [isChecked] is `true`.
     */
    public abstract val isChecked: Boolean

    /**
     * [triStateToggle] is the state of a tri-state toggleable. A tri-state togglable is a component
     * that can represent that the checked state is unspecified.
     *
     * Elements that are selectable will set this property to `true` when is checked.
     *
     * For example, components that use [triStateToggleable] will set [triStateToggle] parameter to
     * the value of the `checked` parameter.
     *
     * The [StyleStateScope.checked] function reads this state and will only set the properties in
     * its `block` parameter when [triStateToggle] is [ToggleableState.On].
     *
     * The [StyleStateScope.triStateToggleIndeterminate] function reads this state and will only set
     * the properties in its `block` parameter when the [triStateToggle] is
     * [ToggleableState.Indeterminate].
     */
    public abstract val triStateToggle: ToggleableState

    /**
     * Read the value of a style state [key]. This overloads the index operator which allows reading
     * the key using the array index syntax.
     *
     * This allows components to define custom state that can be used in a style to control the look
     * of a composable. For example, a video playing application can introduce a custom
     * `PlayingStyleState<Boolean>` and set the value of this state. This state can then be used in
     * a [CustomStyle] to customize the look of the component when it moves in and out of playing a
     * value.
     */
    public abstract operator fun <T> get(key: StyleStateKey<T>): T

    internal abstract suspend fun processInteractions(interactions: InteractionSource)

    internal abstract val interactionSource: InteractionSource?
}

/**
 * Defines a block to be applied when the component's [StyleState.isChecked] is `true`. The
 * properties within the provided [block] will override or merge with the base style of the
 * component when a toggle interaction is detected.
 *
 * @see StyleState.isChecked
 * @see focused
 * @see hovered
 * @see pressed
 * @see selected
 * @see androidx.compose.ui.Modifier.toggleable
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.checked(block: () -> Unit): Unit {
    state(StyleStateKey.Toggle, block) { _, state -> state.isChecked }
}

/**
 * Defines a block to be applied when the component is disabled. The properties within the provided
 * [block] will override or merge with the base style of the component when the style state for the
 * component is disabled.
 *
 * @param block The block to apply when disabled.
 * @see StyleState.isEnabled
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.disabled(block: () -> Unit): Unit {
    state(StyleStateKey.Enabled, block) { _, state -> !state.isEnabled }
}

/**
 * Defines a block to be applied when the component is focused. The properties within the provided
 * [block] will override or merge with the base style of the component when a focus interaction is
 * detected.
 *
 * @param block The block to apply on focus.
 * @see StyleState.isFocused
 * @see checked
 * @see hovered
 * @see pressed
 * @see selected
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.focused(block: () -> Unit): Unit {
    state(StyleStateKey.Focused, block) { _, state -> state.isFocused }
}

/**
 * Defines a block to be applied when the component is hovered. The properties within the provided
 * [block] will override or merge with the base style of the component when a hover interaction is
 * detected.
 *
 * @param block The block to apply on hover.
 * @see StyleState.isHovered
 * @see checked
 * @see focused
 * @see pressed
 * @see selected
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.hovered(block: () -> Unit): Unit {
    state(StyleStateKey.Hovered, block) { _, state -> state.isHovered }
}

/**
 * Defines a block to be applied when the component is pressed. The properties within the provided
 * [block] will override or merge with the base style of the component when a press interaction is
 * detected.
 *
 * @param block The block to apply on press.
 * @see StyleState.isPressed
 * @see checked
 * @see focused
 * @see hovered
 * @see selected
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.pressed(block: () -> Unit): Unit {
    state(StyleStateKey.Pressed, block) { _, state -> state.isPressed }
}

/**
 * Defines a block to be applied when the component's [StyleState.isSelected] is `true`. The
 * properties within the provided [block] will override or merge with the base style of the
 * component when a toggle interaction is detected.
 *
 * @param block The block to apply when selected.
 * @see StyleState.isSelected
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.selected(block: () -> Unit) {
    state(StyleStateKey.Selected, block) { _, state -> state.isSelected }
}

/**
 * Defines a block to be applied when the component's [StyleState.triStateToggle] is
 * [ToggleableState.On]. The properties within the provided [block] will override or merge with the
 * base style of the component when a toggle interaction is detected.
 *
 * @param block The block to apply when on.
 * @see StyleState.triStateToggle
 * @see androidx.compose.ui.Modifier.triStateToggleable
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.triStateToggleOn(block: () -> Unit) {
    state(StyleStateKey.Toggle, block) { _, state -> state.triStateToggle == ToggleableState.On }
}

/**
 * Defines a block to be applied when the component's [StyleState.triStateToggle] is
 * [ToggleableState.Off]. The properties within the provided [block] will override or merge with the
 * base style of the component when a toggle interaction is detected.
 *
 * @param block The block to apply when off.
 * @see StyleState.triStateToggle
 * @see androidx.compose.ui.Modifier.triStateToggleable
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.triStateToggleOff(block: () -> Unit) {
    state(StyleStateKey.Toggle, block) { _, state -> state.triStateToggle == ToggleableState.Off }
}

/**
 * Defines a block to be applied when the component's [StyleState.triStateToggle] is
 * [ToggleableState.Indeterminate]. The properties within the provided [block] will override or
 * merge with the base style of the component when a toggle interaction is detected.
 *
 * @param block The block to apply when indeterminate.
 * @see StyleState.triStateToggle
 * @see androidx.compose.ui.Modifier.triStateToggleable
 */
@ExperimentalFoundationStyleApi
public fun StyleStateScope.triStateToggleIndeterminate(block: () -> Unit) {
    state(StyleStateKey.Toggle, block) { _, state ->
        state.triStateToggle == ToggleableState.Indeterminate
    }
}

/**
 * The state a style that can be updated to reflect the current state of a component. This value
 * should be created in a component and updated to select the style parameter to be set for the
 * component.
 *
 * A component that uses an interaction source can create a [MutableStyleState] that observes the
 * interactions emitted to the interaction source.
 *
 * @sample androidx.compose.foundation.samples.StyleStateSample
 * @see StyleStateScope.pressed
 * @see StyleStateScope.focused
 * @see StyleStateScope.hovered
 */
@ExperimentalFoundationStyleApi
public class MutableStyleState
@RememberInComposition
constructor(override val interactionSource: InteractionSource?) : StyleState() {
    internal var customStates = mutableStateMapOf<StyleStateKey<*>, Any>()
    internal var predefinedState = MutableStateFlagSet(EnabledStateMask)

    override var isEnabled: Boolean
        get() = predefinedState.getFlag(EnabledStateMask)
        set(value) {
            predefinedState.updateFlag(EnabledStateMask, value)
        }

    override var isFocused: Boolean
        get() = predefinedState.getFlag(FocusedStateMask)
        set(value) {
            predefinedState.updateFlag(FocusedStateMask, value)
        }

    override var isHovered: Boolean
        get() = predefinedState.getFlag(HoveredStateMask)
        set(value) {
            predefinedState.updateFlag(HoveredStateMask, value)
        }

    override var isPressed: Boolean
        get() = predefinedState.getFlag(PressedStateMask)
        set(value) {
            predefinedState.updateFlag(PressedStateMask, value)
        }

    override var isSelected: Boolean
        get() = predefinedState.getFlag(SelectedStateMask)
        set(value) {
            predefinedState.updateFlag(SelectedStateMask, value)
        }

    override var triStateToggle: ToggleableState
        get() = PredefinedToggleStateKey.getValueFrom(this)
        set(value) {
            PredefinedToggleStateKey.setValueTo(value, this)
        }

    override var isChecked: Boolean
        get() = PredefinedToggleStateKey.getValueFrom(this) == ToggleableState.On
        set(value) {
            PredefinedToggleStateKey.setValueTo(
                if (value) ToggleableState.On else ToggleableState.Off,
                this,
            )
        }

    override operator fun <T> get(key: StyleStateKey<T>): T = key.getValueFrom(this)

    /** Set the [value] of the [key] in the [StyleState]. */
    public operator fun <T> set(key: StyleStateKey<T>, value: T) {
        key.setValueTo(value, this)
    }

    /**
     * Removes the [StyleStateKey] from the [StyleState].
     *
     * A style will read the [StyleStateKey.defaultValue] for the [StyleStateKey] when the key is
     * not present in the [StyleState].
     *
     * Removing a key that is updated via an [InteractionSource] will no longer observe the
     * interaction source.
     *
     * Predefined style keys, such as [StyleStateKey.Pressed] and [StyleStateKey.Hovered], cannot be
     * removed from the set of keys and this will throw if removed.
     */
    public fun <T> remove(key: StyleStateKey<T>) {
        check(key !is PredefinedKey) { "Cannot remove an internal StyleStateKey" }
        customStates.remove(key)
    }

    @Suppress("UNCHECKED_CAST")
    internal fun <T> getCustomValue(key: StyleStateKey<T>): T =
        customStates.getOrElse(key) { key.defaultValue } as T

    internal fun <T> setCustomValue(key: StyleStateKey<T>, value: T) {
        customStates[key] = value as Any
    }

    override suspend fun processInteractions(interactions: InteractionSource) {
        val pressedInteractions = InteractionSet<PressInteraction.Press>()
        val hoveredInteractions = InteractionSet<HoverInteraction.Enter>()
        val focusedInteractions = InteractionSet<FocusInteraction.Focus>()

        isPressed = false
        isHovered = false
        isFocused = false

        interactions.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> {
                    pressedInteractions.add(interaction)
                    isPressed = true
                }

                is PressInteraction.Release -> {
                    pressedInteractions.remove(interaction.press)
                    isPressed = pressedInteractions.isNotEmpty()
                }

                is PressInteraction.Cancel -> {
                    pressedInteractions.remove(interaction.press)
                    isPressed = pressedInteractions.isNotEmpty()
                }

                is HoverInteraction.Enter -> {
                    hoveredInteractions.add(interaction)
                    isHovered = true
                }

                is HoverInteraction.Exit -> {
                    hoveredInteractions.remove(interaction.enter)
                    isHovered = hoveredInteractions.isNotEmpty()
                }

                is FocusInteraction.Focus -> {
                    focusedInteractions.add(interaction)
                    isFocused = true
                }

                is FocusInteraction.Unfocus -> {
                    focusedInteractions.remove(interaction.focus)
                    isFocused = focusedInteractions.isNotEmpty()
                }
                else ->
                    customStates.forEach { styleStateEntry ->
                        styleStateEntry.key.processInteractionAccess(interaction, this)
                    }
            }
        }
    }
}

/**
 * Create, remember and update a [StyleState] for use as a parameter of [StyleResolver] or
 * [rememberStyleResolver].
 *
 * @param interactionSource the interaction source to observe for the style state.
 * @param block a lambda that will initializes or updates the style state.
 * @sample androidx.compose.foundation.samples.StyleStateSample
 */
@ExperimentalFoundationStyleApi
@Composable
public inline fun rememberUpdatedStyleState(
    interactionSource: InteractionSource?,
    block: @Composable (MutableStyleState) -> Unit = {},
): StyleState {
    val mutableStyleState = remember(interactionSource) { MutableStyleState(interactionSource) }
    block(mutableStyleState)
    return mutableStyleState
}

@Suppress("UNCHECKED_CAST")
private class InteractionSet<T : Interaction> {
    private var setOrValue: Any? = null

    fun isNotEmpty() = setOrValue != null

    fun add(interaction: T) {
        when (val value = setOrValue) {
            null -> setOrValue = interaction
            is MutableScatterSet<*> -> (value as MutableScatterSet<T>).add(interaction)
            interaction -> {
                // Nothing to do as the value is already recorded
            }
            else -> {
                setOrValue = mutableScatterSetOf(value as T, interaction)
            }
        }
    }

    fun remove(interaction: T) {
        when (val value = setOrValue) {
            interaction -> setOrValue = null
            is MutableScatterSet<*> -> {
                val set = (value as MutableScatterSet<T>)
                set.remove(interaction)
                when (set.size) {
                    0 -> setOrValue = null
                    1 -> setOrValue = set.first()
                }
            }
        }
    }
}

/**
 * A custom mutable state object that allows treating an integer as a bit set.
 *
 * This doesn't use [androidx.compose.runtime.MutableIntState] because there is no way to update a
 * bit in intValue without reading it. It is important that the write not count as a read so that it
 * can be updated in composition without causing a read from composition.
 */
internal class MutableStateFlagSet(flags: Int) : StateObject {
    private var next = FlagStateStateRecord(Snapshot.current.snapshotId, flags)

    override val firstStateRecord: StateRecord
        get() = next

    override fun prependStateRecord(value: StateRecord) {
        next = value as FlagStateStateRecord
    }

    val flags: Int
        get() = next.readable(this).value

    /**
     * Helper function to retrieve the value of one bit.
     *
     * Callers should ensure that [mask] only has one bit is set as this returns if any bits are set
     * in [mask], not if all of them are set.
     *
     * More specialized uses of flags (e.g. multiple bits treated as a single value) should use
     * [flags] and [updateFlags] instead of [getFlag] and [updateFlag]. See
     * [PredefinedToggleStateKey] for an example of using more than one bit at a time.
     */
    fun getFlag(mask: Int) = flags and mask != 0

    fun updateFlag(mask: Int, value: Boolean) = updateFlags(mask, if (value) mask else 0)

    fun updateFlags(mask: Int, values: Int) {
        next.withCurrent(this) {
            val current = it.value
            val newValue = (current and mask.inv()) or values
            if (current != newValue) {
                next.writable(this) { this.value = newValue }
            }
        }
    }

    private class FlagStateStateRecord(snapshotId: SnapshotId, var value: Int) :
        StateRecord(snapshotId) {
        override fun assign(value: StateRecord) {
            this.value = (value as FlagStateStateRecord).value
        }

        override fun create(): StateRecord = create(Snapshot.current.snapshotId)

        override fun create(snapshotId: SnapshotId): StateRecord =
            FlagStateStateRecord(snapshotId, value)
    }
}
