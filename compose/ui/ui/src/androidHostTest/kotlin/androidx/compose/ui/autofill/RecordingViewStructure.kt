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

package androidx.compose.ui.autofill

import android.graphics.Matrix
import android.os.Bundle
import android.os.LocaleList
import android.view.ViewStructure
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue

/**
 * Minimal [ViewStructure] test fake for Robolectric host tests that records virtual node IDs,
 * enabled state, and child hierarchy populated via `onProvideAutofillVirtualStructure`.
 */
internal class RecordingViewStructure : ViewStructure() {
    @JvmField var virtualId: Int = 0
    @JvmField var isEnabled: Boolean = true
    val children = mutableListOf<RecordingViewStructure>()
    private val extrasBundle = Bundle()
    private var autofillIdValue: AutofillId? = null
    private var textValue: CharSequence = ""
    private var hintValue: CharSequence = ""

    fun findChildByVirtualId(id: Int): RecordingViewStructure? {
        if (virtualId == id) return this
        for (child in children) {
            child.findChildByVirtualId(id)?.let {
                return it
            }
        }
        return null
    }

    override fun setId(id: Int, packageName: String?, typeName: String?, entryName: String?) {
        virtualId = id
    }

    override fun setDimens(
        left: Int,
        top: Int,
        scrollX: Int,
        scrollY: Int,
        width: Int,
        height: Int,
    ) {}

    override fun setTransformation(matrix: Matrix?) {}

    override fun setElevation(elevation: Float) {}

    override fun setAlpha(alpha: Float) {}

    override fun setVisibility(visibility: Int) {}

    override fun setEnabled(state: Boolean) {
        isEnabled = state
    }

    override fun setClickable(state: Boolean) {}

    override fun setLongClickable(state: Boolean) {}

    override fun setContextClickable(state: Boolean) {}

    override fun setFocusable(state: Boolean) {}

    override fun setFocused(state: Boolean) {}

    override fun setAccessibilityFocused(state: Boolean) {}

    override fun setCheckable(state: Boolean) {}

    override fun setChecked(state: Boolean) {}

    override fun setSelected(state: Boolean) {}

    override fun setActivated(state: Boolean) {}

    override fun setOpaque(opaque: Boolean) {}

    override fun setClassName(className: String?) {}

    override fun setContentDescription(contentDescription: CharSequence?) {}

    override fun setText(text: CharSequence?) {
        textValue = text ?: ""
    }

    override fun setText(text: CharSequence?, selectionStart: Int, selectionEnd: Int) {
        textValue = text ?: ""
    }

    override fun setTextStyle(size: Float, fgColor: Int, bgColor: Int, style: Int) {}

    override fun setTextLines(charOffsets: IntArray?, baselines: IntArray?) {}

    override fun setHint(hint: CharSequence?) {
        hintValue = hint ?: ""
    }

    override fun getText(): CharSequence = textValue

    override fun getTextSelectionStart(): Int = 0

    override fun getTextSelectionEnd(): Int = 0

    override fun getHint(): CharSequence = hintValue

    override fun getExtras(): Bundle = extrasBundle

    override fun hasExtras(): Boolean = !extrasBundle.isEmpty

    override fun setChildCount(num: Int) {
        children.clear()
        repeat(num) { children.add(RecordingViewStructure()) }
    }

    override fun addChildCount(num: Int): Int {
        val start = children.size
        repeat(num) { children.add(RecordingViewStructure()) }
        return start
    }

    override fun getChildCount(): Int = children.size

    override fun newChild(index: Int): ViewStructure = children[index]

    override fun asyncNewChild(index: Int): ViewStructure = children[index]

    override fun getAutofillId(): AutofillId? = autofillIdValue

    override fun setAutofillId(id: AutofillId) {
        autofillIdValue = id
    }

    override fun setAutofillId(rootId: AutofillId, virtualId: Int) {
        autofillIdValue = rootId
        this.virtualId = virtualId
    }

    override fun setAutofillType(type: Int) {}

    override fun setAutofillHints(hint: Array<out String>?) {}

    override fun setAutofillValue(value: AutofillValue?) {}

    override fun setAutofillOptions(options: Array<out CharSequence>?) {}

    override fun setDataIsSensitive(sensitive: Boolean) {}

    override fun asyncCommit() {}

    override fun setWebDomain(domain: String?) {}

    override fun setLocaleList(localeList: LocaleList?) {}

    override fun newHtmlInfoBuilder(tagName: String): HtmlInfo.Builder {
        throw UnsupportedOperationException()
    }

    override fun setHtmlInfo(htmlInfo: HtmlInfo) {}

    override fun setInputType(inputType: Int) {}
}
