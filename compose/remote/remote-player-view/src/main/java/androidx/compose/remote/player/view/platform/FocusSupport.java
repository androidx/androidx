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
            int direction,
            @Nullable Rect previouslyFocusedRect) {
        if (document == null) {
            return;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (gainFocus) {
            if (!focusManager.hasFocusedComponent(context)) {
                int focusDirection = toFocusManagerDirection(direction);
                boolean moved = false;
                if (previouslyFocusedRect != null && !isOneDimensionalDirection(focusDirection)) {
                    float[] sourceBounds =
                            new float[] {
                                previouslyFocusedRect.left,
                                previouslyFocusedRect.top,
                                previouslyFocusedRect.right,
                                previouslyFocusedRect.bottom,
                            };
                    moved = focusManager.moveFocus(context, focusDirection, sourceBounds);
                }
                if (!moved) {
                    moved = focusManager.moveFocus(context, focusDirection);
                }
                if (moved) {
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
     * Handles TAB, Shift+TAB, arrow-key (DPAD), Enter (focus enter), and Esc/Back (focus exit)
     * navigation for {@code document}.
     *
     * @return {@code true} if the event moved focus within {@code document} and was consumed,
     *     {@code false} if the caller should delegate to {@code super.dispatchKeyEvent(event)}
     */
    boolean dispatchKeyEvent(
            @Nullable RemoteDocument document,
            @NonNull RemoteContext context,
            @NonNull KeyEvent event) {
        if (mView.getFocusedChild() != null
                || event.getAction() != KeyEvent.ACTION_DOWN
                || document == null) {
            return false;
        }
        int direction = resolveKeyDirection(event);
        if (direction == 0) {
            return false;
        }
        FocusManager focusManager = document.getDocument().getFocusManager();
        if (focusManager.moveFocus(context, direction, /* wrapAround= */ false)) {
            notifyFocusChanged(document);
            return true;
        }
        if (!isOneDimensionalDirection(direction) || !focusManager.hasFocusableComponents()) {
            return false;
        }
        // Only wrap around inside the document for 1D (TAB/Shift+TAB) traversal when no external
        // focusable view would take focus from the framework; otherwise return false so
        // super.dispatchKeyEvent hands off focus.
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
                return true;
            }
        }
        return false;
    }

    private static int resolveKeyDirection(@NonNull KeyEvent event) {
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_TAB) {
            if (event.hasNoModifiers()) {
                return FocusManager.FOCUS_NEXT;
            }
            if (event.hasModifiers(KeyEvent.META_SHIFT_ON)) {
                return FocusManager.FOCUS_PREVIOUS;
            }
            return 0;
        }
        if (!event.hasNoModifiers()) {
            return 0;
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return FocusManager.FOCUS_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return FocusManager.FOCUS_RIGHT;
            case KeyEvent.KEYCODE_DPAD_UP:
                return FocusManager.FOCUS_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return FocusManager.FOCUS_DOWN;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_DPAD_CENTER:
                return FocusManager.FOCUS_ENTER;
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_BACK:
                return FocusManager.FOCUS_EXIT;
            default:
                return 0;
        }
    }

    private static int toFocusManagerDirection(int androidDirection) {
        switch (androidDirection) {
            case View.FOCUS_BACKWARD:
                return FocusManager.FOCUS_PREVIOUS;
            case View.FOCUS_LEFT:
                return FocusManager.FOCUS_LEFT;
            case View.FOCUS_RIGHT:
                return FocusManager.FOCUS_RIGHT;
            case View.FOCUS_UP:
                return FocusManager.FOCUS_UP;
            case View.FOCUS_DOWN:
                return FocusManager.FOCUS_DOWN;
            default:
                return FocusManager.FOCUS_NEXT;
        }
    }

    private static boolean isOneDimensionalDirection(int direction) {
        return direction == FocusManager.FOCUS_NEXT || direction == FocusManager.FOCUS_PREVIOUS;
    }

    private void notifyFocusChanged(@NonNull RemoteDocument document) {
        mView.touchBoost();
        document.invalidate();
        mView.invalidate();
    }
}
