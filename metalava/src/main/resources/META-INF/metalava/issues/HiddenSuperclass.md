## Why This Happens

An exposed API class directly extends a hidden or unavailable superclass, or
directly implements a hidden or unavailable interface, that Metalava must strip
from generated API stubs and signature files.

While Metalava attempts to inline inherited visible members into the subclass,
depending on hidden supertypes can leak implementation details, break subtle
generic or overload signatures, and confuse API consumers.

## Example

```java
/** @hide */
public abstract class InternalBase {
    public void helper() {}
}

public final class PublicWidget extends InternalBase {}
```

```java
// Prefer composition over extending a hidden superclass.
public final class PublicWidget {
    private final InternalDelegate delegate = new InternalDelegate();

    public void helper() {
        delegate.helper();
    }
}
```

## How to Fix

- Replace inheritance of the hidden superclass or interface with composition
  (delegating to an internal helper object).
- If the supertype is genuinely part of the API contract, expose it on the same
  (or wider) API surface through the appropriate API review process.

## Limitations

Only direct hidden supertypes trigger `HiddenSuperclass`; hidden types
referenced in method or field signatures trigger `ReferencesHidden` (`error`).
