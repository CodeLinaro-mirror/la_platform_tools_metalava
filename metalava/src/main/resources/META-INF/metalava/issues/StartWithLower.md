## Why This Happens

A public method name or non-`static` field name does not begin with a lowercase
ASCII letter (`a`–`z`).

Android Java and Kotlin APIs follow lowerCamelCase naming for methods and
instance fields so they are clearly distinguished from class names and constant
fields.

## Example

```java
// Method and non-static field start with uppercase letters.
public void LoadData() {}
public final String DisplayName = "";
```

```java
// Use lowerCamelCase starting with a lowercase letter.
public void loadData() {}
public final String displayName = "";
```

## How to Fix

- Rename the method or non-`static` field to start with a lowercase letter in
  `lowerCamelCase`.
- If the field is a constant, declare it `static final` and name it in
  `UPPER_SNAKE_CASE` instead.

## Limitations

- Metalava does not exempt PascalCased `@Composable` functions returning `Unit`,
  even though the Android Kotlin Style Guide uses PascalCase for them; Compose
  APIs typically suppress or disable this check for composable functions.
- Only non-`static` fields are checked by `StartWithLower` (non-`final` `static`
  fields are not flagged here, while `static final` constants are checked by
  `AllUpper`).
- Certain legacy platform packages (`android.opengl.*`, `android.renderscript.*`,
  `android.database.sqlite.*`, and `android.system.OsConstants`) are exempt for
  method names.
