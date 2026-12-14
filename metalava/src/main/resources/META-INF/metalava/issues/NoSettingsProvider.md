## Why This Happens

A `static final String` field is added to `android.provider.Settings.Global`,
`android.provider.Settings.Secure`, or `android.provider.Settings.System`.

The Android Settings provider exposes untyped string key-value pairs that bypass
proper permission modeling, input validation, caching, and deprecation controls.
New platform settings should instead be exposed as typed getter and setter
methods on the relevant domain `*Manager` class (for example, `AudioManager` or
`DisplayManager`).

## Example

```java
// Adds a new untyped Settings.Secure key.
public static final String ADAPTIVE_BRIGHTNESS_MODE =
        "adaptive_brightness_mode";
```

```java
// Expose typed methods with explicit permissions on the relevant Manager class.
public final class DisplayManager {
    @RequiresPermission(Manifest.permission.WRITE_SETTINGS)
    public void setAdaptiveBrightnessEnabled(boolean enabled) { ... }

    public boolean isAdaptiveBrightnessEnabled() { ... }
}
```

## How to Fix

- Expose the setting through typed getter/setter methods (and callbacks if
  observable) on the appropriate domain `*Manager` class instead of adding a new
  `Settings` provider key.

## Relationship to API Guidelines and Limitations

- **Default severity divergence:** Although the Android API Guidelines strongly
  prohibit adding new settings provider keys, `NoSettingsProvider` defaults to
  `Severity.HIDDEN` in Metalava. Platform builds must explicitly enable it (for
  example, `--error NoSettingsProvider`) to enforce the rule.
- Metalava flags every `static final String` field on `Settings.Global`,
  `Settings.Secure`, and `Settings.System` without inspecting whether a
  corresponding manager API exists or whether the field is a non-key constant.
