## Why This Happens

An `@android.annotation.RequiresFeature` annotation specifies an `enforcement`
attribute that does not follow the `<fully.qualified.ClassName>#<methodName>`
format expected by Metalava's documentation generator (for example, it is
missing `#` or has an empty class portion).

Metalava uses the `enforcement` value to generate `{@link ...}` documentation
telling callers how to check whether the feature is available at runtime.

## Example

```java
// Invalid: missing '#methodName'.
@RequiresFeature(
    value = PackageManager.FEATURE_CAMERA,
    enforcement = "android.content.pm.PackageManager"
)
public void openCamera() {}
```

```java
// Valid: specifies qualified class and enforcement method.
@RequiresFeature(
    value = PackageManager.FEATURE_CAMERA,
    enforcement = "android.content.pm.PackageManager#hasSystemFeature"
)
public void openCamera() {}
```

## How to Fix

- Format the `enforcement` attribute as `<qualified.ClassName>#<methodName>`,
  pointing to a visible method that checks feature availability.

## Limitations

This check runs only on `@android.annotation.RequiresFeature` when documentation
enhancement is enabled (`--doc-stubs` or `--enhance-documentation`), not during
signature-only `update-api` runs. It validates only the string format (and its
regex currently permits an empty method name after `#`) rather than verifying
that the referenced method implements runtime feature checks.
