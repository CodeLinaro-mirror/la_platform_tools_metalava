## Why This Happens

A generic class, interface, or method declares a type parameter whose name does
not match Metalava's accepted type-variable naming pattern: either a single
uppercase ASCII letter (`T`, `E`, `K`, `V`) or a multi-character alphanumeric
name starting with an uppercase ASCII letter and ending with `T` (such as
`RequestT` or `ResultT`).

Using recognizable type variable names makes generic signatures immediately
distinguishable from concrete class and interface names.

## Example

```java
// Descriptive name without a trailing 'T' looks like a regular class name.
public interface Converter<Input, Output> {
    @NonNull
    Output convert(@NonNull Input value);
}
```

```java
// Use single uppercase letters or descriptive names ending with 'T'.
public interface Converter<InputT, OutputT> {
    @NonNull
    OutputT convert(@NonNull InputT value);
}
```

## How to Fix

- Rename single-concept type parameters to a single uppercase letter (`T`, `E`,
  `K`, `V`, `R`).
- When multiple type parameters benefit from descriptive names, use PascalCase
  followed by `T` (for example, `InputT`, `OutputT`, `RequestT`).

## Relationship to API Guidelines and Limitations

- Metalava diverges from the linked Android Kotlin Style Guide in two ways:
  - The style guide permits a single uppercase letter followed by a single
    numeral (such as `T2` or `K1`), whereas Metalava currently rejects any
    two-character name that does not end with `T`.
  - Metalava checks only `[A-Z][A-Za-z0-9]*T` for multi-character names, so
    non-PascalCase all-caps names ending in `T` (such as `ABCT` or `TT`) pass.
- Metalava checks type parameters on classes and methods only; generic
  constructors and generic Kotlin properties are not checked.
