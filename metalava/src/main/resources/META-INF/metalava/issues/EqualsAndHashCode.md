## Why This Happens

A class directly overrides either `equals(Object)` (or `equals(Any)` in
Kotlin-only targets) or `hashCode()`, but not both.

Java and Kotlin require that equal objects always produce the same hash code.
Overriding only one of `equals` or `hashCode` breaks hash-based collections such
as `HashMap`, `HashSet`, and `LinkedHashMap`, causing subtle lookup and
deduplication bugs.

## Example

```java
// Overrides equals() without overriding hashCode().
public final class Point {
    private final int mX;
    private final int mY;

    @Override
    public boolean equals(@Nullable Object other) {
        if (!(other instanceof Point)) return false;
        Point p = (Point) other;
        return mX == p.mX && mY == p.mY;
    }
}
```

```java
// Overrides both equals() and hashCode() consistently.
public final class Point {
    private final int mX;
    private final int mY;

    @Override
    public boolean equals(@Nullable Object other) {
        if (!(other instanceof Point)) return false;
        Point p = (Point) other;
        return mX == p.mX && mY == p.mY;
    }

    @Override
    public int hashCode() {
        return Objects.hash(mX, mY);
    }
}
```

## How to Fix

- Implement both `equals(Object)` and `hashCode()` together using the same set
  of significant fields (for example, via `Objects.equals` and `Objects.hash`).
- If value equality is not intended for the class, remove the partial override
  so both methods inherit reference identity from `Object`.

## Limitations

- Metalava checks only whether both `equals` and `hashCode` are declared on the
  class; it cannot inspect method bodies to verify that they satisfy the
  equality/hash-code contract, cover all relevant properties, or remain
  consistent with a superclass override.
