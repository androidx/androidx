# RemoteCompose Property System

A component can carry an arbitrary map of integer-keyed integer properties
(`MODIFIER_PROPERTY_BUNDLE`), and operations or expressions can read those
properties into `RemoteContext` integer variables (`PROPERTY_BUNDLE_LOOKUP`).
Each bundle entry stores an inline 32-bit signed integer directly on the wire
rather than a `RemoteContext` variable ID.

The property system is:
- **Component-scoped**: `PropertyBundleModifierOperation` attaches to a
  `Component` during inflation and is exposed via `Component.getPropertyBundle()`.
  Runtime code can also lazily attach an empty in-memory bundle (not serialized
  with the document) via `Component.getOrCreatePropertyBundle()`.
- **Inline integer entries**: each entry maps an integer `propertyId` directly
  to a 32-bit signed integer `value`, and runtime code can update entries in
  place via `PropertyBundleModifierOperation.setValue(propertyId, value)`.
- **Evaluated on apply**: `PropertyBundleLookupOperation` implements
  `ComponentData` and `VariableProvider` (not `VariableSupport`), loading the
  resolved integer (or `defaultValue`) via `context.loadInteger(mValueId, value)`
  when applied.
- **Experimental**: gated behind `PROFILE_ANDROIDX | PROFILE_EXPERIMENTAL` on
  API level 7+.

## Profiles

Both opcodes (95 and 96) require API level 7+ with `PROFILE_ANDROIDX | PROFILE_EXPERIMENTAL`
(`0x201`).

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
`setValue(propertyId, value)`. Replacing an existing key always succeeds; adding
a new key when the bundle already holds `MAX_PROPERTY_BUNDLE_ENTRIES` entries
returns `false` without throwing.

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

## Built-in property keys

`androidx.compose.remote.core.operations.layout.PropertyKeys` defines standard
keys used by core runtime consumers:

| Constant | ID | Meaning |
| :--- | :--- | :--- |
| `FOCUSED` | `1` | Component focus state (`0` unfocused, `1` focused). Used by `FocusManager`. |
| `PROPERTY_PRESSED` | `2` | Component pressed state (`1` while pressed, `0` otherwise). Maintained by `ClickModifierOperation2`. |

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

## Where it lives

| Area | Code |
| :--- | :--- |
| Operations & keys | `PropertyBundleModifierOperation` (opcode 95), `PropertyBundleLookupOperation` (opcode 96), `PropertyKeys` |
| Component attachment & binding | `Component` (`mPropertyBundle`, `getPropertyBundle`, `getOrCreatePropertyBundle`, `inflate`), `LayoutComponent.inflate`, `CoreDocument` (`initFromBuffer`, `nestContainers`, `finishInflation`) |
| Protocol, limits & schema | `Operations`, `RemoteComposeBuffer`, `Limits.MAX_PROPERTY_BUNDLE_ENTRIES`, `operations.json` (`reservedOpcodes`) |
| Creation | `PropertyBundleModifier`, `RecordingModifier.propertyBundle`, `RemoteComposeWriter` |
| Tests | `PropertyBundleModifierOperationTest`, `PropertyBundleLookupOperationTest`, `PropertyBundleModifierTest`, `PropertyBundleLookupWriterTest`, `BinaryRoundTripTest`, `LimitsTest`, `OperationsProfilesTest` |
