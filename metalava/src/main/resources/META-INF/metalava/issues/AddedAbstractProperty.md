## Why This Happens

A new `abstract` Kotlin property was added to an existing class or interface
that external callers can subclass or implement.

Existing Kotlin subclasses and interface implementations fail to compile because
they do not override the newly required property. (If the property cannot be
externally overridden, Metalava reports the hidden `AddedProperty` audit issue
instead; JVM binary compatibility of the generated abstract getter/setter is
checked separately under `AddedAbstractMethod`.)

## Example

```kotlin
// Previously released API
interface DataSource {
    val name: String
}
```

```kotlin
// Breaking: existing implementations of DataSource fail to compile.
interface DataSource {
    val name: String
    val priority: Int
}
```

```kotlin
// Compatible in Kotlin: provide a default getter (note JVM default caveats).
interface DataSource {
    val name: String
    val priority: Int
        get() = 0
}
```

## How to Fix

- Provide a default implementation for the property (or add it as an extension
  property or on a new subinterface) instead of adding an `abstract` property to
  an externally extensible type.

## Limitations

- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin property evolution.
- Note that adding a defaulted property to a Kotlin interface may still trigger
  `AddedAbstractMethod` on its generated getter method due to Metalava's current
  Kotlin interface default handling.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
