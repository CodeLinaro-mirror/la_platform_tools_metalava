## Why This Happens

While traversing `--source-path` directories to discover source files, Metalava
encountered a symbolic link to a directory and skipped it to avoid infinite
traversal cycles or unintended duplicate scanning.

## How to Fix

- Pass the real target directory directly via `--source-path` or explicit source
  file lists if its files should be analyzed by Metalava.
- Otherwise, no action is required; this diagnostic is informational (`info`).
