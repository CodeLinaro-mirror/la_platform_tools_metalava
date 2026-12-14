## Why This Happens

A package or overview documentation file (such as `package.html` or
`overview.html`) was passed directly to Metalava, but its path does not lie
under any directory listed in `--source-path`. Metalava needs the containing
source root to determine the file's package name.

## How to Fix

- Add the root directory containing the `package.html` or `overview.html` file
  to `--source-path`, or pass the file from inside an existing configured source
  root.
