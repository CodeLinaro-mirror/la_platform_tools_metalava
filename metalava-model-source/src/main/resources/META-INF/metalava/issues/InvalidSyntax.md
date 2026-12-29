## Why This Happens

Metalava's Java or Kotlin source parser (PSI or Turbine) encountered a syntax
error while parsing an input source file. Syntax errors prevent Metalava from
accurately modeling the API declarations in that file.

## How to Fix

- Fix the Java or Kotlin syntax error at the reported file and line number,
  and verify that the module compiles cleanly with `javac` or `kotlinc`.
- Ensure the language level configured for Metalava matches the Java or Kotlin
  syntax features used in the source file.
