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
package androidx.compose.remote.core.operations.layout;

import static androidx.compose.remote.core.documentation.DocumentedOperation.INT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Represents the content of a LayoutComponent (i.e. the children components) */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class LayoutComponentContent extends Component {

    public LayoutComponentContent(
            int componentId,
            float x,
            float y,
            float width,
            float height,
            @Nullable Component parent,
            int animationId) {
        super(parent, componentId, animationId, x, y, width, height);
    }

    public LayoutComponentContent(int componentId) {
        super(null, componentId, 0, -1, 0, 0, 0);
    }

    /**
     * Does nothing so that a layout content wrapper does not create or bind property bundle
     * operations of its own during inflation. The enclosing layout binds them when it inflates.
     */
    @Override
    protected void attachPropertyBundleOperations(@NonNull List<?> operations) {}

    /**
     * Returns the property bundle of the enclosing layout so lookups by this wrapper's ID use the
     * layout's bundle.
     */
    @Override
    public @Nullable PropertyBundleModifierOperation getPropertyBundle() {
        Component parent = mParent;
        return parent != null ? parent.getPropertyBundle() : super.getPropertyBundle();
    }

    /**
     * Returns the property bundle of the enclosing layout, creating it if the layout has none yet.
     */
    @Override
    public @NonNull PropertyBundleModifierOperation getOrCreatePropertyBundle() {
        Component parent = mParent;
        return parent != null
                ? parent.getOrCreatePropertyBundle()
                : super.getOrCreatePropertyBundle();
    }

    /**
     * The name of the class
     *
     * @return the name
     */
    @NonNull
    public static String name() {
        return "LayoutContent";
    }

    /**
     * The OP_CODE for this command
     *
     * @return the opcode
     */
    public static int id() {
        return Operations.LAYOUT_CONTENT;
    }

    @NonNull
    @Override
    protected String getSerializedName() {
        return "CONTENT";
    }

    /**
     * Write the operation on the buffer
     *
     * @param buffer
     * @param componentId
     */
    public static void apply(@NonNull WireBuffer buffer, int componentId) {
        buffer.start(Operations.LAYOUT_CONTENT);
        buffer.writeInt(componentId);
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        int componentId = buffer.declareId();
        operations.add(new LayoutComponentContent(componentId, 0, 0, 0, 0, null, -1));
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Layout Operations", id(), name())
                .field(INT, "componentId", "Unique ID for this component")
                .description(
                        "Container for child components. BoxLayout, RowLayout and ColumnLayout "
                                + "expect a LayoutComponentContent as a child, encapsulating the "
                                + "components that need to be laid out.");
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mComponentId);
    }
}
