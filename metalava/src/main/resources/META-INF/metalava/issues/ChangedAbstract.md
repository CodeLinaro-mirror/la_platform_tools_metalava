## Why This Happens

A previously concrete class, class method, or non-interface Kotlin property was
changed to `abstract`.

Making a concrete class `abstract` breaks callers that instantiate it directly
(`InstantiationError` at runtime and compilation failures). Making a concrete
method or property `abstract` breaks existing subclasses that did not override
it (`AbstractMethodError` at runtime and compilation failures) as well as
subclasses calling `super.method()`. This check also applies to an experimental
method on a non-experimental class if it changes from concrete to `abstract`.

## Example

```java
// Previously released API
public abstract class BaseAdapter {
    public void onReset() {}
}
```

```java
// Breaking: existing subclasses that did not override onReset() now fail.
public abstract class BaseAdapter {
    public abstract void onReset();
}
```

## How to Fix

- Keep the class concrete (or if instantiation should be discouraged, deprecate
  its constructor rather than making the class `abstract`).
- Keep the method or Kotlin property concrete with a default implementation body
  instead of marking it `abstract`.

## Limitations

- On interfaces and annotation types, changing a `default` method or property to
  `abstract` is reported separately as `ChangedDefault`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
