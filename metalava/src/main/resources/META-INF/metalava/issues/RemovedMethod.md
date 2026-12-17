## Why This Happens

A non-deprecated method or constructor that was present in a previously released
API surface is missing from the current API (for example, deleted, renamed,
hidden, or changed in parameter count or parameter types) and is not inherited
from an accessible supertype.

Removing a published method or constructor breaks both binary compatibility
(existing compiled callers throw `NoSuchMethodError` at runtime) and source
compatibility (callers fail to compile). Note that removing an `abstract` method
from a non-experimental abstract class or interface is reported even if the
method itself was marked experimental (for example, `@RequiresOptIn`), because
external subclasses were still forced to implement it.

## Example

```java
// Previously released API
public class Session {
    public void connect(String host) {}
}
```

```java
// Breaking: changing the parameter list removes connect(String).
public class Session {
    public void connect(String host, int port) {}
}
```

```java
// Compatible: keep the original overload and delegate to the new one.
public class Session {
    public void connect(String host) {
        connect(host, 443);
    }

    public void connect(String host, int port) {}
}
```

## How to Fix

- Restore the method or constructor with its exact original name and parameter
  types (keeping it as a delegating overload if you need a new signature).
- If the method should no longer be used in new code, keep it in the API, mark
  it `@Deprecated`, and document its replacement rather than removing it.
- For Kotlin-only callables, replacing the callable with a compatible Kotlin
  overload (matching parameter names and keeping defaults, with default values
  on any newly added trailing parameters) is permitted.
- For intentional hard removals that have been reviewed and approved under your
  project's removal policy, update the compatibility baseline.

## Limitations

- Moving a method up into an accessible superclass or superinterface is allowed.
  Soft-removing a method (for example, with `@RemovedFromApi`) keeps it in the
  removed-API compatibility surface so binary compatibility continues to be
  checked instead of raising `RemovedMethod`.
- Removing a previously deprecated method or constructor is reported separately
  as `RemovedDeprecatedMethod`.
- Metalava compares API signatures only and cannot enforce deprecation windows
  or verify that a retained delegating method preserves runtime behavior.
