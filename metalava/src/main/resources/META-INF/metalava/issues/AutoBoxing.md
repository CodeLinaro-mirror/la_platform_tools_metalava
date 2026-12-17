## Why This Happens

An API return type, parameter, or field uses a boxed primitive class (`Boolean`, `Byte`,
`Short`, `Integer`, `Long`, `Float`, `Double`) or `java.lang.Number` instead of a
primitive type.

Boxed primitives introduce heap allocation overhead, nullability ambiguity, and
auto-boxing/unboxing boilerplate for Java callers. Even when a value is optional, APIs
typically prefer a primitive type paired with a documented sentinel value, a separate
presence check (such as `hasFoo()`), or method overloads.

## Example

```java
// Uses boxed Integer for a parameter and return type.
@Nullable
public Integer getTimeoutMillis() { ... }

public void setRetryCount(@NonNull Integer count) { ... }
```

```java
// Uses primitive types instead of boxed wrappers.
public int getTimeoutMillis() { ... }

public void setRetryCount(int count) { ... }
```

## How to Fix

- Replace boxed primitive types (`Integer`, `Long`, `Boolean`, `Float`, `Double`, etc.)
  with their unboxed primitive equivalents (`int`, `long`, `boolean`, `float`, `double`).
- If an API previously used `@Nullable Integer` to represent an absent value, consider a
  well-documented sentinel constant (such as `-1` or `UNSET`), a companion `has*()`
  method, or overloaded methods.
- Note that in Kotlin, nullable primitive types such as `Int?` compile to boxed JVM types
  (`java.lang.Integer`) and trigger this check.

## Limitations

- Metalava checks `Number`, `Byte`, `Double`, `Float`, `Integer`, `Long`, `Short`, and
  `Boolean`, but omits `java.lang.Character`.
- `java.lang.Number` is flagged even though the Android API guidelines focus on boxed
  primitive wrapper types rather than `Number`.
- Only top-level class types on return types, parameters, and fields are checked; boxed
  generic type arguments (such as `List<Integer>`, where Java requires boxing), boxed
  arrays (such as `Integer[]`), and Java `record` components are not flagged.
