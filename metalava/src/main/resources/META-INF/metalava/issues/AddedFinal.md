## Why This Happens

The `final` modifier was added to an API element that callers could previously
extend, override, or mutate:

- Adding `final` to a previously extensible class prevents external subclassing
  (existing compiled subclasses fail at class-load time with `VerifyError` or
  `IncompatibleClassChangeError`, and source subclasses fail to compile).
- Adding `final` (directly or via its containing class) to a previously
  overridable non-static method or Kotlin property breaks subclasses that
  override it. This also applies to an experimental method that was previously
  `abstract` on a non-experimental extensible abstract class, because subclasses
  were forced to implement it.
- Adding `final` to a previously mutable field breaks callers that assign to it
  (`IllegalAccessError` at runtime and compile errors).

## Example

```java
// Previously released API: extensible class with overridable method.
public class RetryPolicy {
    public long getDelayMillis(int attempt) {
        return 1000L * attempt;
    }
}
```

```java
// Breaking: making the class or method final breaks existing subclasses.
public final class RetryPolicy {
    public final long getDelayMillis(int attempt) {
        return 1000L * attempt;
    }
}
```

## How to Fix

- Remove `final` (or keep `open` in Kotlin) on already-released extensible
  classes, overridable methods and properties, and mutable fields.
- If a new class should not be subclassed, mark it `final` (or use private /
  package-private constructors) before its initial release. Note that adding
  `final` to a class that was *already* uninstantiable externally is safe and is
  reported only under the hidden `AddedFinalUninstantiable` audit check.

## Limitations

- `AddedFinal` is skipped on `enum` types and `static` methods, where compiler
  and signature representations vary.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
