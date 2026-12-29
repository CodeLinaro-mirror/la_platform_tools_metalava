## Why This Happens

A public class whose simple name ends with `Manager` exposes a visible
constructor.

In Android, `*Manager` classes typically represent system services obtained via
`Context.getSystemService(Class)` so the platform can manage per-`Context` user
identity, attribution tags, caching, and binder connections. Exposing a public
constructor bypasses `Context` scoping and prevents the system from controlling
instance lifecycle.

## Example

```java
// System service manager exposes a public constructor.
public final class ThermalManager {
    public ThermalManager(@NonNull Context context) {}
}
```

```java
// Hide the constructor and obtain the manager via Context.getSystemService().
@SystemService(Context.THERMAL_SERVICE)
public final class ThermalManager {
    ThermalManager(@NonNull Context context) {}
}
```

## How to Fix

- Make the constructor package-private or `private` (or `@hide` it) and register
  the manager as a `@SystemService` obtained through
  `Context.getSystemService(MyManager.class)`.
- If the class is a regular library class (not an Android system service) that
  callers legitimately construct directly, consider a more descriptive non-
  `*Manager` name or suppress `ManagerConstructor`.

## Relationship to API Guidelines and Limitations

- Metalava relies solely on the `*Manager` class-name suffix rather than
  `@SystemService`, so non-system-service library classes named `*Manager`
  trigger false positives while system services not ending in `Manager` (such as
  `JobScheduler` or `Vibrator`) are skipped.
- The public Android API Guidelines document that manager classes must be
  `final` (which Metalava does not currently check), but do not explicitly
  document `ManagerConstructor`.
