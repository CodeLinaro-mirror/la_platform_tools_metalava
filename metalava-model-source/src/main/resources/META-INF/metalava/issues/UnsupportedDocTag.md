## Why This Happens

A documentation comment uses an unsupported block tag:

- The removed `@doconly` block tag in a Javadoc or Markdown (`///`) comment
  instead of an annotation configured under `<api-surfaces>/<doc-only>` in
  Metalava's XML configuration.
- A legacy `@hide` or `@removed` block tag in a JEP 467 Markdown (`///`)
  documentation comment. Surface doc tags are not supported in Markdown
  documentation comments.

## How to Fix

- Replace `@doconly` with the doc-only annotation configured for your project's
  API surfaces.
- In Markdown (`///`) documentation comments, replace `@hide` with
  `@android.annotation.Hide` (platform) or `@RestrictTo` (AndroidX), and replace
  `@removed` with `@android.annotation.RemovedFromApi` (paired with
  `@Deprecated`).
