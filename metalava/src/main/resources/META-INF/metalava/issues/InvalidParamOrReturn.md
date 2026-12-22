## Why This Happens

A `@param` or `@return` summary on an `android.*` API violates one of Metalava's
style checks:

- The first letter of the summary is uppercase instead of lowercase.
- The summary spans more than one sentence.
- The summary ends with terminal punctuation (`.`, `!`, or `?`, except `etc.`).
- The summary contains parentheses `(` or `)`.

## Example

```java
/**
 * Formats a display label.
 *
 * @param count The number of items (must be positive).
 * @return The formatted label.
 */
public String format(int count) { ... }
```

```java
/**
 * Formats a display label.
 *
 * @param count the positive number of items
 * @return the formatted label
 */
public String format(int count) { ... }
```

## How to Fix

- Rewrite `@param` and `@return` descriptions as concise, lowercase single
  sentence fragments without trailing punctuation.
- When reported on a parameter, `@SuppressLint("InvalidParamOrReturn")` must be
  applied directly to the parameter.

## Relationship to API Guidelines and Limitations

This check defaults to `hidden` and runs only on `android.*` packages
(excluding `android.icu.*`). Note two divergences from the Android API
guidelines (`#docs-param-return`):

- Metalava strips inline tags such as `{@link ...}` and `{@code ...}` before
  checking, then rejects literal `(` and `)` characters and terminal periods in
  the remaining plain text, which is stricter than the guideline text.
- The lowercase-first-letter heuristic checks the first remaining plain-text
  letter and can false-positive on summaries beginning with proper nouns or
  acronyms (such as `UID` or `URI`).
- Metalava does not check whether `@param` or `@return` tags are missing
  altogether.
