# RemoteCompose Property System

A component can carry an arbitrary map of integer-keyed integer properties
(`MODIFIER_PROPERTY_BUNDLE`), operations or expressions can read those
properties into `RemoteContext` integer variables (`PROPERTY_BUNDLE_LOOKUP`),
and listeners can react to changes on one or more properties by running nested
actions (`PROPERTY_BUNDLE_LISTENER`). Each bundle entry stores an inline 32-bit
signed integer directly on the wire rather than a `RemoteContext` variable ID.

The property system is:
- **Component-scoped**: `PropertyBundleModifierOperation` attaches to a
  `Component` during inflation and is exposed via `Component.getPropertyBundle()`.
  Runtime code can also lazily attach an empty in-memory bundle (not serialized
  with the document) via `Component.getOrCreatePropertyBundle()`.
- **Inline integer entries**: each entry maps an integer `propertyId` directly
  to a 32-bit signed integer `value`, and runtime code can update entries in
  place via `PropertyBundleModifierOperation.setValue(context, propertyId, value)`,
  which also notifies registered `PropertyListener`s.
- **Evaluated on apply**: `PropertyBundleLookupOperation` implements
  `ComponentData` and `VariableProvider` (not `VariableSupport`), loading the
  resolved integer (or `defaultValue`) via `context.loadInteger(mValueId, value)`
  when applied.
- **Reactive listeners**: `PropertyBundleListenerOperation` is a
  `ModifierOperation` and `Container` (terminated by `ContainerEnd`)
  implementing `PropertyListener`. It attaches to a component as a modifier,
  subscribes to one or more property keys of that component (or another
  component by ID), and runs its nested `ActionOperation`s whenever any of those
  properties change.
- **Experimental**: gated behind `PROFILE_ANDROIDX | PROFILE_EXPERIMENTAL` on
  API level 7+.

## Profiles

All three opcodes (95, 96, and 98) require API level 7+ with
`PROFILE_ANDROIDX | PROFILE_EXPERIMENTAL` (`0x201`).

## Wire format

### `MODIFIER_PROPERTY_BUNDLE` (opcode 95)

```
+--------+---------+----------+----------------+-------+-----------------------------+
| 0x5F   | version | bundleId | parentBundleId | count | count * (propertyId, value) |
| 1 byte |  4B int |  4B int  |     4B int     | 4B int|     count * (4B + 4B)       |
+--------+---------+----------+----------------+-------+-----------------------------+
```

| Field | Reader | Meaning |
| :--- | :--- | :--- |
| `version` | `readInt()` | Must be `0`; any other value throws `RuntimeException`. |
| `bundleId` | `readInt()` | Bundle ID metadata (not remapped by Loom macros). |
| `parentBundleId` | `readInt()` | Parent bundle ID metadata, reserved for inheritance (not remapped). |
| `count` | `readInt()` | Entry count in `0..Limits.MAX_PROPERTY_BUNDLE_ENTRIES` (`256`); out-of-range throws `RuntimeException`. |
| `propertyId` | `readInt()` | Domain-defined or built-in (`PropertyKeys`) property key (not remapped). |
| `value` | `readInt()` | Inline 32-bit signed integer property value (not remapped by Loom macros). |

Entries are stored in a `LinkedHashMap<Integer, Integer>` in wire order; if a
`propertyId` repeats within a bundle, the later entry overwrites the earlier
one. The `PropertyBundleModifierOperation` constructor and static `apply(...)`
writer throw `IllegalArgumentException` if parallel arrays differ in length or
exceed `MAX_PROPERTY_BUNDLE_ENTRIES`.

At runtime, entries are queried with `hasProperty(propertyId)`,
`getValue(propertyId)` (nullable `Integer`), and
`getValue(propertyId, defaultValue)`, and mutated with
`setValue(context, propertyId, value)`.
Replacing an existing key always succeeds; adding a new key when the bundle
already holds `MAX_PROPERTY_BUNDLE_ENTRIES` entries returns `false` without
throwing. Listeners are registered per property key via
`addListener(propertyId, listener)` (deduplicated per key) and
`removeListener(propertyId, listener)`.

