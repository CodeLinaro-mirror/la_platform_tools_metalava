## Why This Happens

Metalava encountered an unexpected error while extracting external annotations
(`--extract-annotations`) or merging external qualifier annotations
(`--merge-qualifier-annotations`). Common
causes include:

- A typedef annotation (`@IntDef`, `@LongDef`, or `@StringDef`) referencing an
  unresolvable constant field during annotation extraction.
- Malformed XML, unreadable archives, or I/O failures while reading external
  annotations inputs during annotation merging.

## How to Fix

- Check the specific diagnostic message for the failing constant reference or
  external annotations file path.
- Ensure every constant listed in a typedef annotation resolves on the
  compilation classpath, and verify that all external annotation XML/ZIP files
  are well-formed and readable.
