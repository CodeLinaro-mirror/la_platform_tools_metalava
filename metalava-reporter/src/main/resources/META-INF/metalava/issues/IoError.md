## Why This Happens

Metalava encountered an underlying filesystem I/O error while reading an input
file or creating or writing an output file (for example, a source root, API
signature file, or generated stub file).

## How to Fix

- Verify that all input paths passed on the command line exist and are readable.
- Verify that output directories exist or can be created, have write
  permissions, and have sufficient disk space.
- Check that no concurrent build action is deleting or locking the same target
  files while Metalava is running.
