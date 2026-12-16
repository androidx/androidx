/*
 * Copyright 2025 The Android Open Source Project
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

import static androidx.compose.remote.core.documentation.DocumentedOperation.FLOAT;
import static androidx.compose.remote.core.documentation.DocumentedOperation.INT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.documentation.DocumentedOperation;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalLinearMeasure;
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionInModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.core.operations.layout.utils.DebugLog;
import androidx.compose.remote.core.serialize.MapSerializer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Flow layout implementation. Positions components one after the other horizontally and wraps to
 * the next line if space is exhausted.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class FlowLayout extends RowLayout {

    public static final int START = 1;
    public static final int CENTER = 2;
    public static final int END = 3;
    public static final int TOP = 4;
    public static final int BOTTOM = 5;
    public static final int SPACE_BETWEEN = 6;
    public static final int SPACE_EVENLY = 7;
    public static final int SPACE_AROUND = 8;

    public int mMaxItemsInEachRow = Integer.MAX_VALUE;
    public int mMaxLines = Integer.MAX_VALUE;

    public FlowLayout(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height,
            int horizontalPositioning,
            int verticalPositioning,
            float spacedBy,
            int maxItemsInEachRow,
            int maxLines) {
        super(
                parent,
                componentId,
                animationId,
                x,
                y,
                width,
                height,
                horizontalPositioning,
                verticalPositioning,
                spacedBy);
        mMaxItemsInEachRow = maxItemsInEachRow;
        mMaxLines = maxLines;
    }

    public FlowLayout(
            @Nullable Component parent,
            int componentId,
            int animationId,
            int horizontalPositioning,
            int verticalPositioning,
            float spacedBy,
            int maxItemsInEachRow,
            int maxLines) {
        super(
                parent,
                componentId,
                animationId,
                horizontalPositioning,
                verticalPositioning,
                spacedBy);
        mMaxItemsInEachRow = maxItemsInEachRow;
        mMaxLines = maxLines;
    }

    @NonNull
    @Override
    protected String getSerializedName() {
        return "FLOW";
    }

    /**
     * The OP_CODE for this command
     *
     * @return the opcode
     */
    public static int id() {
        return Operations.LAYOUT_FLOW;
    }

    /**
     * Write the operation to the buffer
     *
     * @param buffer wire buffer
     * @param componentId component id
     * @param animationId animation id (-1 if not set)
     * @param horizontalPositioning horizontal positioning rules
     * @param verticalPositioning vertical positioning rules
     * @param spacedBy spaced by value
     * @param maxItemsInEachRow maximum number of items in each row
     */
    public static void apply(
            @NonNull WireBuffer buffer,
            int componentId,
            int animationId,
            int horizontalPositioning,
            int verticalPositioning,
            float spacedBy,
            int maxItemsInEachRow,
            int maxLines) {
        buffer.start(id());
        buffer.writeInt(componentId);
        buffer.writeInt(animationId);
        buffer.writeInt(horizontalPositioning);
        buffer.writeInt(verticalPositioning);
        buffer.writeFloat(spacedBy);
        buffer.writeInt(maxItemsInEachRow);
        buffer.writeInt(maxLines);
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
        int horizontalPositioning = buffer.readInt();
        int verticalPositioning = buffer.readInt();
        float spacedBy = buffer.readNanId();
        int maxItemsInEachRow = buffer.readInt();
        int maxLines = buffer.readInt();
        operations.add(
                new FlowLayout(
                        null,
                        componentId,
                        animationId,
                        horizontalPositioning,
                        verticalPositioning,
                        spacedBy,
                        maxItemsInEachRow,
                        maxLines));
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(
                buffer,
                mComponentId,
                mAnimationId,
                mHorizontalPositioning,
                mVerticalPositioning,
                mSpacedBy,
                mMaxItemsInEachRow,
                mMaxLines);
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        super.serialize(serializer);
        serializer.add("maxItemsInEachRow", mMaxItemsInEachRow);
        serializer.add("maxLines", mMaxLines);
    }

    private boolean hasWeight(@NonNull Component c) {
        if (c instanceof LayoutComponent && ((LayoutComponent) c).getWidthModifier().hasWeight()) {
            return true;
        }
        return false;
    }

    private ArrayList<ArrayList<Component>> segmentComponents(
            @NonNull PaintContext context,
            float maxWidth,
            float maxHeight,
            @NonNull MeasurePass measure) {
        ArrayList<ArrayList<Component>> rows = new ArrayList<>();

        // New Row
        ArrayList<Component> currentRow = new ArrayList<>();
        rows.add(currentRow);
        float currentWidth = 0;
        float currentRowMaxHeight = 0;
        float currentTotalHeight = 0;
        boolean overflow = false;

        for (Component c : mChildrenComponents) {
            if (overflow) {
                measure.get(c).setVisibility(Component.Visibility.GONE);
                continue;
            }
            // get the dimensions of the component
            float componentWidth = 0f;
            float componentHeight = 0f;
            if (measure.get(c).isGone()) {
                componentWidth = 0f;
                componentHeight = 0f;
            } else if (hasWeight(c)) {
                // need to check if we have minimum width
                DimensionInModifierOperation widthInConstraints =
                        ((LayoutComponent) c).getWidthModifier().getWidthIn();
                if (widthInConstraints != null) {
                    float min = widthInConstraints.getMin();
                    if (min != -1) {
                        componentWidth = min;
                    }
                }
                componentHeight = c.minIntrinsicHeight(context.getContext());
            } else {
                // Let's measure it
                c.measure(context, 0f, maxWidth, 0f, maxHeight, measure);
                ComponentMeasure m = measure.get(c);
                componentWidth = m.getW();
                componentHeight = m.getH();
            }

            if (componentWidth + currentWidth > maxWidth
                    || currentRow.size() >= mMaxItemsInEachRow) {
                if (rows.size() >= mMaxLines
                        || currentTotalHeight + currentRowMaxHeight >= maxHeight) {
                    overflow = true;
                    measure.get(c).setVisibility(Component.Visibility.GONE);
                    continue;
                }
                // New row
                currentTotalHeight += currentRowMaxHeight;
                currentRow = new ArrayList<>();
                rows.add(currentRow);
                currentWidth = 0;
                currentRowMaxHeight = 0;
            }
            currentRow.add(c);
            float spacedBy = mOutSpacedBy;
            if (context.getDensityBehavior() == CoreDocument.DENSITY_BEHAVIOR_DP) {
                spacedBy *= context.getDensity();
            }
            currentWidth += componentWidth + spacedBy;
            currentRowMaxHeight = Math.max(currentRowMaxHeight, componentHeight);
        }
        DebugLog.s(
                () ->
                        "COMPUTED "
                                + rows.size()
                                + " SEGMENTS OF ROWS for "
                                + this
                                + " ("
                                + mComponentId
                                + ")");
        return rows;
    }

    @Override
    public void computeWrapSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            boolean horizontalWrap,
            boolean verticalWrap,
            @NonNull MeasurePass measure,
            @NonNull Size size) {
        DebugLog.s(() -> "COMPUTE WRAP SIZE in " + this + " (" + mComponentId + ")");
        for (Component c : mChildrenComponents) {
            if (c.needsMeasure()) {
                c.measure(context, 0f, maxWidth, 0f, maxHeight, measure);
            }
        }
        ArrayList<ArrayList<Component>> rows =
                segmentComponents(context, maxWidth, maxHeight, measure);
        Size rowSize = new Size(0f, 0f);
        float width = minWidth;
        float height = 0;
        for (ArrayList<Component> row : rows) {
            super.computeWrapSize(
                    context,
                    minWidth,
                    maxWidth,
                    minHeight,
                    maxHeight,
                    horizontalWrap,
                    verticalWrap,
                    measure,
                    rowSize,
                    row);
            width = Math.max(width, rowSize.getWidth());
            height += rowSize.getHeight();
        }
        width = Math.min(Math.max(minWidth, width), maxWidth);
        height = Math.min(Math.max(minHeight, height), maxHeight);
        size.setWidth(width);
        size.setHeight(height);
    }

    @Override
    public void computeSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        DebugLog.s(() -> "COMPUTE SIZE in " + this + " (" + mComponentId + ")");
        ArrayList<ArrayList<Component>> rows =
                segmentComponents(context, maxWidth, maxHeight, measure);
        for (ArrayList<Component> row : rows) {
            float mw = maxWidth;
            for (Component child : row) {
                child.measure(context, minWidth, mw, minHeight, maxHeight, measure);
                ComponentMeasure m = measure.get(child);
                if (!m.isGone()) {
                    //                    mw -= m.getW();
                }
            }
        }
    }

    private final @NonNull ArrayList<ArrayList<Component>> mCompositionalRowPool =
            new ArrayList<>();
    private final @NonNull Size mCompositionalRowSize = new Size(0f, 0f);
    private float @Nullable [] mCompositionalRowHeights = null;
    private int mCompositionalRowCount = 0;
    private float mCachedCompositionalWidth = -1f;
    private float mCachedCompositionalHeight = -1f;

    private @NonNull ArrayList<Component> obtainCompositionalRow(int rowIndex) {
        if (rowIndex < mCompositionalRowPool.size()) {
            ArrayList<Component> row = mCompositionalRowPool.get(rowIndex);
            row.clear();
            return row;
        }
        ArrayList<Component> row = new ArrayList<>();
        mCompositionalRowPool.add(row);
        return row;
    }

    private int segmentComponentsCompositional(
            @NonNull PaintContext context,
            float maxWidth,
            float maxHeight,
            @NonNull MeasurePass measure) {
        float gap =
                CompositionalLinearMeasure.effectiveMeasureSpacing(
                        mHorizontalPositioning, mOutSpacedBy, context);
        boolean unboundedW = CompositionalMeasurePolicy.isUnbounded(maxWidth);
        boolean unboundedH = CompositionalMeasurePolicy.isUnbounded(maxHeight);
        int rowCount = 1;
        ArrayList<Component> currentRow = obtainCompositionalRow(0);
        float currentWidth = 0f;
        float currentRowMaxHeight = 0f;
        float currentTotalHeight = 0f;
        boolean overflow = false;

        for (int i = 0; i < mChildrenComponents.size(); i++) {
            Component c = mChildrenComponents.get(i);
            ComponentMeasure cm = measure.get(c);
            cm.clearVisibilityOverride();
            int baseVis = c.getMeasureVisibility(context.getContext());
            cm.setVisibility(baseVis);
            if (Visibility.isGone(baseVis)) {
                continue;
            }
            if (overflow) {
                cm.addVisibilityOverride(Visibility.OVERRIDE_GONE);
                continue;
            }
            float componentWidth;
            float componentHeight;
            if (hasWeight(c)) {
                RemoteContext rc = context.getContext();
                DimensionInModifierOperation widthIn =
                        ((LayoutComponent) c).getWidthModifier().getWidthIn();
                if (widthIn != null && rc != null && widthIn.isDirty()) {
                    widthIn.updateVariables(rc);
                    widthIn.markNotDirty();
                }
                float minW =
                        widthIn != null
                                ? CompositionalMeasurePolicy.sanitizeNonNegative(widthIn.getMin())
                                : 0f;
                float intrW =
                        CompositionalMeasurePolicy.sanitizeNonNegative(c.minIntrinsicWidth(rc));
                componentWidth = Math.max(minW, intrW);
                componentHeight =
                        CompositionalMeasurePolicy.sanitizeNonNegative(c.minIntrinsicHeight(rc));
            } else {
                c.measure(context, 0f, maxWidth, 0f, maxHeight, measure);
                if (cm.isGone()) {
                    continue;
                }
                componentWidth = cm.getW();
                componentHeight = cm.getH();
            }

            float candidateWidth =
                    currentRow.isEmpty() ? componentWidth : currentWidth + gap + componentWidth;
            boolean needsWrap =
                    !currentRow.isEmpty()
                            && ((!unboundedW && candidateWidth > maxWidth)
                                    || currentRow.size() >= mMaxItemsInEachRow);
            if (needsWrap) {
                boolean exceedsVertical =
                        !unboundedH
                                && (currentTotalHeight + currentRowMaxHeight + componentHeight
                                        > maxHeight);
                if (exceedsVertical && rowCount < mMaxLines && !hasWeight(c)) {
                    if (tryAdaptChildForRemainingHeight(
                            c,
                            context,
                            maxWidth,
                            currentTotalHeight + currentRowMaxHeight,
                            maxHeight,
                            measure)) {
                        if (cm.isGone()) {
                            continue;
                        }
                        componentWidth = cm.getW();
                        componentHeight = cm.getH();
                        exceedsVertical =
                                currentTotalHeight + currentRowMaxHeight + componentHeight
                                        > maxHeight;
                    }
                }
                if (rowCount >= mMaxLines || exceedsVertical) {
                    overflow = true;
                    cm.addVisibilityOverride(Visibility.OVERRIDE_GONE);
                    continue;
                }
                currentTotalHeight += currentRowMaxHeight;
                currentRow = obtainCompositionalRow(rowCount);
                rowCount++;
                currentWidth = 0f;
                currentRowMaxHeight = 0f;
            } else if (currentRow.isEmpty()) {
                boolean exceedsVertical =
                        !unboundedH && (currentTotalHeight + componentHeight > maxHeight);
                if (exceedsVertical && mMaxLines > 0 && mMaxItemsInEachRow > 0 && !hasWeight(c)) {
                    if (tryAdaptChildForRemainingHeight(
                            c, context, maxWidth, currentTotalHeight, maxHeight, measure)) {
                        if (cm.isGone()) {
                            continue;
                        }
                        componentWidth = cm.getW();
                        componentHeight = cm.getH();
                        exceedsVertical = currentTotalHeight + componentHeight > maxHeight;
                    }
                }
                if (mMaxLines <= 0 || mMaxItemsInEachRow <= 0 || exceedsVertical) {
                    overflow = true;
                    cm.addVisibilityOverride(Visibility.OVERRIDE_GONE);
                    continue;
                }
            }
            currentWidth =
                    currentRow.isEmpty() ? componentWidth : currentWidth + gap + componentWidth;
            currentRow.add(c);
            currentRowMaxHeight = Math.max(currentRowMaxHeight, componentHeight);
        }
        return rowCount;
    }

    private static boolean tryAdaptChildForRemainingHeight(
            @NonNull Component c,
            @NonNull PaintContext context,
            float maxWidth,
            float usedHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        if (!CompositionalLinearMeasure.hasAutosizeText(c, context.getContext())) {
            return false;
        }
        float minH =
                CompositionalMeasurePolicy.computeIntrinsic(c, context, false, false, maxWidth);
        if (usedHeight + minH > maxHeight) {
            return false;
        }
        float remainingH = Math.max(0f, maxHeight - usedHeight);
        c.measure(context, 0f, maxWidth, 0f, remainingH, measure);
        return true;
    }

    private int measureSegmentedRows(
            @NonNull PaintContext context,
            float minRowWidth,
            float maxRowWidth,
            float maxRowHeight,
            @NonNull MeasurePass measure,
            @Nullable Size outTotal) {
        int rowCount = segmentComponentsCompositional(context, maxRowWidth, maxRowHeight, measure);
        if (mCompositionalRowHeights == null || mCompositionalRowHeights.length < rowCount) {
            mCompositionalRowHeights = new float[rowCount];
        }
        float totalW = 0f;
        float totalH = 0f;
        for (int i = 0; i < rowCount; i++) {
            ArrayList<Component> row = mCompositionalRowPool.get(i);
            if (row.isEmpty()) {
                mCompositionalRowHeights[i] = 0f;
                continue;
            }
            mCompositionalRowSize.clear();
            CompositionalLinearMeasure.measureLinear(
                    this,
                    /* horizontal= */ true,
                    mHorizontalPositioning,
                    mOutSpacedBy,
                    row,
                    context,
                    minRowWidth,
                    maxRowWidth,
                    0f,
                    maxRowHeight,
                    measure,
                    mCompositionalRowSize,
                    /* honorExistingOverride= */ true);
            float rowH = mCompositionalRowSize.getHeight();
            mCompositionalRowHeights[i] = rowH;
            totalW = Math.max(totalW, mCompositionalRowSize.getWidth());
            totalH += rowH;
        }
        if (outTotal != null) {
            outTotal.setWidth(totalW);
            outTotal.setHeight(totalH);
        }
        return rowCount;
    }

    @Override
    public float computeInnerIntrinsicCompositional(
            @NonNull PaintContext context,
            boolean horizontal,
            boolean isMax,
            float crossAvailable) {
        if (horizontal) {
            return super.computeInnerIntrinsicCompositional(context, true, isMax, crossAvailable);
        }
        if (mMaxLines <= 0 || mMaxItemsInEachRow <= 0) {
            return 0f;
        }
        RemoteContext rc = context.getContext();
        float gap =
                CompositionalLinearMeasure.effectiveMeasureSpacing(
                        mHorizontalPositioning, mOutSpacedBy, context);
        boolean unboundedW = CompositionalMeasurePolicy.isUnbounded(crossAvailable);
        int rowCount = 1;
        int rowItemCount = 0;
        float currentWidth = 0f;
        float currentRowMaxHeight = 0f;
        float totalHeight = 0f;

        for (int i = 0; i < mChildrenComponents.size(); i++) {
            Component c = mChildrenComponents.get(i);
            if (Visibility.isGone(c.getMeasureVisibility(rc))) {
                continue;
            }
            float childW;
            if (hasWeight(c)) {
                float minW =
                        CompositionalLinearMeasure.computeExplicitMinCost(
                                (LayoutComponent) c, true, context);
                float intrW =
                        CompositionalMeasurePolicy.computeIntrinsic(
                                c, context, true, false, Float.MAX_VALUE);
                childW = Math.max(minW, intrW);
            } else {
                DimensionModifierOperation widthMod =
                        c instanceof LayoutComponent
                                ? ((LayoutComponent) c).getWidthModifier()
                                : null;
                if (!unboundedW && widthMod != null && widthMod.isFill()) {
                    if (widthMod.isDirty() && rc != null) {
                        widthMod.resolveVariables(rc);
                        widthMod.markNotDirty();
                    }
                    float v = widthMod.getValue();
                    float frac = v < 1f ? (v > 0f ? v : 0f) : 1f;
                    childW = crossAvailable * frac;
                } else {
                    childW =
                            CompositionalMeasurePolicy.computeIntrinsic(
                                    c, context, true, true, Float.MAX_VALUE);
                }
            }
            if (!unboundedW && childW > crossAvailable) {
                childW = crossAvailable;
            }
            float childH =
                    CompositionalMeasurePolicy.computeIntrinsic(c, context, false, isMax, childW);

            float candidateWidth = rowItemCount == 0 ? childW : currentWidth + gap + childW;
            boolean needsWrap =
                    rowItemCount > 0
                            && ((!unboundedW && candidateWidth > crossAvailable)
                                    || rowItemCount >= mMaxItemsInEachRow);
            if (needsWrap) {
                if (rowCount >= mMaxLines) {
                    break;
                }
                totalHeight += currentRowMaxHeight;
                rowCount++;
                rowItemCount = 0;
                currentWidth = 0f;
                currentRowMaxHeight = 0f;
            }
            currentWidth = rowItemCount == 0 ? childW : currentWidth + gap + childW;
            rowItemCount++;
            currentRowMaxHeight = Math.max(currentRowMaxHeight, childH);
        }
        return totalHeight + currentRowMaxHeight;
    }

    @Override
    public void measureInnerCompositional(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure,
            @NonNull Size outSize) {
        int rowCount = measureSegmentedRows(context, 0f, maxWidth, maxHeight, measure, outSize);
        float finalW = CompositionalMeasurePolicy.clampAxis(minWidth, maxWidth, outSize.getWidth());
        float finalH =
                CompositionalMeasurePolicy.clampAxis(minHeight, maxHeight, outSize.getHeight());
        mCompositionalRowCount = rowCount;
        mCachedCompositionalWidth = finalW;
        mCachedCompositionalHeight = finalH;
        outSize.setWidth(finalW);
        outSize.setHeight(finalH);
    }

    @Override
    public void placeChildrenCompositional(
            @NonNull PaintContext context,
            @NonNull MeasurePass measure,
            float innerWidth,
            float innerHeight) {
        if (mChildrenComponents.isEmpty()) {
            return;
        }
        int rowCount;
        if (mCompositionalRowCount > 0
                && mCachedCompositionalWidth == innerWidth
                && mCachedCompositionalHeight == innerHeight) {
            rowCount = mCompositionalRowCount;
        } else {
            rowCount =
                    measureSegmentedRows(
                            context, innerWidth, innerWidth, innerHeight, measure, null);
        }
        float rowsHeight = 0f;
        for (int i = 0; i < rowCount; i++) {
            rowsHeight += mCompositionalRowHeights[i];
        }
        float posY = 0f;
        if (mVerticalPositioning == RowLayout.CENTER) {
            posY = (innerHeight - rowsHeight) * 0.5f;
        } else if (mVerticalPositioning == RowLayout.BOTTOM) {
            posY = innerHeight - rowsHeight;
        }
        for (int i = 0; i < rowCount; i++) {
            ArrayList<Component> row = mCompositionalRowPool.get(i);
            if (row.isEmpty()) {
                continue;
            }
            float rowHeight = mCompositionalRowHeights[i];
            CompositionalLinearMeasure.placeLinear(
                    this,
                    /* horizontal= */ true,
                    mHorizontalPositioning,
                    mVerticalPositioning,
                    mOutSpacedBy,
                    row,
                    context,
                    innerWidth,
                    rowHeight,
                    0f,
                    posY,
                    measure);
            posY += rowHeight;
        }
    }

    @Override
    public void internalLayoutMeasure(@NonNull PaintContext context, @NonNull MeasurePass measure) {
        DebugLog.s(() -> "INTERNAL LAYOUT MEASURE in " + this + " (" + mComponentId + ")");
        if (mChildrenComponents.isEmpty()) {
            return;
        }
        ComponentMeasure selfMeasure = measure.get(this);
        float selfWidth = selfMeasure.getW() - mPaddingLeft - mPaddingRight;
        float selfHeight = selfMeasure.getH() - mPaddingTop - mPaddingBottom;
        if (mComponentModifiers.hasHorizontalScroll()) {
            selfWidth =
                    mComponentModifiers.getHorizontalScrollDimension()
                            - mPaddingLeft
                            - mPaddingRight;
        }
        if (mComponentModifiers.hasVerticalScroll()) {
            selfHeight =
                    mComponentModifiers.getVerticalScrollDimension() - mPaddingTop - mPaddingBottom;
        }
        ArrayList<ArrayList<Component>> rows =
                segmentComponents(context, selfWidth, selfHeight, measure);
        float positionX = 0f;
        float positionY = 0f;
        Size rowSize = new Size(0f, 0f);
        float rowWidth = selfWidth;
        float rowsHeight = 0f;
        for (ArrayList<Component> row : rows) {
            rowsHeight += minIntrinsicHeight(context.getContext(), row, true);
        }
        switch (mVerticalPositioning) {
            case RowLayout.CENTER:
                positionY = (selfHeight - rowsHeight) / 2f;
                break;
            case RowLayout.BOTTOM:
                positionY = selfHeight - rowsHeight;
        }

        for (ArrayList<Component> row : rows) {
            float rowHeight = minIntrinsicHeight(context.getContext(), row, true);
            internalLayoutMeasure(
                    context, measure, row, rowWidth, rowHeight, positionX, positionY, rowSize);
            positionY += rowSize.getHeight();
        }
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Layout Managers", id(), "FlowLayout")
                .addedVersion(7)
                .experimental(true)
                .additionalDocumentation("flow")
                .description(
                        "Flow layout implementation. Positions components one after the other"
                                + " horizontally and wraps to the next line if space is exhausted.")
                .field(DocumentedOperation.INT, "componentId", "Unique ID for this component")
                .field(DocumentedOperation.INT, "animationId", "ID for animation purposes")
                .field(INT, "horizontalPositioning", "Horizontal positioning value")
                .possibleValues("START", START)
                .possibleValues("CENTER", CENTER)
                .possibleValues("END", END)
                .possibleValues("SPACE_BETWEEN", SPACE_BETWEEN)
                .possibleValues("SPACE_EVENLY", SPACE_EVENLY)
                .possibleValues("SPACE_AROUND", SPACE_AROUND)
                .field(INT, "verticalPositioning", "Vertical positioning value")
                .possibleValues("TOP", TOP)
                .possibleValues("CENTER", CENTER)
                .possibleValues("BOTTOM", BOTTOM)
                .field(FLOAT, "spacedBy", "Horizontal spacing between components")
                .field(INT, "maxItemsInEachRow", "Maximum number of items in each row")
                .field(INT, "maxLines", "Maximum number of lines in the layout");
    }
}
