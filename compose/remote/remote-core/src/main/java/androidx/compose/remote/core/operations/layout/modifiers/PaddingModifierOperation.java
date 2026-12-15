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
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * Represents a padding modifier. Padding modifiers can be chained and will impact following
 * modifiers.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class PaddingModifierOperation extends Operation
        implements ModifierOperation, VariableSupport {
    private static final int OP_CODE = Operations.MODIFIER_PADDING;
    public static final String CLASS_NAME = "PaddingModifierOperation";
    float mLeft;
    float mTop;
    float mRight;
    float mBottom;

    float mLeftValue;
    float mTopValue;
    float mRightValue;
    float mBottomValue;
    private @Nullable LayoutComponent mParent;

    public void setParent(@Nullable LayoutComponent parent) {
        mParent = parent;
    }

    private static float sanitizeValue(float v) {
        return (v > 0f && v <= Float.MAX_VALUE) ? v : 0f;
    }

    private static float sanitizeRaw(float v) {
        return Utils.isNanId(v) ? v : sanitizeValue(v);
    }

    public PaddingModifierOperation(float left, float top, float right, float bottom) {
        this.mLeft = sanitizeRaw(left);
        this.mTop = sanitizeRaw(top);
        this.mRight = sanitizeRaw(right);
        this.mBottom = sanitizeRaw(bottom);
        this.mLeftValue = sanitizeValue(this.mLeft);
        this.mTopValue = sanitizeValue(this.mTop);
        this.mRightValue = sanitizeValue(this.mRight);
        this.mBottomValue = sanitizeValue(this.mBottom);
    }

    public float getLeft() {
        return mLeftValue;
    }

    /** Returns the raw left padding source, preserving NaN-encoded variable IDs. */
    public float getRawLeft() {
        return mLeft;
    }

    public float getTop() {
        return mTopValue;
    }

    /** Returns the raw top padding source, preserving NaN-encoded variable IDs. */
    public float getRawTop() {
        return mTop;
    }

    public float getRight() {
        return mRightValue;
    }

    /** Returns the raw right padding source, preserving NaN-encoded variable IDs. */
    public float getRawRight() {
        return mRight;
    }

    public float getBottom() {
        return mBottomValue;
    }

    /** Returns the raw bottom padding source, preserving NaN-encoded variable IDs. */
    public float getRawBottom() {
        return mBottom;
    }

    public void setLeft(float left) {
        this.mLeft = sanitizeRaw(left);
        this.mLeftValue = sanitizeValue(this.mLeft);
    }

    public void setTop(float top) {
        this.mTop = sanitizeRaw(top);
        this.mTopValue = sanitizeValue(this.mTop);
    }

    public void setRight(float right) {
        this.mRight = sanitizeRaw(right);
        this.mRightValue = sanitizeValue(this.mRight);
    }

    public void setBottom(float bottom) {
        this.mBottom = sanitizeRaw(bottom);
        this.mBottomValue = sanitizeValue(this.mBottom);
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mLeft, mTop, mRight, mBottom);
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(
                indent,
                "PADDING = ["
                        + mLeftValue
                        + ", "
                        + mTopValue
                        + ", "
                        + mRightValue
                        + ", "
                        + mBottomValue
                        + "]");
    }

    @Override
    public void apply(@NonNull RemoteContext context) {}

    @NonNull
    @Override
    public String deepToString(@NonNull String indent) {
        return (indent != null ? indent : "") + toString();
    }

    @NonNull
    @Override
    public String toString() {
        return "PaddingModifierOperation("
                + mLeftValue
                + ", "
                + mTopValue
                + ", "
                + mRightValue
                + ", "
                + mBottomValue
                + ")";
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
        return Operations.MODIFIER_PADDING;
    }

    /**
     * Write operation to the buffer
     *
     * @param buffer a WireBuffer
     * @param left left padding
     * @param top top padding
     * @param right right padding
     * @param bottom bottom padding
     */
    public static void apply(
            @NonNull WireBuffer buffer, float left, float top, float right, float bottom) {
        buffer.start(Operations.MODIFIER_PADDING);
        buffer.writeFloat(sanitizeRaw(left));
        buffer.writeFloat(sanitizeRaw(top));
        buffer.writeFloat(sanitizeRaw(right));
        buffer.writeFloat(sanitizeRaw(bottom));
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        float left = buffer.readNanId();
        float top = buffer.readNanId();
        float right = buffer.readNanId();
        float bottom = buffer.readNanId();
        operations.add(new PaddingModifierOperation(left, top, right, bottom));
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Modifier Operations", OP_CODE, CLASS_NAME)
                .additionalDocumentation("modifier_padding")
                .description("Define padding around a component")
                .field(FLOAT, "left", "Left padding")
                .field(FLOAT, "top", "Top padding")
                .field(FLOAT, "right", "Right padding")
                .field(FLOAT, "bottom", "Bottom padding");
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addTags(SerializeTags.MODIFIER)
                .addType("PaddingModifierOperation")
                .add("left", mLeftValue)
                .add("top", mTopValue)
                .add("right", mRightValue)
                .add("bottom", mBottomValue);
    }

    @Override
    public void registerListening(@NonNull RemoteContext context) {
        if (Float.isNaN(mLeft)) {
            context.listensTo(Utils.idFromNan(mLeft), this);
        }
        if (Float.isNaN(mTop)) {
            context.listensTo(Utils.idFromNan(mTop), this);
        }
        if (Float.isNaN(mRight)) {
            context.listensTo(Utils.idFromNan(mRight), this);
        }
        if (Float.isNaN(mBottom)) {
            context.listensTo(Utils.idFromNan(mBottom), this);
        }
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional && context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP) {
            context.listensTo(RemoteContext.ID_DENSITY, this);
        }
    }

    @Override
    public void markDirty() {
        super.markDirty();
        if (mParent != null && mParent.isCompositionalMeasure()) {
            mParent.invalidateMeasure();
        }
    }

    @Override
    public void updateVariables(@NonNull RemoteContext context) {
        float prevL = mLeftValue;
        float prevT = mTopValue;
        float prevR = mRightValue;
        float prevB = mBottomValue;
        float left = Float.isNaN(mLeft) ? context.getFloat(Utils.idFromNan(mLeft)) : mLeft;
        float top = Float.isNaN(mTop) ? context.getFloat(Utils.idFromNan(mTop)) : mTop;
        float right = Float.isNaN(mRight) ? context.getFloat(Utils.idFromNan(mRight)) : mRight;
        float bottom = Float.isNaN(mBottom) ? context.getFloat(Utils.idFromNan(mBottom)) : mBottom;

        if (context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP) {
            float density = context.getDensity();
            left *= density;
            top *= density;
            right *= density;
            bottom *= density;
        }
        mLeftValue = sanitizeValue(left);
        mTopValue = sanitizeValue(top);
        mRightValue = sanitizeValue(right);
        mBottomValue = sanitizeValue(bottom);
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional
                && mParent != null
                && (prevL != mLeftValue
                        || prevT != mTopValue
                        || prevR != mRightValue
                        || prevB != mBottomValue)) {
            if (!mParent.needsMeasure()) {
                mParent.onPaddingUpdated();
            } else {
                mParent.updatePaddingFromModifiers();
            }
        }
    }
}
