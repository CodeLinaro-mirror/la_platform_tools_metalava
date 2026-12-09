## Why This Happens

An external annotations file supplied via `--merge-qualifier-annotations` or
`--merge-inclusion-annotations` contains annotations for a class, method,
constructor, parameter, or field that does not exist in the target codebase.

Stale merge entries often indicate that an annotated API was renamed, moved, or
deleted while the external stub/annotations file still references the old
signature.

## How to Fix

- Update the external qualifier or inclusion annotations source so its signatures
  match the current codebase.
- Remove entries for APIs that have been deleted or moved out of this module.
