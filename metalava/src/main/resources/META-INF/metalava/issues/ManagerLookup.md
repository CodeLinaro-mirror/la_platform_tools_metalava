## Why This Happens

A public class whose simple name ends with `Manager` declares a method whose
return type references the manager class itself (directly or inside a generic,
array, wildcard, lambda, or type-parameter bound).

Android system service `*Manager` classes are obtained through
`Context.getSystemService(Class)` rather than through static `getInstance()` or
lookup methods on the manager itself, ensuring that every manager instance is
bound to the caller's `Context` (including user ID and attribution context).

## Example

```java
// Static lookup method bypasses Context.getSystemService().
public final class ThermalManager {
    @NonNull
    public static ThermalManager getInstance(@NonNull Context context) { ... }
}
```

```java
// Obtain the manager via Context.getSystemService(ThermalManager.class).
@SystemService(Context.THERMAL_SERVICE)
public final class ThermalManager {
    public int getCurrentStatus() { ... }
}
```

## How to Fix

- Remove static factory or lookup methods (such as `getInstance()`) on system
  service `*Manager` classes and instruct callers to use
  `Context.getSystemService(MyManager.class)`.
- If the class is an unbundled library manager (not a platform system service)
  that intentionally provides `getInstance()` or fluent methods returning
  itself, rename it to avoid the `*Manager` convention or suppress
  `ManagerLookup`.

## Relationship to API Guidelines and Limitations

- Metalava checks every class whose simple name ends with `Manager`, rather than
  checking `@SystemService`. As a result, library classes such as
  `WorkManager.getInstance()` or fluent instance methods returning the manager
  type trigger false positives, while non-`*Manager` system services are not
  checked.
- This check is not explicitly documented in the public Android API Guidelines.
