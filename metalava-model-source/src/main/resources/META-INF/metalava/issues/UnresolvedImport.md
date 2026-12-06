## Why This Happens

A Java `import` statement in an analyzed source file could not be resolved
against the provided `--source-path` and `--classpath`.

Unresolved imports can cause Metalava to misresolve unqualified type names in
API signatures or Javadoc `{@link ...}` references.

## How to Fix

- Remove unused or broken `import` statements from the source file.
- If the imported symbol is valid, ensure the dependency JAR or source directory
  providing it is included on Metalava's `--classpath` or `--source-path`.

## Limitations

This informational diagnostic is emitted by Metalava's PSI source model
provider for Java `import` statements.
