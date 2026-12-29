## Why This Happens

A public API method or constructor declares `throws android.os.RemoteException` outside
the low-level IPC classes where it is expected (`Binder`, `IBinder`, and
`ContentProviderClient`).

When a client calls into the Android system server, a `RemoteException` typically means
the system process has crashed or the caller is being torn down—conditions an app cannot
meaningfully recover from. Exposing `RemoteException` as a checked exception adds
boilerplate `try`/`catch` blocks at every call site without enabling real recovery.

## Example

```java
// Leaks low-level IPC RemoteException into a public manager API.
public void updateStatus(int status) throws RemoteException {
    mService.updateStatus(status);
}
```

```java
// Rethrows RemoteException as a RuntimeException via rethrowFromSystemServer().
public void updateStatus(int status) {
    try {
        mService.updateStatus(status);
    } catch (RemoteException e) {
        throw e.rethrowFromSystemServer();
    }
}
```

## How to Fix

- Catch `RemoteException` internally and rethrow it using
  `e.rethrowFromSystemServer()` (when calling `system_server`) or `e.rethrowAsRuntimeException()`.
- Remove `RemoteException` from the method's `throws` clause (and do not add
  `RuntimeException` to the `throws` clause).

## Limitations

- Metalava checks only for the exact type `android.os.RemoteException` in `throws`
  clauses (exempting `android.content.ContentProviderClient`, `android.os.Binder`, and
  `android.os.IBinder`); subclasses such as `DeadObjectException` or
  `TransactionTooLargeException` are not flagged.
- Metalava cannot inspect method bodies to verify that caught `RemoteException`
  instances are rethrown properly rather than silently swallowed.
