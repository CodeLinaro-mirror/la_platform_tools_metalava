## Why This Happens

A method or constructor's declared `throws` clause changed incompatibly compared
to the previously released API (excluding zero-argument `finalize()`).

- **Adding a checked exception** to `throws` breaks Java source callers that do
  not catch or re-declare the exception, and breaks subclasses overriding the
  method.
- **Removing a checked exception** from `throws` breaks Java source callers that
  explicitly catch that exception, because `javac` rejects a `catch` block for a
  checked exception that cannot be thrown in the `try` block.

## Example

```java
// Previously released API
public void save() throws IOException {}
```

```java
// Breaking: removing IOException breaks existing Java `catch (IOException)` blocks,
// and adding TimeoutException breaks callers that do not handle it.
public void save() throws TimeoutException {}
```

## How to Fix

- Keep the exact set of checked exceptions declared in the `throws` clause of
  previously released methods and constructors.
- Even if an implementation no longer throws a previously declared checked
  exception at runtime, keep the exception in the `throws` clause for Java
  source compatibility.
- Do not add new checked exceptions to existing methods; introduce a new method
  if a different failure contract is required.

## Relationship to API Guidelines and Limitations

- Metalava currently has two known quirks in `ChangedThrows`:
  - Removing an unchecked exception (`RuntimeException` or `Error`) from
    `throws` is ignored, but *adding* an unchecked exception to `throws` still
    triggers `ChangedThrows` (`error`) even though unchecked exceptions in
    `throws` have no Java or Kotlin binary or source compatibility impact.
  - Because Metalava checks thrown-exception containment using subtype matching
    in both directions, widening a checked exception (for example,
    `FileNotFoundException` to `IOException`) can report `"no longer throws"`
    for the subtype instead of reporting the added supertype, and narrowing
    (`IOException` to `FileNotFoundException`) can report `"added thrown
    exception"` for the subtype instead of noting the narrowing.
- Changing `throws` is source-breaking in Java only (the JVM does not verify
  `Exceptions` attributes at link time, and Kotlin does not enforce checked
  exceptions).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
