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
    private boolean mHasOffsetModifier = false;
    private boolean mHasInteractiveModifier = false;
    private boolean mHasVariableModifier = false;
    private boolean mHasWidthModifier = false;
    private boolean mHasHeightModifier = false;
    private boolean mHasWidthInModifier = false;
    private boolean mHasHeightInModifier = false;
    private boolean mHasPaddingOrConstraintModifier = false;
    private boolean mHasPaintableModifier = false;
    private @Nullable AlignByModifierOperation mAlignByModifier = null;
    private @Nullable CollapsiblePriorityModifierOperation mHorizontalCollapsiblePriority = null;
    private @Nullable CollapsiblePriorityModifierOperation mVerticalCollapsiblePriority = null;

    /** Clears all modifiers and resets cached structural flags. */
    public void clear() {
        mList.clear();
        mHasOffsetModifier = false;
        mHasInteractiveModifier = false;
        mHasVariableModifier = false;
        mHasWidthModifier = false;
        mHasHeightModifier = false;
        mHasWidthInModifier = false;
        mHasHeightInModifier = false;
        mHasPaddingOrConstraintModifier = false;
        mHasPaintableModifier = false;
        mAlignByModifier = null;
        mHorizontalCollapsiblePriority = null;
        mVerticalCollapsiblePriority = null;
    }

    private void trackModifierFlags(@NonNull ModifierOperation operation) {
        if (operation instanceof VariableSupport) {
            mHasVariableModifier = true;
        }
        if (operation instanceof OffsetModifierOperation) {
            mHasOffsetModifier = true;
        }
        if (operation instanceof ClickHandler
                || operation instanceof TouchHandler
                || operation instanceof EventHandler) {
            mHasInteractiveModifier = true;
        }
        if (operation instanceof PaintOperation
                && !(operation instanceof PaddingModifierOperation
                        || operation instanceof MatrixSave
                        || operation instanceof MatrixRestore)) {
            mHasPaintableModifier = true;
        }
        if (operation instanceof PaddingModifierOperation) {
            mHasPaddingOrConstraintModifier = true;
        } else if (operation instanceof WidthModifierOperation) {
            mHasWidthModifier = true;
        } else if (operation instanceof HeightModifierOperation) {
            mHasHeightModifier = true;
        } else if (operation instanceof WidthInModifierOperation) {
            mHasWidthInModifier = true;
            mHasPaddingOrConstraintModifier = true;
        } else if (operation instanceof HeightInModifierOperation) {
            mHasHeightInModifier = true;
            mHasPaddingOrConstraintModifier = true;
        } else if (operation instanceof DimensionConstraintsModifierOperation) {
            mHasPaddingOrConstraintModifier = true;
            int type = ((DimensionConstraintsModifierOperation) operation).getType();
            if (type == DimensionConstraintsModifierOperation.HORIZONTAL_CONSTRAINTS
                    || type
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_HORIZONTAL_CONSTRAINTS) {
                mHasWidthInModifier = true;
            } else if (type == DimensionConstraintsModifierOperation.VERTICAL_CONSTRAINTS
                    || type
                            == DimensionConstraintsModifierOperation
                                    .REQUIRED_VERTICAL_CONSTRAINTS) {
                mHasHeightInModifier = true;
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
        return mHasOffsetModifier;
    }

    /** Returns true if this list contains any click, touch, or event handler modifier. */
    public boolean hasInteractiveModifier() {
        return mHasInteractiveModifier;
    }

    /** Returns true if this list contains any {@link VariableSupport} modifier. */
    public boolean hasVariableModifier() {
        return mHasVariableModifier;
    }

    /** Returns true if this list contains a {@link WidthModifierOperation}. */
    public boolean hasWidthModifier() {
        return mHasWidthModifier;
    }

    /** Returns true if this list contains a {@link HeightModifierOperation}. */
    public boolean hasHeightModifier() {
        return mHasHeightModifier;
    }

    /** Returns true if this list contains a horizontal min/max constraint modifier. */
    public boolean hasWidthInModifier() {
        return mHasWidthInModifier;
    }

    /** Returns true if this list contains a vertical min/max constraint modifier. */
    public boolean hasHeightInModifier() {
        return mHasHeightInModifier;
    }

    /** Returns true if this list contains padding or min/max constraint modifiers. */
    public boolean hasPaddingOrConstraintModifier() {
        return mHasPaddingOrConstraintModifier;
    }

    /** Returns true if this list contains any paintable decorator modifier. */
    public boolean hasPaintableModifier() {
        return mHasPaintableModifier;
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

    @Override
    public void layout(
            @NonNull RemoteContext context,
            @NonNull Component component,
            float width,
            float height) {
        float w = width;
        float h = height;
        for (ModifierOperation op : mList) {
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

    @Override
    public boolean onClick(
            @NonNull RemoteContext context,
            @NonNull CoreDocument document,
            @NonNull Component component,
            float x,
            float y) {
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof ClickHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
                if (((TouchHandler) op).onTouchDown(context, document, component, lx, ly)) {
                    handled = true;
                }
            } else if (op instanceof ClickHandler) {
                // ClickHandler structurally consumes DOWN to preserve click responsiveness after
                // low-level TouchHandlers.
                handled = true;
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
        boolean handled = false;
        for (int i = mList.size() - 1; i >= 0; i--) {
            ModifierOperation op = mList.get(i);
            if (op instanceof TouchHandler) {
                paddingOffsetBefore(i, mPaddingOffset);
                float lx = x - mPaddingOffset[0];
                float ly = y - mPaddingOffset[1];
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
