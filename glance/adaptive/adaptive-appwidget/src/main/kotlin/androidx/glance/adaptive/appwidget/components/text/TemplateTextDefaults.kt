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
package androidx.glance.adaptive.appwidget.components.text

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.glance.adaptive.core.slots.TemplateText

/** Design values of the [TemplateText] component that every backend draws it with. */
internal object TemplateTextDefaults {

    /** Type size of a supporting value, which a [narrow] card draws as a small label. */
    fun supportingTextSize(narrow: Boolean): TextUnit = if (narrow) 12.sp else 16.sp

    /**
     * Most lines of a supporting value. A [narrow] card can be slimmer than a label such as "Goal
     * 55%", whose number is the part to keep.
     */
    fun supportingMaxLines(narrow: Boolean): Int = if (narrow) 2 else 1
}
