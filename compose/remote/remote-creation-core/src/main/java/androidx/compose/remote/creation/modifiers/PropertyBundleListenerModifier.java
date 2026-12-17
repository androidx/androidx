/*
 * Copyright 2026 The Android Open Source Project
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
import androidx.compose.remote.core.Limits;
import androidx.compose.remote.core.operations.layout.PropertyBundleListenerOperation;
import androidx.compose.remote.creation.RemoteComposeWriter;
import androidx.compose.remote.creation.actions.Action;

import org.jspecify.annotations.NonNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Modifier element that writes a {@link PropertyBundleListenerOperation} with its nested actions.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class PropertyBundleListenerModifier implements RecordingModifier.Element {

    private final int mComponentId;
    private final int @NonNull [] mPropertyKeys;
    private final @NonNull ArrayList<Action> mActions = new ArrayList<>();

    /**
     * Creates a {@link PropertyBundleListenerModifier} targeting {@code componentId}.
     *
     * @param componentId the ID of the component to listen to, or {@link
     *     PropertyBundleListenerOperation#SELF_COMPONENT_ID} for the component this modifier is
     *     attached to
     * @param propertyKeys the keys of the properties to listen to (at least one)
     * @param actions list of actions to execute when any of the properties change
     */
    public PropertyBundleListenerModifier(
            int componentId, int @NonNull [] propertyKeys, @NonNull List<Action> actions) {
        if (propertyKeys.length == 0) {
            throw new IllegalArgumentException(
                    "PropertyBundleListenerOperation requires at least one property key");
        }
        if (propertyKeys.length > Limits.MAX_PROPERTY_BUNDLE_ENTRIES) {
            throw new IllegalArgumentException(
                    "Too many property listener keys: "
                            + propertyKeys.length
                            + " > "
                            + Limits.MAX_PROPERTY_BUNDLE_ENTRIES);
        }
        mComponentId = componentId;
        mPropertyKeys = propertyKeys.clone();
        mActions.addAll(actions);
    }

    /**
     * Creates a {@link PropertyBundleListenerModifier} targeting the component this modifier is
     * attached to.
     *
     * @param propertyKeys the keys of the properties to listen to (at least one)
     * @param actions list of actions to execute when any of the properties change
     */
    public PropertyBundleListenerModifier(
            int @NonNull [] propertyKeys, @NonNull List<Action> actions) {
        this(PropertyBundleListenerOperation.SELF_COMPONENT_ID, propertyKeys, actions);
    }

    /** Returns the target component ID. */
    public int getComponentId() {
        return mComponentId;
    }

    /** Returns a copy of the listened property keys. */
    public int @NonNull [] getPropertyKeys() {
        return mPropertyKeys.clone();
    }

    /** Returns the actions executed when any listened property changes. */
    public @NonNull List<Action> getActions() {
        return mActions;
    }

    @Override
    public void write(@NonNull RemoteComposeWriter writer) {
        writer.addPropertyBundleListenerOperation(mComponentId, mPropertyKeys);
        for (Action action : mActions) {
            action.write(writer);
        }
        writer.addContainerEnd();
    }
}
