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

package androidx.compose.remote.player.view.platform;

import android.graphics.Rect;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.focus.FocusManager;
import androidx.compose.remote.player.core.RemoteDocument;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * Coordinates Android {@link View} focus lifecycle, bounds reporting, and keyboard focus navigation
 * for a {@link RemoteComposeView} backed by a {@link FocusManager}.
 */
class FocusSupport {

    /** Key event was not applicable to document focus; caller should delegate to {@code super}. */
    static final int KEY_EVENT_UNHANDLED = 0;

    /** Key event moved document focus and was consumed. */
    static final int KEY_EVENT_CONSUMED = 1;

    /** Key event reached a focus boundary with an external sibling; caller should return false. */
    static final int KEY_EVENT_NOT_CONSUMED = 2;

    private final @NonNull RemoteComposeView mView;

    FocusSupport(@NonNull RemoteComposeView view) {
        mView = view;
    }

    /** Updates host view focusability and initializes document focus after a document change. */
    void onDocumentChanged(@Nullable RemoteDocument document, @NonNull RemoteContext context) {
        FocusManager focusManager =
                document != null ? document.getDocument().getFocusManager() : null;
        if (focusManager != null) {
            focusManager.reset();
        }
        boolean focusEnabled = focusManager != null && focusManager.hasFocusableComponents();
        mView.setFocusable(focusEnabled);
        mView.setFocusableInTouchMode(focusEnabled);
        mView.setDefaultFocusHighlightEnabled(!focusEnabled);
        if (focusManager != null
                && focusEnabled
                && mView.isFocused()
                && !focusManager.hasFocusedComponent(context)) {
            focusManager.moveFocus(context, FocusManager.FOCUS_NEXT);
        }
    }

    /**
     * Returns {@code true} if {@code document} contains at least one visible focusable component
     * managed by {@link FocusManager}.
     */
    boolean hasFocusableComponents(@Nullable RemoteDocument document) {
        return document != null
                && document.getDocument().getFocusManager().hasFocusableComponents();
    }

    /** Synchronizes document focus state when the host view gains or loses Android focus. */
    void onFocusChanged(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            boolean gainFocus,
            int direction) {
        if (document == null) {
            return;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (gainFocus) {
            if (!focusManager.hasFocusedComponent(context)) {
                int focusDirection =
                        direction == View.FOCUS_BACKWARD
                                ? FocusManager.FOCUS_PREVIOUS
                                : FocusManager.FOCUS_NEXT;
                if (focusManager.moveFocus(context, focusDirection)) {
                    notifyFocusChanged(document);
                }
            }
        } else {
            if (focusManager.clearFocus(context)) {
                notifyFocusChanged(document);
            }
        }
    }

    /**
     * Populates {@code outRect} with the focused component's bounds in document coordinates.
     *
     * @return {@code true} if {@code outRect} was populated, {@code false} to fall back to default
     */
    boolean getFocusedRect(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull Rect outRect) {
        if (document == null || !hasFocusableComponents(document)) {
            return false;
        }
        float[] focusedBounds = new float[4];
        if (document.getDocument().getFocusManager().getFocusedBounds(context, focusedBounds)) {
            outRect.set(
                    Math.round(focusedBounds[0]),
                    Math.round(focusedBounds[1]),
                    Math.round(focusedBounds[2]),
                    Math.round(focusedBounds[3]));
            return true;
        }
        return false;
    }

    /**
     * Handles TAB and Shift+TAB focus traversal for {@code document}.
     *
     * @return one of {@link #KEY_EVENT_UNHANDLED}, {@link #KEY_EVENT_CONSUMED}, or {@link
     *     #KEY_EVENT_NOT_CONSUMED}
     */
    int dispatchKeyEvent(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull KeyEvent event) {
        if (mView.getFocusedChild() != null
                || event.getAction() != KeyEvent.ACTION_DOWN
                || event.getKeyCode() != KeyEvent.KEYCODE_TAB
                || document == null) {
            return KEY_EVENT_UNHANDLED;
        }
        int direction;
        if (event.hasNoModifiers()) {
            direction = FocusManager.FOCUS_NEXT;
        } else if (event.hasModifiers(KeyEvent.META_SHIFT_ON)) {
            direction = FocusManager.FOCUS_PREVIOUS;
        } else {
            return KEY_EVENT_UNHANDLED;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (focusManager.moveFocus(context, direction, /* wrapAround= */ false)) {
            notifyFocusChanged(document);
            return KEY_EVENT_CONSUMED;
        }
        if (!focusManager.hasFocusableComponents()) {
            return KEY_EVENT_UNHANDLED;
        }
        int androidDirection =
                direction == FocusManager.FOCUS_PREVIOUS
                        ? View.FOCUS_BACKWARD
                        : View.FOCUS_FORWARD;
        ViewParent parent = mView.getParent();
        View nextView = parent != null ? parent.focusSearch(mView, androidDirection) : null;
        if (nextView == null && mView.getRootView() instanceof ViewGroup) {
            ViewGroup root = (ViewGroup) mView.getRootView();
            nextView = FocusFinder.getInstance().findNextFocus(root, mView, androidDirection);
        }
        if (nextView == null || nextView == mView) {
            if (focusManager.moveFocus(context, direction, /* wrapAround= */ true)) {
                notifyFocusChanged(document);
                return KEY_EVENT_CONSUMED;
            }
        }
        return KEY_EVENT_NOT_CONSUMED;
    }

    private void notifyFocusChanged(@NonNull RemoteDocument document) {
        mView.touchBoost();
        document.invalidate();
        mView.invalidate();
    }
}
