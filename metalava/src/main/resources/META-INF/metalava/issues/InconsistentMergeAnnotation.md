## Why This Happens

An external annotation being merged into the codebase via
`--merge-qualifier-annotations` specifies a nullability annotation (`@Nullable`
or `@NonNull`) that directly conflicts with an existing nullability annotation
already declared in the source code (for example, source declares `@NonNull`
while the merged annotation declares `@Nullable`, or vice versa).

## How to Fix

- Reconcile the source annotation and the external merge annotations so both
  specify the same nullability contract.
- Once nullability is declared directly in source code, remove the redundant
  entry from the external annotations file.

## Limitations

This check runs only when merging external qualifier annotations and compares
top-level nullability annotations on matched items; it does not check runtime
null enforcement inside method bodies.
