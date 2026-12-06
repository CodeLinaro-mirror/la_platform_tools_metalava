## Why This Happens

A Kotlin function or constructor declares a parameter with a default value before a
required parameter (other than a single trailing lambda or SAM-compatible parameter).

When optional parameters precede required parameters, Kotlin callers cannot omit the
optional parameter without using named arguments for all subsequent required parameters,
and `@JvmOverloads` cannot generate an overload that omits an earlier default parameter
while keeping a later required parameter.

## Example

```kotlin
// Optional parameter "prefix" precedes required parameter "name".
@JvmOverloads
fun formatGreeting(prefix: String = "Hello", name: String): String = "$prefix, $name"
```

```kotlin
// Required parameters come first; optional parameters come after (before any trailing lambda).
@JvmOverloads
fun formatGreeting(name: String, prefix: String = "Hello"): String = "$prefix, $name"
```

## How to Fix

- Reorder the parameter list so all required parameters come first, followed by
  parameters with default values, with any single trailing lambda/SAM parameter placed
  last.

## Limitations

- Metalava checks Kotlin callables only (handling the synthetic `Continuation` parameter
  on `suspend` functions); it does not check parameter ordering across overloaded Java
  methods.
- Note that the published `#default-value-jvmoverloads` guideline and Kotlin-Java
  interop `#function-overloads` guide currently include an example
  (`fun sayHello(prefix: String = "Dr.", name: String)`) that violates this check; follow
  the required-parameters-first ordering enforced here.
