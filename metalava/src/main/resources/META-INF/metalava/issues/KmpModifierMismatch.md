## Why This Happens

A Kotlin Multiplatform (KMP) declaration disagrees across source sets on one of the
following modifiers:

- `final` vs. `open` on a non-`typealias` class (for example, `open` in `jvmMain` but
  `final` in `nativeMain`).
- `operator` on a method.
- `infix` on a method.

Modifier mismatches cause source code written against one target (such as subclassing a
class, invoking an `operator`, or using `infix` call syntax) to fail to compile on other
targets and produce inconsistent multiplatform API signatures.

## Example

```kotlin
// commonMain: final class and regular function.
expect class Metric {
    fun plus(other: Metric): Metric
}

// jvmMain: open class and operator function only on JVM.
actual open class Metric {
    actual operator fun plus(other: Metric): Metric = ...
}
```

```kotlin
// Consistent modifiers across commonMain and all actual source sets.
expect open class Metric {
    operator fun plus(other: Metric): Metric
}

actual open class Metric {
    actual operator fun plus(other: Metric): Metric = ...
}
```

## How to Fix

- Make the `final`/`open` class modifier and any `operator` or `infix` method modifiers
  consistent across `expect` and all `actual` declarations in every KMP source set.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks only `final` on non-`typealias` classes (skipping `typealias` source
  sets because typealiases cannot carry `final`/`open`) and `operator`/`infix` on methods.
  Other modifiers—including `suspend`, `inline`, `data`, `value`, `sealed`, `abstract`,
  and method-level `final`—are not checked by `KmpModifierMismatch`.
