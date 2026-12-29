## Why This Happens

An IntelliJ-format external `annotations.xml` file passed to Metalava references
a class, method, constructor, parameter, or field that does not exist in the
analyzed codebase.

This usually happens when an API element was renamed, removed, or changed
signature without updating the external `annotations.xml` file.

## How to Fix

- Update or remove stale entries in the external `annotations.xml` file so they
  match the current codebase signatures.

## Limitations

This issue defaults to `hidden` so legacy `annotations.xml` files covering
multiple SDK versions or modules do not break unrelated builds unless explicitly
enabled.
