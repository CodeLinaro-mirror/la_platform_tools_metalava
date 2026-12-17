## Why This Happens

A class exposes both a `static get*Instance()` factory method and one or more visible
constructors.

Exposing both a singleton accessor (`getInstance()`) and a public or protected
constructor creates confusion about instance lifecycle and allows callers to bypass
singleton management or caching guarantees.

## Example

```java
// Exposes both getInstance() and a public constructor.
public final class TokenCache {
    public TokenCache() {}

    @NonNull
    public static TokenCache getInstance() { ... }
}
```

```java
// Hides the constructor so callers obtain instances consistently via getInstance().
public final class TokenCache {
    private TokenCache() {}

    @NonNull
    public static TokenCache getInstance() { ... }
}
```

## How to Fix

- Make the constructor `private` (or package-private/`@hide`) if callers should obtain
  instances exclusively through `getInstance()`.
- Alternatively, if callers should create independent instances directly, remove the
  `get*Instance()` factory method or rename it to reflect its semantics (for example,
  `createDefault()`).
- When designing new singleton APIs, note that the Android API guidelines prefer
  injectable/abstracted singletons (for testability) over concrete static singletons.

## Limitations

- Metalava only checks whether a class has both a visible constructor and a `static`
  method matching `get*Instance`; it does not enforce the broader `#classes-single-instance`
  guideline against concrete `getInstance()` singletons with private constructors or
  Kotlin `object` singletons.
- Because the check requires `modifiers.isStatic`, Kotlin `companion object` methods such
  as `fun getInstance()` that lack `@JvmStatic` are not detected.
- Classes that legitimately offer both a shared default (`getDefaultInstance()`) and a
  public constructor for custom instances can trigger false positives.
- Metalava cannot verify at runtime whether `getInstance()` returns the same instance on
  repeated calls.
