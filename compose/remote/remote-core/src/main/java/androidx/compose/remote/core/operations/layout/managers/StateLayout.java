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
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.PaintContext;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.LayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.policies.CompositionalMeasurePolicy;
import androidx.compose.remote.core.operations.layout.measure.ComponentMeasure;
import androidx.compose.remote.core.operations.layout.measure.MeasurePass;
import androidx.compose.remote.core.operations.layout.measure.Size;
import androidx.compose.remote.core.serialize.MapSerializer;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * State-based animated layout
 *
 * <p>States are defined as child layouts. This layout handles interpolating between the different
 * state in order to provide an automatic transition.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class StateLayout extends LayoutManager {

    public int measuredLayoutIndex = 0;
    public int currentLayoutIndex = 0;
    public int previousLayoutIndex = 0;
    private int mIndexId = 0;

    // This keep track of all the components associated with a given Id,
    // (the key being the id), and the set of components corresponds to the set of states
    // TODO: we should be able to optimize this
    @NonNull public Map<Integer, Component[]> statePaintedComponents = new HashMap<>();
    private final @NonNull ArrayList<Component[]> mSharedSlotLists = new ArrayList<>();

    public int MAX_CACHE_ELEMENTS = 16;
    public int @NonNull [] cacheListElementsId = new int[MAX_CACHE_ELEMENTS];

    public boolean inTransition = false;
    private final @NonNull ArrayList<Component> mLaidOutScratch = new ArrayList<>();

    private static final int OP_CODE = Operations.LAYOUT_STATE;

    public StateLayout(
            @Nullable Component parent,
            int componentId,
            int animationId,
            float x,
            float y,
            float width,
            float height,
            int indexId) {
        super(parent, componentId, animationId, x, y, width, height);
        //        if (layoutInfo.visibleLayoutIndex != null) {
        //            layoutInfo.visibleLayoutIndex!!.addChangeListener(this)
        //        }
        mIndexId = indexId;
    }

    public StateLayout(
            int componentId,
            int animationId,
            int horizontalPositioning,
            int verticalPositioning,
            int indexId) {
        super(null, componentId, animationId, 0f, 0f, 100f, 100f);
        mIndexId = indexId;
    }

    @Override
    public void inflate() {
        super.inflate();
        hideLayoutsOtherThan(currentLayoutIndex);
    }

    private void collectAnimatedComponents(Component component, ArrayList<Component> outList) {
        if (component.getAnimationId() != -1) {
            outList.add(component);
        }
        if (component instanceof LayoutComponent) {
            for (Component child : ((LayoutComponent) component).getChildrenComponents()) {
                collectAnimatedComponents(child, outList);
            }
        }
    }

    private ArrayList<Component> getAnimatedComponentsIn(Component root) {
        ArrayList<Component> list = new ArrayList<>();
        if (root != null) {
            collectAnimatedComponents(root, list);
        }
        return list;
    }

    /** Traverse the list of children and identify animated components across states */
    public void findAnimatedComponents() {
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            Component cs = mChildrenComponents.get(i);
            if (cs instanceof LayoutComponent) {
                LayoutComponent state = (LayoutComponent) cs;
                state.setX(0f);
                state.setY(0f);
                ArrayList<Component> animatedChildren = getAnimatedComponentsIn(state);
                for (int j = 0; j < animatedChildren.size(); j++) {
                    Component child = animatedChildren.get(j);
                    Component[] slots = statePaintedComponents.get(child.getAnimationId());
                    if (slots == null) {
                        slots = new Component[mChildrenComponents.size()];
                        statePaintedComponents.put(child.getAnimationId(), slots);
                        mSharedSlotLists.add(slots);
                    }
                    slots[i] = child;
                    child.setSharedStateLayout(this, slots);
                }
            }
        }
        collapsePaintedComponents();
    }

    /**
     * Traverse the list of components in different states, and if they are similar pick the first
     * component for painting in all states.
     */
    public void collapsePaintedComponents() {
        int numStates = mChildrenComponents.size();
        for (Integer id : statePaintedComponents.keySet()) {
            Component[] list = statePaintedComponents.get(id);
            int numComponents = list.length;
            if (numComponents > 1 && list[0] != null) {
                Component c1 = list[0];
                boolean same = true;
                for (int i = 1; i < list.length; i++) {
                    Component c2 = list[i];
                    if (c2 == null || !c1.suitableForTransition(c2)) {
                        same = false;
                        break;
                    }
                }
                if (same) {
                    // TODO: Fix, shouldn't want to recopy all components
                    for (int i = 0; i < numStates; i++) {
                        Component c2 = list[i];
                        if (c2 != null && c2 != c1 && c2.getParent() instanceof LayoutComponent) {
                            ArrayList<Component> children =
                                    ((LayoutComponent) c2.getParent()).getChildrenComponents();
                            int idx = children.indexOf(c2);
                            if (idx != -1) {
                                children.set(idx, c1);
                            }
                        }
                        list[i] = c1;
                    }
                }
            }
        }
    }

    /**
     * Return the canonical shared component for the given animation ID and state index, if any.
     *
     * @param animationId the animation id
     * @param stateIndex the current state layout index
     * @return the shared component instance, or null if not found
     */
    public @Nullable Component getSharedComponent(int animationId, int stateIndex) {
        Component[] components = statePaintedComponents.get(animationId);
        if (components != null && stateIndex >= 0 && stateIndex < components.length) {
            return components[stateIndex];
        }
        return null;
    }

    @Override
    public float computeInnerIntrinsicCompositional(
            @NonNull PaintContext context,
            boolean horizontal,
            boolean isMax,
            float crossAvailable) {
        if (mChildrenComponents.isEmpty()) {
            return 0f;
        }
        LayoutManager layout = getLayout(normalizeLayoutIndex(currentLayoutIndex));
        return CompositionalMeasurePolicy.computeIntrinsic(
                layout, context, horizontal, isMax, crossAvailable);
    }

    @Override
    public void computeSize(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        LayoutManager layout = getLayout(currentLayoutIndex);
        layout.computeSize(context, minWidth, maxWidth, minHeight, maxHeight, measure);
    }

    @Override
    public void internalLayoutMeasure(
            @NonNull PaintContext context,
            // layoutInfo: LayoutInfo,
            @NonNull MeasurePass measure) {
        LayoutManager layout = getLayout(currentLayoutIndex);
        //        layout.internalLayoutMeasure(context, layoutInfo, measure)
        layout.internalLayoutMeasure(context, measure);
    }

    /** Subclasses can implement this to provide wrap sizing */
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
        LayoutManager layout = getLayout(currentLayoutIndex);
        layout.computeWrapSize(
                context,
                minWidth,
                maxWidth,
                minHeight,
                maxHeight,
                horizontalWrap,
                verticalWrap,
                measure,
                size);
    }

    @Override
    public boolean onClick(
            @NonNull RemoteContext context, @NonNull CoreDocument document, float x, float y) {
        if (!contains(context, x, y)) {
            return false;
        }
        LayoutManager layout = getLayout(currentLayoutIndex);
        return layout.onClick(context, document, x, y);
    }

    /** Returns the number of LayoutComponent state panes inside this StateLayout. */
    private int getLayoutStateCount() {
        int count = 0;
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            if (mChildrenComponents.get(i) instanceof LayoutComponent) {
                count++;
            }
        }
        return count;
    }

    /** Clamps an out-of-range state index to 0, matching {@link #getLayout(int)}'s fallback. */
    private int normalizeLayoutIndex(int idx) {
        int count = getLayoutStateCount();
        if (count == 0 || idx < 0 || idx >= count) {
            return 0;
        }
        return idx;
    }

    private void reattachSharedParents(@NonNull LayoutComponent parent) {
        ArrayList<Component> children = parent.getChildrenComponents();
        for (int i = 0; i < children.size(); i++) {
            Component child = children.get(i);
            if (child.getAnimationId() != -1 && child.getParent() != parent) {
                child.setParent(parent);
            }
            if (child instanceof LayoutComponent) {
                reattachSharedParents((LayoutComponent) child);
            }
        }
    }

    private void layoutPreviousTreeCompositional(
            @NonNull LayoutComponent parent,
            @NonNull RemoteContext context,
            @NonNull MeasurePass measure,
            @NonNull ArrayList<Component> laidOut) {
        ArrayList<Component> children = parent.getChildrenComponents();
        for (int i = 0; i < children.size(); i++) {
            Component child = children.get(i);
            Component[] slots = child.getSharedStateSlots();
            if (slots != null) {
                for (int j = 0; j < slots.length; j++) {
                    Component shared = slots[j];
                    if (shared != null && !containsIdentity(laidOut, shared)) {
                        laidOut.add(shared);
                        shared.layout(context, measure);
                    }
                }
            }
            if (!containsIdentity(laidOut, child) && measure.contains(child)) {
                laidOut.add(child);
                child.layout(context, measure);
            }
            if (child instanceof LayoutComponent) {
                layoutPreviousTreeCompositional(
                        (LayoutComponent) child, context, measure, laidOut);
            }
        }
    }

    private static boolean containsIdentity(
            @NonNull ArrayList<Component> list, @NonNull Component target) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i) == target) {
                return true;
            }
        }
        return false;
    }

    private static void collectSubtreeComponents(
            @NonNull Component root, @NonNull ArrayList<Component> out) {
        out.add(root);
        if (root instanceof LayoutComponent) {
            ArrayList<Component> children = ((LayoutComponent) root).getChildrenComponents();
            for (int i = 0; i < children.size(); i++) {
                collectSubtreeComponents(children.get(i), out);
            }
        }
    }

    private void markStatePaneDirtyForSwitch(
            @NonNull Component component, @NonNull MeasurePass measure) {
        component.mNeedsMeasure = true;
        measure.get(component).clearCache();
        for (int i = 0; i < component.mList.size(); i++) {
            Operation op = component.mList.get(i);
            if (op instanceof Component) {
                markStatePaneDirtyForSwitch((Component) op, measure);
            }
        }
    }

    private void markExitingComponentsCompositional(
            @NonNull LayoutComponent parent, @NonNull MeasurePass measure) {
        ArrayList<Component> children = parent.getChildrenComponents();
        for (int i = 0; i < children.size(); i++) {
            Component child = children.get(i);
            boolean inNewLayout = false;
            Component sharedInNew = null;
            Component[] slots = child.getSharedStateSlots();
            if (slots != null && currentLayoutIndex >= 0 && currentLayoutIndex < slots.length) {
                sharedInNew = slots[currentLayoutIndex];
                if (sharedInNew != null) {
                    inNewLayout = true;
                }
            }
            if (!inNewLayout) {
                ComponentMeasure m = measure.get(child);
                m.setX(child.getLayoutX());
                m.setY(child.getLayoutY());
                m.setW(child.getLayoutWidth());
                m.setH(child.getLayoutHeight());
                m.setVisibility(Visibility.GONE);
            }
            if (child instanceof LayoutComponent && sharedInNew != child) {
                markExitingComponentsCompositional((LayoutComponent) child, measure);
            }
        }
    }

    @Override
    public void layout(@NonNull RemoteContext context, @NonNull MeasurePass measure) {
        ComponentMeasure self = measure.get(this);
        super.selfLayout(context, measure);

        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional) {
            currentLayoutIndex = normalizeLayoutIndex(currentLayoutIndex);
            previousLayoutIndex = normalizeLayoutIndex(previousLayoutIndex);
        }

        // We can simply layout the current layout...
        LayoutManager layout = getLayout(currentLayoutIndex);
        if (compositional) {
            reattachSharedParents(layout);
        }

        // Pass through the measure information from the state layout to the currently
        // selected component that this being laid out.
        ComponentMeasure layoutMeasure =
                compositional ? measure.get(layout) : measure.get(layout.getComponentId());
        layoutMeasure.copyFrom(self);
        layoutMeasure.setX(0f);
        layoutMeasure.setY(0f);

        layout.layout(context, measure);

        // but if we are in a transition, we might have to layout previous widgets
        if (inTransition && previousLayoutIndex != currentLayoutIndex) {
            LayoutManager previous = getLayout(previousLayoutIndex);
            if (compositional) {
                mLaidOutScratch.clear();
                collectSubtreeComponents(layout, mLaidOutScratch);
                layoutPreviousTreeCompositional(previous, context, measure, mLaidOutScratch);
                mLaidOutScratch.clear();
            } else {
                for (Component c : previous.getChildrenComponents()) {
                    int id = c.getComponentId();
                    if (c.getAnimationId() != -1) {
                        id = c.getAnimationId();
                        Component[] rc = statePaintedComponents.get(id);
                        if (rc != null) {
                            for (Component ac : rc) {
                                if (ac != null) {
                                    ac.layout(context, measure);
                                }
                            }
                        }
                    }
                    if (measure.contains(id)) {
                        c.layout(context, measure);
                    }
                }
            }
        }

        mFirstLayout = false;
    }

    @Override
    public void measure(
            @NonNull PaintContext context,
            float minWidth,
            float maxWidth,
            float minHeight,
            float maxHeight,
            @NonNull MeasurePass measure) {
        // The general approach for this widget is to do most of the work/setup in measure.
        // layout and paint then simply use what's been setup in the measure phase.

        // First, let's initialize the statePaintedComponents array;
        // it contains for each animation id a set of components associated, one for each state.
        // For now to keep things simple, all components sets have the same size (== number of
        // states)
        if (statePaintedComponents.isEmpty()) {
            findAnimatedComponents();
        }

        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional) {
            currentLayoutIndex = normalizeLayoutIndex(currentLayoutIndex);
            previousLayoutIndex = normalizeLayoutIndex(previousLayoutIndex);
        }

        // TODO : FIRST LAYOUT ANIMATE THE GONE ELEMENT, RESIZING IT. We should be able to fix it
        // if we resize things before animting.

        LayoutManager layout = getLayout(currentLayoutIndex);

        layout.setVisibility(Visibility.VISIBLE);
        if (compositional && measuredLayoutIndex != currentLayoutIndex) {
            markStatePaneDirtyForSwitch(layout, measure);
        }
        layout.measure(context, minWidth, maxWidth, minHeight, maxHeight, measure);
        // Active state panes always live at (0, 0) within StateLayout (matching layout()).
        // Reset before shared-element recopy so partial relayout passes that retain MeasurePass
        // do not propagate stale (x, y) written to this pane while it was inactive.
        ComponentMeasure activeMeasure = measure.get(layout);
        activeMeasure.setX(0f);
        activeMeasure.setY(0f);

        // ok so *after* we do the layout, we should make sure to set the *new* widgets (that
        // share the same id) to be at the same bounds / position as the current displayed ones
        boolean shouldSeedTransition =
                inTransition
                        && currentLayoutIndex != previousLayoutIndex
                        && (!compositional || measuredLayoutIndex != currentLayoutIndex);
        if (shouldSeedTransition) {
            if (compositional) {
                RemoteContext rc = context.getContext();
                long nowMs = rc != null ? rc.currentTime : 0L;
                for (int i = 0; i < mSharedSlotLists.size(); i++) {
                    Component[] slots = mSharedSlotLists.get(i);
                    if (currentLayoutIndex < slots.length && previousLayoutIndex < slots.length) {
                        Component cur = slots[currentLayoutIndex];
                        Component prev = slots[previousLayoutIndex];
                        if (cur != null && prev != null && cur != prev && !prev.mFirstLayout) {
                            cur.seedCompositionalTransitionOrigin(prev, nowMs);
                        }
                    }
                }
            } else {
                LayoutManager previousLayout = getLayout(previousLayoutIndex);
                ArrayList<Component> currentAnimated = getAnimatedComponentsIn((Component) layout);
                ArrayList<Component> previousAnimated =
                        getAnimatedComponentsIn((Component) previousLayout);
                for (Component c : currentAnimated) {
                    int id = c.getAnimationId();
                    for (Component pc : previousAnimated) {
                        if (pc.getAnimationId() == id) {
                            Component prev =
                                    statePaintedComponents
                                            .get(c.getAnimationId())[previousLayoutIndex];
                            if (c != prev && prev != null) {
                                c.mFirstLayout = false;
                                c.setX(prev.getX());
                                c.setY(prev.getY());
                                c.setWidth(prev.getWidth());
                                c.setHeight(prev.getHeight());
                            }
                            break;
                        }
                    }
                }
            }
        }

        // recopy to animationIds the values
        ArrayList<Component> currentAnimated = getAnimatedComponentsIn((Component) layout);
        for (Component c : currentAnimated) {
            ComponentMeasure cm = measure.get(c);
            if (cm != null && c.getAnimationId() != -1) {
                cm.setVisibility(Visibility.VISIBLE);
                c.setVisibility(Visibility.VISIBLE);
                // In legacy versions (v0-v4), StateLayout wrote into measure.get(animationId),
                // which can alias another component's componentId. Under compositional measure,
                // only per-componentId slots are used.
                if (!compositional) {
                    ComponentMeasure m = measure.get(c.getAnimationId());
                    if (m != null) {
                        m.copyFrom(cm);
                        m.setVisibility(Visibility.VISIBLE);
                    }
                }

                // Then for each components sharing the id in all the states...
                Component[] components = statePaintedComponents.get(c.getAnimationId());
                if (components != null) {
                    for (int idx = 0; idx < components.length; idx++) {
                        Component ac = components[idx];
                        if (ac != null) {
                            ComponentMeasure m2 =
                                    compositional
                                            ? measure.get(ac)
                                            : measure.get(ac.getComponentId());

                            // ... we set their measures to be the measure of the current component
                            if (m2 != null && c != ac) {
                                m2.copyFrom(cm);
                            }

                            // Finally let's make sure that for all components we set their
                            // visibility
                            if (m2 != null) {
                                m2.setVisibility(Visibility.VISIBLE);
                                ac.setVisibility(Visibility.VISIBLE);
                            }

                            // if the component isn't the current one, we should measure it
                            if (c != ac) {
                                float w = cm.getW();
                                float h = cm.getH();
                                ac.measure(context, w, w, h, h, measure);
                            }
                        }
                    }
                }
            }
        }

        // Make sure to mark the components that are not in the new layout as being GONE
        if (previousLayoutIndex != currentLayoutIndex) {
            LayoutManager previousLayout = getLayout(previousLayoutIndex);
            if (compositional) {
                markExitingComponentsCompositional(previousLayout, measure);
            } else {
                for (Component c : previousLayout.getChildrenComponents()) {
                    boolean inNewLayout = false;
                    if (c.getAnimationId() != -1) {
                        Component[] rc = statePaintedComponents.get(c.getAnimationId());
                        if (rc != null
                                && currentLayoutIndex < rc.length
                                && rc[currentLayoutIndex] != null) {
                            inNewLayout = true;
                        }
                    }
                    if (!inNewLayout) {
                        ComponentMeasure m = measure.get(c.getComponentId());
                        m.setX(c.getX());
                        m.setY(c.getY());
                        m.setW(c.getWidth());
                        m.setH(c.getHeight());
                        m.setVisibility(Visibility.GONE);
                    }
                }
            }
        }

        ComponentMeasure m = measure.get(layout);
        ComponentMeasure own = measure.get(this);
        if (compositional) {
            // Preserve parent-assigned (x, y) on own during partial relayout passes.
            own.setW(m.getW());
            own.setH(m.getH());
            own.setVisibility(m.getVisibility());
        } else {
            own.copyFrom(m);
        }
        int prevMeasuredLayoutIndex = measuredLayoutIndex;
        measuredLayoutIndex = currentLayoutIndex;
        if (prevMeasuredLayoutIndex != measuredLayoutIndex) {
            refreshSharedVisibility();
        }
        if (compositional) {
            this.mNeedsMeasure = false;
        }
    }

    private void refreshSharedVisibility() {
        for (int i = 0; i < mSharedSlotLists.size(); i++) {
            Component[] slots = mSharedSlotLists.get(i);
            for (int j = 0; j < slots.length; j++) {
                Component shared = slots[j];
                if (shared != null) {
                    shared.syncAncestorVisibilityFromParent();
                }
            }
        }
    }

    @Override
    protected void propagateAncestorVisibilityToChildren(int effectiveVisibility) {
        super.propagateAncestorVisibilityToChildren(effectiveVisibility);
        for (int i = 0; i < mSharedSlotLists.size(); i++) {
            Component[] slots = mSharedSlotLists.get(i);
            for (int j = 0; j < slots.length; j++) {
                Component shared = slots[j];
                if (shared != null) {
                    shared.updateAncestorVisibility(effectiveVisibility, this);
                }
            }
        }
    }

    /**
     * Hides all layouts that are not the one with the given id
     *
     * @param idx the layout id
     */
    public void hideLayoutsOtherThan(int idx) {
        int index = 0;
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            Component pane = mChildrenComponents.get(i);
            if (pane instanceof LayoutComponent) {
                if (index != idx) {
                    pane.setCurrentVisibility(Visibility.GONE);
                } else {
                    pane.setCurrentVisibility(Visibility.VISIBLE);
                }
                index++;
            }
        }
    }

    /**
     * Returns the layout with the given id
     *
     * @param idx the component id
     * @return the LayoutManager with the given id, or the first child of StateLayout if not found
     */
    public @NonNull LayoutManager getLayout(int idx) {
        int index = 0;
        for (Component pane : mChildrenComponents) {
            if (pane instanceof LayoutComponent) {
                if (index == idx) {
                    if (pane instanceof LayoutManager) {
                        return (LayoutManager) pane;
                    } else {
                        throw new RuntimeException("Child is not a LayoutManager");
                    }
                }
                index++;
            }
        }
        if (mChildrenComponents.isEmpty()) {
            throw new RuntimeException("StateLayout has no children");
        }
        Component firstChild = mChildrenComponents.get(0);
        if (firstChild instanceof LayoutManager) {
            return (LayoutManager) firstChild;
        }
        throw new RuntimeException("First child of StateLayout is not a LayoutManager");
    }

    @Override
    public void paintingComponent(@NonNull PaintContext context) {
        paintStateContent(context);
    }

    @Override
    public void paint(@NonNull PaintContext context) {
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (compositional && applyAnimationAsNeeded(context)) {
            return;
        }
        if (compositional && (isGone() || isInvisible())) {
            return;
        }
        paintStateContent(context);
    }

    private void paintStateContent(@NonNull PaintContext context) {
        boolean compositional = LayoutManager.isCompositionalMeasure(context);
        if (mIndexId != 0) {
            int rawValue = context.getContext().mRemoteComposeState.getInteger(mIndexId);
            int newValue = compositional ? normalizeLayoutIndex(rawValue) : rawValue;
            if (newValue != currentLayoutIndex) {
                previousLayoutIndex = currentLayoutIndex;
                currentLayoutIndex = newValue;
                inTransition = true;
                invalidateMeasure();
            }
        }
        if (compositional) {
            currentLayoutIndex = normalizeLayoutIndex(currentLayoutIndex);
            previousLayoutIndex = normalizeLayoutIndex(previousLayoutIndex);
            measuredLayoutIndex = normalizeLayoutIndex(measuredLayoutIndex);
        }
        //        System.out.println("PAINTING LAYOUT STATELAYOUT, CURRENT INDEX " +
        // currentLayoutIndex);
        // Make sure to mark any components that are not in either the current or previous layout
        // as being GONE.
        int index = 0;
        for (int i = 0; i < mChildrenComponents.size(); i++) {
            Component pane = mChildrenComponents.get(i);
            if (pane instanceof LayoutComponent) {
                if (index != currentLayoutIndex && index != previousLayoutIndex) {
                    pane.setCurrentVisibility(Visibility.GONE);
                }
                if (index == currentLayoutIndex && !pane.isVisible()) {
                    pane.setCurrentVisibility(Visibility.VISIBLE);
                }
                index++;
            }
        }

        float selfOriginX = mPaddingLeft;
        float selfOriginY = mPaddingTop;
        if (compositional) {
            float[] selfFrame = resolveContentFrame(context.getContext());
            selfOriginX = selfFrame[0];
            selfOriginY = selfFrame[1];
        }

        LayoutManager currentLayout = getLayout(measuredLayoutIndex);
        boolean needsToPaintTransition = inTransition && previousLayoutIndex != measuredLayoutIndex;
        if (needsToPaintTransition) {
            // in case we have switched to a new state, during the transition
            // we might still need to display the previous components that are not part of
            // the new state (to enable them to run their exit animation)

            LayoutManager previousLayout = getLayout(previousLayoutIndex);
            int numPreviousComponents = previousLayout.getChildrenComponents().size();
            if (numPreviousComponents > MAX_CACHE_ELEMENTS) {
                if (compositional) {
                    while (numPreviousComponents > MAX_CACHE_ELEMENTS) {
                        MAX_CACHE_ELEMENTS *= 2;
                    }
                } else {
                    MAX_CACHE_ELEMENTS *= 2;
                }
                cacheListElementsId = new int[MAX_CACHE_ELEMENTS];
            }
            // Let's grab all the ids for the components of the previous layout...
            int idIndex = 0;
            for (Component c : previousLayout.getChildrenComponents()) {
                cacheListElementsId[idIndex] = c.getPaintId();
                idIndex++;
            }
            // ...then remove them if they are in the new layout
            int count = idIndex;
            for (Component c : currentLayout.getChildrenComponents()) {
                int id = c.getPaintId();
                for (int i = 0; i < idIndex; i++) {
                    if (cacheListElementsId[i] == id) {
                        cacheListElementsId[i] = -1;
                        count--;
                    }
                }
            }
            // If we have components not present in the new state, paint them
            if (count > 0) {
                context.save();
                if (compositional) {
                    float[] previousFrame =
                            previousLayout.resolveContentFrame(context.getContext());
                    float previousX = mX + selfOriginX + previousLayout.getX() + previousFrame[0];
                    float previousY = mY + selfOriginY + previousLayout.getY() + previousFrame[1];
                    context.translate(previousX, previousY);
                } else {
                    context.translate(previousLayout.getX(), previousLayout.getY());
                }
                for (Component c : previousLayout.getChildrenComponents()) {
                    int id = c.getPaintId();
                    for (int i = 0; i < idIndex; i++) {
                        if (cacheListElementsId[i] == id) {
                            c.paint(context);
                            break;
                        }
                    }
                }
                context.restore();
            }
        }

        // We paint all the components and operations of the current layout
        context.save();
        if (compositional) {
            context.translate(mX + selfOriginX, mY + selfOriginY);
        } else {
            context.translate(currentLayout.getX(), currentLayout.getY());
        }
        currentLayout.paint(context);
        context.restore();

        if (needsToPaintTransition) {
            checkEndOfTransition();
        }
    }

    private boolean isLayoutAnimating(@Nullable LayoutManager layout) {
        if (layout == null) {
            return false;
        }
        if ((layout.mAnimateMeasure != null && !layout.mAnimateMeasure.isDone())
                || layout.mComponentAnimation != null) {
            return true;
        }
        ArrayList<Component> children = layout.getChildrenComponents();
        for (int i = 0; i < children.size(); i++) {
            Component c = children.get(i);
            if ((c.mAnimateMeasure != null && !c.mAnimateMeasure.isDone())
                    || c.mComponentAnimation != null) {
                return true;
            }
            if (c instanceof LayoutManager) {
                if (isLayoutAnimating((LayoutManager) c)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Check if we are at the end of the transition, and if so handles it. */
    public void checkEndOfTransition() {
        LayoutManager currentLayout = getLayout(measuredLayoutIndex);
        LayoutManager previousLayout = getLayout(previousLayoutIndex);
        if (inTransition
                && !isLayoutAnimating(currentLayout)
                && !isLayoutAnimating(previousLayout)) {
            inTransition = false;
            LayoutManager previous = getLayout(previousLayoutIndex);
            if (previous != currentLayout && !previous.isGone()) {
                previous.setCurrentVisibility(Visibility.GONE);
                previous.needsRepaint();
            }
        } else if (inTransition) {
            needsRepaint();
        }
    }

    //    override fun onValueChanged(origamiValue: OrigamiValue<out Int>, oldValue: Int?, newValue:
    // Int) {
    //        if (newValue != currentLayoutIndex) {
    //            previousLayoutIndex = currentLayoutIndex
    //            currentLayoutIndex = newValue
    //            inTransition = true
    //            println("currentLayout index is $currentLayoutIndex")
    //            executeValueSetActions(getLayout(currentLayoutIndex))
    //            invalidateMeasure()
    //        }
    //    }

    //    fun executeValueSetActions(layout: LayoutManager) {
    //        // FIXME : quick hack to support ValueSetClickActions, need to make that a little more
    //        // robust!
    //        for (op in layout.list) {
    //            if (op is LayoutComponent) {
    //                for (op2 in op.list) {
    //                    if (op2 is OperationsList) {
    //                        for (op3 in op2.list) {
    //                            if (op3 is ValueSetClickAction<*, *>) {
    //                                op3.onClick()
    //                            }
    //                        }
    //                    }
    //                }
    //            }
    //        }
    //    }

    @NonNull
    @Override
    public String toString() {
        return "STATE_LAYOUT";
    }

    /**
     * write the operation to the buffer
     *
     * @param buffer the current buffer
     * @param componentId the component id
     * @param animationId the animation id if there's one, -1 otherwise.
     * @param horizontalPositioning the horizontal positioning rule
     * @param verticalPositioning the vertical positioning rule
     * @param indexId the current index
     */
    public static void apply(
            @NonNull WireBuffer buffer,
            int componentId,
            int animationId,
            int horizontalPositioning,
            int verticalPositioning,
            int indexId) {
        buffer.start(Operations.LAYOUT_STATE);
        buffer.writeInt(componentId);
        buffer.writeInt(animationId);
        buffer.writeInt(horizontalPositioning);
        buffer.writeInt(verticalPositioning);
        buffer.writeInt(indexId);
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     */
    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mComponentId, mAnimationId, 0, 0, mIndexId);
    }

    /**
     * Read this operation and add it to the list of operations
     *
     * @param buffer the buffer to read
     * @param operations the list of operations that will be added to the remap context
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        int componentId = buffer.declareId();
        int animationId = buffer.declareId();
        buffer.readInt(); // horizontalPositioning
        buffer.readInt(); // verticalPositioning
        int indexId = buffer.readId();
        operations.add(
                new StateLayout(null, componentId, animationId, 0f, 0f, 100f, 100f, indexId));
    }

    /**
     * Populate the documentation with a description of this operation
     *
     * @param doc to append the description to.
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Layout Operations", OP_CODE, "StateLayout")
                .description("A layout that switches between child layouts based on an index")
                .field(INT, "componentId", "Unique ID for this component")
                .field(INT, "animationId", "ID for animation purposes")
                .field(INT, "horizontalPositioning", "Horizontal positioning value")
                .field(INT, "verticalPositioning", "Vertical positioning value")
                .field(INT, "indexId", "The ID of the variable providing the current state index");
    }

    @NonNull
    @Override
    protected String getSerializedName() {
        return "STATE_LAYOUT";
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        super.serialize(serializer);
        serializer.add("indexId", mIndexId);
    }

    /** Returns {@code mIndexId}. */
    public int getIndexId() {
        return mIndexId;
    }
}
