## Why This Happens

An API return type, parameter, or field uses a bare `byte` or `short` primitive type
instead of `int`.

Java promotes `byte` and `short` arithmetic to `int` and requires explicit casts for
integer literals (such as `(short) 1`), creating friction at call sites without saving
meaningful memory or performance for individual method arguments or return values.

## Example

```java
// Requires callers to cast integer literals to short or byte.
public void setPriority(short priority) { ... }
public byte getChannelId() { ... }
```

```java
// Uses int (optionally constrained with @IntRange) for clean call sites.
public void setPriority(@IntRange(from = 0, to = 255) int priority) { ... }
public int getChannelId() { ... }
```

## How to Fix

- Replace bare `byte` and `short` parameters, return types, and fields with `int` (or
  `long` if 64-bit range is needed), and use `@IntRange` to document and enforce narrower
  bounds when necessary.
- Continue using `byte[]` or `short[]` arrays when representing bulk binary or sample
  buffers—primitive arrays are allowed by this check.

## Limitations

- Metalava checks bare `byte` and `short` only on legacy type-use sites (return types,
  parameters, and fields); Java `record` components are not checked.
- `byte[]` and `short[]` arrays are intentionally permitted.
