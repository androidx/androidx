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

package androidx.compose.remote.core.operations.layout.modifiers;

import static androidx.compose.remote.core.documentation.DocumentedOperation.INT;
import static androidx.compose.remote.core.documentation.DocumentedOperation.SHORT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SerializableToString;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.layout.ActionOperation;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;

import java.util.List;

/**
 * Action operation for programmatic focus commands ({@code REQUEST_*}, {@code MOVE_*}, {@link
 * #CLEAR}, and {@link #CLEAR_FORCE}).
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FocusActionOperation extends Operation
        implements ActionOperation, SerializableToString {

    /** Constants representing focus traversal directions in Remote Compose. */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public static final class FocusDirection {

        /** Move focus forward to the next focusable component in pre-order. */
        public static final int NEXT = 0;

        /** Move focus backward to the previous focusable component in pre-order. */
        public static final int PREVIOUS = 1;

        /** Move focus spatially to the nearest focusable component below. */
        public static final int DOWN = 2;

        /** Move focus spatially to the nearest focusable component to the left. */
        public static final int LEFT = 3;

        /** Move focus spatially to the nearest focusable component to the right. */
        public static final int RIGHT = 4;

        /** Move focus spatially to the nearest focusable component above. */
        public static final int UP = 5;

        /** Move focus into the direct focusable children of the currently focused component. */
        public static final int ENTER = 6;

        /** Move focus out of the currently focused component to its nearest focusable ancestor. */
        public static final int EXIT = 7;

        private FocusDirection() {}

        /** Returns {@code true} if {@code direction} is a valid {@link FocusDirection} constant. */
        public static boolean isValid(int direction) {
            return direction >= NEXT && direction <= EXIT;
        }

        /** Returns {@code true} if {@code direction} is 1D ({@link #NEXT} or {@link #PREVIOUS}). */
        public static boolean isOneDimensional(int direction) {
            return direction == NEXT || direction == PREVIOUS;
        }

        /**
         * Returns {@code true} if {@code direction} is 2D ({@link #DOWN}, {@link #LEFT}, {@link
         * #RIGHT}, or {@link #UP}).
         */
        public static boolean isTwoDimensional(int direction) {
            return direction == DOWN || direction == LEFT || direction == RIGHT || direction == UP;
        }

        /** Returns a human-readable string representation of {@code direction}. */
        public static @NonNull String toString(int direction) {
            switch (direction) {
                case NEXT:
                    return "Next";
                case PREVIOUS:
                    return "Previous";
                case DOWN:
                    return "Down";
                case LEFT:
                    return "Left";
                case RIGHT:
                    return "Right";
                case UP:
                    return "Up";
                case ENTER:
                    return "Enter";
                case EXIT:
                    return "Exit";
                default:
                    return "Invalid(" + direction + ")";
            }
        }
    }

    private static final int OP_CODE = Operations.FOCUS_ACTION;
    private static final int VERSION = 0;

    /** The serializable class name. */
    public static final String CLASS_NAME = "FocusActionOperation";

    /** Request focus with {@link FocusDirection#NEXT}. */
    public static final short REQUEST_NEXT = 0;

    /** Request focus with {@link FocusDirection#PREVIOUS}. */
    public static final short REQUEST_PREVIOUS = 1;

    /** Request focus with {@link FocusDirection#DOWN}. */
    public static final short REQUEST_DOWN = 2;

    /** Request focus with {@link FocusDirection#LEFT}. */
    public static final short REQUEST_LEFT = 3;

    /** Request focus with {@link FocusDirection#RIGHT}. */
    public static final short REQUEST_RIGHT = 4;

    /** Request focus with {@link FocusDirection#UP}. */
    public static final short REQUEST_UP = 5;

    /** Request focus with {@link FocusDirection#ENTER}. */
    public static final short REQUEST_ENTER = 6;

    /** Request focus with {@link FocusDirection#EXIT}. */
    public static final short REQUEST_EXIT = 7;

    /** Move focus in {@link FocusDirection#NEXT}. */
    public static final short MOVE_NEXT = 100;

    /** Move focus in {@link FocusDirection#PREVIOUS}. */
    public static final short MOVE_PREVIOUS = 101;

    /** Move focus in {@link FocusDirection#DOWN}. */
    public static final short MOVE_DOWN = 102;

    /** Move focus in {@link FocusDirection#LEFT}. */
    public static final short MOVE_LEFT = 103;

    /** Move focus in {@link FocusDirection#RIGHT}. */
    public static final short MOVE_RIGHT = 104;

    /** Move focus in {@link FocusDirection#UP}. */
    public static final short MOVE_UP = 105;

    /** Move focus in {@link FocusDirection#ENTER}. */
    public static final short MOVE_ENTER = 106;

    /** Move focus in {@link FocusDirection#EXIT}. */
    public static final short MOVE_EXIT = 107;

    /** Clear focus with {@code force = false}. */
    public static final short CLEAR = 200;

    /** Clear focus with {@code force = true}. */
    public static final short CLEAR_FORCE = 201;

    /** Sentinel value when no target component ID applies (for move/clear focus actions). */
    public static final int NO_TARGET_COMPONENT_ID = -1;

    private final short mType;
    private final int mTargetComponentId;

    /**
     * Creates a {@link FocusActionOperation} for {@code MOVE_*}, {@link #CLEAR}, or {@link
     * #CLEAR_FORCE}.
     *
     * @param type one of the {@code MOVE_*}, {@link #CLEAR}, or {@link #CLEAR_FORCE} constants
     */
    public FocusActionOperation(short type) {
        if (isRequestType(type)) {
            throw new IllegalArgumentException(
                    "REQUEST_* focus action type requires a targetComponentId parameter");
        }
        validateType(type);
        mType = type;
        mTargetComponentId = NO_TARGET_COMPONENT_ID;
    }

    /**
     * Creates a {@link FocusActionOperation}.
     *
     * @param type one of the {@code REQUEST_*}, {@code MOVE_*}, {@link #CLEAR}, or {@link
     *     #CLEAR_FORCE} constants
     * @param targetComponentId target component ID for {@code REQUEST_*} types; ignored and
     *     normalized to {@link #NO_TARGET_COMPONENT_ID} for other types
     */
    public FocusActionOperation(short type, int targetComponentId) {
        validateType(type);
        mType = type;
        mTargetComponentId = isRequestType(type) ? targetComponentId : NO_TARGET_COMPONENT_ID;
    }

    /** Returns the opcode for {@link FocusActionOperation}. */
    public static int id() {
        return OP_CODE;
    }

    /** Returns the operation class name. */
    public static @NonNull String name() {
        return CLASS_NAME;
    }

    /** Returns {@code true} if {@code type} is one of {@code REQUEST_NEXT..REQUEST_EXIT}. */
    public static boolean isRequestType(short type) {
        return type >= REQUEST_NEXT && type <= REQUEST_EXIT;
    }

    /** Returns {@code true} if {@code type} is one of {@code MOVE_NEXT..MOVE_EXIT}. */
    public static boolean isMoveType(short type) {
        return type >= MOVE_NEXT && type <= MOVE_EXIT;
    }

    /** Returns {@code true} if {@code type} is {@link #CLEAR} or {@link #CLEAR_FORCE}. */
    public static boolean isClearType(short type) {
        return type == CLEAR || type == CLEAR_FORCE;
    }

    /** Returns the {@code REQUEST_*} action type corresponding to {@code direction}. */
    public static short requestTypeForDirection(int direction) {
        if (!FocusDirection.isValid(direction)) {
            throw new IllegalArgumentException(
                    "Unsupported FocusDirection for request: " + direction);
        }
        return (short) (REQUEST_NEXT + direction);
    }

    /** Returns the {@code MOVE_*} action type corresponding to {@code direction}. */
    public static short moveTypeForDirection(int direction) {
        if (!FocusDirection.isValid(direction)) {
            throw new IllegalArgumentException("Unsupported FocusDirection for move: " + direction);
        }
        return (short) (MOVE_NEXT + direction);
    }

    /** Returns the focus action type. */
    public short getType() {
        return mType;
    }

    /**
     * Returns the target component ID for {@code REQUEST_*} types, or {@link
     * #NO_TARGET_COMPONENT_ID} for other types.
     */
    public int getTargetComponentId() {
        return mTargetComponentId;
    }

    @Override
    public void runAction(@NonNull RemoteContext context, @NonNull CoreDocument document) {
        if (isRequestType(mType)) {
            document.getFocusManager()
                    .requestFocus(context, mTargetComponentId, mType - REQUEST_NEXT);
        } else if (isMoveType(mType)) {
            document.getFocusManager().moveFocus(context, mType - MOVE_NEXT);
        } else if (mType == CLEAR) {
            document.getFocusManager().clearFocus(context, /* forced= */ false);
        } else if (mType == CLEAR_FORCE) {
            document.getFocusManager().clearFocus(context, /* forced= */ true);
        }
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mType, mTargetComponentId);
    }

    @Override
    public void apply(@NonNull RemoteContext context) {}

    @Override
    public @NonNull String deepToString(@NonNull String indent) {
        return (indent != null ? indent : "") + toString();
    }

    @Override
    public @NonNull String toString() {
        if (isRequestType(mType)) {
            return CLASS_NAME
                    + "(type="
                    + mType
                    + ", targetComponentId="
                    + mTargetComponentId
                    + ")";
        }
        return CLASS_NAME + "(type=" + mType + ")";
    }

    /** Returns the serialized name for this operation. */
    public @NonNull String serializedName() {
        return "FOCUS_ACTION";
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        if (isRequestType(mType)) {
            serializer.append(
                    indent,
                    serializedName()
                            + " = type:"
                            + mType
                            + " targetComponentId:"
                            + mTargetComponentId);
        } else {
            serializer.append(indent, serializedName() + " = type:" + mType);
        }
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addTags(SerializeTags.MODIFIER, SerializeTags.ACTION)
                .addType(CLASS_NAME)
                .add("actionType", mType);
        if (isRequestType(mType)) {
            serializer.add("targetComponentId", mTargetComponentId);
        }
    }

    /**
     * Writes a {@link FocusActionOperation} for {@code MOVE_*}, {@link #CLEAR}, or {@link
     * #CLEAR_FORCE} to {@code buffer}.
     *
     * @param buffer target wire buffer
     * @param type one of the {@code MOVE_*}, {@link #CLEAR}, or {@link #CLEAR_FORCE} constants
     */
    public static void apply(@NonNull WireBuffer buffer, short type) {
        if (isRequestType(type)) {
            throw new IllegalArgumentException(
                    "REQUEST_* focus action type requires a targetComponentId parameter");
        }
        apply(buffer, type, NO_TARGET_COMPONENT_ID);
    }

    /**
     * Writes a {@link FocusActionOperation} to {@code buffer}.
     *
     * @param buffer target wire buffer
     * @param type one of the {@code REQUEST_*}, {@code MOVE_*}, {@link #CLEAR}, or {@link
     *     #CLEAR_FORCE} constants
     * @param targetComponentId target component ID written only when {@link #isRequestType(short)}
     *     is {@code true}
     */
    public static void apply(@NonNull WireBuffer buffer, short type, int targetComponentId) {
        validateType(type);
        buffer.start(OP_CODE);
        buffer.writeInt(VERSION);
        buffer.writeShort(type);
        if (isRequestType(type)) {
            buffer.writeInt(targetComponentId);
        }
    }

    /**
     * Reads a {@link FocusActionOperation} from {@code buffer} and appends it to {@code
     * operations}.
     *
     * @param buffer source wire buffer
     * @param operations target operation list
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        int version = buffer.readInt();
        if (version != VERSION) {
            throw new RuntimeException(
                    String.format("Unsupported %s version: %s", CLASS_NAME, version));
        }
        short type = (short) buffer.readShort();
        if (!isSupportedType(type)) {
            throw new RuntimeException(String.format("Unsupported %s type: %s", CLASS_NAME, type));
        }
        int targetComponentId = isRequestType(type) ? buffer.readId() : NO_TARGET_COMPONENT_ID;
        operations.add(new FocusActionOperation(type, targetComponentId));
    }

    /**
     * Populates {@code doc} with documentation for {@link FocusActionOperation}.
     *
     * @param doc documentation builder
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Actions & Events Operations", OP_CODE, CLASS_NAME)
                .addedVersion(7)
                .description(
                        "Programmatic focus action (0..7 = REQUEST_*, 100..107 = MOVE_*, 200 ="
                                + " CLEAR, 201 = CLEAR_FORCE)")
                .field(INT, "version", "Wire format version (currently 0)")
                .field(
                        SHORT,
                        "type",
                        "Focus action type (0..7 = REQUEST_*, 100..107 = MOVE_*, 200 = CLEAR, 201 ="
                                + " CLEAR_FORCE)")
                .field(
                        INT,
                        "targetComponentId",
                        "Target component ID to focus (present on wire only when type is"
                                + " REQUEST_*, 0..7)");
    }

    private static boolean isSupportedType(short type) {
        return isRequestType(type) || isMoveType(type) || isClearType(type);
    }

    private static void validateType(short type) {
        if (!isSupportedType(type)) {
            throw new IllegalArgumentException(
                    String.format("Unsupported %s type: %s", CLASS_NAME, type));
        }
    }
}
