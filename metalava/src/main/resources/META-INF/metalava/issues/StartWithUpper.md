## Why This Happens

A public class, interface, enum, or annotation type's simple name does not start
with an uppercase ASCII letter (`A`–`Z`).

Standard Java and Kotlin style conventions require type names to use PascalCase
(`UpperCamelCase`) so types are visually distinct from methods, fields, and
packages.

## Example

```java
// Class name starts with a lowercase letter.
public final class audioConfig {}
```

```java
// Class name uses PascalCase starting with an uppercase letter.
public final class AudioConfig {}
```

## How to Fix

- Rename the class or interface to start with an uppercase ASCII letter in
  `UpperCamelCase`.

## Limitations

- Only checks that the first character of the simple name is in `'A'..'Z'`; it
  does not validate full PascalCase formatting beyond the first character (other
  than acronym checks in `AcronymName`).
- Kotlin top-level declaration facade classes and legacy platform packages
  (`android.opengl.*`, `android.renderscript.*`, `android.database.sqlite.*`,
  and `android.R.*`) are exempt.
