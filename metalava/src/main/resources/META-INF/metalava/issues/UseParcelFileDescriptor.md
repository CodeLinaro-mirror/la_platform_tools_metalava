## Why This Happens

An API return type, parameter, or field uses `java.io.FileDescriptor`, or an
`int`-returning method has a name containing `Fd`, `FD`, or `FileDescriptor`
(case-insensitive).

`java.io.FileDescriptor` has poorly defined ownership semantics and makes it easy to leak
or double-close underlying OS file descriptors. Raw `int` file descriptors are even more
error-prone. `android.os.ParcelFileDescriptor` makes descriptor ownership explicit,
implements `Closeable`, and supports safe IPC transfer.

## Example

```java
// Exposes java.io.FileDescriptor and a raw int file descriptor.
public void writeTo(@NonNull FileDescriptor fd) throws IOException { ... }
public int getSocketFd() { ... }
```

```java
// Uses ParcelFileDescriptor with explicit ownership and Closeable support.
public void writeTo(@NonNull ParcelFileDescriptor pfd) throws IOException { ... }
@NonNull
public ParcelFileDescriptor getSocketFileDescriptor() { ... }
```

## How to Fix

- Replace `java.io.FileDescriptor` parameters, return types, and fields with
  `android.os.ParcelFileDescriptor` (or `InputStream`/`OutputStream` when stream
  semantics are sufficient).
- Replace methods returning raw `int` file descriptors with methods returning
  `ParcelFileDescriptor`.
- If an `int`-returning method name coincidentally contains `Fd`/`FD` for an unrelated
  term (such as `getFddBand()`), suppress the error or rename if appropriate.

## Limitations

- `StreamFiles` currently mentions `FileDescriptor` in its diagnostic message and accepts
  a `java.io.FileDescriptor` overload, which directly conflicts with
  `UseParcelFileDescriptor` (`ERROR`). Always prefer `ParcelFileDescriptor`,
  `InputStream`, or `OutputStream`.
- Metalava checks exact top-level `java.io.FileDescriptor` on legacy type-use sites
  (returns, parameters, fields), missing `FileDescriptor` nested inside generics or
  arrays (such as `List<FileDescriptor>`), and does not flag `int` parameters named
  `*Fd*`.
- The `int`-returning method heuristic (`contains("Fd")`, `contains("FD")`, or
  case-insensitive `contains("FileDescriptor")`) can false-positive unrelated identifiers
  such as `getFddBand()`.
- Five low-level classes (`FileUtils`, `Os`, `SocketUtils`, `NativeHandle`,
  `ParcelFileDescriptor`) and `Service.dump(FileDescriptor, PrintWriter, String[])` are
  exempt, but the check still runs on non-Android JVM/KMP libraries where
  `ParcelFileDescriptor` is unavailable.
