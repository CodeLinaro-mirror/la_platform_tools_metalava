## Why This Happens

A `*Callback` or `*Listener` interface or abstract class has no fields, no
explicit constructors, and exactly two `void on*(NonPrimitive)` methods, one of
which is an error method (`onError*` or `onFail*`) accepting a `Throwable` (or
subclass).

Such a type duplicates the standard result-or-error callback shape. Creating a
bespoke two-method callback for every asynchronous operation fragments the API
surface and prevents callers from reusing standard coroutine, future, or
`OutcomeReceiver` adapters.

## Example

```java
// Bespoke two-method result/error callback duplicates OutcomeReceiver.
public interface LoadDataCallback {
    void onResult(@NonNull Data result);
    void onError(@NonNull IOException error);
}
```

```java
// Platform API: use OutcomeReceiver<R, E> with an Executor.
public void loadDataAsync(
        @NonNull Executor executor,
        @NonNull OutcomeReceiver<Data, IOException> callback) {}
```

## How to Fix

- In Android platform APIs (API 31+), replace the custom callback type with
  `android.os.OutcomeReceiver<Result, ThrowableSubtype>` (paired with an
  `Executor`).
- In AndroidX or Kotlin-first libraries, prefer a `suspend fun` (returning the
  result directly and throwing on failure) or `ListenableFuture<Result>` for
  Java callers.
- If the callback delivers multiple updates over time (streaming events rather
  than a single result/error), add clear streaming methods or suppress
  `GenericCallbacks` if a dedicated callback interface is genuinely needed.

## Limitations

- Metalava only flags `*Callback`/`*Listener` types with exactly two
  single-parameter `void on*` methods (no fields, no explicit constructors)
  where one method starts with `onError` or `onFail` and accepts a `Throwable`
  subtype.
- Callbacks whose error method takes a primitive error code (such as
  `@IntDef int errorCode`), takes multiple parameters, or uses a different error
  method name are not flagged.
- Custom single-method SAM interfaces that duplicate `java.util.function.*`
  types (such as `Consumer` or `Runnable`) are not checked by this issue.
