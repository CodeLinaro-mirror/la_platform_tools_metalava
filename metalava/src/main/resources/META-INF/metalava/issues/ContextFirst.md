## Why This Happens

A method or constructor accepts an `android.content.Context` or
`android.content.ContentResolver` parameter after the first value parameter
(when the first value parameter is not already of that same type).

`Context` and `ContentResolver` are fundamental, distinctive scoping objects in
Android APIs. Placing them consistently as the first parameter makes signatures
predictable across the platform and aligns with putting the most distinctive
parameters first.

## Example

```java
// Context appears after another argument.
public static void startSync(@NonNull String accountId, @NonNull Context context) {}
```

```java
// Context is placed as the first value parameter.
public static void startSync(@NonNull Context context, @NonNull String accountId) {}
```

## How to Fix

- Move the `Context` or `ContentResolver` parameter to be the first value
  parameter of the method or constructor.
- In Kotlin extension functions, Kotlin receiver parameters are skipped by this
  check, so `Context` should be either the receiver or the first regular value
  parameter.

## Relationship to API Guidelines and Limitations

- **Known bug with both types:** Metalava checks `Context` and `ContentResolver`
  independently against the single first value parameter. Any method taking
  **both** `Context` and `ContentResolver` will always report `ContextFirst` on
  whichever parameter comes second (consider passing only `Context`, since
  `Context.getContentResolver()` provides the resolver).
- The linked Android API Guideline states the general rule ("most distinctive
  parameters first") without explicitly singling out `Context` or
  `ContentResolver`.
