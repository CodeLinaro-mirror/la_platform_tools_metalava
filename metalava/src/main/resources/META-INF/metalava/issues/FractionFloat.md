## Why This Happens

A method whose name ends with `Fraction` returns an integer type (`int`, `long`, or
`short`), or is a `void` single-parameter setter accepting an integer type, instead of
using `float`.

In Android APIs, fractional values represent a continuous proportion (typically in the
range `0.0f` to `1.0f`) and should use `float` rather than an integer type.

## Example

```java
// Uses int for a fraction value.
public int getProgressFraction() { ... }
public void setProgressFraction(int fraction) { ... }
```

```java
// Uses float (typically annotated with @FloatRange) for a fraction value.
@FloatRange(from = 0.0, to = 1.0)
public float getProgressFraction() { ... }

public void setProgressFraction(@FloatRange(from = 0.0, to = 1.0) float fraction) { ... }
```

## How to Fix

- Change the return type or parameter type of the `*Fraction` method to `float` (and
  consider annotating it with `@FloatRange(from = 0.0, to = 1.0)`).
- If the value is actually an integer percentage (`0` to `100`) or an integer count/ratio,
  rename the method (for example, `*Percentage` or `*Ratio`) so the name matches its
  units.

## Limitations

- This rule is enforced by Metalava without a dedicated section in the published Android
  API guidelines.
- Detection is purely name-based (`name.endsWith("Fraction")`) and inspects only the
  return type or the single parameter of a `void` method; multi-parameter setters and
  fields are not checked, and `double` is not flagged.
- Metalava cannot verify the runtime range (`0.0f` to `1.0f`) of the value.
