## Why This Happens

A public API return type, non-vararg parameter, or field uses a raw object array (such as
`Foo[]`) instead of a collection interface (`List`, `Set`, or `Collection`).

Collections provide richer APIs, clearer ordering and uniqueness semantics (`List` vs.
`Set`), immutability wrappers (such as `Collections.unmodifiableList`), and better generic
type safety than Java's covariant arrays, which can throw `ArrayStoreException` at
runtime.

## Example

```java
// Uses raw object arrays in return type and parameter.
@NonNull
public Item[] getItems() { ... }

public void processItems(@NonNull Item[] items) { ... }
```

```java
// Uses List/Collection interfaces instead of raw object arrays.
@NonNull
public List<Item> getItems() { ... }

public void processItems(@NonNull Collection<Item> items) { ... }
```

## How to Fix

- Replace object arrays (`Foo[]`) with `List<Foo>`, `Set<Foo>`, or `Collection<Foo>` as
  appropriate for the API's ordering and duplicate semantics.
- For single-purpose trailing array parameters where callers pass inline arguments,
  consider using a `vararg` / `...` parameter (which is exempt from this check).
- One-dimensional primitive arrays (`byte[]`, `int[]`, `float[]`, etc.) and Kotlin-only
  APIs are exempt.

## Limitations

- Metalava exempts `String[]` for backwards compatibility with existing Android APIs even
  though the published Android API guidelines do not explicitly list `String[]` as an
  exception.
- Metalava checks `type.componentType is PrimitiveTypeItem` rather than the innermost
  component type, so multi-dimensional primitive arrays such as `int[][]` are flagged
  (suggesting `Collection<int[]>`) even though one-dimensional `int[]` is allowed.
- Only top-level array types on return types, non-vararg parameters, and fields are
  checked; nested arrays inside generic types (such as `List<Foo[]>`) are not flagged.
- Annotation interface methods and `Collection.toArray` methods are exempt.
