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

package androidx.compose.remote.creation.actions;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation;
import androidx.compose.remote.core.operations.layout.modifiers.FocusActionOperation.FocusDirection;
import androidx.compose.remote.creation.RemoteComposeWriter;

import org.jspecify.annotations.NonNull;

/**
 * Serializes programmatic focus commands ({@code REQUEST_*}, {@code MOVE_*}, {@link
 * FocusActionOperation#CLEAR}, and {@link FocusActionOperation#CLEAR_FORCE}) via {@link
 * RemoteComposeWriter#addFocusActionOperation}.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FocusAction implements Action {

    private final short mType;
    private final int mTargetComponentId;

    /**
     * Creates a {@link FocusAction} for {@code MOVE_*}, {@link FocusActionOperation#CLEAR}, or
     * {@link FocusActionOperation#CLEAR_FORCE}.
     *
     * @param type one of the {@code MOVE_*}, {@link FocusActionOperation#CLEAR}, or {@link
     *     FocusActionOperation#CLEAR_FORCE} constants
     */
    public FocusAction(short type) {
        if (FocusActionOperation.isRequestType(type)) {
            throw new IllegalArgumentException(
                    "REQUEST_* focus action type requires a targetComponentId parameter");
        }
        validateType(type);
        mType = type;
        mTargetComponentId = FocusActionOperation.NO_TARGET_COMPONENT_ID;
    }

    /**
     * Creates a {@link FocusAction}.
     *
     * @param type one of the {@code REQUEST_*}, {@code MOVE_*}, {@link FocusActionOperation#CLEAR},
     *     or {@link FocusActionOperation#CLEAR_FORCE} constants
     * @param targetComponentId target component ID for {@code REQUEST_*} types; ignored and
     *     normalized to {@link FocusActionOperation#NO_TARGET_COMPONENT_ID} for other types
     */
    public FocusAction(short type, int targetComponentId) {
        validateType(type);
        mType = type;
        mTargetComponentId =
                FocusActionOperation.isRequestType(type)
                        ? targetComponentId
                        : FocusActionOperation.NO_TARGET_COMPONENT_ID;
    }

    /**
     * Creates a focus action requesting focus on {@code targetComponentId} using {@link
     * FocusDirection#ENTER}.
     *
     * @param targetComponentId target component ID to focus
     * @return a {@link FocusAction} for requesting focus
     */
    public static @NonNull FocusAction requestFocus(int targetComponentId) {
        return requestFocus(targetComponentId, FocusDirection.ENTER);
    }

    /**
     * Creates a focus action requesting focus on {@code targetComponentId} in {@code direction}.
     *
     * @param targetComponentId target component ID to focus
     * @param direction one of the {@link FocusDirection} constants
     * @return a {@link FocusAction} for requesting focus
     */
    public static @NonNull FocusAction requestFocus(int targetComponentId, int direction) {
        return new FocusAction(
                FocusActionOperation.requestTypeForDirection(direction), targetComponentId);
    }

    /**
     * Creates a focus action moving focus in {@code direction}.
     *
     * @param direction one of the {@link FocusDirection} constants
     * @return a {@link FocusAction} for moving focus
     */
    public static @NonNull FocusAction moveFocus(int direction) {
        return new FocusAction(FocusActionOperation.moveTypeForDirection(direction));
    }

    /**
     * Creates a focus action clearing focus with {@code force = false} ({@link
     * FocusActionOperation#CLEAR}).
     *
     * @return a {@link FocusAction} for clearing focus
     */
    public static @NonNull FocusAction clearFocus() {
        return clearFocus(/* force= */ false);
    }

    /**
     * Creates a focus action clearing focus.
     *
     * @param force {@code true} to encode {@link FocusActionOperation#CLEAR_FORCE}, {@code false}
     *     to encode {@link FocusActionOperation#CLEAR}
     * @return a {@link FocusAction} for clearing focus
     */
    public static @NonNull FocusAction clearFocus(boolean force) {
        return new FocusAction(
                force ? FocusActionOperation.CLEAR_FORCE : FocusActionOperation.CLEAR);
    }

    /** Returns the focus action type. */
    public short getType() {
        return mType;
    }

    /**
     * Returns the target component ID for {@code REQUEST_*} types, or {@link
     * FocusActionOperation#NO_TARGET_COMPONENT_ID} for other types.
     */
    public int getTargetComponentId() {
        return mTargetComponentId;
    }

    @Override
    public void write(@NonNull RemoteComposeWriter writer) {
        if (FocusActionOperation.isRequestType(mType)) {
            writer.addFocusActionOperation(mType, mTargetComponentId);
        } else {
            writer.addFocusActionOperation(mType);
        }
    }

    private static void validateType(short type) {
        if (!FocusActionOperation.isRequestType(type)
                && !FocusActionOperation.isMoveType(type)
                && !FocusActionOperation.isClearType(type)) {
            throw new IllegalArgumentException("Unsupported FocusAction type: " + type);
        }
    }
}
