## Why This Happens

A non-`suspend` method or constructor outside UI packages accepts a callback
parameter whose type ends with `Listener`, `Callback`, or `Callbacks`, and no
overload with the same name accepts a `java.util.concurrent.Executor`.

Without an explicit `Executor` parameter, callers cannot control which thread
delivers callback invocations (for example, running on a background thread
instead of blocking the main thread or binding to an implicit `Handler`).

## Example

```java
// Callback registration gives callers no control over callback thread delivery.
public void registerDeviceCallback(@NonNull DeviceCallback callback) {}
```

```java
// Accept an Executor so callers control which thread runs callbacks.
public void registerDeviceCallback(
        @NonNull Executor executor, @NonNull DeviceCallback callback) {}
```

## How to Fix

- Add an `Executor` parameter (or an overload taking `Executor`) placed before
  the callback parameter so the callback remains last for Kotlin trailing-lambda
  syntax.
- On Android platform APIs, annotate the `Executor` parameter with
  `@CallbackExecutor` (and `@NonNull`).
- Do not add `android.os.Handler` overloads; prefer `Executor`.

## Limitations

- Detection relies strictly on parameter type names ending in `Listener`,
  `Callback`, or `Callbacks`. Metalava does not check modern callback types such
  as `android.os.OutcomeReceiver`, `java.util.function.Consumer`, `Runnable`, or
  Kotlin function types/lambdas.
- Metalava does not check for `@CallbackExecutor` on the `Executor` parameter
  and does not flag `android.os.Handler` parameters.
- Methods starting with `unregister`, `remove`, or `on<Event>`, Kotlin `suspend`
  functions, and classes in UI packages (`animation`, `view`, `graphics`,
  `transition`, `widget`, `webkit`) or UI framework classes (`ActionBar`,
  `Dialog`, `Application`, `Activity`, `Fragment`, `Loader`) are exempt. Methods
  starting with `clear` are not automatically exempt if they take a callback.
