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
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.PaintOperation;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SerializableToString;
import androidx.compose.remote.core.VariableSupport;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.events.EventHandler;
import androidx.compose.remote.core.operations.MatrixRestore;
import androidx.compose.remote.core.operations.MatrixSave;
import androidx.compose.remote.core.operations.layout.ClickHandler;
import androidx.compose.remote.core.operations.layout.ClickModifierOperation;
import androidx.compose.remote.core.operations.layout.ClickModifierOperation2;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.DecoratorComponent;
import androidx.compose.remote.core.operations.layout.MultiClickModifier;
import androidx.compose.remote.core.operations.layout.MultiClickModifierOperation2;
import androidx.compose.remote.core.operations.layout.TouchHandler;
import androidx.compose.remote.core.operations.layout.managers.CollapsiblePriority;
import androidx.compose.remote.core.operations.loom.ExpansionContext;
import androidx.compose.remote.core.operations.loom.LoomManager;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;

/** Maintain a list of modifiers */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class ComponentModifiers extends PaintOperation
        implements DecoratorComponent,
                ClickHandler,
                TouchHandler,
                SerializableToString,
                Serializable {
    @NonNull ArrayList<ModifierOperation> mList = new ArrayList<>();
    private static final int FLAG_OFFSET = 1 << 0;
    private static final int FLAG_INTERACTIVE = 1 << 1;
    private static final int FLAG_VARIABLE = 1 << 2;
    private static final int FLAG_WIDTH = 1 << 3;
    private static final int FLAG_HEIGHT = 1 << 4;
    private static final int FLAG_HORIZONTAL_FILL = 1 << 5;
    private static final int FLAG_VERTICAL_FILL = 1 << 6;
    private static final int FLAG_FILL_PARENT_MAX = 1 << 7;
    private static final int FLAG_WIDTH_IN = 1 << 8;
    private static final int FLAG_HEIGHT_IN = 1 << 9;
    private static final int FLAG_PADDING_OR_CONSTRAINT = 1 << 10;
    private static final int FLAG_PAINTABLE = 1 << 11;
    private static final int FLAG_DECORATOR = 1 << 12;

    private int mFlags = 0;
    private @Nullable AlignByModifierOperation mAlignByModifier = null;
    private @Nullable CollapsiblePriorityModifierOperation mHorizontalCollapsiblePriority = null;
    private @Nullable CollapsiblePriorityModifierOperation mVerticalCollapsiblePriority = null;

    /** Clears all modifiers and resets cached structural flags. */
    public void clear() {
        mList.clear();
        mFlags = 0;
        mAlignByModifier = null;
        mHorizontalCollapsiblePriority = null;
        mVerticalCollapsiblePriority = null;
        clearLayoutFrames();
    }

    private void trackModifierFlags(@NonNull ModifierOperation operation) {
        if (operation instanceof VariableSupport) {
            mFlags |= FLAG_VARIABLE;
        }
        if (operation instanceof OffsetModifierOperation) {
            mFlags |= FLAG_OFFSET;
        }
        if (operation instanceof ClickHandler
                || operation instanceof TouchHandler
                || operation instanceof EventHandler) {
            mFlags |= FLAG_INTERACTIVE;
        }
        if (operation instanceof DecoratorComponent) {
            mFlags |= FLAG_DECORATOR;
        }
        if (operation instanceof PaintOperation
                && !(operation instanceof PaddingModifierOperation
                        || operation instanceof MatrixSave
                        || operation instanceof MatrixRestore)) {
            mFlags |= FLAG_PAINTABLE;
        }
        if (operation instanceof PaddingModifierOperation) {
            mFlags |= FLAG_PADDING_OR_CONSTRAINT;
        } else if (operation instanceof WidthModifierOperation) {
            mFlags |= FLAG_WIDTH;
            DimensionModifierOperation.Type type = ((WidthModifierOperation) operation).getType();
            if (type == DimensionModifierOperation.Type.FILL
                    || type == DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH
                    || type == DimensionModifierOperation.Type.WEIGHT) {
                mFlags |= FLAG_HORIZONTAL_FILL;
            }
            if (type == DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH) {
                mFlags |= FLAG_FILL_PARENT_MAX;
            }
        } else if (operation instanceof HeightModifierOperation) {
            mFlags |= FLAG_HEIGHT;
            DimensionModifierOperation.Type type = ((HeightModifierOperation) operation).getType();
            if (type == DimensionModifierOperation.Type.FILL
                    || type == DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT
                    || type == DimensionModifierOperation.Type.WEIGHT) {
                mFlags |= FLAG_VERTICAL_FILL;
            }
            if (type == DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT) {
                mFlags |= FLAG_FILL_PARENT_MAX;
            }
        } else if (operation instanceof WidthInModifierOperation) {
            mFlags |= FLAG_WIDTH_IN | FLAG_PADDING_OR_CONSTRAINT;
        } else if (operation instanceof HeightInModifierOperation) {
            mFlags |= FLAG_HEIGHT_IN | FLAG_PADDING_OR_CONSTRAINT;
        } else if (operation instanceof DimensionConstraintsModifierOperation) {
            mFlags |= FLAG_PADDING_OR_CONSTRAINT;
            int type = ((DimensionConstraintsModifierOperation) operation).getType();
            if (type == DimensionConstraintsModifierOperation.HORIZONTAL_CONSTRAINTS
                    || type
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_HORIZONTAL_CONSTRAINTS) {
                mFlags |= FLAG_WIDTH_IN;
            } else if (type == DimensionConstraintsModifierOperation.VERTICAL_CONSTRAINTS
                    || type
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_VERTICAL_CONSTRAINTS) {
                mFlags |= FLAG_HEIGHT_IN;
            }
        } else if (operation instanceof AlignByModifierOperation && mAlignByModifier == null) {
            mAlignByModifier = (AlignByModifierOperation) operation;
        } else if (operation instanceof CollapsiblePriorityModifierOperation) {
            CollapsiblePriorityModifierOperation priorityOp =
                    (CollapsiblePriorityModifierOperation) operation;
            if (priorityOp.getOrientation() == CollapsiblePriority.HORIZONTAL
                    && mHorizontalCollapsiblePriority == null) {
                mHorizontalCollapsiblePriority = priorityOp;
            } else if (priorityOp.getOrientation() == CollapsiblePriority.VERTICAL
                    && mVerticalCollapsiblePriority == null) {
                mVerticalCollapsiblePriority = priorityOp;
            }
        }
    }

    /** Returns true if this list contains an {@link OffsetModifierOperation}. */
    public boolean hasOffsetModifier() {
        return (mFlags & FLAG_OFFSET) != 0;
    }

    /** Returns true if this list contains any click, touch, or event handler modifier. */
    public boolean hasInteractiveModifier() {
        return (mFlags & FLAG_INTERACTIVE) != 0;
    }

    /** Returns true if this list contains any {@link VariableSupport} modifier. */
    public boolean hasVariableModifier() {
        return (mFlags & FLAG_VARIABLE) != 0;
    }

    /** Returns true if this list contains a {@link WidthModifierOperation}. */
    public boolean hasWidthModifier() {
        return (mFlags & FLAG_WIDTH) != 0;
    }

    /** Returns true if this list contains a {@link HeightModifierOperation}. */
    public boolean hasHeightModifier() {
        return (mFlags & FLAG_HEIGHT) != 0;
    }

    /** Returns true if this list contains a horizontal FILL, WEIGHT, or FILL_PARENT_MAX_WIDTH. */
    public boolean hasHorizontalFillModifier() {
        return (mFlags & FLAG_HORIZONTAL_FILL) != 0;
    }

    /** Returns true if this list contains a vertical FILL, WEIGHT, or FILL_PARENT_MAX_HEIGHT. */
    public boolean hasVerticalFillModifier() {
        return (mFlags & FLAG_VERTICAL_FILL) != 0;
    }

    /** Returns true if this list contains a FILL_PARENT_MAX_WIDTH or FILL_PARENT_MAX_HEIGHT. */
    public boolean hasFillParentMaxModifier() {
        return (mFlags & FLAG_FILL_PARENT_MAX) != 0;
    }

    /** Returns true if this list contains a horizontal min/max constraint modifier. */
    public boolean hasWidthInModifier() {
        return (mFlags & FLAG_WIDTH_IN) != 0;
    }

    /** Returns true if this list contains a vertical min/max constraint modifier. */
    public boolean hasHeightInModifier() {
        return (mFlags & FLAG_HEIGHT_IN) != 0;
    }

    /** Returns true if this list contains padding or min/max constraint modifiers. */
    public boolean hasPaddingOrConstraintModifier() {
        return (mFlags & FLAG_PADDING_OR_CONSTRAINT) != 0;
    }

    /** Returns true if this list contains any paintable decorator modifier. */
    public boolean hasPaintableModifier() {
        return (mFlags & FLAG_PAINTABLE) != 0;
    }

    /** Returns the first {@link AlignByModifierOperation} in this list, or {@code null}. */
    public @Nullable AlignByModifierOperation getAlignByModifier() {
        return mAlignByModifier;
    }

    /**
     * Returns the first {@link CollapsiblePriorityModifierOperation} for the given orientation
     * ({@link CollapsiblePriority#HORIZONTAL} or {@link CollapsiblePriority#VERTICAL}), or
     * {@code null}.
     */
    public @Nullable CollapsiblePriorityModifierOperation getCollapsiblePriorityModifier(
            int orientation) {
        if (orientation == CollapsiblePriority.HORIZONTAL) {
            return mHorizontalCollapsiblePriority;
        } else if (orientation == CollapsiblePriority.VERTICAL) {
            return mVerticalCollapsiblePriority;
        }
        return null;
    }

    /**
     * Per-modifier layout coordinator frames computed by {@code CompositionalMeasurePolicy}
     * ({@code [originX, originY, width, height]} at {@code 4 * index}).
     */
    private float[] mLayoutFrames;
    private int mLayoutFrameCount = 0;
    private boolean mHasLayoutFrames = false;
    private float mLayoutContentOriginX = 0f;
    private float mLayoutContentOriginY = 0f;
    private float mLayoutContentWidth = 0f;
    private float mLayoutContentHeight = 0f;

    /**
     * Ensures storage for {@code count} modifier coordinator frames. The frames are not cleared:
     * the compositional measure binds every one of them ({@link #setLayoutFrame}) before any is
     * read.
     */
    public void prepareLayoutFrames(int count) {
        int needed = count * 4;
        if (needed > 0 && (mLayoutFrames == null || mLayoutFrames.length < needed)) {
            mLayoutFrames = new float[needed];
        }
        mLayoutFrameCount = count;
        mHasLayoutFrames = true;
    }

    /** Clears compositional layout frames so legacy measure paths do not read stale frames. */
    public void clearLayoutFrames() {
        mHasLayoutFrames = false;
        mLayoutFrameCount = 0;
        mLayoutContentOriginX = 0f;
        mLayoutContentOriginY = 0f;
        mLayoutContentWidth = 0f;
        mLayoutContentHeight = 0f;
    }

    /** Returns true when compositional modifier coordinator frames are available. */
    public boolean hasLayoutFrames() {
        return mHasLayoutFrames;
    }

    private float frameOriginX(int index) {
        int base = index * 4;
        return (mLayoutFrames != null && base + 1 < mLayoutFrames.length)
                ? mLayoutFrames[base]
                : 0f;
    }

    private float frameOriginY(int index) {
        int base = index * 4;
        return (mLayoutFrames != null && base + 1 < mLayoutFrames.length)
                ? mLayoutFrames[base + 1]
                : 0f;
    }

    private float frameWidth(int index, float fallback) {
        int base = index * 4;
        return (mLayoutFrames != null && base + 3 < mLayoutFrames.length)
                ? mLayoutFrames[base + 2]
                : fallback;
    }

    private float frameHeight(int index, float fallback) {
        int base = index * 4;
        return (mLayoutFrames != null && base + 3 < mLayoutFrames.length)
                ? mLayoutFrames[base + 3]
                : fallback;
    }

    /** Sets the layout-phase coordinator frame for modifier {@code index}. */
    public void setLayoutFrame(int index, float ox, float oy, float w, float h) {
        int base = index * 4;
        if (mLayoutFrames != null && base + 3 < mLayoutFrames.length) {
            mLayoutFrames[base] = ox;
            mLayoutFrames[base + 1] = oy;
            mLayoutFrames[base + 2] = w;
            mLayoutFrames[base + 3] = h;
        }
    }

    /** Shifts the layout-phase origins of all modifiers after {@code index} by {@code (dx, dy)}. */
    public void shiftLayoutFramesAfter(int index, float dx, float dy) {
        if (mLayoutFrames == null || (dx == 0f && dy == 0f)) {
            return;
        }
        for (int j = index + 1; j < mLayoutFrameCount; j++) {
            int base = j * 4;
            if (base + 1 < mLayoutFrames.length) {
                mLayoutFrames[base] += dx;
                mLayoutFrames[base + 1] += dy;
            }
        }
    }

    /** Records the layout-phase inner content frame (origin + width/height after all modifiers). */
    public void setLayoutContentFrame(float ox, float oy, float w, float h) {
        mLayoutContentOriginX = ox;
        mLayoutContentOriginY = oy;
        mLayoutContentWidth = w;
        mLayoutContentHeight = h;
    }

    /** Returns the layout-phase inner content origin X. */
    public float getLayoutContentOriginX() {
        return mLayoutContentOriginX;
    }

    /** Returns the layout-phase inner content origin Y. */
    public float getLayoutContentOriginY() {
        return mLayoutContentOriginY;
    }

    /** Returns the layout-phase inner content width after evaluating the modifier chain. */
    public float getLayoutContentWidth() {
        return mLayoutContentWidth;
    }

    /** Returns the layout-phase inner content height after evaluating the modifier chain. */
    public float getLayoutContentHeight() {
        return mLayoutContentHeight;
    }

    /** Copies the layout-phase coordinator frame {@code [ox, oy, w, h]} for {@code index}. */
    public void getLayoutFrame(int index, float @NonNull [] out) {
        int base = index * 4;
        if (mLayoutFrames != null && base + 3 < mLayoutFrames.length) {
            out[0] = mLayoutFrames[base];
            out[1] = mLayoutFrames[base + 1];
            out[2] = mLayoutFrames[base + 2];
            out[3] = mLayoutFrames[base + 3];
        } else {
            out[0] = 0f;
            out[1] = 0f;
            out[2] = 0f;
            out[3] = 0f;
        }
    }

    /** Computes the live (layout + preceding dynamic Offset) origin of modifier {@code index}. */
    public void getModifierLiveOrigin(
            @NonNull RemoteContext context, int index, float @NonNull [] out) {
        int base = index * 4;
        float ox = (mLayoutFrames != null && base + 1 < mLayoutFrames.length)
                ? mLayoutFrames[base]
                : 0f;
        float oy = (mLayoutFrames != null && base + 1 < mLayoutFrames.length)
                ? mLayoutFrames[base + 1]
                : 0f;
        if (hasOffsetModifier()) {
            int limit = Math.min(index, mList.size());
            for (int i = 0; i < limit; i++) {
                ModifierOperation op = mList.get(i);
                if (op instanceof OffsetModifierOperation) {
                    OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                    ox += offsetModifier.getResolvedX(context);
                    oy += offsetModifier.getResolvedY(context);
                }
            }
        }
        out[0] = ox;
        out[1] = oy;
    }

    /** Computes the live inner content origin (padding + centering + all dynamic Offsets). */
    public void getContentLiveOrigin(@NonNull RemoteContext context, float @NonNull [] out) {
        float ox = mLayoutContentOriginX;
        float oy = mLayoutContentOriginY;
        if (hasOffsetModifier()) {
            for (int i = 0; i < mList.size(); i++) {
                ModifierOperation op = mList.get(i);
                if (op instanceof OffsetModifierOperation) {
                    OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                    ox += offsetModifier.getResolvedX(context);
                    oy += offsetModifier.getResolvedY(context);
                }
            }
        }
        out[0] = ox;
        out[1] = oy;
    }

    /**
     * Computes the accumulated live offset of {@link OffsetModifierOperation}s preceding the
     * first {@link DrawContentOperation} (or all offsets if no marker is present).
     */
    public void getOffsetBeforeDrawContent(
            @NonNull RemoteContext context, float @NonNull [] out) {
        float ox = 0f;
        float oy = 0f;
        if (hasOffsetModifier()) {
            for (int i = 0; i < mList.size(); i++) {
                ModifierOperation op = mList.get(i);
                if (op instanceof DrawContentOperation) {
                    break;
                }
                if (op instanceof OffsetModifierOperation) {
                    OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                    ox += offsetModifier.getResolvedX(context);
                    oy += offsetModifier.getResolvedY(context);
                }
            }
        }
        out[0] = ox;
        out[1] = oy;
    }

    /**
     * Returns true if component-local point {@code (localX, localY)} falls inside any
     * interactive modifier's live coordinator frame.
     */
    public boolean containsInteractiveFrame(
            @NonNull RemoteContext context, float localX, float localY) {
        if (!hasInteractiveModifier() || !hasLayoutFrames() || mLayoutFrames == null) {
            return false;
        }
        boolean hasOffset = hasOffsetModifier();
        float offX = 0f;
        float offY = 0f;
        for (int i = 0; i < mList.size(); i++) {
            ModifierOperation op = mList.get(i);
            if (hasOffset && op instanceof OffsetModifierOperation) {
                OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                offX += offsetModifier.getResolvedX(context);
                offY += offsetModifier.getResolvedY(context);
            } else if (op instanceof ClickHandler
                    || op instanceof TouchHandler
                    || op instanceof EventHandler) {
                int base = i * 4;
                if (base + 3 < mLayoutFrames.length) {
                    float fx = mLayoutFrames[base] + offX;
                    float fy = mLayoutFrames[base + 1] + offY;
                    float fw = mLayoutFrames[base + 2];
                    float fh = mLayoutFrames[base + 3];
                    if (localX >= fx && localX < fx + fw && localY >= fy && localY < fy + fh) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    @Override
    public void materialize(
            @NonNull ExpansionContext context,
            @NonNull ArrayList<Operation> result,
            @NonNull LoomManager loomManager) {
        ArrayList<Operation> modifierOps = new ArrayList<>(mList.size());
        for (ModifierOperation m : mList) {
            modifierOps.add((Operation) m);
        }
        ArrayList<Operation> expanded = new ArrayList<>();
        context.expandRecursive(modifierOps, expanded, loomManager);
        ArrayList<Operation> nested =
                CoreDocument.nestContainers(expanded, true, context.getDocument());

        clear();
        for (int i = 0; i < nested.size(); i++) {
            add((ModifierOperation) nested.get(i));
        }
        result.add(this);
    }

    /**
     * returns the list of modifiers
     *
     * @return
     */
    public @NonNull ArrayList<Operation> getList() {
        ArrayList<Operation> list = new ArrayList<>(mList.size());
        for (ModifierOperation op : mList) {
            list.add((Operation) op);
        }
        return list;
    }

    @NonNull
    public ArrayList<ModifierOperation> getModifiersList() {
        return mList;
    }

    @Override
    public void apply(@NonNull RemoteContext context) {
        super.apply(context);
        for (ModifierOperation op : mList) {
            op.apply(context);
            context.incrementOpCount();
        }
    }

    @NonNull
    @Override
    public String toString() {
        StringBuilder str = new StringBuilder("ComponentModifiers \n");
        for (ModifierOperation modifierOperation : mList) {
            str.append("    ").append(modifierOperation.toString()).append("\n");
        }
        return str.toString();
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        // nothing
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(indent, "MODIFIERS");
        for (ModifierOperation m : mList) {
            m.serializeToString(indent + 1, serializer);
        }
    }

    /**
     * Add a ModifierOperation
     *
     * @param operation a ModifierOperation
     */
    public void add(@NonNull ModifierOperation operation) {
        mList.add(operation);
        trackModifierFlags(operation);
    }

    /**
     * Returns the size of the modifier list
     *
     * @return number of modifiers
     */
    public int size() {
        return mList.size();
    }

    @Override
    public void paint(@NonNull PaintContext context) {
        if (hasLayoutFrames()) {
            paintCompositional(context);
            return;
        }
        float tx = 0f;
        float ty = 0f;
        for (ModifierOperation op : mList) {
            if (op.isDirty() && op instanceof VariableSupport) {
                ((VariableSupport) op).updateVariables(context.getContext());
                op.markNotDirty();
            }
            if (op instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) op;
                context.translate(pop.getLeft(), pop.getTop());
                tx += pop.getLeft();
                ty += pop.getTop();
            }
            if (op instanceof MatrixSave || op instanceof MatrixRestore) {
                continue;
            }
            if (op instanceof ClickModifierOperation) {
                context.translate(-tx, -ty);
                ((ClickModifierOperation) op).paint(context);
                context.translate(tx, ty);
            } else if (op instanceof ClickModifierOperation2) {
                context.translate(-tx, -ty);
                ((ClickModifierOperation2) op).paint(context);
                context.translate(tx, ty);
            } else if (op instanceof MultiClickModifier) {
                context.translate(-tx, -ty);
                ((MultiClickModifier) op).paint(context);
                context.translate(tx, ty);
            } else if (op instanceof MultiClickModifierOperation2) {
                context.translate(-tx, -ty);
                ((MultiClickModifierOperation2) op).paint(context);
                context.translate(tx, ty);
            } else if (op instanceof RippleModifierOperation2) {
                context.translate(-tx, -ty);
                ((RippleModifierOperation2) op).paint(context);
                context.translate(tx, ty);
            } else if (op instanceof PaintOperation) {
                ((PaintOperation) op).paint(context);
            }
        }
        // Back out the translates created by paddings
        // TODO: we should be able to get rid of this when drawing the content of a component
        context.translate(-tx, -ty);
    }

    private void paintCompositional(@NonNull PaintContext context) {
        boolean hasPaintable = hasPaintableModifier();
        boolean hasVariable = hasVariableModifier();
        if (!hasPaintable && !hasVariable) {
            return;
        }
        boolean hasOffset = hasOffsetModifier();
        RemoteContext rc = context.getContext();
        float offX = 0f;
        float offY = 0f;
        for (int i = 0; i < mList.size(); i++) {
            ModifierOperation op = mList.get(i);
            if (hasVariable && op.isDirty() && op instanceof VariableSupport) {
                ((VariableSupport) op).updateVariables(rc);
                op.markNotDirty();
            }
            if (hasOffset && op instanceof OffsetModifierOperation) {
                OffsetModifierOperation offsetModifier = (OffsetModifierOperation) op;
                offX += offsetModifier.getResolvedX(rc);
                offY += offsetModifier.getResolvedY(rc);
                continue;
            }
            if (!hasPaintable
                    || op instanceof PaddingModifierOperation
                    || op instanceof MatrixSave
                    || op instanceof MatrixRestore) {
                continue;
            }
            if (op instanceof PaintOperation) {
                float fx = frameOriginX(i) + offX;
                float fy = frameOriginY(i) + offY;
                if (fx != 0f || fy != 0f) {
                    context.translate(fx, fy);
                    ((PaintOperation) op).paint(context);
                    context.translate(-fx, -fy);
                } else {
                    ((PaintOperation) op).paint(context);
                }
            }
        }
    }

    private void layoutCompositional(
            @NonNull RemoteContext context,
            @NonNull Component component,
            float width,
            float height) {
        if ((mFlags & FLAG_DECORATOR) == 0) {
            return;
        }
        boolean animatingSize =
                component.mComponentAnimation != null
                        && (width != component.getLayoutWidth()
                                || height != component.getLayoutHeight());
        float dw = animatingSize ? (width - component.getLayoutWidth()) : 0f;
        float dh = animatingSize ? (height - component.getLayoutHeight()) : 0f;
        for (int i = 0; i < mList.size(); i++) {
            ModifierOperation op = mList.get(i);
            if (op instanceof DecoratorComponent) {
                float fw = Math.max(0f, frameWidth(i, width) + dw);
                float fh = Math.max(0f, frameHeight(i, height) + dh);
                ((DecoratorComponent) op).layout(context, component, fw, fh);
            }
        }
    }

    @Override
    public void layout(
            @NonNull RemoteContext context,
            @NonNull Component component,
            float width,
            float height) {
        if (hasLayoutFrames()) {
            layoutCompositional(context, component, width, height);
            return;
        }
        float w = width;
        float h = height;
        for (int i = 0; i < mList.size(); i++) {
            ModifierOperation op = mList.get(i);
            if (op instanceof DecoratorComponent) {
                ((DecoratorComponent) op).layout(context, component, w, h);
            }
            if (op instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) op;
                w -= pop.getLeft() + pop.getRight();
                h -= pop.getTop() + pop.getBottom();
            }
            if (op instanceof ClickModifierOperation) {
                ((DecoratorComponent) op).layout(context, component, width, height);
            } else if (op instanceof ClickModifierOperation2) {
                ((DecoratorComponent) op).layout(context, component, width, height);
            } else if (op instanceof MultiClickModifier) {
                ((DecoratorComponent) op).layout(context, component, width, height);
            } else if (op instanceof MultiClickModifierOperation2) {
                ((DecoratorComponent) op).layout(context, component, width, height);
            } else if (op instanceof RippleModifierOperation2) {
                ((DecoratorComponent) op).layout(context, component, width, height);
            } else if (op instanceof DecoratorComponent) {
                ((DecoratorComponent) op).layout(context, component, w, h);
            }
        }
    }

    /**
     * Add the operations to this ComponentModifier
     *
     * @param operations list of ModifierOperation
     */
    public void addAll(@NonNull ArrayList<ModifierOperation> operations) {
        mList.addAll(operations);
        for (int i = 0; i < operations.size(); i++) {
            trackModifierFlags(operations.get(i));
        }
    }

    /** Scratch buffer for {@link #paddingOffsetBefore(int, float[])}. */
    private final float @NonNull [] mPaddingOffset = new float[2];

    /**
     * Computes the offset introduced by the padding modifiers that precede {@code index} in the
     * chain, i.e. the translation from component-local coordinates into the local coordinates of
     * the modifier at that index.
     *
     * @param index index of the modifier in the chain
     * @param out receives the horizontal offset at [0] and the vertical offset at [1]
     */
    private void paddingOffsetBefore(int index, float @NonNull [] out) {
        float tx = 0f;
        float ty = 0f;
        for (int i = 0; i < index; i++) {
            ModifierOperation op = mList.get(i);
            if (op instanceof PaddingModifierOperation) {
                PaddingModifierOperation pop = (PaddingModifierOperation) op;
                tx += pop.getLeft();
                ty += pop.getTop();
            }
        }
        out[0] = tx;
        out[1] = ty;
    }

    /**
     * Resolves component-local coordinates {@code (x, y)} into modifier {@code index}'s local
     * frame, writing {@code (lx, ly)} into {@link #mPaddingOffset}. Returns {@code false} when
     * {@code checkBounds} is true under compositional frames and the point lies outside the frame.
     */
    private boolean resolveInteractiveLocalCoords(
            @NonNull RemoteContext context,
            int index,
            float x,
            float y,
            boolean compositional,
            boolean allowSentinel,
            boolean checkBounds) {
        if (compositional) {
            if (allowSentinel && x == -1f && y == -1f) {
                mPaddingOffset[0] = -1f;
                mPaddingOffset[1] = -1f;
                return true;
            }
            getModifierLiveOrigin(context, index, mPaddingOffset);
            float lx = x - mPaddingOffset[0];
            float ly = y - mPaddingOffset[1];
            if (checkBounds) {
                float fw = frameWidth(index, 0f);
                float fh = frameHeight(index, 0f);
                if (lx < 0f || lx >= fw || ly < 0f || ly >= fh) {
                    return false;
                }
            }
            mPaddingOffset[0] = lx;
            mPaddingOffset[1] = ly;
            return true;
        }
        paddingOffsetBefore(index, mPaddingOffset);
        mPaddingOffset[0] = x - mPaddingOffset[0];
        mPaddingOffset[1] = y - mPaddingOffset[1];
        return true;
    }

    @Override
    public boolean onClick(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                if (!resolveInteractiveLocalCoords(context, i, x, y, compositional, true, true)) {
                    continue;
                }
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((ClickHandler) op).onClick(context, document, component, lx, ly)) {
                    handled = true;
                }
            } else if (op instanceof ClickModifierOperation2) {
                // This click does not come from the pointer input router (for example an
                // accessibility click), so there are no pointer events to send.
                // TODO(b/586559163): send an event of a new type for accessibility instead,
                //  and remove this check.
                if (((ClickModifierOperation2) op).performClick(context, document)) {
                    handled = true;
                }
            } else if (op instanceof MultiClickModifierOperation2) {
                // TODO(b/586559163): send an event of a new type for accessibility instead,
                //  and remove this check.
                if (((MultiClickModifierOperation2) op).performClick(context, document)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onLongPress(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                if (!resolveInteractiveLocalCoords(context, i, x, y, compositional, true, true)) {
                    continue;
                }
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((ClickHandler) op).onLongPress(context, document, component, lx, ly)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onDoubleClick(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                if (!resolveInteractiveLocalCoords(context, i, x, y, compositional, true, true)) {
                    continue;
                }
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((ClickHandler) op).onDoubleClick(context, document, component, lx, ly)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onTouchDown(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                if (!resolveInteractiveLocalCoords(context, i, x, y, compositional, false, true)) {
                    continue;
                }
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((TouchHandler) op).onTouchDown(context, document, component, lx, ly)) {
                    handled = true;
                }
            } else if (op instanceof ClickHandler) {
                if (!compositional
                        || resolveInteractiveLocalCoords(
                                context, i, x, y, true, false, true)) {
                    // ClickHandler structurally consumes DOWN to preserve click responsiveness
                    // after low-level TouchHandlers.
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onTouchUp(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y,
            float dx,
            float dy) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                resolveInteractiveLocalCoords(context, i, x, y, compositional, false, false);
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((TouchHandler) op).onTouchUp(context, document, component, lx, ly, dx, dy)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onTouchCancel(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                resolveInteractiveLocalCoords(context, i, x, y, compositional, false, false);
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((TouchHandler) op).onTouchCancel(context, document, component, lx, ly)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    @Override
    public boolean onTouchDrag(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        if (!hasInteractiveModifier()) {
            return false;
        }
        boolean handled = false;
        boolean compositional = hasLayoutFrames();
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                resolveInteractiveLocalCoords(context, i, x, y, compositional, false, false);
                float lx = mPaddingOffset[0];
                float ly = mPaddingOffset[1];
                if (((TouchHandler) op).onTouchDrag(context, document, component, lx, ly)) {
                    handled = true;
                }
            }
        }
        return handled;
    }

    /**
     * Returns true if we have a horizontal scroll modifier
     *
     * @return true if we have a horizontal scroll modifier, false otherwise
     */
    public boolean hasHorizontalScroll() {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isHorizontalScroll()) {
                    return true;
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isHorizontalScroll()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Returns true if we have a vertical scroll modifier
     *
     * @return true if we have a vertical scroll modifier, false otherwise
     */
    public boolean hasVerticalScroll() {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isVerticalScroll()) {
                    return true;
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isVerticalScroll()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Set the horizontal scroll dimension (if we have a scroll modifier)
     *
     * @param hostDimension the host component horizontal dimension
     * @param contentDimension the content horizontal dimension
     */
    public void setHorizontalScrollDimension(float hostDimension, float contentDimension) {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isHorizontalScroll()) {
                    scrollModifier.setHorizontalScrollDimension(hostDimension, contentDimension);
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isHorizontalScroll()) {
                    scrollModifier.setHorizontalScrollDimension(hostDimension, contentDimension);
                }
            }
        }
    }

    /**
     * Set the vertical scroll dimension (if we have a scroll modifier)
     *
     * @param hostDimension the host component vertical dimension
     * @param contentDimension the content vertical dimension
     */
    public void setVerticalScrollDimension(float hostDimension, float contentDimension) {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isVerticalScroll()) {
                    scrollModifier.setVerticalScrollDimension(hostDimension, contentDimension);
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isVerticalScroll()) {
                    scrollModifier.setVerticalScrollDimension(hostDimension, contentDimension);
                }
            }
        }
    }

    /**
     * Returns the horizontal scroll dimension if we have a scroll modifier
     *
     * @return the horizontal scroll dimension, or 0 if no scroll modifier
     */
    public float getHorizontalScrollDimension() {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isHorizontalScroll()) {
                    return scrollModifier.getContentDimension();
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isHorizontalScroll()) {
                    return scrollModifier.getContentDimension();
                }
            }
        }
        return 0f;
    }

    /**
     * Returns the vertical scroll dimension if we have a scroll modifier
     *
     * @return the vertical scroll dimension, or 0 if no scroll modifier
     */
    public float getVerticalScrollDimension() {
        for (ModifierOperation op : mList) {
            if (op instanceof ScrollModifierOperation) {
                ScrollModifierOperation scrollModifier = (ScrollModifierOperation) op;
                if (scrollModifier.isVerticalScroll()) {
                    return scrollModifier.getContentDimension();
                }
            }
            if (op instanceof ScrollModifierOperation2) {
                ScrollModifierOperation2 scrollModifier = (ScrollModifierOperation2) op;
                if (scrollModifier.isVerticalScroll()) {
                    return scrollModifier.getContentDimension();
                }
            }
        }
        return 0f;
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        serializer
                .addTags(SerializeTags.MODIFIER)
                .addType("ComponentModifiers")
                .add("modifiers", mList);
    }
}
