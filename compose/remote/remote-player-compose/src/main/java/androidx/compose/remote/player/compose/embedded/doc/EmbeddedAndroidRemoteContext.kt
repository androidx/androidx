/*
 * Copyright 2026 The Android Open Source Project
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

package androidx.compose.remote.player.compose.embedded.doc

import androidx.collection.MutableObjectFloatMap
import androidx.collection.MutableObjectIntMap
import androidx.compose.remote.core.RemoteClock
import androidx.compose.remote.core.operations.NamedVariable
import androidx.compose.remote.player.core.platform.AndroidRemoteContext
import java.util.HashMap

/**
 * [AndroidRemoteContext] subclass for the embedded Compose player that retains pending named
 * variable overrides set before [loadVariableName] registers the variable (or across
 * [clearVariables]) and applies them as soon as the variable is registered.
 */
internal class EmbeddedAndroidRemoteContext(clock: RemoteClock = RemoteClock.SYSTEM) :
    AndroidRemoteContext(clock) {

    private val pendingStringOverrides = HashMap<String, String>()
    private val pendingIntegerOverrides = MutableObjectIntMap<String>()
    private val pendingFloatOverrides = MutableObjectFloatMap<String>()
    private val pendingColorOverrides = MutableObjectIntMap<String>()
    private val pendingDataOverrides = HashMap<String, Any>()

    override fun loadVariableName(varName: String, varId: Int, varType: Int) {
        super.loadVariableName(varName, varId, varType)
        applyPendingNamedOverride(varName, varId, varType)
    }

    private fun applyPendingNamedOverride(varName: String, varId: Int, varType: Int) {
        when (varType) {
            NamedVariable.STRING_TYPE ->
                pendingStringOverrides[varName]?.let { overrideText(varId, it) }
            NamedVariable.INT_TYPE ->
                if (pendingIntegerOverrides.containsKey(varName)) {
                    overrideInt(varId, pendingIntegerOverrides[varName])
                }
            NamedVariable.FLOAT_TYPE ->
                if (pendingFloatOverrides.containsKey(varName)) {
                    overrideFloat(varId, pendingFloatOverrides[varName])
                }
            NamedVariable.COLOR_TYPE ->
                if (pendingColorOverrides.containsKey(varName)) {
                    mRemoteComposeState.overrideColor(varId, pendingColorOverrides[varName])
                }
            else -> pendingDataOverrides[varName]?.let { overrideData(varId, it) }
        }
    }

    override fun setNamedStringOverride(stringName: String, value: String) {
        pendingStringOverrides[stringName] = value
        super.setNamedStringOverride(stringName, value)
    }

    override fun clearNamedStringOverride(stringName: String) {
        pendingStringOverrides.remove(stringName)
        super.clearNamedStringOverride(stringName)
    }

    override fun setNamedIntegerOverride(integerName: String, value: Int) {
        pendingIntegerOverrides[integerName] = value
        super.setNamedIntegerOverride(integerName, value)
    }

    override fun clearNamedIntegerOverride(integerName: String) {
        pendingIntegerOverrides.remove(integerName)
        super.clearNamedIntegerOverride(integerName)
    }

    override fun setNamedFloatOverride(floatName: String, value: Float) {
        pendingFloatOverrides[floatName] = value
        super.setNamedFloatOverride(floatName, value)
    }

    override fun clearNamedFloatOverride(floatName: String) {
        pendingFloatOverrides.remove(floatName)
        super.clearNamedFloatOverride(floatName)
    }

    override fun setNamedDataOverride(dataName: String, value: Any) {
        pendingDataOverrides[dataName] = value
        super.setNamedDataOverride(dataName, value)
    }

    override fun clearNamedDataOverride(dataName: String) {
        pendingDataOverrides.remove(dataName)
        super.clearNamedDataOverride(dataName)
    }

    override fun setNamedColorOverride(colorName: String, color: Int) {
        pendingColorOverrides[colorName] = color
        super.setNamedColorOverride(colorName, color)
    }
}
