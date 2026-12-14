## Why This Happens

A method whose name ends with `Percentage` returns a floating-point type (`float` or
`double`), or is a `void` single-parameter setter accepting `float` or `double`, instead
of using `int`.

In Android APIs, percentages are conventionally represented as integer values in `0..100`
(`int`), whereas floating-point proportions in `0.0f..1.0f` use the `*Fraction` naming
convention.

## Example

```java
// Uses float for a method named *Percentage.
public float getBatteryPercentage() { ... }
public void setBatteryPercentage(float percentage) { ... }
```

```java
// Uses int (typically annotated with @IntRange) for a percentage value.
@IntRange(from = 0, to = 100)
public int getBatteryPercentage() { ... }

public void setBatteryPercentage(@IntRange(from = 0, to = 100) int percentage) { ... }
```

## How to Fix

- Change the return type or parameter type to `int` (and consider annotating it with
  `@IntRange(from = 0, to = 100)`).
- If floating-point precision in `0.0f..1.0f` is required, rename the method to end with
  `Fraction` and use `float`.

## Limitations

- This rule is enforced by Metalava without a dedicated section in the published Android
  API guidelines.
- Detection is purely name-based (`name.endsWith("Percentage")`) and inspects only the
  return type or the single parameter of a `void` method; multi-parameter setters,
  fields, and integer types other than `int` (such as `long`) are not checked.
- Metalava cannot verify the runtime range (`0` to `100`) of the value.
