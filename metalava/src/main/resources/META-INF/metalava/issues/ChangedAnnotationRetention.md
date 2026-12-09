## Why This Happens

An annotation type with an explicit `@Retention` annotation in both the previous
and current APIs narrowed its retention policy (from `RUNTIME` to `CLASS` /
`BINARY` or `SOURCE`, or from `CLASS` / `BINARY` to `SOURCE`).

Narrowing retention removes the annotation from `.class` files or runtime
reflection (`Class.getAnnotation()`), breaking reflection-based frameworks,
bytecode analyzers, and annotation processors that expect to observe it.
Widening retention (`SOURCE` -> `CLASS` -> `RUNTIME`) is allowed.

## Example

```java
// Previously released API
@Retention(RetentionPolicy.RUNTIME)
public @interface Route {}
```

```java
// Breaking: narrowing RUNTIME to CLASS breaks runtime reflection consumers.
@Retention(RetentionPolicy.CLASS)
public @interface Route {}
```

## How to Fix

- Keep the annotation's `@Retention` policy at least as broad as in the
  previously released API (`RUNTIME` cannot be narrowed to `CLASS`/`BINARY` or
  `SOURCE`, and `CLASS`/`BINARY` cannot be narrowed to `SOURCE`).

## Relationship to API Guidelines and Limitations

- Metalava currently compares retention only when *both* the old and new
  annotation declarations have an explicit `@Retention` annotation. Adding
  `@Retention(RetentionPolicy.SOURCE)` to a previously unannotated Java
  annotation (implicit default `CLASS`) or narrowing an unannotated Kotlin
  annotation (implicit default `RUNTIME`) is not currently detected.
- Android API guidelines do not yet have a dedicated section on annotation
  retention evolution beyond general binary compatibility.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
