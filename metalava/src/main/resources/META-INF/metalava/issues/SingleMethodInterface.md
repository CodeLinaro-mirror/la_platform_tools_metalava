## Why This Happens

A single-method `*Listener` interface has a method name starting with `On` whose
name does not match the interface name (`<MethodName>Listener`,
case-insensitive).

This check was intended to keep single-method listener interface names aligned
with their sole event method (for example, `OnClickListener` with `onClick()`).

## Example

```java
// Mismatched interface and method names (only triggers when method starts with
// capital "On" due to a bug; see Limitations).
public interface ActionListener {
    void OnClick();
}
```

```java
// Interface name matches its single listener method (and method starts with
// lowercase "on").
public interface OnClickListener {
    void onClick();
}
```

## How to Fix

- Name single-method `*Listener` interfaces to match their method (for example,
  `OnItemSelectedListener` for `onItemSelected()`), with the method name
  starting with lowercase `on`.
- For new APIs, consider using a standard functional interface such as
  `java.util.function.Consumer` or `Runnable` instead of introducing a bespoke
  single-method listener interface.

## Relationship to API Guidelines and Limitations

- **Known bug (effectively dead code):** Metalava checks
  `methodName.startsWith("On")` with an uppercase `O` instead of lowercase `on`.
  Because valid Java and Kotlin methods start with lowercase `on` (and uppercase
  method names fail `StartWithLower`), this check never fires on normal
  `onFoo()` listener interfaces.
- This rule is not documented in the public Android API Guidelines, which favor
  standard functional interfaces (such as `Consumer` or `Runnable`) over custom
  single-method listeners.
