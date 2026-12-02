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
package androidx.compose.remote.core.operations.layout.managers;

import static androidx.compose.remote.core.documentation.DocumentedOperation.INT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.layout.CanvasContent;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponentContent;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.modifiers.ComponentModifiers;
import androidx.compose.remote.core.serialize.MapSerializer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class CanvasLayout extends BoxLayout {

    private boolean mHasCanvasLayoutContent = false;

    public CanvasLayout(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height) {
        super(parent, componentId, animationId, x, y, width, height, 0, 0);
    }

    public CanvasLayout(@Nullable Component parent, int componentId, int animationId) {
        this(parent, componentId, animationId, 0, 0, 0, 0);
    }

    @NonNull
    @Override
    public String toString() {
        return "CANVAS ["
                + mComponentId
                + ":"
                + mAnimationId
                + "] ("
                + mX
                + ", "
                + mY
                + " - "
                + mWidth
                + " x "
                + mHeight
                + ") "
                + mVisibility;
    }

    @NonNull
    @Override
    protected String getSerializedName() {
        return "CANVAS";
    }

    /**
     * The name of the class
     *
     * @return the name
     */
    @NonNull
    public static String name() {
        return "CanvasLayout";
    }

    /**
     * The OP_CODE for this command
     *
     * @return the opcode
     */
    public static int id() {
        return Operations.LAYOUT_CANVAS;
    }

    /**
     * Write the operation to the buffer
     *
     * @param buffer a WireBuffer
     * @param componentId the component id
     * @param animationId the component animation id
     */
    public static void apply(@NonNull WireBuffer buffer, int componentId, int animationId) {
        buffer.start(Operations.LAYOUT_CANVAS);
        buffer.writeInt(componentId);
        buffer.writeInt(animationId);
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        int componentId = buffer.declareId();
        int animationId = buffer.declareId();
        operations.add(new CanvasLayout(null, componentId, animationId));
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Layout Managers", id(), name())
                .additionalDocumentation("canvas_layout")
                .description("Canvas implementation. Encapsulates drawing operations.")
                .field(INT, "componentId", "Unique ID for this component")
                .field(INT, "animationId", "ID used to match components for animation purposes");
    }

    /**
     * The structure of a CanvasLayout in previous versions (api <= 7) was:
     *
     * <p>CanvasLayout Modifiers LayoutComponentContent CanvasContent DrawInstructions
     *
     * <p>In practice this prevented the use of other child components inside a Canvas, which is
     * actually quite handy to support. The new structure now supports the following:
     *
     * <p>CanvasLayout Modifiers LayoutComponentContent DrawInstructions ComponentsA ComponentsB
     *
     * <p>Allowing you to position (via computeLayout modifier) components on top of a canvas.
     *
     * <p>This function check if CanvasContent is present or not.
     *
     * @return true if CanvasContent is present
     */
    private boolean hasCanvasContent() {
        for (Operation o : mList) {
            if (o instanceof LayoutComponentContent) {
                for (Operation op : ((LayoutComponentContent) o).mList) {
                    if (op instanceof CanvasContent) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void inflate() {
        for (Operation op : mList) {
            if (op instanceof ComponentModifiers) {
                return;
            }
        }
        mHasCanvasLayoutContent = hasCanvasContent();
        super.inflate();
    }

    @Override
    protected void getComponentsData(
            @NonNull LayoutComponentContent content, @NonNull ArrayList<Operation> data) {
        if (!mHasCanvasLayoutContent) {
            content.getData(data, true);
        } else {
            content.getData(data);
        }
    }

    @Override
    public void placeChildrenCompositional(
            @NonNull PaintContext context,
            @NonNull MeasurePass measure,
            float innerWidth,
            float innerHeight) {
        if (mHasCanvasLayoutContent) {
            placeCanvasChildren(measure, innerWidth, innerHeight);
        } else {
            super.placeChildrenCompositional(context, measure, innerWidth, innerHeight);
        }
    }

    @Override
    public void internalLayoutMeasure(@NonNull PaintContext context, @NonNull MeasurePass measure) {
        if (mHasCanvasLayoutContent) {
            // If we have a canvas content, we size it to our component's size.
            ComponentMeasure selfMeasure = measure.get(this);
            float selfWidth = selfMeasure.getW() - mPaddingLeft - mPaddingRight;
            float selfHeight = selfMeasure.getH() - mPaddingTop - mPaddingBottom;
            placeCanvasChildren(measure, selfWidth, selfHeight);
        } else {
            super.internalLayoutMeasure(context, measure);
        }
    }

    private void placeCanvasChildren(
            @NonNull MeasurePass measure, float selfWidth, float selfHeight) {
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            ComponentMeasure m = measure.get(mChildrenComponents.get(i));
            m.setX(0f);
            m.setY(0f);
            m.setW(selfWidth);
            m.setH(selfHeight);
        }
    }

    @Override
    protected void handleOperations(
            @NonNull RemoteContext context, @NonNull ArrayList<Operation> operations) {
        if (!mHasCanvasLayoutContent) {
            for (Operation op : mList) {
                if (op instanceof ComponentModifiers) {
                    continue;
                }
                if (op instanceof Component) {
                    continue;
                }
                if (op instanceof VariableSupport && op.isDirty()) {
                    ((VariableSupport) op).updateVariables(context);
                }
                op.apply(context);
            }
        }
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mComponentId, mAnimationId);
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        super.serialize(serializer);
        serializer.addType(getSerializedName());
    }
}
