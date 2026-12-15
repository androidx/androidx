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
import androidx.compose.remote.core.LayoutCompute;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.operations.FloatExpression;
import androidx.compose.remote.core.operations.Utils;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;
import androidx.compose.remote.core.operations.utilities.AnimatedFloatExpression;
import androidx.compose.remote.core.operations.utilities.NanMap;
import androidx.compose.remote.core.operations.utilities.StringSerializer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/** Base class for dimension modifiers */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public abstract class DimensionModifierOperation extends Operation
        implements ModifierOperation, VariableSupport, LayoutCompute {

    private static final int MAX_EXPRESSION_FLUSH_DEPTH = 16;

    public enum Type {
        EXACT,
        FILL,
        WRAP,
        WEIGHT,
        INTRINSIC_MIN,
        INTRINSIC_MAX,
        EXACT_DP,
        FILL_PARENT_MAX_WIDTH,
        FILL_PARENT_MAX_HEIGHT;

        @NonNull
        public static Type fromInt(int value) {
            switch (value) {
                case 0:
                    return EXACT;
                case 1:
                    return FILL;
                case 2:
                    return WRAP;
                case 3:
                    return WEIGHT;
                case 4:
                    return INTRINSIC_MIN;
                case 5:
                    return INTRINSIC_MAX;
                case 6:
                    return EXACT_DP;
                case 7:
                    return FILL_PARENT_MAX_WIDTH;
                case 8:
                    return FILL_PARENT_MAX_HEIGHT;
            }
            return EXACT;
        }
    }

    @NonNull Type mType = Type.EXACT;
    float mValue = Float.NaN;
    float mOutValue = Float.NaN;
    private @Nullable LayoutComponent mParent = null;

    /** Associates this dimension modifier with its owning {@link LayoutComponent}. */
    public void setParent(@Nullable LayoutComponent parent) {
        mParent = parent;
    }

    /**
     * Returns true if this modifier references a NaN-encoded variable ID (including system globals)
     * on a dimension type that resolves variables.
     */
    public boolean hasDynamicVariable() {
        return (mType == Type.EXACT
                        || mType == Type.EXACT_DP
                        || mType == Type.WEIGHT
                        || mType == Type.FILL
                        || mType == Type.FILL_PARENT_MAX_WIDTH
                        || mType == Type.FILL_PARENT_MAX_HEIGHT)
                && Utils.isNanId(mValue);
    }

    public DimensionModifierOperation(@NonNull Type type, float value) {
        mType = type;
        mOutValue = mValue = value;
    }

    public DimensionModifierOperation(@NonNull Type type) {
        this(type, Float.NaN);
    }

    public DimensionModifierOperation(float value) {
        this(Type.EXACT, value);
    }

    /**
     * Resolves {@code mOutValue} from {@code context} without invalidating layout. Used by
     * compositional measure passes that are already measuring this component.
     *
     * @return {@code true} if the resolved value changed
     */
    public boolean resolveVariables(@NonNull RemoteContext context) {
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (mType == Type.EXACT) {
            float pre = mOutValue;
            mOutValue = Float.isNaN(mValue) ? context.getFloat(Utils.idFromNan(mValue)) : mValue;
            if (context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP) {
                mOutValue *= context.getDensity();
            }
            return compositional ? Float.compare(pre, mOutValue) != 0 : pre != mOutValue;
        }
        if (mType == Type.EXACT_DP) {
            float pre = mOutValue;
            mOutValue = Float.isNaN(mValue) ? context.getFloat(Utils.idFromNan(mValue)) : mValue;
            mOutValue *= context.getDensity();
            return compositional ? Float.compare(pre, mOutValue) != 0 : pre != mOutValue;
        }
        if (compositional
                && (mType == Type.WEIGHT
                        || mType == Type.FILL
                        || mType == Type.FILL_PARENT_MAX_WIDTH
                        || mType == Type.FILL_PARENT_MAX_HEIGHT)
                && Utils.isNanId(mValue)) {
            float pre = mOutValue;
            mOutValue = context.getFloat(Utils.idFromNan(mValue));
            return Float.compare(pre, mOutValue) != 0;
        }
        return false;
    }

    private void invalidateParentOrRoot(@NonNull RemoteContext context) {
        if (LayoutManager.isCompositionalMeasure(context) && mParent != null) {
            mParent.invalidateMeasure();
        } else if (context.getDocument() != null
                && context.getDocument().getRootLayoutComponent() != null) {
            context.getDocument().getRootLayoutComponent().invalidateMeasure();
        }
    }

    @Override
    public void updateVariables(@NonNull RemoteContext context) {
        if (resolveVariables(context)) {
            invalidateParentOrRoot(context);
        }
    }

    @Override
    public boolean evaluateInLayout(@NonNull RemoteContext context) {
        if (!LayoutManager.isCompositionalMeasure(context)) {
            return false;
        }
        if (Utils.isNanId(mValue)) {
            flushDirtyExpression(context, Utils.idFromNan(mValue), MAX_EXPRESSION_FLUSH_DEPTH);
        }
        if (!isDirty()) {
            return false;
        }
        boolean changed = resolveVariables(context);
        markNotDirty();
        if (changed) {
            invalidateParentOrRoot(context);
        }
        return false;
    }

    private static void flushDirtyExpression(
            @NonNull RemoteContext context, int varId, int depth) {
        if (depth <= 0 || context.getDocument() == null) {
            return;
        }
        FloatExpression expr = context.getDocument().getFloatExpressions().get(varId);
        if (expr == null) {
            return;
        }
        for (int i = 0; i < expr.mSrcValue.length; i++) {
            float token = expr.mSrcValue[i];
            if (Utils.isNanId(token)
                    && !AnimatedFloatExpression.isMathOperator(token)
                    && !NanMap.isDataVariable(token)) {
                flushDirtyExpression(context, Utils.idFromNan(token), depth - 1);
            }
        }
        if (expr.isDirty()) {
            expr.markNotDirty();
            expr.updateVariables(context);
            expr.apply(context);
        }
    }

    @Override
    public void registerListening(@NonNull RemoteContext context) {
        if (mType == Type.EXACT) {
            if (Float.isNaN(mValue)) {
                context.listensTo(Utils.idFromNan(mValue), this);
            }
            if (context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP) {
                context.listensTo(RemoteContext.ID_DENSITY, this);
            }
        }
        if (mType == Type.EXACT_DP) {
            if (Float.isNaN(mValue)) {
                context.listensTo(Utils.idFromNan(mValue), this);
            }
            context.listensTo(RemoteContext.ID_DENSITY, this);
        }
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional
                && (mType == Type.WEIGHT
                        || mType == Type.FILL
                        || mType == Type.FILL_PARENT_MAX_WIDTH
                        || mType == Type.FILL_PARENT_MAX_HEIGHT)
                && Utils.isNanId(mValue)) {
            context.listensTo(Utils.idFromNan(mValue), this);
        }
    }

    /**
     * Returns true if the dimension is set using a weight
     *
     * @return true if using weight, false otherwise
     */
    public boolean hasWeight() {
        return mType == Type.WEIGHT;
    }

    public boolean isWrap() {
        return mType == Type.WRAP;
    }

    public boolean isFill() {
        return mType == Type.FILL;
    }

    public boolean isExact() {
        return mType == Type.EXACT || mType == Type.EXACT_DP;
    }

    public boolean isFillParentMaxWidth() {
        return mType == Type.FILL_PARENT_MAX_WIDTH;
    }

    public boolean isFillParentMaxHeight() {
        return mType == Type.FILL_PARENT_MAX_HEIGHT;
    }

    public boolean isIntrinsicMin() {
        return mType == Type.INTRINSIC_MIN;
    }

    public boolean isIntrinsicMax() {
        return mType == Type.INTRINSIC_MAX;
    }

    public @NonNull Type getType() {
        return mType;
    }

    public float getValue() {
        return mOutValue;
    }

    public void setValue(float value) {
        mOutValue = mValue = value;
    }

    public void setType(@NonNull Type type) {
        mType = type;
    }

    /**
     * Returns the serialized name for this operation
     *
     * @return the serialized name
     */
    @NonNull
    public String serializedName() {
        return "DIMENSION";
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        if (mType == Type.EXACT) {
            serializer.append(indent, serializedName() + " = " + mValue);
        }
        if (mType == Type.EXACT_DP) {
            serializer.append(indent, serializedName() + " = " + mValue + " dp");
        }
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
        return "DimensionModifierOperation(" + mValue + ")";
    }

    /** Returns the raw (possibly NaN-encoded variable id) {@code mValue}. */
    public float getRawValue() {
        return mValue;
    }
}
