## Why This Happens

A public class or interface name ends with the plural suffix `Callbacks` instead
of the singular `Callback`.

Each instance of a callback interface or class represents a single callback
receiver (even if it defines multiple event methods), so Android API naming
conventions require the singular form.

## Example

```java
// Plural callback type name.
public interface ConnectionCallbacks {
    void onConnected();
    void onDisconnected();
}
```

```java
// Singular callback type name.
public interface ConnectionCallback {
    void onConnected();
    void onDisconnected();
}
```

## How to Fix

- Rename the type from `*Callbacks` to `*Callback` (for example,
  `ConnectionCallback`), and update registration methods accordingly.

## Limitations

- Metalava checks only class and interface names ending in `Callbacks`; it does
  not check plural `Listeners` or other plural callback suffixes.
- `android.speech.tts.SynthesisCallback` is explicitly allowlisted (though its
  name is singular).
