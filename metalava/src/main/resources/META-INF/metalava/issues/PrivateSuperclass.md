## Why This Happens

An exposed API class directly extends a `private` source superclass (or
implements a `private` source interface directly or indirectly). Because
private types are not part of the API surface and cannot appear in stubs,
Metalava warns when a public API type depends on a private supertype.

## How to Fix

- Prefer composition over inheriting from a private class.
- If shared inheritance is necessary, make the superclass a visible API class
  or keep only internal implementation details private.

## Limitations

This check inspects the direct source superclass and all (direct or transitive)
source interfaces in the analyzed codebase. Package-private superclasses are
not reported by `PrivateSuperclass` (or `HiddenSuperclass`) and are silently
stripped from stubs unless referenced in a member signature (`ReferencesHidden`).
