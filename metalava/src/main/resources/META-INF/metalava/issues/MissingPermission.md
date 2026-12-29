## Why This Happens

A `@RequiresPermission` annotation references a permission constant, or a
`@RequiresFeature` annotation references a feature constant, whose field either
cannot be resolved in the codebase or is hidden/removed from the current API
surface.

When Metalava generates reference documentation for `@RequiresPermission` and
`@RequiresFeature`, it links to the referenced constant field. If that constant
does not exist in the API surface, the generated documentation would link to an
inaccessible symbol.

## Example

```java
// Invalid: permission constant is not part of the public API surface.
@RequiresPermission(Manifest.permission.INTERNAL_PRIVILEGED_OP)
public void performOperation() {}
```

```java
// Valid: references a public Manifest.permission constant.
@RequiresPermission(Manifest.permission.ACCESS_NETWORK_STATE)
public void performOperation() {}
```

## How to Fix

- Reference a permission or feature constant that is exposed on the same (or
  wider) API surface as the annotated declaration.
- If the API is intended only for privileged callers, annotate the API with the
  appropriate surface annotation (such as `@SystemApi`) rather than exposing it
  on the public API.

## Limitations

This check runs only when documentation enhancement is enabled (`--doc-stubs`
or `--enhance-documentation`), not during signature-only `update-api` runs.
Despite the name `MissingPermission`, Metalava also reports this issue for
unresolved or hidden `@RequiresFeature` constants.
