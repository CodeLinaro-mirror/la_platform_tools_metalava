## Why This Happens

A typedef annotation (`@IntDef`, `@LongDef`, or `@StringDef`) declares a
`prefix` or `suffix` attribute. During `--extract-annotations`, Metalava warns
that these attributes are obsolete and strips them from extracted annotation
metadata. Metalava's documentation generator (`DocAnalyzer`) also ignores
`prefix` and `suffix`, deriving documentation strictly from `value` and `flag`.

## Example

```java
// Redundant prefix attribute.
@Retention(RetentionPolicy.SOURCE)
@IntDef(prefix = {"MODE_"}, value = {MODE_FAST, MODE_ACCURATE})
@interface Mode {}
```

```java
// Preferred: omit prefix/suffix.
@Retention(RetentionPolicy.SOURCE)
@IntDef({MODE_FAST, MODE_ACCURATE})
@interface Mode {}
```

## How to Fix

- Remove `prefix` and `suffix` attributes from `@IntDef`, `@LongDef`, and
  `@StringDef` declarations.

## Relationship to API Guidelines and Limitations

Note that the Android API guidelines (`#annotations-intdef` and
`#annotations-stringdef`) currently still show `prefix = {...}` in examples and
describe it as used for auto-documentation. In Metalava, `prefix` and `suffix`
are ignored during documentation generation and stripped during extraction. This
warning runs only when `--extract-annotations` is enabled.
