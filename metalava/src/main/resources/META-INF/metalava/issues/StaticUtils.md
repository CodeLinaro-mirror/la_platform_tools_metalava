## Why This Happens

A class whose public API consists solely of `static` methods or fields exposes an
implicit default constructor or a single `public` no-argument constructor.

Because static-only utility classes have no instance state, allowing callers to
instantiate or subclass them misrepresents their design and increases the API surface
unnecessarily.

## Example

```java
// Implicit public no-arg constructor lets callers instantiate a utility class.
public final class PathUtils {
    @NonNull
    public static String normalize(@NonNull String path) { ... }
}
```

```java
// Private constructor prevents instantiation.
public final class PathUtils {
    private PathUtils() {}

    @NonNull
    public static String normalize(@NonNull String path) { ... }
}
```

## How to Fix

- Add a `private` no-argument constructor to prevent instantiation and mark the class
  `final` (unless subclassing is intentionally supported).
- In Kotlin, prefer top-level functions (with `@file:JvmName`) instead of a static-only
  utility class when appropriate.

## Limitations

- Metalava only flags static-only classes that have an implicit constructor or exactly
  one `public` zero-argument constructor; static-only classes with parameterized,
  multiple, or `protected` constructors are not flagged.
- Non-instantiable classes whose only constructors should be hidden (such as a class
  constructed via a `Builder` that accidentally retained a default constructor alongside
  instance methods) are not caught by this check.
- `android.opengl.*` and `android.R*` classes are exempted.
