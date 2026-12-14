## Why This Happens

A new `abstract` method was added to an existing class, interface, or public
annotation type that external callers can subclass or implement.

Existing external subclasses and interface implementations do not implement the
new method, causing both binary breakage (`AbstractMethodError` at runtime when
the method is called on an existing implementation) and source breakage
(subclasses fail to compile). This check also applies when an experimental
`abstract` method (for example, `@RequiresOptIn`) is added to a non-experimental
extensible class or interface, because external subclasses would still be forced
to implement it.

Adding an `abstract` method is permitted when the type cannot have externally
overridable abstract methods (for example, a `sealed` hierarchy whose subclasses
cannot be extended externally, or when every extensible subclass concretely
implements the method), or when an annotation element provides a `default`
value.

## Example

```java
// Previously released API
public interface EventListener {
    void onStart();
}
```

```java
// Breaking: existing EventListener implementations do not implement onStop().
public interface EventListener {
    void onStart();
    void onStop();
}
```

```java
// Compatible in Java: provide a default implementation on the interface.
public interface EventListener {
    void onStart();
    default void onStop() {}
}
```

## How to Fix

- Provide a concrete implementation body on an abstract class, or a `default`
  implementation on a Java interface or annotation element.
- Alternatively, define a new subinterface or extension function instead of
  requiring existing implementers to add a new method.
- For brand-new types that are not meant to be extended externally, mark them
  `sealed` or restrict their constructors before initial release.

## Relationship to API Guidelines and Limitations

- Metalava currently flags newly added Kotlin interface methods even when they
  have a default body as `AddedAbstractMethod` (a legacy workaround for Kotlin
  `DefaultImpls` compatibility prior to JVM default interface methods becoming
  standard).
- Even when a Java `default` method is allowed, adding it to an interface can
  still cause source-level diamond-inheritance conflicts in callers implementing
  two interfaces with matching signatures, which Metalava does not check.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
