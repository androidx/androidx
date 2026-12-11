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

package androidx.compose.remote.core.operations.layout;

import static androidx.compose.remote.core.documentation.DocumentedOperation.INT;
import static androidx.compose.remote.core.documentation.DocumentedOperation.REPEATED_INT;
import static androidx.compose.remote.core.documentation.DocumentedOperation.SHORT;

import androidx.annotation.RestrictTo;
import androidx.compose.remote.core.CoreDocument;
import androidx.compose.remote.core.Limits;
import androidx.compose.remote.core.Operation;
import androidx.compose.remote.core.Operations;
import androidx.compose.remote.core.RemoteContext;
import androidx.compose.remote.core.SerializableToString;
import androidx.compose.remote.core.WireBuffer;
import androidx.compose.remote.core.documentation.DocumentationBuilder;
import androidx.compose.remote.core.operations.ComponentData;
import androidx.compose.remote.core.operations.TextData;
import androidx.compose.remote.core.operations.utilities.StringSerializer;
import androidx.compose.remote.core.serialize.MapSerializer;
import androidx.compose.remote.core.serialize.Serializable;
import androidx.compose.remote.core.serialize.SerializeTags;

import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Listens to one or more properties of a component and runs any nested {@link ActionOperation}s
 * when any of those properties change.
 *
 * <p>Nested {@link ActionOperation}s are run only when one of the listened properties changes, not
 * on initial {@link #apply(RemoteContext)}. In the wire format this operation is a {@link
 * Container} terminated by {@link ContainerEnd}.
 *
 * <p>The component can be the one this operation belongs to ({@link #SELF_COMPONENT_ID}), or
 * another component of the document, named by its ID. If the document has no component with that
 * ID, this operation does nothing.
 */
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
public class PropertyBundleListenerOperation extends Operation
        implements Container,
                SerializableToString,
                Serializable,
                ComponentData,
                PropertyListener {

    private static final int OP_CODE = Operations.PROPERTY_BUNDLE_LISTENER;

    /** Bitmask for the wire format version bit (bit 0) in {@code flags}. */
    public static final short FLAG_VERSION_MASK = 1;

    /** Wire format version value (bit 0 = 0) representing the original format. */
    public static final short VERSION_ORIGINAL = 0;

    /** Wire format version value (bit 0 = 1) representing a newer format. */
    public static final short VERSION_NEW = 1;

    private static final short DEFAULT_FLAGS = VERSION_ORIGINAL;

    /** The serializable class name. */
    public static final String CLASS_NAME = "PropertyBundleListenerOperation";

    /** Component ID sentinel targeting the enclosing component that owns this listener. */
    public static final int SELF_COMPONENT_ID = PropertyBundleModifierOperation.SELF_COMPONENT_ID;

    private final short mFlags;
    private final int mComponentId;
    private final int @NonNull [] mPropertyKeys;
    private final @NonNull ArrayList<Operation> mOperations = new ArrayList<>();

    // The bundle that this operation listens to. For the current component, it is attached when
    // the component is inflated. For another component, it is found the first time this is applied.
    private @Nullable PropertyBundleModifierOperation mBundle;

    // True once the other component was looked for. It is looked for only once.
    private boolean mComponentSearched = false;

    /**
     * Creates a {@link PropertyBundleListenerOperation} with default flags.
     *
     * @param componentId the ID of the component to listen to, or {@link #SELF_COMPONENT_ID} for
     *     the component this operation belongs to
     * @param propertyKeys the keys of the properties to listen to
     */
    public PropertyBundleListenerOperation(int componentId, int @NonNull ... propertyKeys) {
        this(DEFAULT_FLAGS, componentId, propertyKeys);
    }

    /**
     * Creates a {@link PropertyBundleListenerOperation} with explicit flags.
     *
     * @param flags operation flags (bit 0 encodes the wire format version)
     * @param componentId the ID of the component to listen to, or {@link #SELF_COMPONENT_ID} for
     *     the component this operation belongs to
     * @param propertyKeys the keys of the properties to listen to
     */
    public PropertyBundleListenerOperation(
            short flags, int componentId, int @NonNull [] propertyKeys) {
        validateFlags(flags);
        validatePropertyKeys(propertyKeys);
        mFlags = flags;
        mComponentId = componentId;
        mPropertyKeys = propertyKeys.clone();
    }

    /** Returns the opcode for {@link PropertyBundleListenerOperation}. */
    public static int id() {
        return OP_CODE;
    }

    /** Returns the operation class name. */
    public static @NonNull String name() {
        return CLASS_NAME;
    }

    /** Returns the operation flags. */
    public short getFlags() {
        return mFlags;
    }

    /** Returns the ID of the component to listen to. */
    public int getComponentId() {
        return mComponentId;
    }

    /** Returns a copy of the property keys this operation listens to. */
    public int @NonNull [] getPropertyKeys() {
        return mPropertyKeys.clone();
    }

    @Override
    public @NonNull ArrayList<Operation> getList() {
        return mOperations;
    }

    /**
     * Starts listening to the bundle of the component this operation belongs to, if that is the
     * component to listen to.
     *
     * @param component the component this operation belongs to
     */
    void attachToComponent(@NonNull Component component) {
        if (mComponentId == SELF_COMPONENT_ID) {
            listenTo(component.getOrCreatePropertyBundle());
        }
    }

    private void listenTo(@NonNull PropertyBundleModifierOperation bundle) {
        if (mBundle != null && mBundle != bundle) {
            for (int key : mPropertyKeys) {
                mBundle.removeListener(key, this);
            }
        }
        mBundle = bundle;
        for (int key : mPropertyKeys) {
            bundle.addListener(key, this);
        }
    }

    /** Finds the bundle of another component, and starts listening to it. */
    private void findBundle(@NonNull RemoteContext context) {
        if (mComponentId == SELF_COMPONENT_ID || mComponentSearched) {
            return;
        }
        CoreDocument document = context.getDocument();
        if (document == null) {
            return;
        }
        mComponentSearched = true;
        Component component = document.getComponent(mComponentId);
        if (component != null) {
            listenTo(component.getOrCreatePropertyBundle());
        }
    }

    /**
     * Loads any inline {@link TextData} carried by nested actions when running outside the {@code
     * DATA} pass, and resolves the target component's property bundle if not yet attached.
     */
    @Override
    public void apply(@NonNull RemoteContext context) {
        // Nested actions may carry inline TextData (e.g. the string of a ValueStringChange or the
        // name of a HostAction). During ContextMode.DATA, CoreDocument.applyOperations immediately
        // recurses into getList(), so only apply TextData here when running outside the DATA pass
        // (such as inside CanvasOperations with FEATURE_DATA_PASS_CANVAS_OPS disabled).
        if (context.getMode() != RemoteContext.ContextMode.DATA) {
            for (int i = 0; i < mOperations.size(); i++) {
                Operation op = mOperations.get(i);
                if (op instanceof TextData) {
                    op.apply(context);
                    context.incrementOpCount();
                }
            }
        }
        if (mBundle == null) {
            findBundle(context);
        }
    }

    /** Runs any nested {@link ActionOperation}s when any listened property changes. */
    @Override
    public void onPropertyChanged(@NonNull RemoteContext context, int key, int value) {
        if (mOperations.isEmpty()) {
            return;
        }
        CoreDocument document = context.getDocument();
        if (document == null) {
            return;
        }
        // SELF_COMPONENT_ID listeners attach during inflate() and can fire before apply() runs
        // (for example, inside ImpulseProcess or CanvasOperations with FEATURE_DATA_PASS_CANVAS_OPS
        // disabled). Ensure inline TextData carried by nested actions is loaded before executing.
        for (int i = 0; i < mOperations.size(); i++) {
            Operation op = mOperations.get(i);
            if (op instanceof TextData) {
                TextData textData = (TextData) op;
                if (context.getText(textData.mTextId) == null) {
                    textData.apply(context);
                }
            }
        }
        for (int i = 0; i < mOperations.size(); i++) {
            Operation op = mOperations.get(i);
            if (op instanceof ActionOperation) {
                ((ActionOperation) op).runAction(context, document);
            }
        }
    }

    @Override
    public void write(@NonNull WireBuffer buffer) {
        apply(buffer, mFlags, mComponentId, mPropertyKeys);
    }

    @Override
    public @NonNull String deepToString(@NonNull String indent) {
        return (indent != null ? indent : "") + toString();
    }

    @Override
    public void serializeToString(int indent, @NonNull StringSerializer serializer) {
        serializer.append(
                indent,
                "PROPERTY_BUNDLE_LISTENER flags="
                        + mFlags
                        + " componentId="
                        + mComponentId
                        + " propertyKeys="
                        + Arrays.toString(mPropertyKeys));
        for (int i = 0; i < mOperations.size(); i++) {
            Operation op = mOperations.get(i);
            if (op instanceof ActionOperation) {
                ((ActionOperation) op).serializeToString(indent + 1, serializer);
            }
        }
    }

    @Override
    public void serialize(@NonNull MapSerializer serializer) {
        List<Integer> propertyKeys = new ArrayList<>(mPropertyKeys.length);
        for (int key : mPropertyKeys) {
            propertyKeys.add(key);
        }
        serializer
                .addTags(SerializeTags.EXPRESSION)
                .addType(CLASS_NAME)
                .add("flags", mFlags)
                .add("componentId", mComponentId)
                .add("propertyKeys", propertyKeys)
                .add("actions", mOperations);
    }

    @Override
    public @NonNull String toString() {
        return CLASS_NAME
                + "(flags="
                + mFlags
                + ", componentId="
                + mComponentId
                + ", propertyKeys="
                + Arrays.toString(mPropertyKeys)
                + ")";
    }

    private static void validateFlags(short flags) {
        int version = flags & FLAG_VERSION_MASK;
        if (version != VERSION_ORIGINAL) {
            throw new RuntimeException(
                    "Unsupported " + CLASS_NAME + " version: " + version);
        }
    }

    private static void validatePropertyKeys(int @NonNull [] propertyKeys) {
        if (propertyKeys.length == 0) {
            throw new IllegalArgumentException(
                    CLASS_NAME + " requires at least one property key");
        }
        if (propertyKeys.length > Limits.MAX_PROPERTY_BUNDLE_ENTRIES) {
            throw new IllegalArgumentException(
                    "Too many property listener keys: "
                            + propertyKeys.length
                            + " > "
                            + Limits.MAX_PROPERTY_BUNDLE_ENTRIES);
        }
    }

    /**
     * Populates {@code doc} with documentation for {@link PropertyBundleListenerOperation}.
     *
     * @param doc documentation builder
     */
    public static void documentation(@NonNull DocumentationBuilder doc) {
        doc.operation("Logic & Expressions Operations", OP_CODE, CLASS_NAME)
                .addedVersion(7)
                .description(
                        "Listen to one or more properties of a component's"
                                + " PropertyBundleModifierOperation and run nested actions when"
                                + " any of those properties change")
                .field(
                        SHORT,
                        "flags",
                        "Operation flags (bit 0 = wire format version: 0 for original, 1 for new)")
                .field(
                        INT,
                        "length",
                        "The number of integers provided in this operation (componentId plus"
                                + " propertyKeys)")
                .field(
                        INT,
                        "componentId",
                        "The ID of the component to listen to, or -1 for the current component")
                .field(
                        REPEATED_INT,
                        "propertyKeys",
                        "One or more property keys to listen to (length - 1 entries, at least 1)");
    }

    /**
     * Writes a {@link PropertyBundleListenerOperation} to {@code buffer} with default flags.
     *
     * @param buffer target wire buffer
     * @param componentId the ID of the component to listen to, or {@code -1} for the current
     *     component
     * @param propertyKeys the keys of the properties to listen to
     */
    public static void apply(
            @NonNull WireBuffer buffer, int componentId, int @NonNull ... propertyKeys) {
        apply(buffer, DEFAULT_FLAGS, componentId, propertyKeys);
    }

    /**
     * Writes a {@link PropertyBundleListenerOperation} to {@code buffer} with explicit flags.
     *
     * @param buffer target wire buffer
     * @param flags operation flags (bit 0 encodes the wire format version)
     * @param componentId the ID of the component to listen to, or {@code -1} for the current
     *     component
     * @param propertyKeys the keys of the properties to listen to
     */
    public static void apply(
            @NonNull WireBuffer buffer,
            short flags,
            int componentId,
            int @NonNull [] propertyKeys) {
        validateFlags(flags);
        validatePropertyKeys(propertyKeys);
        buffer.start(OP_CODE);
        buffer.writeShort(flags);
        buffer.writeInt(1 + propertyKeys.length);
        buffer.writeInt(componentId);
        for (int propertyKey : propertyKeys) {
            buffer.writeInt(propertyKey);
        }
    }

    /**
     * Reads a {@link PropertyBundleListenerOperation} from {@code buffer} and appends it to {@code
     * operations}.
     *
     * @param buffer source wire buffer
     * @param operations target operation list
     */
    public static void read(@NonNull WireBuffer buffer, @NonNull List<Operation> operations) {
        short flags = (short) buffer.readShort();
        validateFlags(flags);

        int length = buffer.readInt();
        if (length < 2 || length - 1 > Limits.MAX_PROPERTY_BUNDLE_ENTRIES) {
            throw new RuntimeException("Invalid " + CLASS_NAME + " length: " + length);
        }

        int componentId = buffer.readId();
        int keyCount = length - 1;
        int[] propertyKeys = new int[keyCount];
        for (int i = 0; i < keyCount; i++) {
            propertyKeys[i] = buffer.readInt();
        }

        operations.add(new PropertyBundleListenerOperation(flags, componentId, propertyKeys));
    }
}
