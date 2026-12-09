## Why This Happens

Metalava's type parser could not parse a type expression encountered in a text
signature file (such as `current.txt`) or inside a Javadoc reference (such as
`{@link ...}` parameter types). Common causes include unbalanced angle brackets
in generics, stray tokens, invalid array brackets, or truncated type strings.

## How to Fix

- If reported on a signature file, regenerate the signature file rather than
  editing it by hand, or fix the malformed type syntax at the reported line.
- If reported on a Javadoc link, correct the parameter type syntax inside
  `{@link ...}` or `@see`.
