## Why This Happens

A `{@link}`, `{@linkplain}`, or `@see` tag in a Java documentation comment has
a syntactically malformed reference—for example, placing a raw URL inside
`{@link ...}`, separating a qualified class and member with `.` instead of `#`,
or writing a URI fragment without a label.

## Example

```java
// Invalid: missing '#' between class and field, and raw URL in {@link}.
/**
 * See {@link MyClass.MODE_DEFAULT} and {@link https://developer.android.com}.
 */
```

```java
// Valid: use '#' before members and HTML <a> links for external URLs.
/**
 * See {@link MyClass#MODE_DEFAULT} and
 * <a href="https://developer.android.com">Android Developers</a>.
 */
```

## How to Fix

- Use `ClassName#memberName` (with `#`, not `.`) for member references in
  `{@link}`, `{@linkplain}`, and `@see`.
- Use standard anchor tags (or Markdown links in JEP 467 `///` comments) for
  external web URLs instead of `{@link}`.

## Limitations

Metalava skips link parsing and validation for Kotlin KDoc comments (`[...]`);
Kotlin documentation links are validated separately by Dokka.
