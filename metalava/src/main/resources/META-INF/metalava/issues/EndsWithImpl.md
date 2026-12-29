## Why This Happens

A public class or interface has a simple name ending with `Impl`.

An `Impl` suffix signals an internal implementation detail rather than a public
abstraction. Exposing implementation classes directly couples callers to a
concrete class hierarchy and makes it harder to evolve or replace the
implementation behind an interface or abstract type.

## Example

```java
// Exposes an internal implementation name in the public API.
public final class AudioRouterImpl implements AudioRouter {}
```

```java
// Keep implementation classes hidden and expose a clean public type or factory.
public interface AudioRouter {
    @NonNull
    static AudioRouter create(@NonNull Context context) { ... }
}
```

## How to Fix

- Hide the `*Impl` class from the public API (`@hide`, package-private, or
  `internal`) and expose instances through a factory method returning the
  public interface or abstract class.
- If the concrete class is genuinely part of the public API, give it a
  descriptive domain name without the `Impl` suffix (for example,
  `DefaultAudioRouter` or `AudioRouter`).

## Limitations

- Metalava checks only class simple names ending in the exact suffix `Impl`; it
  does not flag methods, fields, package names, or variants such as `Impl2`.
- Because class name checks short-circuit in order, a `StartWithUpper` or
  `AcronymName` violation on the same class hides `EndsWithImpl` until the
  earlier issue is fixed.
- Legacy platform packages (`android.opengl.*`, `android.renderscript.*`,
  `android.database.sqlite.*`, and `android.R.*`) are exempt.
