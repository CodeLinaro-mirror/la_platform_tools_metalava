## Why This Happens

An API signature file (such as `current.txt` or a previously released API file)
contains malformed syntax, inconsistent declarations, or incompatible format
headers across files loaded together (for example, mixing
`kotlin-style-nulls=yes` and `kotlin-style-nulls=no` in the same codebase).

## How to Fix

- Regenerate signature files using Metalava's update-API task instead of editing
  them by hand.
- Ensure all signature files loaded together share compatible
  `// Signature format:` header properties.
- Check the reported file and line number for truncated declarations, merge
  conflict markers, or mismatched braces.
