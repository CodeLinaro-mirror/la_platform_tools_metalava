## Why This Happens

Metalava reports `AddedSealed` in two situations:

1. **Compatibility check:** The `sealed` modifier was added to a previously
   released class or interface. Making an existing extensible type `sealed`
   breaks both binary compatibility (existing compiled external subclasses throw
   `IncompatibleClassChangeError` at runtime per JVMS §5.3.5) and source
   compatibility (subclasses outside the permitted hierarchy fail to compile).
2. **Signature writing:** A Java `sealed` class or interface is being written to
   a signature file format that does not enable `java-sealed-classes=yes`.

## Example

```java
// Previously released API:
public abstract class Shape {}

// Incompatible change: adding sealed prevents external subclasses.
public abstract sealed class Shape permits Circle {}
```

## How to Fix

- Do not add `sealed` to a previously released extensible class or interface;
  introduce a new sealed type if a closed hierarchy is required.
- If reported while writing a signature file or stubs for a new Java `sealed`
  type, enable `java-sealed-classes=yes` explicitly (for example, via
  `--format=6.0:java-sealed-classes=yes`,
  `--format-defaults=java-sealed-classes=yes`, or
  `--format-overrides=java-sealed-classes=yes`).

## Relationship to API Guidelines and Limitations

Although `AddedSealed` is categorized under `SourceCompatibilityOnly`, adding
`sealed` to a previously extensible type is also binary-breaking at runtime
(and in bytecode-only compatibility runs, `SourceCompatibilityOnly` issues are
skipped). In signature-vs-signature compatibility mode, `@SuppressLint` /
`@Suppress` annotations are stripped from signature files and cannot suppress
this issue. Note also that the Android API Council guidelines' sealed-class
section currently focuses on Kotlin sealed hierarchies rather than Java
`sealed` types.
