## Why This Happens

A non-callback method on a class whose simple name ends with `Manager`
(excluding `android.content.pm.LauncherApps`, `android.os.UserHandle`, and
`android.os.UserManager`) accepts an `android.os.UserHandle` parameter.

Android system service managers are bound to the `UserHandle` of the `Context`
from which they were retrieved. Adding per-method `UserHandle` overloads
duplicates the API surface when callers can instead obtain a user-scoped
`Context` via `Context.createContextAsUser()` (or
`Context.createPackageContextAsUser()`) and call `getSystemService()` on it.

## Example

```java
// Manager method adds a UserHandle parameter instead of using Context's user.
public final class PrintManager {
    @NonNull
    public List<PrintJob> getPrintJobs(@NonNull UserHandle user) { ... }
}
```

```java
// Operate on the Context's user; callers obtain a user-scoped Context when needed.
public final class PrintManager {
    @NonNull
    public List<PrintJob> getPrintJobs() { ... }
}
```

## How to Fix

- Remove the `UserHandle` parameter and use the user associated with the
  manager's `Context` (callers targeting another user call
  `context.createContextAsUser(user, 0).getSystemService(MyManager.class)`).
- If the method must accept special multi-user values such as `UserHandle.ALL`
  (which cannot be represented by a single-user `Context`), suppress
  `UserHandle` and document the cross-user behavior.

## Limitations

- Metalava identifies managers purely by the `*Manager` class-name suffix
  (skipping `LauncherApps`, `UserHandle`, `UserManager`, and `on<Event>`
  callback methods), so non-`*Manager` system services are not checked.
- Metalava cannot tell whether a method legitimately needs to accept
  `UserHandle.ALL` (an exception noted in the Android API Guidelines), so those
  cases require suppression.
- Bare `int userId` parameters are not checked by this issue.
