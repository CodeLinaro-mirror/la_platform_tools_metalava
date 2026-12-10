## Why This Happens

A method or constructor declares a parameter whose type ends with `Callback`,
`Callbacks`, or `Listener`, followed by one or more additional parameters (other
than a Kotlin `suspend` function's synthetic `Continuation`).

Placing the callback or listener parameter last keeps the most distinctive
identifying parameters first and enables Kotlin callers to use trailing-lambda
syntax for single-abstract-method (SAM) listeners.

## Example

```java
// Listener parameter appears before other arguments.
public void openFileAsync(
        @NonNull OnFileOpenedListener listener,
        @NonNull String name,
        int flags) {}
```

```java
// Listener parameter is placed last.
public void openFileAsync(
        @NonNull String name,
        int flags,
        @NonNull OnFileOpenedListener listener) {}
```

## How to Fix

- Move the callback or listener parameter to the end of the parameter list (for
  example, `(Executor executor, FooCallback callback)` rather than
  `(FooCallback callback, Executor executor)`).

## Relationship to API Guidelines and Limitations

- **Major exemption gap:** Metalava skips every method whose name contains
  `Listener` or `Callback` (such as `registerFooCallback(callback, executor)` or
  `addBarListener(listener, flags)`), even though the Android API Guidelines
  (`#provide-executor` and `#distinctive-params-first`) explicitly require the
  callback parameter to be last on registration methods as well.
- Detection checks only parameter type names ending in `Callback`, `Callbacks`,
  or `Listener`; other SAM types (such as `Runnable` or `Consumer`) are covered
  separately for Java methods by `SamShouldBeLast`.
- When multiple callback parameters appear at the end of the parameter list, any
  non-callback parameter after the first callback parameter is flagged.
