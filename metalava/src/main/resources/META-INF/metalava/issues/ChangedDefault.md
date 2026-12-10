## Why This Happens

A `default` method or Kotlin property on an interface or annotation type was
changed to `abstract` (its default implementation was removed).

Existing classes that implement the interface relied on the `default`
implementation and did not supply their own override. Removing `default` breaks
both binary compatibility (`AbstractMethodError` at runtime) and source
compatibility (existing implementing classes fail to compile). This check is
also enforced for experimental methods on non-experimental extensible
interfaces.

## Example

```java
// Previously released API
public interface Listener {
    default void onDisconnect() {}
}
```

```java
// Breaking: existing implementers that omit onDisconnect() fail to compile/run.
public interface Listener {
    void onDisconnect();
}
```

## How to Fix

- Restore the `default` implementation body on the interface method or Kotlin
  property.

## Limitations

- On classes (non-interfaces), changing a concrete method or property to
  `abstract` is reported separately as `ChangedAbstract`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
