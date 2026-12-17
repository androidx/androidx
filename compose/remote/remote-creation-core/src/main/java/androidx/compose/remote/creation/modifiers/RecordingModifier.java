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
package androidx.compose.remote.creation.modifiers;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.RemoteComposeBuffer;
import androidx.compose.remote.core.operations.layout.MultiClickModifier;
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec.ANIMATION;
import androidx.compose.remote.core.operations.layout.animation.AnimationSpec.SEQUENCE;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionConstraintsModifierOperation;
import androidx.compose.remote.core.operations.layout.modifiers.DimensionModifierOperation;
import androidx.compose.remote.creation.Rc;
import androidx.compose.remote.creation.RemoteComposeWriter;
import androidx.compose.remote.creation.actions.Action;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Represent a list of modifiers */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class RecordingModifier {

    @NonNull List<Element> mList = new ArrayList<>();

    int mId = -1;

    float mSpacedBy = 0f;

    /**
     * Add a wrap content size modifier
     */
    public @NonNull RecordingModifier wrapContentSize() {
        setWidthModifier(DimensionModifierOperation.Type.WRAP, 0);
        setHeightModifier(DimensionModifierOperation.Type.WRAP, 0);
        return this;
    }

    /**
     * Add a wrap content height modifier
     */
    public @NonNull RecordingModifier wrapContentHeight() {
        setHeightModifier(DimensionModifierOperation.Type.WRAP, 0);
        return this;
    }

    /**
     * Add a wrap content width modifier
     */
    public @NonNull RecordingModifier wrapContentWidth() {
        setWidthModifier(DimensionModifierOperation.Type.WRAP, 0);
        return this;
    }

    /**
     * Include a set of operations previously defined.
     *
     * @param id the id of the referenced operations container
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier include(int id) {
        mList.add(new IncludeReferencedOperationsModifier(id));
        return this;
    }

    /**
     * Include a macro call as a modifier.
     *
     * @param id the id of the macro
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier includeMacro(int id) {
        mList.add(new MacroCallModifier(id));
        return this;
    }

    /**
     * Include a macro call as a modifier.
     *
     * @param id     the id of the macro
     * @param argIds the arguments for the macro
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier includeMacro(int id, int @NonNull [] argIds) {
        mList.add(new MacroCallModifier(id, argIds));
        return this;
    }

    /**
     * Add a drawContent modifier
     *
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier drawContent() {
        mList.add(new DrawWithContentModifier());
        return this;
    }

    /**
     * Add a drawWithContent modifier (no callback, default content drawing).
     *
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier drawWithContent() {
        return drawContent();
    }

    /**
     * Add a drawWithContent modifier
     *
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier drawWithContent(
            CanvasModifier.@NonNull CanvasCallback callback) {
        mList.add(new CanvasModifier(callback));
        return this;
    }


    /**
     * Write the modifier to the buffer
     */
    public void write(@NonNull RemoteComposeBuffer buffer) {
        // nothing
    }

    /**
     * Set the component Id
     */
    public @NonNull RecordingModifier componentId(int id) {
        mId = id;
        return this;
    }

    /**
     * Add a visibility modifier
     *
     * @param id the id of the RemoteInt representing the runtime visibility
     */
    public @NonNull RecordingModifier visibility(int id) {
        mList.add(new VisibilityModifier(id));
        return this;
    }

    /**
     * Add an animation spec modifier
     *
     * @param animationId the animation id
     */
    public @NonNull RecordingModifier animationSpec(int animationId) {
        mList.add(new AnimateSpecModifier(animationId));
        return this;
    }

    /**
     * Add an animation spec modifier
     *
     * @param animationId          the animation id
     * @param motionDuration       the motion duration
     * @param motionEasingType     the motion easing type
     * @param visibilityDuration   the visibility duration
     * @param visibilityEasingType the visibility easing type
     * @param enterAnimation       the enter animation
     * @param exitAnimation        the exit animation
     */
    public @NonNull RecordingModifier animationSpec(int animationId,
            float motionDuration,
            int motionEasingType,
            float visibilityDuration,
            int visibilityEasingType,
            @NonNull ANIMATION enterAnimation,
            @NonNull ANIMATION exitAnimation) {
        mList.add(new AnimateSpecModifier(animationId,
                motionDuration, motionEasingType, visibilityDuration, visibilityEasingType,
                enterAnimation, exitAnimation));
        return this;
    }

    /**
     * Add an animation spec modifier with custom enter/exit function IDs
     *
     * @param animationId          the animation id
     * @param motionDuration       the motion duration
     * @param motionEasingType     the motion easing type
     * @param visibilityDuration   the visibility duration
     * @param visibilityEasingType the visibility easing type
     * @param enterAnimation       the enter animation
     * @param exitAnimation        the exit animation
     * @param enterFunctionId      the enter function id
     * @param exitFunctionId       the exit function id
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @NonNull RecordingModifier animationSpec(int animationId,
            float motionDuration,
            int motionEasingType,
            float visibilityDuration,
            int visibilityEasingType,
            @NonNull ANIMATION enterAnimation,
            @NonNull ANIMATION exitAnimation,
            int enterFunctionId,
            int exitFunctionId) {
        mList.add(new AnimateSpecModifier(animationId,
                motionDuration, motionEasingType, visibilityDuration, visibilityEasingType,
                enterAnimation, exitAnimation, enterFunctionId, exitFunctionId));
        return this;
    }

    /**
     * Add an animation spec modifier with custom enter/exit function IDs and sequences
     */
    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public @NonNull RecordingModifier animationSpec(int animationId,
            float motionDuration,
            int motionEasingType,
            float visibilityDuration,
            int visibilityEasingType,
            @NonNull ANIMATION enterAnimation,
            @NonNull ANIMATION exitAnimation,
            int enterFunctionId,
            int exitFunctionId,
            @NonNull SEQUENCE enterSequence,
            @NonNull SEQUENCE exitSequence) {
        mList.add(new AnimateSpecModifier(animationId,
                motionDuration, motionEasingType, visibilityDuration, visibilityEasingType,
                enterAnimation, exitAnimation, enterFunctionId, exitFunctionId,
                enterSequence, exitSequence));
        return this;
    }

    public int getComponentId() {
        return mId;
    }

    /**
     * Add a spacedBy value
     */
    public @NonNull RecordingModifier spacedBy(float value) {
        mSpacedBy = value;
        return this;
    }

    private @NonNull WidthModifier findWidthModifier() {
        for (int i = 0; i < mList.size(); i++) {
            RecordingModifier.Element m = mList.get(i);
            if (m instanceof WidthModifier) {
                return (WidthModifier) m;
            }
        }
        return null;
    }

    private void setWidthModifier(DimensionModifierOperation.@NonNull Type type, float value) {
        WidthModifier wm = findWidthModifier();
        if (wm == null) {
            mList.add(new WidthModifier(type, value));
        } else {
            wm.update(type, value);
        }
    }

    private @NonNull HeightModifier findHeightModifier() {
        for (int i = 0; i < mList.size(); i++) {
            RecordingModifier.Element m = mList.get(i);
            if (m instanceof HeightModifier) {
                return (HeightModifier) m;
            }
        }
        return null;
    }

    private void setHeightModifier(DimensionModifierOperation.@NonNull Type type, float value) {
        HeightModifier hm = findHeightModifier();
        if (hm == null) {
            mList.add(new HeightModifier(type, value));
        } else {
            hm.update(type, value);
        }
    }

    /**
     * Add a horizontal weight modifier
     */
    public @NonNull RecordingModifier horizontalWeight(float value) {
        setWidthModifier(DimensionModifierOperation.Type.WEIGHT, value);
        return this;
    }

    /**
     * Add a vertical weight modifier
     */
    public @NonNull RecordingModifier verticalWeight(float value) {
        setHeightModifier(DimensionModifierOperation.Type.WEIGHT, value);
        return this;
    }

    /**
     * Add min/max constraints on the horizontal dimension
     *
     * @param min minimum dimension, of -1f if not applied
     * @param max maximum dimension, of -1f if not applied
     */
    public @NonNull RecordingModifier widthIn(float min, float max) {
        then(new WidthInModifier(min, max));
        return this;
    }

    /**
     * Add min/max constraints on the vertical dimension
     *
     * @param min minimum dimension, of -1f if not applied
     * @param max maximum dimension, of -1f if not applied
     */
    public @NonNull RecordingModifier heightIn(float min, float max) {
        then(new HeightInModifier(min, max));
        return this;
    }

    /**
     * Add min/max constraints on the horizontal dimension
     *
     * @param min minimum dimension, of -1f if not applied
     * @param max maximum dimension, of -1f if not applied
     */
    public @NonNull RecordingModifier requiredWidthIn(float min, float max) {
        then(new WidthInModifier(
                DimensionConstraintsModifierOperation.REQUIRED_HORIZONTAL_CONSTRAINTS, min, max));
        return this;
    }

    /**
     * Add min/max constraints on the vertical dimension
     *
     * @param min minimum dimension, of -1f if not applied
     * @param max maximum dimension, of -1f if not applied
     */
    public @NonNull RecordingModifier requiredHeightIn(float min, float max) {
        then(new HeightInModifier(
                DimensionConstraintsModifierOperation.REQUIRED_VERTICAL_CONSTRAINTS, min, max));
        return this;
    }

    /**
     * Add a background modifier (flat color background)
     *
     * @param color color of the background
     */
    public @NonNull RecordingModifier background(int color) {
        mList.add(new SolidBackgroundModifier(color));
        return this;
    }

    /**
     * Add a horizontal scroll modifier
     */
    public @NonNull RecordingModifier horizontalScroll() {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.HORIZONTAL, 0f, 0));
        return this;
    }

    /**
     * Add a horizontal scroll modifier
     */
    public @NonNull RecordingModifier horizontalScroll(float position) {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.HORIZONTAL, position, 0));
        return this;
    }

    /**
     * Add a horizontal scroll modifier with notches
     */
    public @NonNull RecordingModifier horizontalScroll(float position, int notches) {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.HORIZONTAL, position, notches));
        return this;
    }

    /**
     * Add a vertical scroll modifier
     */
    public @NonNull RecordingModifier verticalScroll() {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.VERTICAL, 0f, 0));
        return this;
    }

    /**
     * Add a vertical scroll modifier
     */
    public @NonNull RecordingModifier verticalScroll(float position) {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.VERTICAL, position, 0));
        return this;
    }

    /**
     * Add a vertical scroll modifier with notches
     */
    public @NonNull RecordingModifier verticalScroll(float position, int notches) {
        mList.add(new ClipModifier(new RectShape(0, 0, 0, 0)));
        mList.add(new ScrollModifier(ScrollModifier.VERTICAL, position, notches));
        return this;
    }


    /**
     * Add a background modifier (flat color background)
     *
     * @param color color of the background
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier backgroundId(int color) {
        mList.add(new DynamicSolidBackgroundModifier(color));
        return this;
    }

    /**
     * Add a background modifier (flat color background)
     *
     * @param color color of the background
     * @return RecordingModifier
     */
    public @NonNull RecordingModifier backgroundId(short color) {
        mList.add(new DynamicSolidBackgroundModifier(color));
        return this;
    }

    /**
     * Add an align by baseline modifier
     */
    public @NonNull RecordingModifier alignByBaseline() {
        mList.add(new AlignByModifier(Rc.Layout.FIRST_BASELINE));
        return this;
    }

    /**
     * Add a background modifier (flat color background)
     *
     * @param r the red value, possibly a remote float
     * @param g the green value, possibly a remote float
     * @param b the blue value, possibly a remote float
     * @param a the alpha value, possibly a remote float
     */
    public @NonNull RecordingModifier background(float r, float g, float b, float a) {
        mList.add(new SolidBackgroundModifier(r, g, b, a));
        return this;
    }

    /**
     * Add a collapsible priority. Only valid within a Collapsible layout.
     *
     * @param orientation HORIZONTAL or VERTICAL
     * @param priority    a float representing a priority (lower priority get collapsed first)
     */
    public @NonNull RecordingModifier collapsiblePriority(int orientation, float priority) {
        mList.add(new CollapsiblePriorityModifier(orientation, priority));
        return this;
    }

    /**
     * Add a padding modifier
     */
    public @NonNull RecordingModifier padding(int padding) {
        mList.add(new PaddingModifier(padding, padding, padding, padding));
        return this;
    }

    /**
     * Add a padding modifier
     */
    public @NonNull RecordingModifier padding(int start, int top, int end, int bottom) {
        mList.add(new PaddingModifier(start, top, end, bottom));
        return this;
    }

    /**
     * Add a padding modifier
     */
    public @NonNull RecordingModifier padding(float padding) {
        mList.add(new PaddingModifier(padding, padding, padding, padding));
        return this;
    }

    /**
     * Add a padding modifier
     */
    public @NonNull RecordingModifier padding(float start, float top, float end, float bottom) {
        mList.add(new PaddingModifier(start, top, end, bottom));
        return this;
    }

    /**
     * Add a fixed width modifier
     */
    public @NonNull RecordingModifier width(int value) {
        setWidthModifier(DimensionModifierOperation.Type.EXACT, value);
        return this;
    }

    /**
     * Add a fixed width modifier
     */
    public @NonNull RecordingModifier width(float value) {
        setWidthModifier(DimensionModifierOperation.Type.EXACT, value);
        return this;
    }

    /**
     * Add a fixed height modifier
     */
    public @NonNull RecordingModifier height(int value) {
        setHeightModifier(DimensionModifierOperation.Type.EXACT, value);
        return this;
    }

    /**
     * Add a fixed height modifier
     */
    public @NonNull RecordingModifier height(float value) {
        setHeightModifier(DimensionModifierOperation.Type.EXACT, value);
        return this;
    }

    /**
     * Add a fixed size modifier
     */
    public @NonNull RecordingModifier size(int value) {
        return width(value).height(value);
    }

    /**
     * Add a fixed size modifier
     */
    public @NonNull RecordingModifier size(float value) {
        return width(value).height(value);
    }

    /**
     * Add a fixed size modifier
     */
    public @NonNull RecordingModifier size(int width, int height) {
        return width(width).height(height);
    }

    /**
     * Add an offset modifier
     */
    public @NonNull RecordingModifier offset(float x, float y) {
        mList.add(new OffsetModifier(x, y));
        return this;
    }

    /**
     * Add a width modifier to fill the scrolling parent viewport width
     */
    public @NonNull RecordingModifier fillParentMaxWidth() {
        return fillParentMaxWidth(1f);
    }

    /**
     * Add a width modifier to fill the scrolling parent viewport width
     *
     * @param fraction the fraction of the viewport width to fill
     */
    public @NonNull RecordingModifier fillParentMaxWidth(float fraction) {
        setWidthModifier(DimensionModifierOperation.Type.FILL_PARENT_MAX_WIDTH, fraction);
        return this;
    }

    /**
     * Add a height modifier to fill the scrolling parent viewport height
     */
    public @NonNull RecordingModifier fillParentMaxHeight() {
        return fillParentMaxHeight(1f);
    }

    /**
     * Add a height modifier to fill the scrolling parent viewport height
     *
     * @param fraction the fraction of the viewport height to fill
     */
    public @NonNull RecordingModifier fillParentMaxHeight(float fraction) {
        setHeightModifier(DimensionModifierOperation.Type.FILL_PARENT_MAX_HEIGHT, fraction);
        return this;
    }

    /**
     * Add a size modifier to fill the scrolling parent viewport
     */
    public @NonNull RecordingModifier fillParentMaxSize() {
        return fillParentMaxSize(1f);
    }

    /**
     * Add a size modifier to fill the scrolling parent viewport
     *
     * @param fraction the fraction of the viewport to fill
     */
    public @NonNull RecordingModifier fillParentMaxSize(float fraction) {
        return fillParentMaxWidth(fraction).fillParentMaxHeight(fraction);
    }

    /**
     * Add a width modifier to fill the parent width
     */
    public @NonNull RecordingModifier fillMaxWidth() {
        setWidthModifier(DimensionModifierOperation.Type.FILL, Float.NaN);
        return this;
    }

    /**
     * Add a width modifier to fill the parent width
     *
     * @param fraction the fraction of the width to fill
     */
    public @NonNull RecordingModifier fillMaxWidth(float fraction) {
        setWidthModifier(DimensionModifierOperation.Type.FILL, fraction);
        return this;
    }

    /**
     * Add a height modifier to fill the parent height
     */
    public @NonNull RecordingModifier fillMaxHeight() {
        setHeightModifier(DimensionModifierOperation.Type.FILL, Float.NaN);
        return this;
    }

    /**
     * Add a height modifier to fill the parent height
     *
     * @param fraction the fraction of the height to fill
     */
    public @NonNull RecordingModifier fillMaxHeight(float fraction) {
        setHeightModifier(DimensionModifierOperation.Type.FILL, fraction);
        return this;
    }

    /**
     * Add a size modifier to fill the parent
     */
    public @NonNull RecordingModifier fillMaxSize() {
        return fillMaxWidth().fillMaxHeight();
    }

    /**
     * Add a size modifier to fill the parent
     *
     * @param fraction the fraction of the size to fill
     */
    public @NonNull RecordingModifier fillMaxSize(float fraction) {
        return fillMaxWidth(fraction).fillMaxHeight(fraction);
    }

    /**
     * Return the spacedBy value if set, NaN otherwise
     */
    public float getSpacedBy() {
        return mSpacedBy;
    }

    /**
     * return the horizontal weight if set, NaN otherwise
     */
    public float getHorizontalWeight() {
        WidthModifier wm = findWidthModifier();
        if (wm != null && wm.getType() == DimensionModifierOperation.Type.WEIGHT) {
            return wm.getValue();
        }
        return Float.NaN;
    }

    /**
     * return the vertical weight if set, NaN otherwise
     */
    public float getVerticalWeight() {
        HeightModifier hm = findHeightModifier();
        if (hm != null && hm.getType() == DimensionModifierOperation.Type.WEIGHT) {
            return hm.getValue();
        }
        return Float.NaN;
    }

    /**
     * return true if there is a fillMaxWidth modifier
     */
    public boolean getFillMaxWidth() {
        WidthModifier wm = findWidthModifier();
        if (wm != null) {
            return wm.getType() == DimensionModifierOperation.Type.FILL;
        }
        return false;
    }

    /**
     * return true if there is a fillMaxHeight modifier
     */
    public boolean getFillMaxHeight() {
        HeightModifier hm = findHeightModifier();
        if (hm != null) {
            return hm.getType() == DimensionModifierOperation.Type.FILL;
        }
        return false;
    }

    public @NonNull List<RecordingModifier.Element> getList() {
        return mList;
    }

    /**
     * Add a clip modifier
     */
    public @NonNull RecordingModifier clip(@NonNull Shape shape) {
        mList.add(new ClipModifier(shape));
        return this;
    }

    /**
     * Add a border modifier
     */
    public @NonNull RecordingModifier border(
            float width, float roundedCorner, int color, int shape) {
        mList.add(new BorderModifier(width, roundedCorner, color, shape));
        return this;
    }

    /**
     * Add a border modifier
     */
    public @NonNull RecordingModifier dynamicBorder(
            float width, float roundedCorner, short color, int shape) {
        mList.add(new DynamicBorderModifier(width, roundedCorner, color, shape));
        return this;
    }

    /**
     * Attaches a {@link PropertyBundleModifier} to the component.
     *
     * @param bundleId the bundle identifier
     * @param parentBundleId the parent bundle identifier
     * @param propertyIds parallel array of property identifiers
     * @param values parallel array of property values
     * @return this modifier
     */
    public @NonNull RecordingModifier propertyBundle(
            int bundleId,
            int parentBundleId,
            int @NonNull [] propertyIds,
            int @NonNull [] values) {
        mList.add(new PropertyBundleModifier(bundleId, parentBundleId, propertyIds, values));
        return this;
    }

    /**
     * Adds a {@link PropertyBundleListenerModifier} listening to one or more properties of {@code
     * componentId}.
     *
     * @param componentId the ID of the component to listen to, or {@code -1} for the component
     *     this modifier is attached to
     * @param propertyKeys the keys of the properties to listen to
     * @param actions optional actions to execute when any of the properties change
     * @return this modifier
     */
    public @NonNull RecordingModifier propertyListener(
            int componentId, int @NonNull [] propertyKeys, Action @NonNull ... actions) {
        mList.add(
                new PropertyBundleListenerModifier(
                        componentId, propertyKeys, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a {@link PropertyBundleListenerModifier} listening to one or more properties of the
     * component this modifier is attached to.
     *
     * @param propertyKeys the keys of the properties to listen to
     * @param actions optional actions to execute when any of the properties change
     * @return this modifier
     */
    public @NonNull RecordingModifier propertyListener(
            int @NonNull [] propertyKeys, Action @NonNull ... actions) {
        mList.add(new PropertyBundleListenerModifier(propertyKeys, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a {@link PropertyBundleListenerModifier} listening to a single property of {@code
     * componentId}.
     *
     * @param componentId the ID of the component to listen to, or {@code -1} for the component
     *     this modifier is attached to
     * @param propertyKey the key of the property to listen to
     * @param actions optional actions to execute when the property changes
     * @return this modifier
     */
    public @NonNull RecordingModifier propertyListener(
            int componentId, int propertyKey, Action @NonNull ... actions) {
        return propertyListener(componentId, new int[] {propertyKey}, actions);
    }

    /**
     * Adds a {@link PropertyBundleListenerModifier} listening to a single property of the
     * component this modifier is attached to.
     *
     * @param propertyKey the key of the property to listen to
     * @param actions optional actions to execute when the property changes
     * @return this modifier
     */
    public @NonNull RecordingModifier propertyListener(
            int propertyKey, Action @NonNull ... actions) {
        return propertyListener(new int[] {propertyKey}, actions);
    }


    /**
     * Adds a click modifier
     *
     * @param actions list of actions to execute on click
     */
    public @NonNull RecordingModifier onClick(Action @NonNull ... actions) {
        mList.add(new ClickActionModifier(Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a long click modifier
     *
     * @param actions list of actions to execute on long click
     */
    public @NonNull RecordingModifier onLongClick(Action @NonNull ... actions) {
        mList.add(new ClickActionModifier(Arrays.asList(actions),
                MultiClickModifier.CLICK_TYPE_LONG));
        return this;
    }

    /**
     * Adds a double click modifier
     *
     * @param actions list of actions to execute on double click
     */
    public @NonNull RecordingModifier onDoubleClick(Action @NonNull ... actions) {
        mList.add(new ClickActionModifier(Arrays.asList(actions),
                MultiClickModifier.CLICK_TYPE_DOUBLE));
        return this;
    }

    /**
     * Adds an event handler modifier
     *
     * @param type      type identifying compatible events
     * @param filter    filter metadata required to match the event
     * @param flags     routing specific status flags returned on success
     * @param dataIds   optional mapping of input payload indices to target float variables
     * @param condition optional RPN condition used to conditionally trigger actions
     * @param actions   list of actions to execute when the event matches
     */
    public @NonNull RecordingModifier onEvent(
            int type,
            int filter,
            int flags,
            int @Nullable [] dataIds,
            float @Nullable [] condition,
            Action @NonNull ... actions) {
        mList.add(new EventHandlerModifier(
                type, filter, flags, dataIds, condition, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a touchDownmodifier
     *
     * @param actions list of actions to execute on touch down
     */
    public @NonNull RecordingModifier onTouchDown(Action @NonNull ... actions) {
        mList.add(new TouchActionModifier(TouchActionModifier.DOWN, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a touchUp modifier
     *
     * @param actions list of actions to execute on touch up
     */
    public @NonNull RecordingModifier onTouchUp(Action @NonNull ... actions) {
        mList.add(new TouchActionModifier(TouchActionModifier.UP, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds a touchCancel modifier
     *
     * @param actions list of actions to execute on cancel
     */
    public @NonNull RecordingModifier onTouchCancel(Action @NonNull ... actions) {
        mList.add(new TouchActionModifier(TouchActionModifier.CANCEL, Arrays.asList(actions)));
        return this;
    }

    /**
     * Adds an element
     */
    public @NonNull RecordingModifier then(@NonNull RecordingModifier existing) {
        mList.addAll(existing.mList);
        return this;
    }

    /**
     * Adds an element
     */
    public @NonNull RecordingModifier then(RecordingModifier.@NonNull Element existing) {
        mList.add(existing);
        return this;
    }

    @Override
    public @NonNull String toString() {
        return "RecordingModifier{mList=" + mList + '}';
    }

    /**
     * Finds the element of type T
     */
    public @Nullable <T extends RecordingModifier.Element> T find(@NonNull Class<T> type) {
        for (@NonNull Element element : mList) {
            if (type.isInstance(element)) {
                return type.cast(element);
            }
        }

        return null;
    }

    @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
    public interface Element {
        /**
         * Write the element to the buffer
         */
        void write(@NonNull RemoteComposeWriter writer);
    }
}
