## Why This Happens

Metalava reports `UserHandleName` for two distinct checks:

1. **Methods taking `UserHandle`:** A non-callback method on a non-`*Manager`
   class (excluding `LauncherApps`, `UserHandle`, and `UserManager`) accepts an
   `android.os.UserHandle` parameter, but its name does not end with `AsUser` or
   `ForUser`.
2. **Parameter-holder class naming (`checkParams`):** A class name ends with
   `Param`, `Parameter`, `Parameters`, `Arg`, `Args`, `Argument`, `Arguments`,
   `Options`, or `Bundle` (excluding `*Params`, `ActivityOptions`,
   `BroadcastOptions`, `Bundle`, `BaseBundle`, and `PersistableBundle`), where
   Metalava suggests ending the class name with `Params`.

## Example

```java
// Case 1: Method taking UserHandle without AsUser or ForUser suffix.
public void startTask(@NonNull Intent intent, @NonNull UserHandle user) {}

// Case 2: Parameter-holder class ending in Options instead of Params.
public final class SyncOptions {}
```

```java
// Case 1: Suffix clearly signals cross-user execution.
public void startTaskAsUser(@NonNull Intent intent, @NonNull UserHandle user) {}

// Case 2: Consistent *Params suffix (or suppress if another name is preferred).
public final class SyncParams {}
```

## How to Fix

- For non-manager methods taking `UserHandle`, suffix the method name with
  `AsUser` (for actions performed as that user) or `ForUser` (for queries
  targeting that user).
- For parameter-holder classes, rename the class to `<Domain>Params` (or a more
  meaningful domain noun such as `SyncRequest` or `SyncConfig`), or suppress
  `UserHandleName` if a suffix like `*Options` is intentional.

## Relationship to API Guidelines and Limitations

- **Dual-purpose issue bug:** Due to a historical copy-paste bug in
  `ApiLint.kt`, `checkParams` reuses `UserHandleName` even though parameter
  class naming is unrelated to `UserHandle`. Suppressing `UserHandleName` on a
  class or build suppresses both checks together.
- Neither the `*AsUser`/`*ForUser` suffix rule nor a universal `*Params` class
  naming mandate is formally documented in the public Android API Guidelines.
