## Why This Happens

Either a field's compile-time constant value changed (or became non-constant /
newly constant), or an annotation element's `default` value was changed or
removed compared to the previously released API.

Java and Kotlin compilers inline `static final` primitive and `String`
compile-time constants directly into caller bytecode. Changing a constant's
value leaves already-compiled callers using the old literal silently, breaking
binary compatibility without even raising a linkage error. Changing an
annotation element's `default` value changes runtime behavior for compiled
callers that omitted the attribute, and removing the `default` value also breaks
source compilation for callers that omit the attribute.

## Example

```java
// Previously released API
public final class Protocol {
    public static final int VERSION = 1;
}
```

```java
// Breaking: compiled callers still have 1 inlined in their bytecode.
public final class Protocol {
    public static final int VERSION = 2;
}
```

## How to Fix

- Restore the field's original compile-time constant value or the annotation
  method's original `default` value.
- If a new constant value is needed, introduce a new constant field (for
  example, `VERSION_2`) and deprecate the old one if appropriate.
- Note that *adding* a `default` value to an annotation method that previously
  had none is compatible and allowed.

## Relationship to API Guidelines and Limitations

- Metalava currently categorizes `ChangedValue` as `BinaryCompatibilityOnly`
  (and therefore skips items that do not exist in bytecode), even though
  removing an annotation `default` value (including on `RetentionPolicy.SOURCE`
  annotations) or making a compile-time constant non-constant also breaks source
  compatibility (for example, in `switch` labels or annotation arguments).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
