## Why This Happens

An `android.*` method or constructor is annotated with
`@RequiresPermission(conditional = true)`, which suppresses Metalava's
automatic permission documentation, but the callable's Javadoc does not mention
the permission's short name to explain when the permission is required.

## Example

```java
// Conditional permission is never explained in Javadoc.
/**
 * Queries active sessions.
 */
@RequiresPermission(
    value = android.Manifest.permission.DUMP,
    conditional = true
)
public List<Session> getSessions() { ... }
```

```java
// Explains the condition under which the permission is required.
/**
 * Queries active sessions. Passing {@code includeAll} requires
 * {@link android.Manifest.permission#DUMP}.
 */
@RequiresPermission(
    value = android.Manifest.permission.DUMP,
    conditional = true
)
public List<Session> getSessions(boolean includeAll) { ... }
```

## How to Fix

- Document the exact condition under which the permission is enforced, linking
  to the `Manifest.permission` constant in the callable's Javadoc.
- If the permission is always required unconditionally, remove
  `conditional = true`.

## Limitations

This check defaults to `hidden` and runs only on `android.*` packages
(excluding `android.icu.*`). It only verifies that the permission's short name
appears somewhere in the documentation text—it cannot verify that the prose
accurately explains the runtime condition.
