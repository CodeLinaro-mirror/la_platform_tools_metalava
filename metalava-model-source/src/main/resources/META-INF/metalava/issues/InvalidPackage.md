## Why This Happens

Metalava's PSI source model could not resolve the package declared for a source
class—typically because the `package` statement in the file does not match the
directory layout under `--source-path`, or the file lacks a valid package
hierarchy.

## How to Fix

- Ensure the `package` declaration at the top of the source file matches its
  relative directory path under the configured `--source-path`.
- Verify that the correct source root directory was passed to `--source-path`.

## Limitations

This check is emitted by Metalava's PSI source model provider.
