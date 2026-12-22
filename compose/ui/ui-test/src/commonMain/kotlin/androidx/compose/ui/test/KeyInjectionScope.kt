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

package androidx.compose.ui.test

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.internal.JvmDefaultWithCompatibility

/** Default duration of a key press in milliseconds (duration between key down and key up). */
private const val DefaultKeyPressDurationMillis = 50L

/** Default duration of the pause between sequential key presses in milliseconds. */
private const val DefaultPauseDurationBetweenKeyPressesMillis = 50L

/**
 * The receiver scope of the key input injection lambda from [performKeyInput].
 *
 * All sequences and patterns of key input can be expressed using the two fundamental methods of
 * this API - [keyDown] and [keyUp]. All other injection functions are provided as abstractions
 * built on top of these two methods in order to improve test code readability/maintainability and
 * decrease development time.
 *
 * The entire event injection state is shared between all `perform.*Input` methods, meaning you can
 * continue an unfinished key input sequence in a subsequent invocation of [performKeyInput] or
 * [performMultiModalInput].
 *
 * All events sent by these methods are batched together and sent as a whole after [performKeyInput]
 * has executed its code block.
 *
 * When a key is held down - i.e. the virtual clock is forwarded whilst the key is pressed down,
 * repeat key down events will be sent. In a fashion consistent with Android's implementation, the
 * first repeat key event will be sent after a key has been held down for 500ms. Subsequent repeat
 * events will be sent at 50ms intervals, until the key is released or another key is pressed down.
 *
 * The sending of repeat key events is handled as an implicit side-effect of [advanceEventTime],
 * which is called within the injection scope. As such, no repeat key events will be sent if
 * [MainTestClock.advanceTimeBy] is used to advance the time.
 *
 * @sample androidx.compose.ui.test.samples.keyInputClick
 * @see InjectionScope
 */
@JvmDefaultWithCompatibility
public interface KeyInjectionScope : InjectionScope {

    /**
     * Indicates whether caps lock is on or not.
     *
     * Note that this reflects the state of the injected input only, it does not correspond to the
     * state of an actual keyboard attached to the device on which a test is run
     */
    public val isCapsLockOn: Boolean

    /**
     * Indicates whether num lock is on or not.
     *
     * Note that this reflects the state of the injected input only, it does not correspond to the
     * state of an actual keyboard attached to the device on which a test is run
     */
    public val isNumLockOn: Boolean

    /**
     * Indicates whether scroll lock is on or not.
     *
     * Note that this reflects the state of the injected input only, it does not correspond to the
     * state of an actual keyboard attached to the device on which a test is run
     */
    public val isScrollLockOn: Boolean

    /**
     * Sends a key down event for the given [key].
     *
     * Key events are sent to the focused node, so if nothing is focused when the batched events are
     * dispatched, an [AssertionError] will be thrown, unless the given key is a focus navigation
     * key (like [Key.Tab] or the arrow keys) or a modifier key. If the given key is already down,
     * an [IllegalStateException] will be thrown immediately.
     *
     * @param key The key to be pressed down.
     */
    public fun keyDown(key: Key)

    /**
     * Sends a key up event for the given [key].
     *
     * If the given key is already up, an [IllegalStateException] will be thrown.
     *
     * @param key The key to be released.
     */
    public fun keyUp(key: Key)

    /**
     * Checks if the given [key] is down.
     *
     * @param key The key to be checked.
     * @return true if the given [key] is pressed down, false otherwise.
     */
    public fun isKeyDown(key: Key): Boolean
}

