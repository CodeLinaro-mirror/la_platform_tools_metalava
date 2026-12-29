## Why This Happens

A visibility or surface block tag (`@hide`, `@removed`, or `@doconly`) appears
inline or embedded inside prose text instead of at the start of its own Javadoc
block-tag line.

Metalava expects block tags to appear only in the block-tag section of a
Javadoc comment so visibility markers are unambiguous and stripped cleanly from
published documentation stubs.

## Example

```java
// Invalid: @hide embedded inline inside description text.
/**
 * Helper method ({@hide}) for internal use.
 */
```

```java
// Valid: use the @Hide annotation instead of an inline doc tag.
@Hide
public void helper() {}
```

## How to Fix

- Prefer surface annotations (`@Hide`, `@RemovedFromApi`, or configured
  `<doc-only>` annotations) instead of Javadoc tags.
- If a legacy block tag is still required, place it at the beginning of a
  separate block-tag line rather than inline in prose.

## Limitations

This check fires when printing documentation in stubs (`--doc-stubs`, or
`--stubs` unless `--exclude-documentation-from-stubs` is passed), not during
signature-only runs.
