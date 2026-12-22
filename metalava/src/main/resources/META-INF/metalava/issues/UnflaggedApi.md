## Why This Happens

In an API surface enforcing feature-flag gating (such as Android platform APIs), a newly
added public API element, a modification to a previously released API (deprecation,
modifiers, class kind, type parameters, superclass, or implemented interfaces), or a
newly removed API is not directly annotated with `@FlaggedApi` alongside a configured
removal annotation such as `@RemovedFromApi` (for newly added or modified APIs,
`@FlaggedApi` may appear either directly on the item or on an enclosing class; legacy
`@removed` Javadoc tags always report `UnflaggedApi`).

Android trunk-stable development requires new and changed platform APIs to be guarded by
an aconfig flag via `@FlaggedApi` so unfinished features can be cleanly reverted from
release builds without leaving unfinalized APIs behind.

## Example

```java
// Newly added platform API method missing @FlaggedApi.
public void enableNewFeature() { ... }
```

```java
// Guarded by an aconfig-generated flag constant.
@FlaggedApi(Flags.FLAG_NEW_FEATURE)
public void enableNewFeature() { ... }
```

## How to Fix

- Annotate the new or modified class, method, constructor, or field with
  `@FlaggedApi(Flags.FLAG_...)` referencing your aconfig-generated flag constant (if an
  entire new class is annotated with `@FlaggedApi`, its members inherit the flag).
- Ensure the referenced flag is declared in an `.aconfig` file and marked as exported
  when required by `UnexportedFlaggedApi`.

## Limitations

- This check defaults to `hidden` because `@FlaggedApi` is specific to Android platform
  (and opted-in) API surfaces; platform builds enable it explicitly (for example, via
  `--error UnflaggedApi`).
- Detecting unflagged modifications to previously released APIs requires providing the
  previous API surface (`--api-lint-previous-api`).
- Implicit default constructors and inherited fields elided from a referenceable base
  class are skipped; modifier normalization ignores nullability annotations, `throws`
  clauses, and constant values, so unflagged changes limited to those aspects are not
  caught by `UnflaggedApi`.