### `PROPERTY_BUNDLE_LOOKUP` (opcode 96)

```
+--------+---------+---------+-------------+------------+--------------+
| 0x60   | version | valueId | componentId | propertyId | defaultValue |
| 1 byte |  4B int |  4B id  |    4B id    |   4B int   |    4B int    |
+--------+---------+---------+-------------+------------+--------------+
```

| Field | Reader | Meaning |
| :--- | :--- | :--- |
| `version` | `readInt()` | Must be `0`; any other value throws `RuntimeException`. |
| `valueId` | `declareId()` | Destination integer variable ID written into `RemoteContext` (allocated/remapped per macro expansion). |
| `componentId` | `readId()` | Target component ID, or `-1` (`SELF_COMPONENT_ID`) for the enclosing component (unmapped IDs such as `-1` pass through macro remapping unchanged). |
| `propertyId` | `readInt()` | Property key to look up (not remapped). |
| `defaultValue` | `readInt()` | Fallback integer loaded when the target component, bundle, or key is absent. |

### `PROPERTY_BUNDLE_LISTENER` (opcode 98)

```
+--------+--------+--------+-------------+----------------------------+-------------------+---------------+
| 0x62   | flags  | length | componentId | (length - 1) * propertyKey | nested actions... | CONTAINER_END |
| 1 byte | 2B sh. | 4B int |    4B id    |    (length - 1) * 4B int   |  ActionOperations |    1 byte     |
+--------+--------+--------+-------------+----------------------------+-------------------+---------------+
```

| Field | Reader | Meaning |
| :--- | :--- | :--- |
| `flags` | `(short) readShort()` | 16-bit flags. Bit 0 (`FLAG_VERSION_MASK = 1`) encodes the wire format version (`0` = `VERSION_ORIGINAL`, `1` = `VERSION_NEW`). Any flags value with `(flags & 1) != 0` throws `RuntimeException`. |
| `length` | `readInt()` | Total number of 32-bit integers provided in this operation (`1 + propertyKeys.length`, counting `componentId` plus all `propertyKey`s). Must be in `2..Limits.MAX_PROPERTY_BUNDLE_ENTRIES + 1` (`2..257`, i.e., at least one property key); out-of-range throws `RuntimeException`. |
| `componentId` | `readId()` | Target component ID, or `-1` (`SELF_COMPONENT_ID`) for the enclosing component (unmapped IDs such as `-1` pass through macro remapping unchanged). |
| `propertyKeys` | `(length - 1) * readInt()` | One or more property keys to listen to (not remapped). The listener triggers when any of these properties change. |

In the wire stream, `PROPERTY_BUNDLE_LISTENER` is a modifier `Container`
emitted in a component's modifier list (before `LAYOUT_CONTENT`) whose body
holds nested `ActionOperation`s and is terminated by `CONTAINER_END`. The
`PropertyBundleListenerOperation` constructors and static `apply(...)` writers
throw `RuntimeException` if bit 0 of `flags` is non-zero and
`IllegalArgumentException` if `propertyKeys` is empty or exceeds
`Limits.MAX_PROPERTY_BUNDLE_ENTRIES`.

## Built-in property keys

`androidx.compose.remote.core.operations.layout.PropertyKeys` defines standard
keys used by core runtime consumers:

