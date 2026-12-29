## Why This Happens

A class declares a non-overriding method ending in `Callback` or `Listener`
whose name starts with `register`, `unregister`, `add`, or `remove` (excluding
`removeAll*`), but does not declare the matching counterpart method
(`unregister`/`register` or `remove`/`add`).

When callers register or add a callback, they need a symmetric method to
unregister or remove it to avoid memory leaks and unwanted event deliveries
after a component's lifecycle ends.

## Example

```java
// Declares registerStatusCallback without a matching unregisterStatusCallback.
public void registerStatusCallback(
        @NonNull Executor executor, @NonNull StatusCallback callback) {}
```

```java
// Symmetric registration and unregistration pair.
public void registerStatusCallback(
        @NonNull Executor executor, @NonNull StatusCallback callback) {}

public void unregisterStatusCallback(@NonNull StatusCallback callback) {}
```

## How to Fix

- Add the matching `unregister*`/`register*` or `remove*`/`add*` method with the
  exact matching suffix (for example, `addStateListener` paired with
  `removeStateListener`).
- If the registration is meant to be one-shot and does not persist after the
  operation finishes, name the method after the action (such as `fetchStatus`)
  rather than `register*`/`add*`.

## Limitations

- Metalava only checks methods whose names end with `Callback` or `Listener` and
  start with `register`/`unregister` or `add`/`remove` (ignoring `removeAll*`
  and overriding methods).
- Pairing is matched by method name only; Metalava does not check parameter
  types or arity between the paired methods.
- Metalava does not check `set*Callback`/`clear*Callback` pairs, non-callback
  `register*`/`unregister*` pairs, mixed `add` vs. `register` style within a
  class, or disallowed `get*Callback()` getters.
