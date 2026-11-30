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

package androidx.glance.adaptive.appwidget.selection

import androidx.annotation.RestrictTo

/**
 * Common layout selection result shared by built-in AppWidget selectors across surfaces (such as
 * the mobile Information Matrix and XR-specific layouts) so telemetry can inspect selection
 * metadata without coupling to a single archetype model.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public interface AppWidgetSelectionResult {
    /**
     * Whether any non-blank optional template slot was omitted from the selected layout due to
     * surface constraints or responsive container size compaction.
     */
    public val hasDroppedSlots: Boolean
}
