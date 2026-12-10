## Why This Happens

A previously released class no longer extends its former superclass (directly or
transitively).

Existing compiled callers may assign instances of the class to variables of the
old superclass, invoke methods or access fields through the old superclass, or
perform `instanceof` / `is` checks. Dropping the old superclass from the
inheritance chain causes `VerifyError`, `IncompatibleClassChangeError`,
`NoSuchMethodError`, or `ClassCastException` at runtime and breaks source
compilation.

## Example

```java
// Previously released API
public class CustomException extends IOException {}
```

```java
// Breaking: callers catching IOException no longer match CustomException.
public class CustomException extends Exception {}
```

```java
// Compatible: inserting an intermediate subclass that still extends IOException.
public class BaseIoException extends IOException {}
public class CustomException extends BaseIoException {}
```

## How to Fix

- Keep the previously released superclass in the class's inheritance hierarchy
  (either directly or by having the new superclass extend the old superclass).
- If a fundamentally different inheritance hierarchy is required, introduce a
  new class and deprecate the old one.

## Limitations

- Inserting an intermediate superclass is permitted by Metalava, provided the
  old superclass remains an ancestor and no inherited members or constructors
  are incompatibly altered.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
