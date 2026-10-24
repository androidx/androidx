/*
 * Copyright 2024 The Android Open Source Project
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

package androidx.compose.ui.contentcapture

import android.os.Build.VERSION.SDK_INT
import android.view.View
import android.view.ViewStructure
import android.view.autofill.AutofillId
import androidx.annotation.DoNotInline
import androidx.annotation.RequiresApi
import androidx.annotation.RestrictTo
import androidx.core.view.ViewCompat
import androidx.core.view.contentcapture.ContentCaptureSessionCompat

/**
 * Interface for content capture sessions.
 *
 * This interface is a wrapper around the platform's
 * [android.view.contentcapture.ContentCaptureSession] and is used to abstract away the platform's
 * implementation details. This allows for the use of fakes in tests.
 *
 * The methods in this interface are expected to delegate to the underlying platform's
 * [android.view.contentcapture.ContentCaptureSession].
 */
@Suppress("BanRestrictTo")
@RestrictTo(RestrictTo.Scope.LIBRARY)
public interface ContentCaptureSessionWrapper {
    /**
     * Creates a new [AutofillId] for a virtual child.
     *
     * @see android.view.contentcapture.ContentCaptureSession.newAutofillId
     */
    public fun newAutofillId(virtualChildId: Long): AutofillId?

    /**
     * Creates a [ViewStructure] for a "virtual" view.
     *
     * @see android.view.contentcapture.ContentCaptureSession.newVirtualViewStructure
     */
    public fun newVirtualViewStructure(parentId: AutofillId, virtualId: Long): ViewStructure?

    /**
     * Notifies the Content Capture Service that a node has been added to the view structure.
     *
     * @see android.view.contentcapture.ContentCaptureSession.notifyViewAppeared
     */
    public fun notifyViewAppeared(node: ViewStructure)

    /**
     * Flushes an internal buffer of UI events.
     *
     * @see android.view.contentcapture.ContentCaptureSession.flush
     */
    public fun flush()

    /**
     * Notifies the Content Capture Service that a list of nodes has appeared in the view structure.
     *
     * This method is only available on API level 34 and above.
     *
     * @see android.view.contentcapture.ContentCaptureSession.notifyViewsAppeared
     */
    public fun notifyViewsAppeared(appearedNodes: @JvmSuppressWildcards List<ViewStructure>)

    /**
     * Notifies the Content Capture Service that many nodes has been removed from a virtual view
     * structure.
     *
     * This method is only available on API level 34 and above.
     *
     * @see android.view.contentcapture.ContentCaptureSession.notifyViewsDisappeared
     */
    public fun notifyViewsDisappeared(virtualIds: LongArray)

    /**
     * Notifies the Content Capture Service that a node has been removed from the view structure.
     *
     * @see android.view.contentcapture.ContentCaptureSession.notifyViewDisappeared
     */
    public fun notifyViewDisappeared(id: AutofillId)

    /**
     * Notifies the Content Capture Service that the value of a text node has been changed.
     *
     * @see android.view.contentcapture.ContentCaptureSession.notifyViewTextChanged
     */
    public fun notifyViewTextChanged(id: AutofillId, text: CharSequence?)

    /**
     * Returns the content capture API version active for this session ([VERSION_1] or [VERSION_2]).
     */
    public val contentCaptureVersion: Int
        get() = VERSION_1

    /**
     * Notifies the Content Capture Service that a node has appeared or that one or more of its
     * properties have changed in the v2 content capture tree.
     *
     * Only the properties flagged in [changed] ([CHANGED_TEXT], [CHANGED_CONTENT_DESCRIPTION],
     * [CHANGED_PARENT_ID], [CHANGED_BOUNDS], or [CHANGED_ALL]) are reported; unflagged properties
     * are left untouched on the platform side. When [CHANGED_TEXT] or [CHANGED_CONTENT_DESCRIPTION]
     * is set, a `null` value clears any previously reported value.
     *
     * When [CHANGED_PARENT_ID] is set, [parentId] must be non-null and identify the parent of the
     * node: a node reported before it, or the host view for a node directly under the host. The
     * platform makes a node without a parent a separate root of the tree, so every node names one.
     * Bounds are relative to the parent.
     */
    public fun notifyNodeAppearedOrChanged(
        id: AutofillId,
        parentId: AutofillId? = null,
        left: Int = 0,
        top: Int = 0,
        right: Int = 0,
        bottom: Int = 0,
        text: CharSequence? = null,
        contentDescription: CharSequence? = null,
        changed: Int,
    ) {}

