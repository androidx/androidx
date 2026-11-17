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

package androidx.compose.ui.text.platform

import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.PlatformTypefaces

/**
 * [AndroidTypeface] that treats an Android [Typeface] as a family handle and resolves requested
 * weights and italic styles from its underlying platform font collection.
 */
internal class AndroidTypefaceWrapper(val typeface: Typeface) : AndroidTypeface {

    override val fontFamily: FontFamily? = null

    override fun getNativeTypeface(
        fontWeight: FontWeight,
        fontStyle: FontStyle,
        synthesis: FontSynthesis,
    ): Typeface = PlatformTypefaces().createFromTypeface(typeface, fontWeight, fontStyle)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AndroidTypefaceWrapper) return false
        return typeface == other.typeface
    }

    override fun hashCode(): Int = typeface.hashCode()

    override fun toString(): String = "AndroidTypefaceWrapper(typeface=$typeface)"
}