| Constant | ID | Meaning |
| :--- | :--- | :--- |
| `FOCUSED` | `1` | Component focus state (`0` unfocused, `1` focused). Used by `FocusManager`. |
| `PROPERTY_PRESSED` | `2` | Component pressed state (`1` while pressed, `0` otherwise). Maintained by `ClickModifierOperation2`. |
| `CAN_FOCUS` | `34` | Whether a component can receive focus (`0` false, `1` true). Used by `FocusManager`. |
| `FOCUS_NEXT_ID`..`FOCUS_DOWN_ID` | `35`..`40` | Custom directional focus target component IDs (`NEXT`, `PREVIOUS`, `LEFT`, `RIGHT`, `UP`, `DOWN`), or `FocusManager.FOCUS_CANCEL_ID` (`Integer.MIN_VALUE`) to cancel focus movement. |
| `FOCUS_ON_ENTER_ANY_ID`..`FOCUS_ON_ENTER_EXIT_ID` | `41`..`49` | Custom `onEnter` target component IDs (`ANY`, `NEXT`, `PREVIOUS`, `LEFT`, `RIGHT`, `UP`, `DOWN`, `ENTER`, `EXIT`), or `Integer.MIN_VALUE` (`FOCUS_CANCEL_ID`) to cancel entry. When `FOCUS_ON_ENTER_ANY_ID` is present, direction-specific keys are ignored. |
| `FOCUS_ON_EXIT_ANY_ID`..`FOCUS_ON_EXIT_EXIT_ID` | `50`..`58` | Custom `onExit` target component IDs (`ANY`, `NEXT`, `PREVIOUS`, `LEFT`, `RIGHT`, `UP`, `DOWN`, `ENTER`, `EXIT`), or `Integer.MIN_VALUE` (`FOCUS_CANCEL_ID`) to cancel exit. When `FOCUS_ON_EXIT_ANY_ID` is present, direction-specific keys are ignored. |

## Inflation and playback

### Attachment and self-binding

`PropertyBundleModifierOperation.apply` is a no-op; wiring happens when
`inflate()` runs during `CoreDocument.expandMacros` (via `nestContainers` with
component logic enabled) and `CoreDocument.finishInflation`:

- **Attachment**: `Component.inflate` and `LayoutComponent.inflate` reset
  `mPropertyBundle` and assign any `PropertyBundleModifierOperation` to
  `Component.mPropertyBundle` (on a `LayoutComponent`, the operation also moves
  into `mComponentModifiers`). If a component has multiple bundle modifiers, the
  last one wins. `CoreDocument.finishInflation` also calls
  `mFocusManager.setHasFocusableContent(true)` (via `CoreDocument.initFromBuffer`)
  when any inflated component's bundle contains `PropertyKeys.FOCUSED`, so focus
  queries short-circuit on documents without focusable content.
