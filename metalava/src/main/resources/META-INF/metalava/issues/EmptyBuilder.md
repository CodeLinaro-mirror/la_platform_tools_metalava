## Why This Happens

A `*Builder` class declares `build` as its only public method, with no `set*`,
`add*`, or `clear*` configuration methods.

A builder with no optional properties adds boilerplate (`new Foo.Builder(a, b).build()`)
without providing any benefit over a direct public constructor on the built
class.

## Example

```java
// Builder has no setter methods beyond constructor arguments and build().
public final class Endpoint {
    public static final class Builder {
        public Builder(@NonNull String host, int port) { ... }

        @NonNull
        public Endpoint build() { ... }
    }
}
```

```java
// Expose a direct constructor when there are no optional properties to build.
public final class Endpoint {
    public Endpoint(@NonNull String host, int port) { ... }
}
```

## How to Fix

- Replace the empty builder with a public constructor on the built class (if
  there are no optional parameters and few required parameters).
- If the class is expected to gain optional parameters in future releases (for
  example, an extensible request or config object), suppress `EmptyBuilder` and
  note the future-extensibility rationale.

## Relationship to API Guidelines and Limitations

- The Android API Guidelines offer general advice to skip builders when a type
  has few required parameters and no optional parameters, rather than a
  standalone rule specifically about empty builders.
- Does not trigger if the builder is also missing a `build` method (which
  reports `MissingBuildMethod` instead).
- Builders that extend another class or implement an interface are skipped.