    /**
     * Notifies the Content Capture Service that a node has been removed from the v2 content capture
     * tree.
     */
    public fun notifyNodeDisappeared(id: AutofillId) {}

    public companion object {
        /**
         * Legacy [android.view.ViewStructure]-based Content Capture; see [contentCaptureVersion].
         */
        public const val VERSION_1: Int = 1

        /** Incremental `notifyNode*` Content Capture (SDK 37.2+); see [contentCaptureVersion]. */
        public const val VERSION_2: Int = 2

        /**
         * Flag for the `changed` argument of [notifyNodeAppearedOrChanged]: the text changed. Set
         * by `ContentCaptureV2Reporter`; implementations report only the flagged properties so that
         * unchanged ones are left untouched on the platform side.
         */
        public const val CHANGED_TEXT: Int = 1

        /**
         * Flag for the `changed` argument of [notifyNodeAppearedOrChanged]: the content description
         * changed. Set by `ContentCaptureV2Reporter`; implementations report only the flagged
         * properties so that unchanged ones are left untouched on the platform side.
         */
        public const val CHANGED_CONTENT_DESCRIPTION: Int = 2

        /**
         * Flag for the `changed` argument of [notifyNodeAppearedOrChanged]: the parent [AutofillId]
         * changed (including initial appearance and in-place reparenting).
         */
        public const val CHANGED_PARENT_ID: Int = 4

        /**
         * Flag for the `changed` argument of [notifyNodeAppearedOrChanged]: the node's
         * parent-relative bounds changed.
         */
        public const val CHANGED_BOUNDS: Int = 8

        /**
         * Flag mask for [notifyNodeAppearedOrChanged] indicating that all node properties (text,
         * content description, parent id, and bounds) are provided.
         */
        public const val CHANGED_ALL: Int =
            CHANGED_TEXT or CHANGED_CONTENT_DESCRIPTION or CHANGED_PARENT_ID or CHANGED_BOUNDS
    }
}

internal fun View.getContentCaptureSessionCompat(): ContentCaptureSessionWrapper? {
    ViewCompat.setImportantForContentCapture(this, ViewCompat.IMPORTANT_FOR_CONTENT_CAPTURE_YES)
    return ViewCompat.getContentCaptureSession(this)?.let { ComposeContentCaptureSession(it) }
}

private class ComposeContentCaptureSession(private val sessionCompat: ContentCaptureSessionCompat) :
    ContentCaptureSessionWrapper {
    override fun newAutofillId(virtualChildId: Long) = sessionCompat.newAutofillId(virtualChildId)

    override fun newVirtualViewStructure(parentId: AutofillId, virtualId: Long): ViewStructure? {
        // Direct call to platform ContentCaptureSession to avoid transient allocation of
        // ViewStructureCompat per virtual node, while continuing to use sessionCompat for
        // compatibility polyfills (e.g. flush, notifyViewsAppeared).
        return if (SDK_INT >= 29) {
            ContentCaptureApi29Impl.newVirtualViewStructure(sessionCompat, parentId, virtualId)
        } else {
            null
        }
    }

    override fun notifyViewAppeared(node: ViewStructure) {
        sessionCompat.notifyViewAppeared(node)
    }

    override fun flush() {
        sessionCompat.flush()
    }

    override fun notifyViewsAppeared(appearedNodes: @JvmSuppressWildcards List<ViewStructure>) {
        sessionCompat.notifyViewsAppeared(appearedNodes)
    }

    override fun notifyViewsDisappeared(virtualIds: LongArray) {
        sessionCompat.notifyViewsDisappeared(virtualIds)
    }

    override fun notifyViewDisappeared(id: AutofillId) {
        sessionCompat.notifyViewDisappeared(id)
    }

    override fun notifyViewTextChanged(id: AutofillId, text: CharSequence?) {
        sessionCompat.notifyViewTextChanged(id, text)
    }
}

@RequiresApi(29)
private object ContentCaptureApi29Impl {
    @JvmStatic
    @DoNotInline
    fun newVirtualViewStructure(
        sessionCompat: ContentCaptureSessionCompat,
        parentId: AutofillId,
        virtualId: Long,
    ): ViewStructure =
        sessionCompat.toContentCaptureSession().newVirtualViewStructure(parentId, virtualId)
}