- **Lazy creation**: `Component.getOrCreatePropertyBundle()` returns the
  attached bundle or creates and attaches an empty one (`bundleId = 0`,
  `parentBundleId = 0`). Lazily created bundles are not added to
  `Component.mList`, so they are not written with the document (and do not flip
  `FocusManager`'s `hasFocusableContent` flag on their own).
- **Hoisting**: `PropertyBundleLookupOperation` implements `ComponentData`, so
  `LayoutComponent.inflate` lifts it out of `LayoutComponentContent` to the
  front of `LayoutComponent.mList`, ahead of `mComponentModifiers` and child
  components.
- **Self-binding**: `SELF_COMPONENT_ID` (`-1`) is bound structurally during
  `inflate()` rather than from `RemoteComposeBuffer`'s last component ID at
  write time, so lookups emitted after nested children still bind to their
  enclosing component. Because `LayoutComponentContent` is inflated before its
  owning `LayoutComponent`, `LayoutComponent.inflate` rebinds lookups matching
  either `-1` or `mContent.getComponentId()` to `getComponentId()`, leaving
  explicit target IDs untouched.
- **Listener attachment**: `LayoutComponent.inflate` moves
  `PropertyBundleListenerOperation` into `mComponentModifiers` along with all
  other `ModifierOperation`s, resolves `mPropertyBundle` from any declared
  `PropertyBundleModifierOperation` in `mComponentModifiers`, and then calls
  `PropertyBundleListenerOperation.attachToComponent(this)` for every listener
  modifier in `mComponentModifiers`. On non-`LayoutComponent` `Component`s,
  `Component.inflate` attaches direct `PropertyBundleListenerOperation`s from
  `mList` via `attachPropertyBundleListeners()` (which `LayoutComponentContent`
  and `CanvasContent` override to no-op). Listeners targeting
  `SELF_COMPONENT_ID` lazily call `getOrCreatePropertyBundle()` and register
  themselves for every key in `mPropertyKeys`; `LayoutComponentContent` and
  `CanvasContent` delegate `getPropertyBundle()` and
  `getOrCreatePropertyBundle()` to their enclosing layout. Listeners targeting
  another component (`componentId != SELF_COMPONENT_ID`) resolve
  `document.getComponent(mComponentId)` once on their first `apply(context)`
  (invoked via `ComponentModifiers.apply(context)` during the `DATA` pass) and
  attach to that component's bundle.

### Resolution and updates

`PropertyBundleLookupOperation.apply(context)`:
1. Looks up `document.getComponent(mComponentId)` when `context.getDocument()`
   is non-null, falling back to `context.mLastComponent` when `mComponentId` is
   `SELF_COMPONENT_ID` or matches `context.mLastComponent.getComponentId()`.
2. Unwraps `LayoutComponentContent` and `CanvasContent` to `getParent()`, so
   lookups inside a layout or canvas content block read the parent component's
   bundle.
3. Reads `bundle.getValue(mPropertyId, mDefaultValue)` (or `mDefaultValue` when
   the component or bundle is absent) and calls
   `context.loadInteger(mValueId, value)`.

Because `PropertyBundleLookupOperation` does not implement `VariableSupport`, it
does not register upstream listeners or update during
`CoreDocument.updateVariables`. Instead, `apply(context)` runs:
- During `CoreDocument.initializeContext` (`applyDataOperations` ->
  `applyOperations`).
- On each paint of a `LayoutComponent` in `internalPaintingComponent`, which
  re-applies `ComponentData` operations in `mList` before painting modifiers
  (`CanvasLayout` handles its own operations separately in `handleOperations`).

In `RemoteComposeState.updateInteger`, a write from `loadInteger` is applied
only if `mValueId` is not marked overridden (`mIntegerOverride[mValueId]`) and
the value differs from the cached integer. When it changes, `RemoteComposeState`
mirrors the value to both `mIntegerMap` and `mFloatMap` and notifies downstream
listeners (`updateListeners(mValueId)`). A lookup's `valueId` can therefore also
drive float modifiers and expressions via `writer.asFloatId(...)`.

### Listener notifications

`PropertyBundleModifierOperation.setValue(context, propertyId, value)` notifies
listeners registered for `propertyId` via
`PropertyListener.onPropertyChanged(context, key, value)` whenever the stored
value changes (or when the property is set for the first time). Setting a
property to the value it already holds does not notify listeners.

- **Generation guard and mid-dispatch removal**: each property key tracks a
  mutation generation counter. If a listener mutates the same property during
  dispatch, the nested notification runs with the latest value and the outer
  dispatch loop stops so sibling listeners do not also run with stale values;
  listeners removed mid-dispatch are skipped.
- **No initial trigger & inline `TextData`**:
  `PropertyBundleListenerOperation.apply(context)` loads any inline `TextData`
  carried by nested actions (e.g. `ValueStringChange` or named `HostAction`)
  when `ComponentModifiers.apply(context)` runs in the `DATA` pass and resolves
  the target bundle; `onPropertyChanged` also ensures inline `TextData` is
  loaded before executing nested `ActionOperation`s in case a
  `SELF_COMPONENT_ID` listener fires before `apply()`. Nested actions run only
  when a listened property actually changes.

## Creating documents

### Attaching bundles

`RecordingModifier.propertyBundle(bundleId, parentBundleId, int[] propertyIds, int[] values)`
wraps `PropertyBundleModifier`, which forwards inline `int[]` values directly to
`RemoteComposeWriter.addPropertyBundleModifierOperation(...)` (and the matching
`RemoteComposeBuffer` method).

### Looking up properties

| `RemoteComposeWriter` method | Target | Output |
| :--- | :--- | :--- |
| `addPropertyBundleLookup(propertyId, defaultValue)` | Enclosing (`-1`) | Allocates `valueId`, returns `valueId + 0x100000000L` |
| `addPropertyBundleLookup(componentId, propertyId, defaultValue)` | `componentId` | Allocates `valueId`, returns `valueId + 0x100000000L` |
| `addPropertyBundleLookupOperation(valueId, propertyId, defaultValue)` | Enclosing (`-1`) | Writes into caller-supplied raw `valueId` (e.g. `writer.nextId()`) |
| `addPropertyBundleLookupOperation(valueId, componentId, propertyId, defaultValue)` | `componentId` | Writes into caller-supplied raw `valueId` |

Pre-allocating `val id = writer.nextId()` lets a component's own modifiers
reference a property looked up inside its content block (since `inflate()`
hoists `ComponentData` ahead of `mComponentModifiers`):

```kotlin
val selfHeight = writer.nextId()

writer.box(
    RecordingModifier()
        .componentId(10)
        .propertyBundle(
            bundleId = 1,
            parentBundleId = 0,
            propertyIds = intArrayOf(PROP_WIDTH, PROP_HEIGHT),
            values = intArrayOf(240, 160),
        )
        .height(writer.asFloatId(selfHeight.toLong())),
    BoxLayout.START,
    BoxLayout.CENTER,
) {
    writer.addPropertyBundleLookupOperation(selfHeight, PROP_HEIGHT, 80)
    val childWidth = writer.addPropertyBundleLookup(10, PROP_WIDTH, 200)
    writer.box(RecordingModifier().width(writer.asFloatId(childWidth))) {}
}
```

### Listening to properties

| `RecordingModifier` method | Target | Keys |
| :--- | :--- | :--- |
| `propertyListener(propertyKey, actions...)` | Enclosing (`-1`) | Single `propertyKey` |
| `propertyListener(componentId, propertyKey, actions...)` | `componentId` | Single `propertyKey` |
| `propertyListener(propertyKeys, actions...)` | Enclosing (`-1`) | Multiple `int[] propertyKeys` |
| `propertyListener(componentId, propertyKeys, actions...)` | `componentId` | Multiple `int[] propertyKeys` |

Each method adds a `PropertyBundleListenerModifier`, which writes
`PROPERTY_BUNDLE_LISTENER` via `RemoteComposeWriter.addPropertyBundleListenerOperation(...)`,
all provided `Action`s, and the closing `CONTAINER_END`. In the Kotlin DSL,
`Modifier.propertyListener` accepts vararg property keys, an optional target
`RcComponentId`, and an `onChange` action block:

```kotlin
val count = remoteInteger(0)
Box(
    modifier =
        Modifier.size(200f)
            .onClick {}
            .propertyListener(PropertyKeys.PROPERTY_PRESSED) {
                setValue(count, count + 1)
            }
) {}
```

## Where it lives

| Area | Code |
| :--- | :--- |
| Operations & keys | `PropertyBundleModifierOperation` (opcode 95), `PropertyBundleLookupOperation` (opcode 96), `PropertyBundleListenerOperation` (opcode 98), `PropertyListener`, `PropertyKeys` |
| Component attachment & binding | `Component` (`mPropertyBundle`, `getPropertyBundle`, `getOrCreatePropertyBundle`, `attachPropertyBundleListeners`, `inflate`), `LayoutComponent.inflate`, `LayoutComponentContent`, `CanvasContent`, `ClickModifierOperation2`, `CoreDocument` (`initFromBuffer`, `nestContainers`, `finishInflation`) |
| Protocol, limits & schema | `Operations`, `RemoteComposeBuffer`, `Limits.MAX_PROPERTY_BUNDLE_ENTRIES`, `operations.json` |
| Creation | `PropertyBundleModifier`, `PropertyBundleListenerModifier`, `RecordingModifier.propertyBundle`, `RecordingModifier.propertyListener`, `RemoteComposeWriter`, `Modifier.propertyListener` |
| Tests | `PropertyBundleModifierOperationTest`, `PropertyBundleLookupOperationTest`, `PropertyBundleListenerOperationTest`, `PropertyBundleModifierTest`, `PropertyBundleLookupWriterTest`, `PropertyBundleListenerWriterTest`, `ClickModifierPressedPropertyTest`, `FocusManagerTest`, `BinaryRoundTripTest`, `LimitsTest`, `OperationsProfilesTest` |
