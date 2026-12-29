## Why This Happens

The `final` modifier was added to a previously released class (or to a
non-static method on a class) that was already uninstantiable and non-extensible
externally (for example, because it had no `public` or `protected`
constructors).

Because external code could never legally subclass the class or override its
methods, adding `final` is binary- and source-compatible—and Android API
guidelines encourage marking non-extensible classes (such as `Parcelable`
implementations) `final`. Accordingly, this diagnostic is `hidden` by default
and exists only for strict modifier-auditing workflows.

## Example

```java
// Previously released API: non-final, but private constructor prevents subclassing.
public class Token {
    private Token() {}
}
```

```java
// Compatible: adding final is safe and reported only if AddedFinalUninstantiable
// is explicitly enabled.
public final class Token {
    private Token() {}
}
```

## How to Fix

- In most projects, no fix is needed because making an uninstantiable class
  `final` is safe and improves API clarity.
- If your project explicitly enables `AddedFinalUninstantiable` to freeze all
  modifiers, remove `final` or baseline the change.

## Limitations

- Adding `final` to a class or method that *could* be subclassed externally is
  breaking and is reported as `AddedFinal` (`error`).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
