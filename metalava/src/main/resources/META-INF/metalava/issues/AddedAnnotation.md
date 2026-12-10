## Why This Happens

An annotation configured via `--api-compat-annotation` was added to an existing
API element compared to the previously released API.

Projects pass `--api-compat-annotation` to treat specific stability-sensitive
annotations (such as threading, lifecycle, or behavioral contract markers) as
part of the compatibility contract. Adding one to an already-released API can
impose new requirements on existing callers or alter downstream tooling checks.

## Example

```java
// Previously released API (with --api-compat-annotation com.example.UiThreadOnly)
public void refresh() {}
```

```java
// Current API: adding the tracked annotation fails compatibility checks.
@UiThreadOnly
public void refresh() {}
```

## How to Fix

- Remove the newly added `--api-compat-annotation` annotation from the existing
  API element.
- If the stricter contract is genuinely required, introduce a new API element
  with the annotation (and deprecate the old one) or record an explicitly
  reviewed baseline entry.

## Limitations

- Metalava tracks only presence or absence of annotations explicitly passed via
  `--api-compat-annotation`; it does not inspect changes to annotation attribute
  values or enforce runtime semantics.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode (comparing generated `current.txt` files),
  suppression annotations are stripped from signature files; use baselines, CLI
  flags, or XML configuration instead.
