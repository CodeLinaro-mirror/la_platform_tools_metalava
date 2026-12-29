## Why This Happens

A Java Javadoc comment uses a legacy `@hide` or `@removed` block tag instead of
the corresponding surface annotation (such as `@android.annotation.Hide`,
`@android.annotation.RemovedFromApi`, or `@RestrictTo`).

Annotation-based surface markers are preferred over Javadoc tags because they
are type-checked by the compiler, visible to static analysis tools, and cannot
be broken by malformed Javadoc comments.

## Example

```java
// Deprecated doc-tag style.
/**
 * Internal helper.
 * @hide
 */
public void internalHelper() {}
```

```java
// Preferred annotation style.
/**
 * Internal helper.
 */
@Hide
public void internalHelper() {}
```

## How to Fix

- Replace `@hide` with `@android.annotation.Hide` (platform) or `@RestrictTo`
  (AndroidX), and replace `@removed` with `@android.annotation.RemovedFromApi`
  (paired with `@Deprecated`), keeping an explanation of why the API is hidden
  or removed.

## Relationship to API Guidelines and Limitations

This issue defaults to `hidden` while codebases complete migration from Javadoc
tags to annotations. Metalava currently checks only Java Javadoc `@hide` and
`@removed` tags and does not yet flag Kotlin KDoc `@suppress` tags. Note also
that older published copies of `#soft-removal` still mention `@removed` while
updated internal API Council guidelines require `@RemovedFromApi` and `@Hide`.
