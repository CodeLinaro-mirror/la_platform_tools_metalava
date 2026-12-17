## Why This Happens

A matching `getFoo()` getter and `setFoo(T)` setter on the same class have the same
underlying type `T` but disagree on nullability (either at the top level or on nested
generic/array types).

In Kotlin, a Java getter/setter pair is synthesized as a single property only when both
accessors match in type and nullability. Mismatched nullability breaks Kotlin property
syntax and creates a confusing API where a caller cannot safely pass a value retrieved
from `getFoo()` back into `setFoo(...)`, or vice versa.

## Example

```java
// Getter returns @Nullable String, but setter only accepts @NonNull String.
@Nullable
public String getLabel() { ... }

public void setLabel(@NonNull String label) { ... }
```

```java
// Both getter and setter use matching @Nullable String (or both @NonNull).
@Nullable
public String getLabel() { ... }

public void setLabel(@Nullable String label) { ... }
```

## How to Fix

- Align the nullability annotations of the getter return type and setter parameter type
  (including any inner generic type arguments) so both are `@NonNull` or both are
  `@Nullable`.
- If `setFoo(null)` is intentionally used to clear a value while `getFoo()` returns a
  non-null default, consider providing an explicit `clearFoo()` method instead and
  making `setFoo(@NonNull T)` non-null.

## Limitations

- Due to an early-`return` bug in Metalava's class loop, if any `getFoo()`/`setFoo(...)`
  pair in a class has different erased types (for example, `int getFoo()` and
  `void setFoo(String)`), Metalava stops checking the remaining getter/setter pairs in
  that class.
- Metalava only compares `get*()` getters with single-parameter `set*(T)` setters
  (skipping Kotlin properties, whose accessors are guaranteed to match, and skipping
  `is*()` boolean accessors).
