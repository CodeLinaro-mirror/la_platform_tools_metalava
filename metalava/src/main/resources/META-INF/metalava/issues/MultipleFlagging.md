## Why This Happens

An API element is annotated with both `@FlaggedApi` and `@RequiresFlag`. When
Metalava generates Java stubs for flagged APIs, it automatically emits a
`@RequiresFlag` annotation corresponding to `@FlaggedApi`. Declaring both
annotations on the same API element would result in duplicate `@RequiresFlag`
annotations in generated stubs or conflicting flag requirements.

## Example

```java
// Invalid: combines both @FlaggedApi and @RequiresFlag.
@FlaggedApi(Flags.FLAG_MY_FEATURE)
@RequiresFlag(Flags.FLAG_MY_FEATURE)
public void myFeature() {}
```

```java
// Valid: use @FlaggedApi alone on the API declaration.
@FlaggedApi(Flags.FLAG_MY_FEATURE)
public void myFeature() {}
```

## How to Fix

- Remove `@RequiresFlag` from the API declaration and keep only `@FlaggedApi`.

## Limitations

This check runs only during Java stub generation (`--stubs` / `--doc-stubs`).
There is currently no dedicated public Android API guidelines section covering
the interaction between `@FlaggedApi` and `@RequiresFlag`.
