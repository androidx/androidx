/*
 * Copyright 2021 The Android Open Source Project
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

package androidx.compose.ui.input

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * The [InputModeManager] is accessible as a [androidx.compose.runtime.CompositionLocal], that
 * provides the current [InputMode].
 */
public interface InputModeManager {
    /** The current [InputMode]. */
    public val inputMode: InputMode

    /**
     * Send a request to change the [InputMode].
     *
     * This may not succeed, depending on platform implementation. For example, on Android the input
     * mode is managed by the platform, and an app can't programmatically request to move from
     * [InputMode.Keyboard] to [InputMode.Touch] outside of tests.
     *
     * @param inputMode The requested [InputMode].
     * @return true if the system is in the requested mode, after processing this request.
     */
    public fun requestInputMode(inputMode: InputMode): Boolean
}

/** This value is used to represent the [InputMode] that the system is currently in. */
@kotlin.jvm.JvmInline
public value class InputMode internal constructor(@Suppress("unused") private val value: Int) {
    public override fun toString(): String =
        when (this) {
            Touch -> "Touch"
            Keyboard -> "Keyboard"
            else -> "Error"
        }

    public companion object {
        /** The system is put into [Touch] mode when a user touches the screen. */
        public val Touch: InputMode
            get() = InputMode(1)

        /** The system is put into [Keyboard] mode when a user presses a hardware key. */
        public val Keyboard: InputMode
            get() = InputMode(2)
    }
}

internal class InputModeManagerImpl(
    initialInputMode: InputMode,
    private val onRequestInputModeChange: InputModeChangeRequester,
) : InputModeManager {
    override var inputMode: InputMode by mutableStateOf(initialInputMode)

    override fun requestInputMode(inputMode: InputMode) =
        onRequestInputModeChange.request(inputMode)
}

internal fun interface InputModeChangeRequester {

    fun request(inputMode: InputMode): Boolean
}
