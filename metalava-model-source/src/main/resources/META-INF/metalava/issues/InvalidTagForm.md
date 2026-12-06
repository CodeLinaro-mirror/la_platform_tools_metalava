## Why This Happens

A Javadoc tag was written in the wrong syntactic form—either an inline-only tag
(such as `@code`, `@literal`, `@link`, or `@linkplain`) was written as a
standalone block tag without braces, or a block-only tag (such as `@param`,
`@deprecated`, `@see`, or `@throws`) was wrapped in inline `{@...}` braces.

## Example

```java
// Invalid: @code used as a block tag, and @see used inline.
/**
 * Returns a value.
 * @code true
 * Also {@see OtherClass}.
 */
```

```java
// Valid: inline {@code ...} and block @see.
/**
 * Returns {@code true}.
 *
 * @see OtherClass
 */
```

## How to Fix

- Wrap inline tags (`{@code ...}`, `{@literal ...}`, `{@link ...}`,
  `{@linkplain ...}`, `{@value ...}`) in curly braces inside prose.
- Place block-only tags (`@param`, `@throws`, `@see`, `@deprecated`) at
  the start of a line in the block-tag section without enclosing braces.
