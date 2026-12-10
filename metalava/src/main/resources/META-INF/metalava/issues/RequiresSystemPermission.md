## Why This Happens

A method on a `@SystemService` class (or `android.content.pm.PackageManager`)
in the `system` API surface either lacks a `@RequiresPermission` annotation or
references permissions that are not declared with a non-normal, non-dangerous,
non-ephemeral protection level in the `AndroidManifest.xml` passed via
`--manifest`.

System APIs exposed to privileged apps are generally expected to be gated by
privileged/signature permissions rather than unguarded or normal/dangerous app
permissions.

## How to Fix

- Add `@RequiresPermission(...)` naming a privileged or signature permission
  declared in `AndroidManifest.xml`.
- If the method is intentionally a read-only or privileged-only data operation
  that does not enforce a manifest permission (for example, gated by SELinux or
  process UID), suppress or baseline the finding with justification.

## Limitations

This check defaults to `hidden` and runs only when the target API surface is
named `system`, `--manifest` is supplied, and the declaring class is annotated
with `@SystemService` or is `PackageManager`. It checks annotation and manifest
metadata only and cannot verify runtime permission enforcement inside method
bodies or cover non-`@SystemService` system API classes.