internal class KeyInjectionScopeImpl(private val baseScope: MultiModalInjectionScopeImpl) :
    KeyInjectionScope, InjectionScope by baseScope {
    private val inputDispatcher
        get() = baseScope.inputDispatcher

    override val isCapsLockOn: Boolean
        get() = inputDispatcher.isCapsLockOn

    override val isNumLockOn: Boolean
        get() = inputDispatcher.isNumLockOn

    override val isScrollLockOn: Boolean
        get() = inputDispatcher.isScrollLockOn

    override fun keyDown(key: Key) {
        if (!isKeyEventBatchingEnabled) {
            checkKeyDownReachesFocusedNode(key)
        }
        inputDispatcher.enqueueKeyDown(key)
        if (!isKeyEventBatchingEnabled) {
            inputDispatcher.flush()
        }
    }

    override fun keyUp(key: Key) {
        inputDispatcher.enqueueKeyUp(key)
        if (!isKeyEventBatchingEnabled) {
            inputDispatcher.flush()
        }
    }

    override fun isKeyDown(key: Key): Boolean = inputDispatcher.isKeyDown(key)

    /**
     * Key events are sent to the focused node in the root that contains the target node, so if
     * nothing is focused there, they would be dropped without any error.
     */
    private fun checkKeyDownReachesFocusedNode(key: Key) {
        if (key.canBeSentWithoutFocus || baseScope.hasFocusInRoot()) return
        throwKeyDownWithoutFocusError(key)
    }
}

/**
 * Throws an [AssertionError] explaining that a key down event for [key] would be silently dropped
 * because nothing is focused in the Compose hierarchy.
 */
internal fun throwKeyDownWithoutFocusError(key: Key): Nothing {
    throw AssertionError(
        "Cannot send key down event for $key, because nothing is focused in the Compose " +
            "hierarchy that contains the target node. Key events go to the focused node, not " +
            "to the node that performKeyInput is called on, so this event would be dropped. " +
            "Request focus first, for example with requestFocus(), or start the test in " +
            "keyboard mode with ComposeUiTestConfig(inputMode = InputMode.Keyboard)."
    )
}

/**
 * Keys that can be sent when nothing is focused. These are the keys that can move focus into the
 * content when nothing is focused (see `KeyEvent.toFocusDirection()` in
 * `FocusInteropUtils.android.kt`). Keys for `FocusDirection.Enter` and `FocusDirection.Exit` are
 * left out on purpose, since they can't move focus into the content.
 */
internal val Key.canBeSentWithoutFocus: Boolean
    get() =
        when (this) {
            Key.Tab,
            Key.DirectionUp,
            Key.DirectionDown,
            Key.DirectionLeft,
            Key.DirectionRight,
            Key.PageUp,
            Key.PageDown,
            Key.NavigateNext,
            Key.NavigatePrevious,
            Key.ShiftLeft,
            Key.ShiftRight,
            Key.CtrlLeft,
            Key.CtrlRight,
            Key.AltLeft,
            Key.AltRight,
            Key.MetaLeft,
            Key.MetaRight,
            Key.Function,
            Key.CapsLock,
            Key.NumLock,
            Key.ScrollLock -> true
            else -> false
        }

/**
 * Holds down the given [key] for the given [pressDurationMillis] by sending a key down event,
 * advancing the event time and sending a key up event.
 *
 * If the given key is already down, an [IllegalStateException] will be thrown.
 *
 * @param key The key to be pressed down.
 * @param pressDurationMillis Duration of press in milliseconds.
 */
public fun KeyInjectionScope.pressKey(
    key: Key,
    pressDurationMillis: Long = DefaultKeyPressDurationMillis,
) {
    keyDown(key)
    advanceEventTime(pressDurationMillis)
    keyUp(key)
}

/**
 * Executes the keyboard sequence specified in the given [block], whilst holding down the given
 * [key]. This key must not be used within the [block].
 *
 * If the given [key] is already down, an [IllegalStateException] will be thrown.
 *
 * @param key The key to be held down during injection of the [block].
 * @param block Sequence of KeyInjectionScope methods to be injected with the given key down.
 */
public fun KeyInjectionScope.withKeyDown(key: Key, block: KeyInjectionScope.() -> Unit) {
    keyDown(key)
    try {
        block.invoke(this)
    } finally {
        keyUp(key)
    }
}

