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

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.documentation.DocumentedOperation;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;

import java.util.List;

/** Set the min / max width dimension on a component */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class WidthInModifierOperation extends DimensionInModifierOperation {
    private static final int OP_CODE = Operations.MODIFIER_WIDTH_IN;
    public static final String CLASS_NAME = "WidthInModifierOperation";

    public WidthInModifierOperation(float min, float max) {
        super(OP_CODE, min, max);
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, getRawMin(), getRawMax());
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        float v1 = buffer.readNanId();
        float v2 = buffer.readNanId();
        operations.add(new WidthInModifierOperation(v1, v2));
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
     * The name of the class
     *
     * @return the name
     */
    @NonNull
    public static String name() {
        return CLASS_NAME;
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Modifier Operations", OP_CODE, CLASS_NAME)
                .description("Add additional constraints to the width")
                .field(DocumentedOperation.FLOAT, "min", "The minimum width, -1 if not applied")
                .field(DocumentedOperation.FLOAT, "max", "The maximum width, -1 if not applied");
    }

    /**
     * Writes out the WidthInModifier to the buffer
     *
     * @param buffer buffer to write to
     * @param x1 start x of DrawOval
     * @param y1 start y of the DrawOval
     */
    public static void apply(@NonNull WireBuffer buffer, float x1, float y1) {
        buffer.start(OP_CODE);
        buffer.writeFloat(x1);
        buffer.writeFloat(y1);
    }

    @Override
    @NonNull
    public String deepToString(@NonNull String indent) {
        return indent + "WidthInModifierOperation " + getMin() + " " + getMax();
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(indent, "WIDTH_IN = [" + getMin() + ", " + getMax() + "]");
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addTags(SerializeTags.MODIFIER)
                .addType("WidthInModifierOperation")
                .add("min", mV1, mValue1)
                .add("max", mV2, mValue2);
    }
}
