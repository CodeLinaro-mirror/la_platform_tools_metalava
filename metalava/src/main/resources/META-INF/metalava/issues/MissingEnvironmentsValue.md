## Why This Happens

An API element is annotated with `@androidx.annotation.RestrictedForEnvironment`
using an empty `environments` array. Without at least one target environment,
the annotation conveys no restriction and Metalava cannot generate meaningful
environment documentation.

## Example

```java
// Invalid: empty environments array.
@RestrictedForEnvironment(environments = {}, from = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
public final class RestrictedService {}
```

```java
// Valid: lists the restricted environment(s).
@RestrictedForEnvironment(
    environments = {RestrictedForEnvironment.ENVIRONMENT_SDK_RUNTIME},
    from = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
)
public final class RestrictedService {}
```

## How to Fix

- Specify at least one environment constant in `environments = {...}`, or remove
  the `@RestrictedForEnvironment` annotation if the API is not restricted.

## Limitations

This check runs only when documentation enhancement is enabled (`--doc-stubs`
or `--enhance-documentation`), not during signature-only `update-api` runs.
