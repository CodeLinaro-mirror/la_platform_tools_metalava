## Why This Happens

A public API class exposes a non-`final` field (outside a hardcoded list of legacy
Android data-holder classes).

Mutable public fields prevent validation of incoming values, prevent thread-safe
synchronization or defensive copying, and lock the class's internal memory layout into
the binary ABI—making it impossible to change representation or intercept writes later
without breaking binary compatibility.

## Example

```java
// Exposes a mutable public field directly.
public final class DisplayConfig {
    public int refreshRateHz;
}
```

```java
// Encapsulates mutable state behind getter and setter methods (or makes it final).
public final class DisplayConfig {
    private int mRefreshRateHz;

    public int getRefreshRateHz() {
        return mRefreshRateHz;
    }

    public void setRefreshRateHz(int refreshRateHz) {
        mRefreshRateHz = refreshRateHz;
    }
}
```

## How to Fix

- Make the field `private` and expose it through getter and setter methods (or a Kotlin
  property), or construct immutable instances using a `Builder`.
- If the field is a compile-time or immutable constant, mark it `final` (and `static` if
  class-scoped).

## Limitations

- Metalava only flags non-`final` fields; `public final` bare instance fields are
  allowed by this check even though the broader Android API guidelines
  (`#fields-avoid-raw`) discourage exposing raw instance fields in favor of accessor
  methods.
- Fourteen legacy Android classes (such as `Notification`, `Configuration`, `Message`,
  and `PackageInfo`), `*LayoutParams` classes, and `android.util.Mutable*` classes are
  hardcoded as exempt for backwards compatibility.
