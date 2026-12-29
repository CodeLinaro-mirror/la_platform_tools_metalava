## Why This Happens

An annotation configured via `--api-compat-annotation` was removed from an
existing API element compared to the previously released API.

Projects pass `--api-compat-annotation` to lock down annotations that carry
compatibility-critical guarantees (such as threading, permissions, or lifecycle
contracts). Removing such an annotation weakens or alters the contract that
existing callers and analysis tools depend on.

## Example

```java
// Previously released API (with --api-compat-annotation com.example.ThreadSafe)
@ThreadSafe
public class TokenCache {}
```

```java
// Current API: removing the tracked annotation fails compatibility checks.
public class TokenCache {}
```

## How to Fix

- Restore the `--api-compat-annotation` annotation on the API element and
  preserve its contract.
- If removing the annotation is intentional and reviewed, update the
  compatibility baseline or suppress the diagnostic according to your project's
  policy.

## Limitations

- Metalava checks only presence or absence of annotations explicitly passed via
  `--api-compat-annotation`; it does not validate changes to annotation
  attribute values or runtime behavior.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
