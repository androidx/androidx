# Kotlin DSL Patterns

Common usage patterns for creating RemoteCompose documents using the Kotlin DSL.

## Basic Layout
```kotlin
RemoteComposeContextAndroid(500, 500, "Demo", platform) {
    root {
        column(Modifier.fillMaxSize().padding(16f)) {
            text("Title", fontSize = 24f)
            box(Modifier.size(100f).background(Color.BLUE))
        }
    }
}
```

## State and Interactions
```kotlin
val count = addNamedInt("clickCount", 0)
column {
    text("Count: " + count)
    box(Modifier.size(50f).clickable(
        ValueIntegerChangeAction(count, count + 1)
    ))
}
```

## Text Input
`TextInputLayout` is a box whose content displays a string the user can edit; `EditableText` is the
common case, a `TextInputLayout` wrapping a `Text`. On players with text input support, tapping it
opens the platform editor over the text and writes edits back into the string on every keystroke,
so every binding on that string follows. `singleLine`, `filter` and `maxLength` constrain the
editor; `hint` is shown while the text is empty.
```kotlin
val name = remoteNamedText("name", "")
column {
    EditableText(
        text = name,
        modifier = Modifier.fillMaxWidth(),
        keyboardType = RcKeyboardType.Text,
        imeAction = RcImeAction.Done,
        singleLine = true,
        hint = remoteText("Your name"),
    )
    // Decorated field: the editor aligns with the Text bound to the edited string.
    TextInputLayout(text = name, modifier = Modifier.fillMaxWidth().border(1f, 8f, color)) {
        Row { Image(icon); Text(text = name) }
    }
    Text(text = "Hello " join name)
}
```
In the Compose creation API the same is written `RemoteBasicTextField(value = name, ...)` (modeled
on `BasicTextField`) or `RemoteTextInputLayout(value = name) { ... }` for decorated content (both
still internal, not yet public API); in
JSON, `"type": "editableText"` takes the keys of `text` plus `keyboardType`, `imeAction`,
`singleLine`, `commitOnDone`, `maxLength`, `filter` and `hint`, and `"type": "textInput"` takes the
same options with explicit `children`.

## Canvas Drawing
```kotlin
canvas(Modifier.fillMaxWidth().height(200f)) {
    painter.setColor(Color.RED).setStrokeWidth(5f).commit()
    drawLine(0f, 0f, ComponentWidth(), ComponentHeight())
}
```

## Responsive Sizing
```kotlin
row(Modifier.fillMaxWidth()) {
    box(Modifier.horizontalWeight(1f).background(Color.GRAY))
    box(Modifier.horizontalWeight(2f).background(Color.BLUE))
}
```
