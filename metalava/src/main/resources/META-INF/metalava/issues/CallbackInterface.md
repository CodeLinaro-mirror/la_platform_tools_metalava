## Why This Happens

A public interface has a simple name ending with `Callback`.

This issue is **obsolete** and defaults to `HIDDEN`. It was originally created
before Java 8 `default` interface methods were available on Android, when
multi-method callbacks had to be `abstract` classes so new optional methods
could be added in future API levels without breaking existing implementations.

## Example

```java
// Flagged only if this obsolete check is explicitly enabled; this is now the
// recommended pattern in current Android API Guidelines.
public interface PlaybackCallback {
    default void onStarted() {}
    default void onStopped() {}
}
```

```java
// Abstract class form that this legacy check used to require.
public abstract class PlaybackCallback {
    public void onStarted() {}
    public void onStopped() {}
}
```

## How to Fix

- Do **not** convert a `*Callback` interface to an `abstract` class solely to
  satisfy this legacy check.
- Leave `CallbackInterface` hidden/disabled (remove any `--warning` or `--error`
  override that enables it in your build configuration).
- Prefer an `interface` with `default` methods for multi-method callbacks
  (unless the callback genuinely needs to hold instance state).

## Relationship to API Guidelines and Limitations

- **Reversed by current guidelines:** The Android API Guidelines now explicitly
  prefer `interface` (with `default` methods for multi-method callbacks) over
  `abstract class`, the exact opposite of what `CallbackInterface` advises.
- Because the check is `HIDDEN` by default, it only triggers if a build
  explicitly enables `CallbackInterface`.
- `android.speech.tts.SynthesisCallback` is explicitly exempt.
