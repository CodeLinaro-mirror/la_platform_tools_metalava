## Why This Happens

A public class simple name, method name, or field name contains the substring
`Google` (case-insensitive).

Android APIs are designed to be open, platform-neutral, and independent of any
specific company, vendor, or branded service. Naming API symbols after Google
couples the API contract to a single vendor or product brand.

## Example

```java
// Public API names reference "Google".
public final class GoogleLocationConfig {
    public boolean isGooglePlayEnabled() { ... }
}
```

```java
// Use neutral, capability-oriented names instead.
public final class LocationConfig {
    public boolean isNetworkLocationEnabled() { ... }
}
```

## How to Fix

- Rename the class, method, or field using vendor-neutral, capability-based
  terminology.

## Limitations

- Metalava checks only class simple names, method names, and field names for the
  case-insensitive substring `"Google"`.
- It does not inspect package names, parameter names, constant string values,
  Javadoc comments, or other company, brand, and product names discouraged by
  the Android API Guidelines.
