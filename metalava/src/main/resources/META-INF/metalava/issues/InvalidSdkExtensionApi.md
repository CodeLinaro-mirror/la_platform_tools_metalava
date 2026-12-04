## Why This Happens

An `@SdkExtensionApi` annotation violates one of Metalava's SDK extension constraints:

- In source code, the `value` attribute is a numeric literal instead of a symbolic
  constant from `android.os.Build.VERSION_CODES` or `android.os.ext.SdkExtensions`.
- The resolved SDK floor is missing or invalid (must be a major Android SDK level `>= 30`
  and `< 10000`, excluding `32` / `S_V2`, which does not have its own SDK extension, as
  well as `Build.VERSION_CODES.CUR_DEVELOPMENT` and `Build.VERSION_CODES_FULL.*` minor
  version constants; or `SdkExtensions.AD_SERVICES` (`1000000`)).
- The floor contradicts an `@SdkExtensionApi` annotation on an enclosing class by either
  mixing `SdkExtensions.AD_SERVICES` (`1000000`) with a dessert-release floor, or
  specifying a lower floor than an enclosing class (a member cannot be available in older
  SDK extensions than its enclosing class).

## Example

```java
// Invalid: uses a numeric literal and specifies a lower floor than the enclosing class.
@SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
public final class ExtensionFeature {
    @SdkExtensionApi(30)
    public void run() { ... }
}
```

```java
// Valid: uses symbolic constants with a monotonically non-decreasing extension floor.
@SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
public final class ExtensionFeature {
    @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    public void run() { ... }
}
```

## How to Fix

- Pass a symbolic constant for a major Android SDK level from
  `android.os.Build.VERSION_CODES` (`>= 30` / `R` and `< 10000`, excluding `S_V2` and
  `CUR_DEVELOPMENT`; `Build.VERSION_CODES_FULL.*` minor version constants are rejected),
  or `android.os.ext.SdkExtensions.AD_SERVICES`, rather than an integer literal.
- Ensure nested classes and members do not mix `AD_SERVICES` with dessert-release floors
  and never declare a floor lower than an enclosing class's `@SdkExtensionApi` floor (or
  omit the redundant annotation if the member has the same floor as its enclosing class).

## Limitations

- This rule is enforced by Metalava for Android Mainline/SDK extension APIs and has no
  dedicated section in the published Android API guidelines.
- Checking that `@SdkExtensionApi` references a symbolic field constant rather than a
  literal only runs on source codebases (signature files only retain resolved integer
  values).
- Metalava validates structural floor constraints only; it cannot verify whether the
  annotated implementation is actually shipped and functional on the declared SDK
  extension floor.
