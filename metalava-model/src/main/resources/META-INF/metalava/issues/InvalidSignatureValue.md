## Why This Happens

Metalava's value parser could not parse a lazy value expression encountered in a
text signature file, such as an annotation attribute value, an annotation method
`default` value, or a `static final` field constant initializer. Common causes
include malformed legacy expressions, unrecognized tokens, out-of-range numeric
literals, or truncated values.

## How to Fix

- Regenerate the affected signature file rather than editing it by hand, or fix
  the malformed value syntax at the reported line.
- When comparing historical signature files with an API diff tool that installs
  a diagnostic handler, review the reported line to confirm whether the raw
  fallback comparison reflects an intentional API change.

## Limitations

- This diagnostic is emitted by fault-tolerant consumers (such as API diffing
  configured with a diagnostic handler) when lazy value evaluation fails; by
  default, value parsing errors abort the operation instead of continuing with a
  raw-text fallback.
