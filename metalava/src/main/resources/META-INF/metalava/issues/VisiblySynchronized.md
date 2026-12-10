## Why This Happens

A public API method includes the `synchronized` modifier in its signature.

Declaring a public method `synchronized` locks on the receiver instance (`this`)
or class object (`MyClass.class`), both of which are visible to external callers.
Any caller that synchronizes on the same object can cause unexpected deadlocks
or lock contention, and the locking strategy becomes exposed in the API
signature.

## Example

```java
// Exposes locking on `this` in the public method signature.
public final class SessionCache {
    public synchronized void clear() { ... }
}
```

```java
// Synchronize internally on a private lock object instead.
public final class SessionCache {
    private final Object mLock = new Object();

    public void clear() {
        synchronized (mLock) {
            ...
        }
    }
}
```

## How to Fix

- Remove `synchronized` from the public method signature and synchronize inside
  the method body on a `private final Object` lock field (or use a private
  `java.util.concurrent.locks.Lock` or thread-safe data structure).

## Limitations

- Metalava only checks the `synchronized` modifier on method declarations. It
  cannot inspect method bodies to detect `synchronized (this)` or
  `synchronized (MyClass.class)` blocks, which carry the same external lock
  exposure hazard.
