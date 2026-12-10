## Why This Happens

A conditional documentation block tag (`@if`) or inline tag (`{@if ...}`) is
missing its required parenthesized condition expression `(<expr>)`.

## Example

```java
// Invalid: missing parenthesized condition.
/**
 * Behavior summary.
 * {@if {Additional behavior when enabled.}}
 */
```

```java
// Valid: specifies condition in parentheses before the braced branch body.
/**
 * Behavior summary.
 * {@if (flag(Flags.FLAG_MY_FEATURE)) {Additional behavior when enabled.}}
 */
```

## How to Fix

- Supply a valid condition expression in parentheses immediately after `@if` or
  `{@if`, such as `(flag(Flags.FLAG_NAME))` or `(surface("system"))`.
- If you did not intend to write a conditional Javadoc tag, escape `@if` or
  rephrase the comment.
