## Why This Happens

A Java `record` declares a component whose type is or contains an array (such as
`byte[]`, `String[]`, or `List<int[]>`).

The compiler-generated `equals()`, `hashCode()`, and `toString()` methods on a
Java `record` operate on arrays by reference identity rather than by element
contents, which causes surprising equality and hashing behavior. Arrays are also
mutable, undermining the immutable value semantics expected of a `record`.

## Example

```java
// Array component breaks default record equality and mutability guarantees.
public record Payload(@NonNull String id, @NonNull byte[] bytes) {}
```

```java
// Use an immutable container or collection type instead of an array.
public record Payload(@NonNull String id, @NonNull List<String> tags) {}
```

## How to Fix

- Replace object array components with an immutable `List` (making a defensive
  copy in a compact constructor) or another immutable value wrapper.
- For binary or primitive data (such as `byte[]`), wrap the data in a dedicated
  immutable class (or avoid exposing a `record` and write a regular `final`
  class with explicit `equals`, `hashCode`, and defensive copying).

## Relationship to API Guidelines and Limitations

- Unlike `ArrayReturn`, this check flags every array type anywhere inside a
  record component, including primitive arrays (`byte[]`, `int[]`), `String[]`,
  and nested arrays such as `List<byte[]>`.
- Metalava reports this error even if the `record` manually overrides
  `equals()`, `hashCode()`, and `toString()`.
- Java `record` classes are not currently covered in the public Android API
  Guidelines.
