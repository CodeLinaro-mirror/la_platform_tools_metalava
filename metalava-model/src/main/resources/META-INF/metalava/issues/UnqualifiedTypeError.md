## Why This Happens

A text signature file contains an unqualified type name that is neither a
`java.lang.*` type nor an in-scope type parameter. Signature files are expected
to qualify types outside `java.lang` so they can be resolved unambiguously
without imports.

## How to Fix

- Regenerate the signature file using Metalava so all types outside `java.lang`
  are written with their fully qualified names.
- If the type is a missing import or unresolved symbol in source code, fix the
  source imports before regenerating the signature file.

## Limitations

This issue defaults to `hidden` for compatibility with legacy signature files
that still contain unqualified names.
