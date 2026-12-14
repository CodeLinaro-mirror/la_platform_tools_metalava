## Why This Happens

A Java boolean getter/setter pair or a Kotlin `Boolean` property violates Android's
boolean accessor naming conventions.

Boolean accessors should read naturally as a yes-or-no question (`is`, `has`, `can`,
or `should` prefixes) and use symmetric setter names (`setVisible`/`isVisible`,
`setHasTransientState`/`hasTransientState`, `setCanRecord`/`canRecord`,
`setShouldFitWidth`/`shouldFitWidth`). In Kotlin, `Boolean` properties whose names
start with `has`, `can`, or `should` generate `getHas*`/`getCan*`/`getShould*` JVM
getters unless renamed with `@get:JvmName`, which breaks Java naming symmetry.

## Example

```java
// Asymmetric getter/setter pair in Java.
public boolean getVisible() { ... }
public void setVisible(boolean visible) { ... }
```

```java
// Symmetric boolean getter and setter in Java.
public boolean isVisible() { ... }
public void setVisible(boolean visible) { ... }
```

```kotlin
// Kotlin Boolean property missing a matching JVM getter name.
var hasTransientState: Boolean
```

```kotlin
// Kotlin Boolean property with symmetric JVM getter name.
@get:JvmName("hasTransientState")
var hasTransientState: Boolean
```

## How to Fix

- In Java, pair boolean getters and setters symmetrically: use `isFoo()`/`setFoo(boolean)`,
  `hasFoo()`/`setHasFoo(boolean)`, `canFoo()`/`setCanFoo(boolean)`, or
  `shouldFoo()`/`setShouldFoo(boolean)`.
- In Kotlin, name `Boolean` properties with an `is`, `has`, `can`, or `should` prefix
  (avoiding doubled prefixes like `isHas*`), add `@get:JvmName("<propertyName>")` when
  the prefix is not `is`, and ensure any `@set:JvmName` matches the expected setter name.

## Limitations

- For Java methods, Metalava only flags naming mismatches when both a boolean getter and
  a matching boolean setter exist in the same class; standalone Java getters like
  `boolean getVisible()` or standalone setters like `setIsVisible(boolean)` are not
  flagged.
- Metalava checks Kotlin `Boolean` properties (including read-only `val` properties)
  more strictly than standalone Java methods, and does not check Java `boolean` field
  names or semantically negative names such as `*Disabled`.
