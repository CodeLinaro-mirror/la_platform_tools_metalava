## Why This Happens

An API return type, parameter, or field uses `java.util.concurrent.Future` or
`java.util.concurrent.CompletableFuture`, or a public class/interface extends or
implements one of those types.

`java.util.concurrent.Future` only supports blocking `.get()` calls without completion
callbacks, encouraging main-thread stalls. `CompletableFuture` exposes a large,
mutable completion surface (`complete()`, `obtrudeValue()`, default `ForkJoinPool`
execution) that gives callers unintended control over internal work and can disrupt
threading guarantees.

## Example

```java
// Exposes CompletableFuture directly in a public API.
@NonNull
public CompletableFuture<UserProfile> loadProfile(@NonNull String userId) { ... }
```

```java
// Library API using Guava ListenableFuture (or Kotlin suspend fun).
@NonNull
public ListenableFuture<UserProfile> loadProfileAsync(@NonNull String userId) { ... }
```

```java
// Platform API using OutcomeReceiver, Executor, and optional CancellationSignal.
public void loadProfile(
        @NonNull String userId,
        @NonNull @CallbackExecutor Executor executor,
        @NonNull OutcomeReceiver<UserProfile, IOException> callback) { ... }
```

## How to Fix

- In unbundled libraries (such as AndroidX), use Kotlin `suspend` functions for Kotlin
  callers and Guava `ListenableFuture` (returned directly, not subclassed) for Java
  callers.
- In Android platform APIs, use a combination of `android.os.OutcomeReceiver<R, E>`,
  `@CallbackExecutor Executor`, and (when cancellable) `android.os.CancellationSignal`.
- Do not define public classes or interfaces that extend or implement `Future`,
  `CompletableFuture`, or `ListenableFuture`.

## Limitations

- For return types, parameters, and fields, Metalava uses substring matching against
  `java.util.concurrent.Future` and `java.util.concurrent.CompletableFuture` on legacy
  type-use sites; this misses `ScheduledFuture` and `CompletionStage` in signatures and
  skips record components and type parameter bounds.
- For class hierarchies (`extends`/`implements`), Metalava uses full type-hierarchy
  resolution (`extendsOrImplements`), which flags any class or interface extending
  `Future` (including subclasses of `ScheduledFuture` or `ListenableFuture`).
