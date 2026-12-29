## Why This Happens

A return type, field, or callback/listener parameter uses a nullable collection type
(`Collection`, `List`, `Set`, `Map`, `Bundle`, `PersistableBundle`, or a non-primitive
array such as `String[]`) where the overridden supertype does not already allow `null`.

Returning an empty collection (such as `Collections.emptyList()` or `emptyList()`) rather
than `null` avoids redundant `null` checks at call sites and eliminates ambiguity between
"no items" and `null` in most APIs.

## Example

```java
// Returns a nullable List when no tags are present.
@Nullable
public List<String> getTags() { ... }
```

```java
// Returns an empty non-null List instead of null.
@NonNull
public List<String> getTags() {
    return Collections.emptyList();
}
```

## How to Fix

- Change the collection type to `@NonNull` (or non-null `List<T>` in Kotlin) and return
  an empty collection (for example, `Collections.emptyList()`, `Collections.emptyMap()`,
  or `Bundle.EMPTY`) when there are no elements.
- If distinguishing between an empty collection and an absent/unrestricted value is a
  deliberate semantic part of the API contract, document both states clearly and suppress
  the warning.

## Limitations

- Metalava only checks return types, fields, and parameters of callback/listener methods
  (not regular method or constructor parameters), and skips overrides whose supertype
  already uses a nullable collection.
- Primitive arrays (such as `int[]` and `byte[]`) are excluded from this check for
  historical compatibility, even though object arrays (`Foo[]`, `String[]`) are checked.
- API Council nullability guidance has evolved: older published guidance broadly
  discouraged all nullable collections (including primitive arrays), whereas newer
  guidance allows nullable collections when `null` has a distinct semantic meaning from
  an empty collection (for example, "unrestricted" vs. "none allowed"). Because static
  analysis cannot distinguish those cases, this issue defaults to a suppressible
  `warning`.