/**
 * Executes the keyboard sequence specified in the given [block], whilst holding down the each of
 * the given [keys]. Each of the [keys] will be pressed down and released simultaneously. These keys
 * must not be used within the [block].
 *
 * If any of the given [keys] are already down, an [IllegalStateException] will be thrown.
 *
 * @param keys List of keys to be held down during injection of the [block].
 * @param block Sequence of KeyInjectionScope methods to be injected with the given keys down.
 */
// TODO(b/234011835): Refactor this and all functions that take List<Keys> to use vararg instead.
public fun KeyInjectionScope.withKeysDown(keys: List<Key>, block: KeyInjectionScope.() -> Unit) {
    keys.forEach { keyDown(it) }
    try {
        block.invoke(this)
    } finally {
        keys.forEach { keyUp(it) }
    }
}

/**
 * Executes the keyboard sequence specified in the given [block], in between presses to the given
 * [key]. This key can also be used within the [block], as long as it is not down at the end of the
 * block.
 *
 * If the given [key] is already down, an [IllegalStateException] will be thrown.
 *
 * @param key The key to be toggled around the injection of the [block].
 * @param block Sequence of KeyInjectionScope methods to be injected with the given key down.
 */
public fun KeyInjectionScope.withKeyToggled(key: Key, block: KeyInjectionScope.() -> Unit) {
    pressKey(key)
    try {
        block.invoke(this)
    } finally {
        pressKey(key)
    }
}

/**
 * Executes the keyboard sequence specified in the given [block], in between presses to the given
 * [keys]. Each of the [keys] will be toggled simultaneously.These keys can also be used within the
 * [block], as long as they are not down at the end of the block.
 *
 * If any of the given [keys] are already down, an [IllegalStateException] will be thrown.
 *
 * @param keys The keys to be toggled around the injection of the [block].
 * @param block Sequence of KeyInjectionScope methods to be injected with the given keys down.
 */
public fun KeyInjectionScope.withKeysToggled(keys: List<Key>, block: KeyInjectionScope.() -> Unit) {
    pressKeys(keys)
    try {
        block.invoke(this)
    } finally {
        pressKeys(keys)
    }
}

/**
 * Verifies whether the function key is down.
 *
 * @return true if the function key is currently down, false otherwise.
 */
public val KeyInjectionScope.isFnDown: Boolean
    get() = isKeyDown(Key.Function)

/**
 * Verifies whether either of the control keys are down.
 *
 * @return true if a control key is currently down, false otherwise.
 */
public val KeyInjectionScope.isCtrlDown: Boolean
    get() = isKeyDown(Key.CtrlLeft) || isKeyDown(Key.CtrlRight)

/**
 * Verifies whether either of the alt keys are down.
 *
 * @return true if an alt key is currently down, false otherwise.
 */
public val KeyInjectionScope.isAltDown: Boolean
    get() = isKeyDown(Key.AltLeft) || isKeyDown(Key.AltRight)

/**
 * Verifies whether either of the meta keys are down.
 *
 * @return true if a meta key is currently down, false otherwise.
 */
public val KeyInjectionScope.isMetaDown: Boolean
    get() = isKeyDown(Key.MetaLeft) || isKeyDown(Key.MetaRight)

/**
 * Verifies whether either of the shift keys are down.
 *
 * @return true if a shift key is currently down, false otherwise.
 */
public val KeyInjectionScope.isShiftDown: Boolean
    get() = isKeyDown(Key.ShiftLeft) || isKeyDown(Key.ShiftRight)

/**
 * Holds down the key each of the given [keys] for [DefaultKeyPressDurationMillis] in sequence, with
 * [DefaultPauseDurationBetweenKeyPressesMillis] between each press.
 *
 * If one of the keys is already down, an [IllegalStateException] will be thrown.
 *
 * @param keys The list of keys to be pressed down.
 */
private fun KeyInjectionScope.pressKeys(keys: List<Key>) =
    keys.forEachIndexed { idx: Int, key: Key ->
        if (idx != 0) advanceEventTime(DefaultPauseDurationBetweenKeyPressesMillis)
        pressKey(key, DefaultKeyPressDurationMillis)
    }
