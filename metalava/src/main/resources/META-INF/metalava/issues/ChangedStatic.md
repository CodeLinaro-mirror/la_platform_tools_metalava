## Why This Happens

The `static` modifier was added to or removed from a previously released class,
method, or field.

Changing `static` breaks both binary and source compatibility:

- On methods and fields, JVM bytecode uses different instructions for static vs.
  instance members (`invokestatic` vs. `invokevirtual`/`invokeinterface`,
  `getstatic`/`putstatic` vs. `getfield`/`putfield`), so compiled callers throw
  `IncompatibleClassChangeError` at runtime and source callers fail to compile
  or override the member.
- On nested classes, adding or removing `static` changes whether constructors
  take an implicit enclosing-instance parameter, breaking both bytecode linkage
  (`NoSuchMethodError`) and source instantiation (`new Outer.Inner()` vs.
  `outer.new Inner()`).

## Example

```java
// Previously released API
public class Formatter {
    public String format(int value) {
        return Integer.toString(value);
    }
}
```

```java
// Breaking: changing an instance method to static breaks existing callers.
public class Formatter {
    public static String format(int value) {
        return Integer.toString(value);
    }
}
```

## How to Fix

- Restore the original `static` or non-`static` modifier on the class, method,
  or field.
- If you want to provide a `static` alternative to an instance member (or vice
  versa), keep the original member (optionally `@Deprecated`) and add a new
  member with a distinct name or signature.

## Limitations

- Metalava skips `ChangedStatic` on `enum` classes and on nested classes that
  had no `public` constructors in the previous release (where external code
  could not instantiate the nested class directly).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
