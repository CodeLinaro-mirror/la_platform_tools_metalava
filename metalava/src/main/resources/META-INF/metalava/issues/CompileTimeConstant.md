## Why This Happens

A Java `static final` field of a primitive or `String` type is not initialized
with a compile-time constant expression (for example, it is initialized by a
method call or in a `static` initializer block).

In Java, `public static final` primitive and `String` fields look like
compile-time constants that can be used in `switch` cases and annotations and
inlined by `javac`. When such a field is actually computed at runtime, it
behaves inconsistently with true constants and cannot be represented with a
constant value in API signature files or stubs.

## Example

```java
// Initialized at runtime instead of with a compile-time constant expression.
public static final String DEFAULT_TAG = computeDefaultTag();
```

```java
// Use a compile-time constant literal, or expose dynamic values via a method.
public static final String DEFAULT_TAG = "default";

// Or, if the value must be computed dynamically:
@NonNull
public static String getDefaultTag() {
    return computeDefaultTag();
}
```

## How to Fix

- Initialize the `static final` primitive or `String` field with a compile-time
  constant expression (literals and arithmetic/concatenation on other
  compile-time constants).
- If the value must be computed at runtime or may change per device/release,
  expose it through a `static` getter method instead of a `static final` field.

## Relationship to API Guidelines and Limitations

- Metalava skips Kotlin fields (`field.isKotlin()`), and checks only Java
  `static final` primitive and `String` fields (object reference constants are
  not checked).
- Because constant checks use an `if / else if` chain, an `AllUpper` or
  `MinMaxConstant` diagnostic on the same field suppresses
  `CompileTimeConstant`.
- This check is not currently documented in the public Android API Guidelines.
