/*
 * Copyright (C) 2026 The Android Open Source Project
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
package androidx.compose.remote.core;

import static com.google.common.truth.Truth.assertThat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import androidx.compose.remote.core.operations.layout.Component;
import androidx.compose.remote.core.operations.layout.PropertyBundleModifierOperation;
import androidx.compose.remote.core.operations.layout.RootLayoutComponent;
import androidx.compose.remote.core.operations.layout.managers.BoxLayout;
import androidx.compose.remote.core.testing.HeadlessRemoteContext;

import org.junit.Test;

public class RemoteComposeStateTest {

    @Test
    public void testBoundsChecking() {
        RemoteComposeState state = new RemoteComposeState();

        // Test overrideFloat out of bounds (should return early without throwing or modifying
        // state)
        state.overrideFloat(Limits.MAX_STATE_DATA, 1.0f);
        assertEquals(0.0f, state.getFloat(Limits.MAX_STATE_DATA), 0.0f);

        state.overrideFloat(-1, 1.0f);
        assertEquals(0.0f, state.getFloat(-1), 0.0f);

        // Test overrideInteger out of bounds
        state.overrideInteger(Limits.MAX_STATE_DATA, 1);
        assertEquals(0, state.getInteger(Limits.MAX_STATE_DATA));

        state.overrideInteger(-1, 1);
        assertEquals(0, state.getInteger(-1));

        // Test overrideData out of bounds
        state.overrideData(Limits.MAX_STATE_DATA, "test");
        assertNull(state.getFromId(Limits.MAX_STATE_DATA));

        state.overrideData(-1, "test");
        assertNull(state.getFromId(-1));

        // Test updateFloat out of bounds
        state.updateFloat(Limits.MAX_STATE_DATA, 1.0f);
        assertEquals(0.0f, state.getFloat(Limits.MAX_STATE_DATA), 0.0f);

        state.updateFloat(-1, 1.0f);
        assertEquals(0.0f, state.getFloat(-1), 0.0f);

        // Test updateInteger out of bounds
        state.updateInteger(Limits.MAX_STATE_DATA, 1);
        assertEquals(0, state.getInteger(Limits.MAX_STATE_DATA));

        state.updateInteger(-1, 1);
        assertEquals(0, state.getInteger(-1));

        // Test updateData out of bounds
        state.updateData(Limits.MAX_STATE_DATA, "test");
        assertNull(state.getFromId(Limits.MAX_STATE_DATA));

        state.updateData(-1, "test");
        assertNull(state.getFromId(-1));

        // Test clearFloatOverride out of bounds (should not throw)
        state.clearFloatOverride(Limits.MAX_STATE_DATA);
        state.clearFloatOverride(-1);

        // Test clearIntegerOverride out of bounds (should not throw)
        state.clearIntegerOverride(Limits.MAX_STATE_DATA);
        state.clearIntegerOverride(-1);

        // Test clearDataOverride out of bounds (should not throw)
        state.clearDataOverride(Limits.MAX_STATE_DATA);
        state.clearDataOverride(-1);
    }

    @Test
    public void testDataScopes() {
        RemoteComposeState state = new RemoteComposeState();

        // Pop on empty stack is a safe no-op
        state.popDataScope();

        int outerId = state.cacheData("outer");
        assertThat(state.dataGetId("outer")).isEqualTo(outerId);
        assertThat(state.getFromId(outerId)).isEqualTo("outer");

        state.pushDataScope();
        // Outer entries remain visible inside a pushed scope
        assertThat(state.dataGetId("outer")).isEqualTo(outerId);

        int innerId = state.cacheData("inner");
        assertThat(state.dataGetId("inner")).isEqualTo(innerId);
        assertThat(state.getFromId(innerId)).isEqualTo("inner");

        // Nested scope sees outer + inner, and only discards its own entries on pop
        state.pushDataScope();
        assertThat(state.dataGetId("outer")).isEqualTo(outerId);
        assertThat(state.dataGetId("inner")).isEqualTo(innerId);
        int nestedId = state.cacheData("nested");
        assertThat(state.dataGetId("nested")).isEqualTo(nestedId);
        // Overwriting an existing ID inside a scope is restored when popped
        state.cacheData(outerId, "shadowed");
        assertThat(state.getFromId(outerId)).isEqualTo("shadowed");
        assertThat(state.dataGetId("shadowed")).isEqualTo(outerId);

        state.popDataScope();
        assertThat(state.dataGetId("nested")).isEqualTo(-1);
        assertThat(state.getFromId(nestedId)).isNull();
        assertThat(state.dataGetId("shadowed")).isEqualTo(-1);
        assertThat(state.getFromId(outerId)).isEqualTo("outer");
        assertThat(state.dataGetId("inner")).isEqualTo(innerId);

        state.popDataScope();
        // Inner entry is forgotten after pop; outer entry stays intact
        assertThat(state.dataGetId("inner")).isEqualTo(-1);
        assertThat(state.getFromId(innerId)).isNull();
        assertThat(state.dataGetId("outer")).isEqualTo(outerId);
        assertThat(state.getFromId(outerId)).isEqualTo("outer");

        // Re-caching after pop allocates a fresh monotonic ID
        int afterPopId = state.cacheData("inner");
        assertThat(afterPopId).isGreaterThan(nestedId);
        assertThat(state.dataGetId("inner")).isEqualTo(afterPopId);

        // reset() clears active scopes as well
        state.pushDataScope();
        state.cacheData("transient");
        state.reset();
        assertThat(state.dataGetId("transient")).isEqualTo(-1);
        assertThat(state.dataGetId("outer")).isEqualTo(-1);
    }

    @Test
    public void testGetPropertyValue() {
        RemoteComposeState state = new RemoteComposeState();

        // 1. mRemoteContext == null -> throws NullPointerException
        assertThrows(NullPointerException.class, () -> state.getPropertyValue(10, 2, -1));

        // 2. mRemoteContext.getDocument() == null -> throws NullPointerException
        HeadlessRemoteContext context = new HeadlessRemoteContext();
        context.mDocument = null;
        state.setContext(context);
        assertThrows(NullPointerException.class, () -> state.getPropertyValue(10, 2, -2));

        // 3. Document with two boxes: box 10 has a property bundle, box 20 has none.
        BoxLayout boxWithBundle = new BoxLayout(null, 10, -1, 0f, 0f, 100f, 50f, 0, 0);
        PropertyBundleModifierOperation bundle =
                new PropertyBundleModifierOperation(1, 0, new int[] {2}, new int[] {7});
        boxWithBundle.mList.add(bundle);
        boxWithBundle.inflate();

        BoxLayout boxWithoutBundle = new BoxLayout(null, 20, -1, 0f, 0f, 100f, 50f, 0, 0);
        boxWithoutBundle.inflate();

        RootLayoutComponent root = new RootLayoutComponent(0, 0f, 0f, 100f, 100f, null, 0);
        root.mList.add(boxWithBundle);
        root.mList.add(boxWithoutBundle);

        CoreDocument doc =
                new CoreDocument() {
                    @Override
                    public Component getComponent(int id) {
                        return root.getComponent(id);
                    }
                };
        context.mDocument = doc;

        // Unknown component -> defaultValue
        assertThat(state.getPropertyValue(999, 2, -3)).isEqualTo(-3);

        // Component without bundle -> defaultValue
        assertThat(state.getPropertyValue(20, 2, -4)).isEqualTo(-4);

        // Component with bundle: present key returns stored value; missing key returns default
        assertThat(state.getPropertyValue(10, 2, -5)).isEqualTo(7);
        assertThat(state.getPropertyValue(10, 99, -5)).isEqualTo(-5);

        // Runtime property mutation is reflected immediately
        bundle.setValue(context, 2, 1);
        assertThat(state.getPropertyValue(10, 2, -5)).isEqualTo(1);
    }
}
