## Why This Happens

A class defines both a binary arithmetic/range operator method (such as `plus`, `minus`,
`times`, `div`, `rem`, `mod`, or `rangeTo`) and its corresponding `void`-returning
compound-assignment counterpart (`plusAssign`, `minusAssign`, `timesAssign`, `divAssign`,
`remAssign`, `modAssign`, or `rangeToAssign`).

In Kotlin, a mutable variable (`var x = ...`) calling `x += y` becomes a compile-time
ambiguity error if the type defines both `plus` and `plusAssign`, because the compiler
cannot choose between `x = x.plus(y)` and `x.plusAssign(y)`.

## Example

```java
// Defines both plus() and plusAssign(), making "x += y" ambiguous in Kotlin.
public final class Vector2D {
    @NonNull
    public Vector2D plus(@NonNull Vector2D other) { ... }

    public void plusAssign(@NonNull Vector2D other) { ... }
}
```

```java
// Immutable value type defines only plus(); mutable builder/type defines only plusAssign().
public final class Vector2D {
    @NonNull
    public Vector2D plus(@NonNull Vector2D other) { ... }
}
```

## How to Fix

- Keep only one of the pair:
  - For immutable value types, keep the binary method (`plus`, `minus`, etc.) and remove
    the mutating `*Assign` method (or rename the mutating method to a non-operator name
    such as `add`).
  - For mutable types, keep `*Assign` (or rename the non-mutating variant) so Kotlin
    compound assignments resolve unambiguously.

## Limitations

- This rule is enforced by Metalava without a dedicated section in the published Android
  API guidelines or the Kotlin-Java interop guide.
- Metalava skips methods with the Kotlin `operator` modifier before running this check,
  so a Kotlin class defining both `operator fun plus(...)` and `operator fun plusAssign(...)`
  is currently not caught by `UniqueKotlinOperator`; the check only catches Java methods
  or Kotlin methods lacking `operator`.
- Metalava does not verify that the binary method has `parameters.size == 1` before
  reporting `UniqueKotlinOperator` (so a zero-argument `plus()` alongside
  `plusAssign(x)` triggers a false positive), and still checks removed `modAssign` and
  nonexistent `rangeToAssign`.
