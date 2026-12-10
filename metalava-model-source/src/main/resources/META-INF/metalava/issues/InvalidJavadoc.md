## Why This Happens

Metalava's Javadoc or conditional `@if` parser encountered malformed comment
syntax—such as unexpected tokens, invalid tag delimiters, stray characters, or
broken conditional block structure—while parsing a Java documentation comment.

Malformed Javadoc can break generated SDK reference documentation or cause
Metalava to misinterpret visibility and documentation tags.

## How to Fix

- Fix the Javadoc syntax error at the reported line (for example, escape stray
  `{`, `}`, or `@` characters, or close malformed tags).
- Run your project's documentation build target (`m docs` or `checkApi`) to
  confirm clean parsing.

## Limitations

Metalava's Javadoc parser validates comment tag syntax and conditional `@if`
grammar; it does not currently validate HTML well-formedness (such as stray
`</p>` or unclosed `<ul>`/`<table>` tags per `#docs-html`) or Kotlin KDoc
syntax.
