## Why This Happens

A collection or non-primitive array in a return type, field, or callback/listener
parameter declares a nullable element type (for example, `List<String?>` or
`Array<String?>`) where the overridden supertype does not already allow nullable elements.

Collections containing `null` elements force every consumer to guard against `null` while
iterating, often mask missing data modeling, and are incompatible with immutable
collection factories such as `List.of(...)` and `Set.of(...)` that reject `null`.

## Example

```kotlin
// Exposes a List with nullable String elements.
fun getLabels(): List<String?> = ...
```

```kotlin
// Uses non-null elements (or a dedicated sentinel/wrapper type if absence matters).
fun getLabels(): List<String> = ...
```

## How to Fix

- Make the collection element type non-null (for example, `List<String>` instead of
  `List<String?>`, or `List<@NonNull String>` in Java with type-use annotations) and omit
  absent entries rather than inserting `null`.
- If positional absence is genuinely meaningful, model each entry with a wrapper type or
  use a `Map` keyed by index/identifier instead of embedding `null` elements.

## Limitations

- For `Map<K, V>` and other multi-type-argument collections, Metalava inspects only the
  first type argument (`K` in `Map<K, V>`) and completely ignores nullable map values
  (`V`), so `Map<String, Int?>` is not flagged.
- Metalava runs this check only on return types, fields, and callback/listener parameters
  (not regular method or constructor parameters), and skips overrides whose supertype
  already has a nullable element type.
- Explicit guideline prose on collection element nullability has shifted between older
  and newer versions of the Android API guidelines; this check remains a suppressible
  `warning` when nullable elements are genuinely required.
