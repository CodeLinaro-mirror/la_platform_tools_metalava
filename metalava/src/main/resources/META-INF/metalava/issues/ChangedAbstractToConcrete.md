## Why This Happens

A method or Kotlin property that was directly declared `abstract` on a class in
a previously released API was changed to a concrete (non-abstract)
implementation.

Making an `abstract` method concrete is backward-compatible for existing
subclasses, but creates a forward-compatibility risk on platforms like Android:
apps compiled against the newer SDK can omit overriding the method and then
crash with `AbstractMethodError` when running on older platform versions where
the method was still `abstract`.

This check is `hidden` by default and skips overrides where the old `abstract`
declaration was only inherited from an ancestor class.

## Example

```java
// Previously released API
public abstract class BaseCallback {
    public abstract void onEvent(int code);
}
```

```java
// Forward-compatibility risk on older platform versions if apps omit overriding.
public abstract class BaseCallback {
    public void onEvent(int code) {}
}
```

## How to Fix

- If your project enables `ChangedAbstractToConcrete` to protect forward
  compatibility across older runtime versions, keep the method or property
  `abstract` on the existing class.
- If callers always ship with the matching library version (for example,
  statically bundled libraries where older runtimes are not mixed at runtime),
  leave `ChangedAbstractToConcrete` hidden.

## Relationship to API Guidelines and Limitations

- Unlike `RemovedFinalStrict` (an analogous forward-compatibility check that
  defaults to `error`), `ChangedAbstractToConcrete` defaults to `hidden`.
  Android API guidelines (`#behavior-forward-compat`) do not currently document
  abstract-to-concrete method changes explicitly.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
