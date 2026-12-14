## Why This Happens

A public class or interface name ends with `Observer`.

Metalava warns on `*Observer` type names to encourage consistent `*Callback`
naming across Android APIs rather than mixing `Observer`, `Callback`, and
`Listener` terminology for event notification types.

## Example

```java
// Uses *Observer instead of *Callback.
public interface NetworkStateObserver {
    void onNetworkStateChanged(boolean connected);
}
```

```java
// Uses consistent *Callback naming.
public interface NetworkStateCallback {
    void onNetworkStateChanged(boolean connected);
}
```

## How to Fix

- Rename `*Observer` to `*Callback` (or `*Listener` if matching existing
  conventions in the surrounding API).
- If `*Observer` is an intentional, established domain term in your library (for
  example, matching `LifecycleObserver` or `ContentObserver`), suppress
  `CallbackName`.

## Relationship to API Guidelines and Limitations

- This rule is not documented in the public Android API Guidelines, which
  themselves reference existing `*Observer` types such as `LifecycleObserver`.
- Metalava checks only the exact suffix `Observer` and does not validate other
  callback naming variants.
