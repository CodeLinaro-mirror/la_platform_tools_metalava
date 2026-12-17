## Why This Happens

A public method name ends with `Enable` instead of `Enabled` (outside `android.opengl.*`).

Accessors and setters for boolean enabled states conventionally use the past participle
`Enabled` (for example, `isFeatureEnabled()` and `setFeatureEnabled(boolean)`), whereas
`setFeatureEnable(boolean)` or `getFeatureEnable()` reads unnaturally and is usually a
typo.

## Example

```java
// Uses "Enable" instead of "Enabled" in a state accessor/mutator.
public boolean isBluetoothEnable() { ... }
public void setBluetoothEnable(boolean enable) { ... }
```

```java
// Uses "Enabled" consistently for state accessors and mutators.
public boolean isBluetoothEnabled() { ... }
public void setBluetoothEnabled(boolean enabled) { ... }
```

## How to Fix

- Rename the method to end with `Enabled` (for example, `isBluetoothEnabled()`,
  `setBluetoothEnabled(boolean)`).
- If the method is an imperative action rather than a state accessor (for example,
  `enableBluetooth()`), place `enable` as a leading verb rather than a trailing suffix.

## Limitations

- This rule has no dedicated section in the published Android API guidelines.
- Despite its broad name, Metalava only checks `method.name.endsWith("Enable")` (with an
  exemption for `android.opengl.*`). It does not check other verb tenses or verify
  callback past-vs-present tense rules (such as `onClick` vs. `onClicked`).
