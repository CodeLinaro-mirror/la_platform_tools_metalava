## Why This Happens

An API item's `@Deprecated` annotation and `@deprecated` Javadoc tag are out of
sync:

- A Java item is annotated with `@Deprecated`, but its documentation comment
  does not include a `@deprecated` Javadoc block tag explaining why it is
  deprecated and what callers should migrate to.
- For JEP 467 `///` Markdown documentation comments, a `@deprecated` tag is
  present without a matching `@Deprecated` annotation.

The Android API guidelines (`#deprecation`) require using `@Deprecated` and
`@deprecated <migration strategy>` together so both compilers and reference
documentation clearly communicate deprecation and replacements.

## Example

```java
// Invalid: @Deprecated without a @deprecated Javadoc tag.
/**
 * Starts legacy sync.
 */
@Deprecated
public void startLegacySync() {}
```

```java
// Valid: pairs @Deprecated with a @deprecated tag and migration path.
/**
 * Starts legacy sync.
 *
 * @deprecated Use {@link #startSync(Executor)} instead.
 */
@Deprecated
public void startLegacySync() {}
```

## How to Fix

- Add a `@deprecated` block tag with a clear replacement or migration strategy
  whenever annotating a Java API with `@Deprecated`.
- If a `@deprecated` tag appears without `@Deprecated`, either add the
  `@Deprecated` annotation or remove the stale tag.

## Relationship to API Guidelines and Limitations

Metalava currently enforces a narrower subset of `#deprecation` than the
guidelines specify:

- For traditional `/** ... */` Java comments, a lone `@deprecated` tag without
  `@Deprecated` is not yet reported as `DeprecationMismatch` (Metalava treats
  the item as deprecated implicitly).
- Metalava checks only for presence of `@deprecated` and does not reject empty
  `@deprecated` descriptions, blank Kotlin `@Deprecated(message = "")`, or
  deprecated APIs lacking a migration strategy.
- Metalava does not currently check whether a brand-new API is added as
  `@Deprecated` or whether a deprecated API remained deprecated for a full
  release cycle before removal.
