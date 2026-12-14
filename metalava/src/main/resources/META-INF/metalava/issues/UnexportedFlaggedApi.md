## Why This Happens

An `@FlaggedApi` annotation references an `aconfig` flag whose flag metadata marks it as
not exported (`is_exported: false` or omitted).

Flags that guard public, system, or module APIs must be exported so that build systems,
CTS tests, and downstream consumers outside the defining container can query the flag's
runtime state and check whether the API is active.

## Example

```text
# .aconfig declaration missing is_exported: true
flag {
    name: "my_new_api"
    namespace: "my_namespace"
    description: "Enables my new API."
    bug: "123456789"
}
```

```text
# .aconfig declaration exported for API guarding
flag {
    name: "my_new_api"
    namespace: "my_namespace"
    description: "Enables my new API."
    bug: "123456789"
    is_exported: true
}
```

## How to Fix

- Set `is_exported: true` on the flag definition in its `.aconfig` file (or switch
  `@FlaggedApi` to an already-exported API flag).

## Limitations

- This rule applies to aconfig-flagged Android builds and has no public Android API
  guideline page.
- Metalava can only evaluate `isExported` when flag configuration metadata is supplied
  to the Metalava invocation; if no metadata is available for a flag, the check does not
  report an issue.
