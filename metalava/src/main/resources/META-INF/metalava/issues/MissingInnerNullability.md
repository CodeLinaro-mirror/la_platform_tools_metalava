## Why This Happens

A nested type argument (such as the `String` in `List<String>`) or an array component
type (such as the `String` in `String[]`) in a Java API lacks an explicit type-use
`@NonNull` or `@Nullable` annotation.

Even when the outer type (`@NonNull List<String>`) is annotated, leaving inner generic
arguments or array elements unannotated exposes platform types (`List<String!>`) to
Kotlin callers and leaves element nullability ambiguous for Java static analysis.

## Example

```java
// Outer List is annotated, but inner String type argument has platform nullability.
@NonNull
public List<String> getNames() { ... }
```

```java
// Uses type-use nullability annotations on both outer type and inner type argument.
public @NonNull List<@NonNull String> getNames() { ... }
```

## How to Fix

- Annotate generic type arguments and array component types with type-use (`TYPE_USE`)
  `@NonNull` or `@Nullable` annotations (for example, `androidx.annotation.NonNull` /
  `android.annotation.NonNull` configured for `TYPE_USE`, or JSpecify annotations where
  supported by your project).
- Be careful when annotating previously released APIs: tightening inner type nullability
  can be source-breaking for Kotlin callers.

## Limitations

- This issue defaults to `hidden` and must be explicitly enabled (for example, with
  `--warning MissingInnerNullability` or `--error MissingInnerNullability`).
- The check skips type variables (`T`), inherited non-overridden members, and non-legacy
  type-use sites, and cannot verify that implementations actually prevent `null` elements
  at runtime.
- Java declaration-only nullability annotations (without `@Target(ElementType.TYPE_USE)`)
  cannot be placed on generic type arguments or array component types; adopting this
  check requires `TYPE_USE`-capable nullability annotations.
