## Why This Happens

An API element is annotated with more than one `androidx.annotation.*Thread`
annotation (such as combining `@MainThread` and `@WorkerThread`, or `@AnyThread`
with `@UiThread`). Metalava's documentation enhancer expects a single
unambiguous threading contract per API element and cannot combine conflicting
thread annotations into generated documentation.

## Example

```java
// Invalid: declares conflicting threading annotations.
@MainThread
@WorkerThread
public void refresh() {}
```

```java
// Valid: specifies a single clear threading contract.
@AnyThread
public void refresh() {}
```

## How to Fix

- Keep only the single threading annotation that accurately describes which
  threads may call the API (for example, `@AnyThread` if it is safe to call
  from any thread).

## Limitations

This check runs only when documentation enhancement is enabled (`--doc-stubs`
or `--enhance-documentation`). Metalava does not verify thread affinity in
method bodies and does not currently forbid `@BinderThread` on public APIs
(which internal Android concurrency guidelines discourage).
