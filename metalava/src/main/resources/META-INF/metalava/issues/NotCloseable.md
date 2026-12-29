## Why This Happens

A class declares one or more resource-releasing methods (`close`, `release`, `destroy`,
`finish`, `finalize`, `disconnect`, `shutdown`, `stop`, `free`, or `quit`) without
implementing `java.lang.AutoCloseable` (or `java.io.Closeable`).

Implementing `AutoCloseable` allows Java callers to manage resource lifetimes safely with
`try`-with-resources blocks and Kotlin callers to use the `.use { ... }` extension
function, reducing resource leaks.

## Example

```java
// Releases resources with release() but does not implement AutoCloseable.
public final class MediaSessionHandle {
    public void release() { ... }
}
```

```java
// Implements AutoCloseable so callers can use try-with-resources or Kotlin's use().
public final class MediaSessionHandle implements AutoCloseable {
    @Override
    public void close() { ... }
}
```

## How to Fix

- Implement `java.lang.AutoCloseable` (or `java.io.Closeable` if `close()` throws
  `IOException`) and provide a `close()` method that releases the held resources.
- If the class already has a domain-specific lifecycle method (such as `release()` or
  `disconnect()`), either replace it with `close()` for new APIs or have `close()`
  delegate to it.
- If the matched method does not represent a closeable resource lifetime (for example,
  stopping an animation or playback state), suppress the warning.

## Limitations

- Metalava's diagnostic message mentions `CloseGuard` in addition to `AutoCloseable`, but
  the Android API guidelines only require `AutoCloseable`; `android.util.CloseGuard` is
  Android API 30+ only and is unavailable in non-Android or Kotlin Multiplatform targets.
- Detection is purely heuristic: Metalava matches 10 method names (`close`, `release`,
  `destroy`, `finish`, `finalize`, `disconnect`, `shutdown`, `stop`, `free`, `quit`)
  without checking whether the method is `static`, accepts parameters, or actually owns
  releasable resources. This can false-positive playback, animation, or state-machine
  methods while missing alternative cleanup names such as `dispose()`, `recycle()`, or
  `cancel()`.
- The check is skipped when an Android manifest declares `minSdkVersion < 19`, but runs
  by default when no manifest sets `minSdkVersion`.
