## Why This Happens

During `--extract-annotations`, Metalava found a typedef annotation (`@IntDef`,
`@LongDef`, or `@StringDef`) that is not annotated with
`@Retention(RetentionPolicy.SOURCE)`.

The Android API guidelines require typedef annotations to be hidden and use
`SOURCE` retention so they are not compiled into bytecode and can be safely
extracted for IDE and lint consumption.

## Example

```java
// Missing @Retention(RetentionPolicy.SOURCE).
@IntDef({MODE_FAST, MODE_ACCURATE})
@interface Mode {}
```

```java
// Valid: specifies SOURCE retention.
@Retention(RetentionPolicy.SOURCE)
@IntDef({MODE_FAST, MODE_ACCURATE})
@interface Mode {}
```

## How to Fix

- Add `@Retention(RetentionPolicy.SOURCE)` (or `@Retention(AnnotationRetention.SOURCE)`
  in Kotlin) to the typedef annotation declaration.

## Limitations

This check runs only when `--extract-annotations` is enabled—it does not run
during standalone `--api-lint` invocations (which check `PublicTypedef` but not
typedef retention).
