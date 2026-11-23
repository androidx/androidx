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

package androidx.glance.adaptive.samples

import androidx.glance.adaptive.core.templates.TemplateIcon
import androidx.glance.adaptive.core.templates.list.ListTemplate
import androidx.glance.adaptive.core.templates.list.listTemplate

/**
 * Shared Keep Notes [listTemplate] data pushed by [KeepNotesListWidgetReceiver] and
 * [KeepNotesListRemoteViewsWidgetReceiver] so RemoteCompose and RemoteViews can be compared side by
 * side.
 */
internal object KeepNotesListSample {

    private data class InlineCheckEntry(val label: String, val isChecked: Boolean = false)

    private data class NoteItem(
        val title: String,
        val body: String? = null,
        val checklist: List<InlineCheckEntry> = emptyList(),
    )

    private fun keepNotes(): List<NoteItem> =
        listOf(
            NoteItem(
                title = "Material Next",
                body =
                    "GM3 (previously called Next) is Google's new design language for apps and " +
                        "system UI.",
            ),
            NoteItem(
                title = "Low-Knead Bread",
                checklist =
                    listOf(
                        InlineCheckEntry("400g bread flour"),
                        InlineCheckEntry("8g kosher salt"),
                    ),
            ),
            NoteItem(
                title = "Weekend Packing",
                checklist =
                    listOf(
                        InlineCheckEntry("Passport & boarding pass"),
                        InlineCheckEntry("USB-C charger & rain shell"),
                    ),
            ),
            NoteItem(
                title = "Reading List",
                body = "The Design of Everyday Things, Thinking in Systems, Grid Systems.",
            ),
        )

    fun keepNotesPayload(isScrollable: Boolean = true): ListTemplate = listTemplate {
        scrollable(isScrollable)
        title { text("Keep") }
        actions {
            ListSample.keepQuickActions().forEach { quickAction ->
                action(TemplateIcon.fromResource(quickAction.iconRes), quickAction.label) {
                    sensitive(quickAction.sensitiveLabel)
                    onClick(ListSample.action(quickAction.label))
                }
            }
        }
        items {
            keepNotes().forEach { note ->
                detailCard(note.title) {
                    sensitive("Note")
                    note.body?.let { text -> body(text) { sensitive("Hidden note") } }
                    if (note.checklist.isNotEmpty()) {
                        checklist {
                            note.checklist.forEach { entry ->
                                item(entry.label, isChecked = entry.isChecked) {
                                    sensitive("Item")
                                }
                            }
                        }
                    }
                    onClick(ListSample.action(note.title))
                }
            }
        }
    }
}
