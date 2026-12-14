## Why This Happens

A single Java package directory contains both a `package-info.java` file and a
legacy `package.html` file. Providing package documentation in both files is
ambiguous because Javadoc tooling and Metalava expect a single source of truth
per package.

## How to Fix

- Migrate any package documentation from `package.html` into the Javadoc
  comment of `package-info.java` and delete `package.html`.
