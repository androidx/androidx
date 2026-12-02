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
package androidx.compose.remote.core.operations.layout.measure;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.managers.LayoutManager;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;

/**
 * Represents the result of a measure pass on the entire hierarchy TODO: optimize to use a flat
 * array vs the current hashmap
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class MeasurePass {
    @NonNull HashMap<Integer, ComponentMeasure> mList = new HashMap<>();
    @Nullable RemoteContext mContext;

    public void setContext(@Nullable RemoteContext context) {
        mContext = context;
    }

    /** Clear the MeasurePass, returning active ComponentMeasure instances to the pool */
    public void clear() {
        if (mContext != null) {
            ComponentMeasurePool pool = mContext.getComponentMeasurePool();
            for (ComponentMeasure measure : mList.values()) {
                pool.recycle(measure);
            }
        }
        mList.clear();
    }

    /**
     * Retrieve a ComponentMeasure instance from the context's pool if available,
     * or instantiate a new one.
     */
    public @NonNull ComponentMeasure obtain(
            int id, float x, float y, float w, float h, int visibility) {
        if (mContext != null) {
            return mContext.getComponentMeasurePool().obtain(id, x, y, w, h, visibility);
        }
        return new ComponentMeasure(id, x, y, w, h, visibility);
    }

    /** Recycle a ComponentMeasure instance back into the pool */
    public void recycle(@NonNull ComponentMeasure measure) {
        if (mContext != null) {
            mContext.getComponentMeasurePool().recycle(measure);
        }
    }

    /**
     * Add a ComponentMeasure to the MeasurePass
     *
     * @param measure the ComponentMeasure to add
     * @throws Exception
     */
    public void add(@NonNull ComponentMeasure measure) throws Exception {
        if (measure.mId == -1) {
            throw new Exception("Component has no id!");
        }
        mList.put(measure.mId, measure);
    }

    /**
     * Returns true if the current MeasurePass already contains a ComponentMeasure for the given id.
     *
     * @param id
     * @return
     */
    public boolean contains(int id) {
        return mList.containsKey(id);
    }

    /** Returns true if this MeasurePass already contains a ComponentMeasure for {@code c}. */
    public boolean contains(@NonNull Component c) {
        return contains(c.getComponentId());
    }

    /** Returns true when a fresh measure slot should seed from authoritative {@code mLayout*}. */
    protected boolean useCompositionalLayoutSeed(@NonNull Component c) {
        return !c.mFirstLayout && LayoutManager.isCompositionalMeasure(mContext);
    }

    /**
     * Retrieve or create a ComponentMeasure for a component.
     *
     * @param c the Component
     * @param x the x position
     * @param y the y position
     * @param w the width
     * @param h the height
     * @param visibility the visibility state
     * @return the ComponentMeasure instance
     */
    public @NonNull ComponentMeasure obtain(
            @NonNull Component c, float x, float y, float w, float h, int visibility) {
        return obtain(c.getComponentId(), x, y, w, h, visibility);
    }

    /**
     * return the ComponentMeasure associated with a given component
     *
     * @param c the Component
     * @return the associated ComponentMeasure
     */
    public @NonNull ComponentMeasure get(@NonNull Component c) {
        int id = c.getComponentId();
        ComponentMeasure measure = mList.get(id);
        if (measure == null) {
            boolean useLayoutSeed = useCompositionalLayoutSeed(c);
            float seedX = useLayoutSeed ? c.getLayoutX() : c.getX();
            float seedY = useLayoutSeed ? c.getLayoutY() : c.getY();
            float seedW = useLayoutSeed ? c.getLayoutWidth() : c.getWidth();
            float seedH = useLayoutSeed ? c.getLayoutHeight() : c.getHeight();
            int seedVis = useLayoutSeed ? c.getLayoutVis() : c.mVisibility;
            measure = obtain(c, seedX, seedY, seedW, seedH, seedVis);
            mList.put(id, measure);
        }
        return measure;
    }

    /**
     * Returns the ComponentMeasure associated with the id, creating one if none exists.
     *
     * @param id the component id
     * @return the associated ComponentMeasure
     */
    public @NonNull ComponentMeasure get(int id) {
        ComponentMeasure measure = mList.get(id);
        if (measure == null) {
            measure = obtain(id, 0f, 0f, 0f, 0f, Component.Visibility.GONE);
            mList.put(id, measure);
        }
        return measure;
    }
}
