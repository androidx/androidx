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
