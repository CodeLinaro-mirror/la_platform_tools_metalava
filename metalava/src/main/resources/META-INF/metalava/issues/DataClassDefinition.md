## Why This Happens

A public API exposes a Kotlin `data class`.

Kotlin `data class` declarations automatically generate `copy(...)` and positional
`componentN()` methods whose signatures mirror the exact primary constructor parameter
list. Adding, removing, or reordering constructor parameters in a future release breaks
binary compatibility (changing `copy` and `componentN` signatures) and breaks source
compatibility for destructuring callers—even if default values are provided.

## Example

```kotlin
// Exposing a data class locks the constructor shape into copy() and componentN().
data class Point(val x: Int, val y: Int)
```

```kotlin
// Regular class with explicit equals(), hashCode(), and toString() can evolve safely.
class Point(val x: Int, val y: Int) {
    override fun equals(other: Any?): Boolean = other is Point && x == other.x && y == other.y
    override fun hashCode(): Int = 31 * x + y
    override fun toString(): String = "Point(x=$x, y=$y)"
}
```

## How to Fix

- Remove the `data` modifier from public API classes and implement `equals()`,
  `hashCode()`, and `toString()` explicitly.
- If optional parameters or future properties are anticipated, use a `Builder` or
  explicit overloaded constructors/factory methods rather than generated `copy()`.

## Limitations

- Although the Android API guidelines strongly advise against exposing `data class` in
  public Kotlin APIs, Metalava defaults this issue to `hidden`; projects must opt in
  (for example, with `--warning DataClassDefinition` or `--error DataClassDefinition`)
  to enforce it.
- Kotlin `data object` declarations (which do not generate `copy()` or `componentN()`)
  are properly excluded from this check.
