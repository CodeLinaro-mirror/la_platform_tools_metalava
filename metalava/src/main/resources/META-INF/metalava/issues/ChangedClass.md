## Why This Happens

An existing type changed its declaration kind (for example, `class` to
`interface`, `interface` to `class`, `class` to `enum`, `class` to `@interface`
annotation, `record` to `class`, or non-`final` `class` to `record`).

Changing a type's kind alters JVM dispatch instructions (`invokevirtual` vs.
`invokeinterface`), inheritance mechanics (`extends` vs. `implements`), and
instantiation rules, breaking compiled callers with `IncompatibleClassChangeError`
at runtime and failing source compilation.

## Example

```java
// Previously released API
public abstract class TokenProvider {
    public abstract String getToken();
}
```

```java
// Breaking: changing a class to an interface breaks existing bytecode and subclasses.
public interface TokenProvider {
    String getToken();
}
```

## How to Fix

- Keep the type as its previously released kind (`class`, `interface`, `enum`,
  annotation, or `record`).
- If a different kind is needed (for example, migrating from an abstract class
  to an interface), introduce a new type and deprecate the existing one.

## Limitations

- Metalava permits converting a previously `final` class to a Java `record`
  under `ChangedClass`; any incompatible changes to its superclass,
  constructors, fields, or methods are checked separately.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
