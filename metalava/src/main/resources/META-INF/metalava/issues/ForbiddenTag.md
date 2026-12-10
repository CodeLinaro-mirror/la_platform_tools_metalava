## Why This Happens

A source Javadoc comment manually includes `@apiSince`, `@deprecatedSince`, or
`@sdkExtSince`. These tags are generated automatically by Metalava from
historical API metadata (`--apply-api-levels`) or `@RequiresApi` annotations
and must not be hand-written in source comments, where they easily drift out of
sync with actual release history.

## Example

```java
// Invalid: manually writing @apiSince in source Javadoc.
/**
 * Performs the action.
 *
 * @apiSince 34
 */
public void performAction() {}
```

```java
// Valid: omit @apiSince so Metalava injects it from API history.
/**
 * Performs the action.
 */
public void performAction() {}
```

## How to Fix

- Remove manual `@apiSince`, `@deprecatedSince`, and `@sdkExtSince` tags from
  the source documentation comment.

## Limitations

- This check runs only when documentation enhancement is enabled (`--doc-stubs`
  or `--enhance-documentation`).
- Manual `@apiSince` tags are also flagged on `@RequiresApi`-annotated items
  even when `--apply-api-levels` is not configured.
- When `--apply-api-levels` is configured, each tag (`@apiSince`,
  `@deprecatedSince`, `@sdkExtSince`) is checked only on items that have a
  corresponding non-null entry in the API history file (for example, a manual
  `@deprecatedSince` on a non-deprecated API is not flagged).
