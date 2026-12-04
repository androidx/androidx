/*
 * Copyright (C) 2024 The Android Open Source Project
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

import static androidx.compose.remote.core.documentation.DocumentedOperation.FLOAT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;

import java.util.List;

/** Represents a ZIndex modifier, allowing to change the z-index of a component. */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ZIndexModifierOperation extends DecoratorModifierOperation {
    private static final int OP_CODE = Operations.MODIFIER_ZINDEX;
    public static final String CLASS_NAME = "ZIndexModifierOperation";
    float mValue;
    float mCurrentValue;

    public ZIndexModifierOperation(float value) {
        this.mValue = value;
        this.mCurrentValue = Utils.isVariable(value) ? 0f : value;
    }

    public float getValue() {
        return mCurrentValue;
    }

    /** Returns true if this z-index is backed by a dynamic variable rather than a constant. */
    public boolean isVariable() {
        return Utils.isVariable(mValue);
    }

    /**
     * Evaluates and returns the current z-index (resolving dynamic variables immediately so
     * parent sorting sees the up-to-date value on Frame 1).
     */
    public float evaluateValue(@NonNull RemoteContext context) {
        mCurrentValue = mValue;
        if (Utils.isVariable(mValue) && context.mRemoteComposeState != null) {
            mCurrentValue = context.mRemoteComposeState.getFloat(Utils.idFromNan(mValue));
        }
        return mCurrentValue;
    }

    public void setValue(float value) {
        this.mValue = value;
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mValue);
    }

    /**
     * Serialize the string
     *
     * @param indent padding to display
     * @param serializer append the string
     */
    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(indent, "ZINDEX = [" + mValue + "]");
    }

    @NonNull
    @Override
    public String deepToString(@NonNull String indent) {
        return (indent != null ? indent : "") + toString();
    }

    @Override
    public void paint(@NonNull PaintContext context) {
        mCurrentValue = mValue;
        if (Utils.isVariable(mValue)) {
            mCurrentValue =
                    context.getContext().mRemoteComposeState.getFloat(Utils.idFromNan(mValue));
        }
    }

    @Override
    public String toString() {
        return "ZIndexModifierOperation(" + mValue + ")";
    }

    /**
     * The name of the class
     *
     * @return the name
     */
    @NonNull
    public static String name() {
        return CLASS_NAME;
    }

    /**
     * The OP_CODE for this command
     *
     * @return the opcode
     */
    public static int id() {
        return OP_CODE;
    }

    /**
     * Write the operation to the buffer
     *
     * @param buffer a WireBuffer
     * @param value the z-index value
     */
    public static void apply(@NonNull WireBuffer buffer, float value) {
        buffer.start(OP_CODE);
        buffer.writeFloat(value);
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        float value = buffer.readNanId();
        operations.add(new ZIndexModifierOperation(value));
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Modifier Operations", OP_CODE, CLASS_NAME)
                .additionalDocumentation("modifier_zindex")
                .description("Define the Z-Index of a component")
                .field(FLOAT, "value", "The Z-Index value");
    }

    @Override
    public void layout(
            @NonNull RemoteContext context,
            @NonNull Component component,
            float width,
            float height) {}

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addTags(SerializeTags.MODIFIER)
                .addType("ZIndexModifierOperation")
                .add("value", mValue);
    }

    /** Returns the raw (possibly NaN-encoded variable id) {@code mValue}. */
    public float getRawValue() {
        return mValue;
    }
}
