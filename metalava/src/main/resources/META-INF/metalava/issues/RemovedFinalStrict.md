## Why This Happens

A non-static method on a non-enum class stopped being effectively `final`
compared to the previously released API (either because `final` was removed from
the method itself, or because `final` was removed from its enclosing class).

Removing `final` is backward-compatible for existing binaries, but introduces a
forward-compatibility hazard on Android and other versioned runtimes: an app
compiled against the newer SDK can now override the method (or subclass the
class) and will then crash with `VerifyError` at class-load time when running on
older platform versions where the method or class was `final`.

## Example

```java
// Previously released API
public class Parser {
    public final String parse(String input) {
        return input.trim();
    }
}
```

```java
// Forward-compatibility hazard: apps overriding parse() crash with VerifyError
// on older platform versions where parse() was final.
public class Parser {
    public String parse(String input) {
        return input.trim();
    }
}
```

## How to Fix

- Keep the method and its enclosing class `final`.
- If extensibility is needed, prefer composition (for example, a callback or
  strategy interface) or introduce a new extensible class rather than removing
  `final` from an already-released API.
- If your library does not run against older preinstalled runtime versions (for
  example, statically bundled libraries where callers always match the library
  version), review the risk and configure or baseline `RemovedFinalStrict` as
  appropriate.

## Relationship to API Guidelines and Limitations

- Android API guidelines (`#behavior-forward-compat`) do not currently document
  `final` removal as a forward-compatibility rule, whereas Metalava enforces
  `RemovedFinalStrict` as an `error` by default (unlike
  `ChangedAbstractToConcrete`, an analogous forward-compatibility check that
  defaults to `hidden`).
- Metalava checks `RemovedFinalStrict` on non-static methods rather than on
  classes directly: removing `final` from a class with zero non-static methods
  is not currently reported, whereas removing `final` from a class with multiple
  methods reports `RemovedFinalStrict` once per method.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
