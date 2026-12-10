## Why This Happens

An existing API element changed its declared type incompatibly:

- A method changed its return type (including experimental abstract methods on a
  non-experimental abstract class or interface).
- A non-enum field changed its type.
- A Kotlin `typealias` changed its underlying aliased type.
- A generic class that previously had at least one type parameter changed its
  number of type parameters.

Because JVM method and field descriptors encode exact erased types, changing a
method return type or field type breaks compiled callers with `NoSuchMethodError`
or `NoSuchFieldError` at runtime and breaks source compilation. Changing a
generic parameter count or `typealias` target breaks source compilation (and
generic metadata). Note that changing a method's *parameter* types is detected
as removing the old signature (`RemovedMethod`).

## Example

```java
// Previously released API
public class Metrics {
    public int getLatencyMillis() {
        return 0;
    }
}
```

```java
// Breaking: changing the return type changes the JVM method descriptor.
public class Metrics {
    public long getLatencyMillis() {
        return 0L;
    }
}
```

```java
// Compatible: keep the original method and introduce a new API for the new type.
public class Metrics {
    /** @deprecated Use {@link #getLatencyDuration()} instead. */
    @Deprecated
    public int getLatencyMillis() {
        return (int) getLatencyDuration().toMillis();
    }

    @NonNull
    public Duration getLatencyDuration() {
        return Duration.ZERO;
    }
}
```

## How to Fix

- Restore the original return type, field type, `typealias` target, or class
  type-parameter count.
- To expose a different type, add a new method, field, or `typealias` (and
  optionally deprecate the original one).
- Note that replacing a concrete return type `T` with a type variable bounded by
  `T` (for example, `String` -> `T extends String`) is permitted by Metalava.

## Relationship to API Guidelines and Limitations

- Metalava intentionally classifies all `ChangedType` errors as both binary- and
  source-breaking, even when a specific change (such as a generic type argument
  or Kotlin `typealias` change) only breaks source compatibility.
- Conversely, Metalava does *not* report adding type parameters to a previously
  non-generic class (`0 -> N` type parameters) or tightening type-parameter
  bounds on an existing class, even though those changes can break source
  callers.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
