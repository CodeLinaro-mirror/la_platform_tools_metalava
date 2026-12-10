## Why This Happens

A method returning `com.google.common.util.concurrent.ListenableFuture` does not end with
the `Async` suffix.

Ending `ListenableFuture`-returning methods with `Async` distinguishes them from
synchronous or blocking operations and reserves the unmodified base name for a Kotlin
`suspend` function (for example, `suspend fun loadUser()` alongside
`fun loadUserAsync(): ListenableFuture<User>`).

## Example

```java
// Omits the Async suffix on a ListenableFuture-returning method.
@NonNull
public ListenableFuture<UserProfile> loadProfile(@NonNull String userId) { ... }
```

```java
// Uses the Async suffix, reserving loadProfile for a Kotlin suspend function.
@NonNull
public ListenableFuture<UserProfile> loadProfileAsync(@NonNull String userId) { ... }
```

## How to Fix

- Rename the method to end with `Async` (for example, `loadProfileAsync`).

## Limitations

- This convention is documented in AndroidX API guidelines, not in the published Android
  API Council guidelines (note that an example under `#classes-avoid-future` even uses
  `asyncLoadFoo()` with a prefix instead of a suffix, which conflicts with this check).
- Metalava uses a substring match for
  `com.google.common.util.concurrent.ListenableFuture` on the return type string, which
  can also match wrapper return types such as `List<ListenableFuture<Foo>>` where the
  method itself returns a collection rather than a single future.
