## Why This Happens

An `abstract` nested class is declared as a non-`static` inner class (Java inner class or
Kotlin `inner class`).

A non-`static` inner class holds an implicit reference to an enclosing class instance.
Because subclasses and tests cannot construct the abstract class without first creating
an instance of the outer class, non-`static` abstract inner classes are harder to extend,
mock, and test, and risk unintentionally retaining the outer instance in memory.

## Example

```java
public class ConnectionManager {
    // Implicitly captures an outer ConnectionManager instance.
    public abstract class Callback {
        public abstract void onConnected();
    }
}
```

```java
public class ConnectionManager {
    // Static nested class can be subclassed and tested independently.
    public abstract static class Callback {
        public abstract void onConnected();
    }
}
```

## How to Fix

- Add the `static` modifier to the nested `abstract` class in Java (or remove the `inner`
  modifier in Kotlin).
- If the nested class needs data from the enclosing class, pass it explicitly via
  constructor or method parameters.

## Limitations

- This rule is enforced by Metalava without a dedicated section in the published Android
  API guidelines.
- Metalava only flags `abstract` non-`static` inner classes; concrete non-`static` inner
  classes (which carry the same implicit outer-instance reference and testability issues)
  are not flagged.
