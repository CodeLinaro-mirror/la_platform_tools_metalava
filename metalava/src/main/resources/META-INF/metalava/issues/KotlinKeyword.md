## Why This Happens

A Java method, field, or public parameter name collides with a Kotlin hard keyword (such
as `in`, `is`, `object`, `fun`, `val`, `var`, `when`, `as`, `package`, `typealias`), or a
Kotlin field name collides with a Java reserved keyword (such as `default`, `final`,
`switch`, `volatile`).

Using a Kotlin hard keyword in a Java API forces Kotlin callers to escape the identifier
with backticks at every call site (for example, ``obj.`in`()``). Conversely, exposing a
Java reserved keyword from Kotlin makes the member impossible to call directly from Java
source without reflection or `@JvmName`.

## Example

```java
// "when" and "in" are Kotlin hard keywords and require backtick escaping in Kotlin.
public void when(@NonNull String event) { ... }
public static final String in = "input";
```

```java
// Non-keyword names work cleanly from both Java and Kotlin.
public void onEvent(@NonNull String event) { ... }
public static final String INPUT = "input";
```

## How to Fix

- Rename the Java method or field to avoid Kotlin hard keywords (`as`, `break`, `class`,
  `continue`, `do`, `else`, `false`, `for`, `fun`, `if`, `in`, `interface`, `is`, `null`,
  `object`, `package`, `return`, `super`, `this`, `throw`, `true`, `try`, `typealias`,
  `typeof`, `val`, `var`, `when`, `while`).
- Rename Kotlin fields (or use `@JvmName` on Kotlin APIs where applicable) to avoid Java
  reserved keywords.

## Limitations

- Metalava's `checkMethod` currently skips keyword checking for Kotlin methods, so Kotlin
  methods whose names are Java reserved keywords (such as ``fun `default`()`` or
  ``fun `synchronized`()``) are not flagged; the Java-keyword check currently runs only
  on Kotlin fields.
- Java parameter checking inspects `parameter.publicName`, which is `null` for ordinary
  Java parameters unless annotated (for example, with `@ParameterName`), because Java
  does not support Kotlin named arguments on Java methods.
- Metalava does not check Kotlin soft keywords or Kotlin `Any` stdlib extension names
  (`also`, `apply`, `let`, `run`, `takeIf`, `takeUnless`, `to`) referenced in the
  Kotlin-Java interop guide.
