## Why This Happens

An inline Javadoc tag (such as `{@code ...}`, `{@link ...}`, or `{@literal ...}`)
reaches the end of its Javadoc section or comment without a matching closing
brace `}`.

Unclosed inline tags corrupt downstream HTML/Doclava/Dokka rendering and can
cause subsequent text or block tags to be swallowed into the inline tag.

## Example

```java
// Invalid: missing closing '}' on {@code ...}.
/**
 * Returns {@code true if enabled.
 */
```

```java
// Valid: balanced closing brace.
/**
 * Returns {@code true} if enabled.
 */
```

## How to Fix

- Add the missing `}` to close the inline tag, or balance any literal braces
  inside the tag.
