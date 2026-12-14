## Why This Happens

An API return type, parameter, or field references `java.util.BitSet` (either directly or
nested inside a generic or array type).

`BitSet` is mutable, relatively heavyweight to allocate, and lacks type safety compared
to primitive bitmasks (`int` or `long` with `@IntDef`/`@LongDef(flag = true)`) or
standard collection interfaces.

## Example

```java
// Exposes mutable java.util.BitSet in the API.
@NonNull
public BitSet getSupportedFeatures() { ... }
```

```java
// Uses a primitive long bitmask (or a Set<Integer> if unbounded).
@FeatureFlags
public long getSupportedFeatures() { ... }
```

## How to Fix

- For a bounded set of flags (up to 64 bits), use an `int` or `long` bitmask annotated
  with a hidden `@IntDef(flag = true)` or `@LongDef(flag = true)` typedef.
- For an unbounded or sparse set of elements, use a standard `Set` or `List` interface
  (or `SparseBooleanArray` where appropriate in internal/Android-specific structures).

## Limitations

- Metalava checks return types, parameters, and fields (including generic type arguments
  and arrays), but does not inspect record components, type parameter bounds, or
  supertypes.
