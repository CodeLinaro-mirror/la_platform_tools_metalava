## Why This Happens

An `@interface` annotation annotated with `@IntDef`, `@LongDef`, or `@StringDef` is
exposed as part of the public API surface.

Android typedef annotations are compile-time and lint hints intended to be retained only
in source (`@Retention(RetentionPolicy.SOURCE)`) and extracted into external annotations
metadata. Exposing the typedef annotation itself bloats the public API, requires runtime
class metadata if retained, and can create binary or source compatibility issues when
constants evolve.

## Example

```java
// Exposes an @IntDef annotation as part of the public API.
@IntDef({MODE_FAST, MODE_ACCURATE})
@Retention(RetentionPolicy.SOURCE)
public @interface SyncMode {}
```

```java
// Hides the @IntDef annotation from the public API while keeping constants public.
/** @hide */
@IntDef({MODE_FAST, MODE_ACCURATE})
@Retention(RetentionPolicy.SOURCE)
public @interface SyncMode {}
```

## How to Fix

- Hide the typedef `@interface` from the public API:
  - In Android platform APIs, mark it with `@hide` (or `@android.annotation.Hide`) and
    `@Retention(RetentionPolicy.SOURCE)`.
  - In AndroidX/Jetpack libraries, annotate it with `@RestrictTo(RestrictTo.Scope.LIBRARY)`
    (or `LIBRARY_GROUP`) and `@Retention(RetentionPolicy.SOURCE)`.
- Keep the referenced constant fields public so callers can pass them and Metalava can
  document the allowed values automatically.

## Limitations

- `PublicTypedef` checks only whether the `@IntDef`/`@LongDef`/`@StringDef` annotation
  interface itself is exposed in the public API.
- It does not verify that a hidden typedef uses `@Retention(RetentionPolicy.SOURCE)`
  (that check only runs via `AnnotationExtraction` when `--extract-annotations` is
  enabled), nor does it verify runtime argument validation in method bodies.
