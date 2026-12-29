## Why This Happens

A Java `sealed` class is declared as a concrete (non-`abstract`) class rather
than an `abstract` class or `sealed interface`.

Allowing direct instantiation of a `sealed` base class complicates pattern
matching and subclass contracts because a value of the base type may be either
an instance of a permitted subtype or a bare base-class instance that does not
belong to any subtype branch.

## Example

```java
// Concrete sealed base class can be instantiated directly.
public sealed class Result permits Success, Failure {}
```

```java
// Declare the sealed base class abstract (or use a sealed interface).
public abstract sealed class Result permits Success, Failure {}
```

## How to Fix

- Mark the `sealed` base class `abstract`, or convert it to a
  `sealed interface` if it holds no shared state.
- If the base class itself represents a concrete case, extract that case into a
  dedicated `final` permitted subclass.

## Relationship to API Guidelines and Limitations

- Metalava only runs this check on Java source (`sealed class`); Kotlin `sealed`
  classes are skipped (and are already implicitly `abstract` in Kotlin).
- Java `sealed` classes are not currently documented in the public Android API
  Guidelines.
