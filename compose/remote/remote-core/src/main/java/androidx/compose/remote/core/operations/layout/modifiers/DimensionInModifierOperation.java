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
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.utilities.StringSerializer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/** Helper class to set the min / max dimension on a component */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class DimensionInModifierOperation extends Operation
        implements ModifierOperation, VariableSupport {
    int mOpCode = -1;

    float mV1;
    float mV2;
    float mValue1;
    float mValue2;
    private @Nullable LayoutComponent mParent;

    /** Associates this constraint modifier with its owning {@link LayoutComponent}. */
    public void setParent(@Nullable LayoutComponent parent) {
        mParent = parent;
    }

    @Override
    public void markDirty() {
        super.markDirty();
        if (mParent != null && mParent.isCompositionalMeasure()) {
            mParent.invalidateMeasure();
        }
    }

    public DimensionInModifierOperation(int opcode, float min, float max) {
        mOpCode = opcode;
        mValue1 = min;
        mValue2 = max;
        if (!Float.isNaN(mValue1)) {
            mV1 = mValue1;
        }
        if (!Float.isNaN(mValue2)) {
            mV2 = mValue2;
        }
    }

    @Override
    public void updateVariables(@NonNull RemoteContext context) {
        float prevV1 = mV1;
        float prevV2 = mV2;
        mV1 = Float.isNaN(mValue1) ? context.getFloat(Utils.idFromNan(mValue1)) : mValue1;
        mV2 = Float.isNaN(mValue2) ? context.getFloat(Utils.idFromNan(mValue2)) : mValue2;
        if (context.getDensityBehavior() != CoreDocument.DENSITY_BEHAVIOR_PIXELS) {
            float density = context.getDensity();
            if (mV1 != -1) {
                mV1 = mV1 * density;
            }
            if (mV2 != -1) {
                mV2 = mV2 * density;
            }
        }
        if (LayoutManager.isCompositionalMeasure(context)
                && (Float.compare(prevV1, mV1) != 0 || Float.compare(prevV2, mV2) != 0)) {
            if (mParent != null) {
                if (!mParent.needsMeasure()) {
                    mParent.invalidateMeasure();
                }
            } else if (context.getDocument() != null
                    && context.getDocument().getRootLayoutComponent() != null) {
                context.getDocument().getRootLayoutComponent().invalidateMeasure();
            }
        }
    }

    @Override
    public void registerListening(@NonNull RemoteContext context) {
        if (Float.isNaN(mValue1)) {
            context.listensTo(Utils.idFromNan(mValue1), this);
        }
        if (Float.isNaN(mValue2)) {
            context.listensTo(Utils.idFromNan(mValue2), this);
        }
        if (LayoutManager.isCompositionalMeasure(context)
                && context.getDensityBehavior() != CoreDocument.DENSITY_BEHAVIOR_PIXELS) {
            context.listensTo(RemoteContext.ID_DENSITY, this);
        }
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        // nothing
    }

    @Override
    public void apply(@NonNull RemoteContext context) {
        // nothing
    }

    @NonNull
    @Override
    public String deepToString(@NonNull String indent) {
        return indent + toString();
    }

    /**
     * Returns the min value
     *
     * @return minimum value
     */
    public float getMin() {
        return mV1;
    }

    /** Returns the raw minimum constraint source, preserving NaN-encoded variable IDs. */
    public float getRawMin() {
        return mValue1;
    }

    /**
     * Returns the max value
     *
     * @return maximum value
     */
    public float getMax() {
        return mV2;
    }

    /** Returns the raw maximum constraint source, preserving NaN-encoded variable IDs. */
    public float getRawMax() {
        return mValue2;
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(indent, "DIMENSION = [" + getMin() + ", " + getMax() + "]");
    }

    /**
     * Apply constraints
     *
     * @param width
     * @return
     */
    public float applyWidthConstraint(float width) {
        return width;
    }

    /**
     * Apply constraints
     *
     * @param height
     * @return
     */
    public float applyHeightConstraint(float height) {
        return height;
    }
}
