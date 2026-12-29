## Why This Happens

A `*Builder` class (directly extending `java.lang.Object` and implementing no
interfaces) is not declared `final`, or (when nested inside an enclosing class)
is not declared `static`.

A non-`static` inner builder requires an existing enclosing class instance just
to construct a new instance, defeating the purpose of a builder. Marking
builders `final` prevents fragile external subclassing of builder state and
chaining return types.

## Example

```java
// Nested builder is neither static nor final.
public final class Request {
    public class Builder {
        @NonNull
        public Request build() { ... }
    }
}
```

```java
// Nested builder is both static and final.
public final class Request {
    public static final class Builder {
        @NonNull
        public Request build() { ... }
    }
}
```

## How to Fix

- Declare nested builders `public static final class Builder` in Java (in
  Kotlin, nested classes are `static` and `final` by default; avoid `inner` or
  `open`).
- If you are implementing an extensible generic base builder
  (`public abstract static class Builder<T extends Builder<T>>`) for a class
  hierarchy, suppress `StaticFinalBuilder` on the base builder.

## Relationship to API Guidelines and Limitations

- **Divergence from `#builders-return-builder`:** The Android API Guidelines
  explicitly permit an `abstract` generic base builder
  (`public abstract class Builder<T extends Builder<T>>`) for extensible class
  hierarchies, yet Metalava flags it with `StaticFinalBuilder`.
- **Skipped builder subclasses:** Metalava's `checkBuilder` skips any `*Builder`
  class that extends a superclass other than `java.lang.Object` or implements
  any interface, so non-`final` concrete subclasses of a base builder are not
  checked.
