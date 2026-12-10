## Why This Happens

A non-static, non-overriding method matches a Kotlin operator name and signature:

- **In Java**, methods named `plus`, `minus`, `times`, `div`, `rem`, `rangeTo`,
  `unaryPlus`, `unaryMinus`, `not`, `inc`, `dec`, `contains`, `get`, `set`, `invoke`, or
  `*Assign` are automatically callable with Kotlin operator syntax (such as `+`, `in`,
  `[]`, or `+=`). Metalava emits an informational reminder to verify that operator syntax
  makes semantic sense for the type.
- **In Kotlin**, a method with one of those names and signatures omits the `operator`
  modifier, so Kotlin callers cannot use operator syntax unless `operator` is added.

## Example

```java
// Java method named "plus" is automatically callable with Kotlin's "+" operator.
@NonNull
public Duration plus(@NonNull Duration other) { ... }
```

```kotlin
// Adding `operator` enables idiomatic "+" syntax in Kotlin when semantically appropriate.
operator fun plus(other: Duration): Duration = ...
```

## How to Fix

- **In Java**: Verify whether Kotlin operator syntax (`a + b`, `a[i]`, `x in a`, etc.) is
  natural and expected for your class. If it is, no change is needed (this diagnostic is
  informational, `info` severity). If operator syntax would be surprising or misleading,
  choose a clearer non-operator name (for example, `append` instead of `plus`, or
  `containsKey` instead of `contains`).
- **In Kotlin**: Add the `operator` keyword if operator syntax is intended; otherwise
  ignore the informational notice or pick a different method name.

## Limitations

- Metalava's operator table has several gaps and legacy entries:
  - `invoke` only matches when `parameters.size > 1`, missing 0-argument `invoke()` and
    1-argument `invoke(x)` call-syntax operators.
  - Removed Kotlin 1.3 operator names `mod` and `modAssign` are still checked.
  - Newer or other Kotlin operators (`rangeUntil` / `..<`, `compareTo`, `iterator` /
    `hasNext` / `next`, `componentN`, and property-delegate operators `getValue` /
    `setValue` / `provideDelegate`) are not checked.
- Whether operator overloading makes semantic sense for a given type is a human design
  judgment, which is why this issue defaults to `info`.
