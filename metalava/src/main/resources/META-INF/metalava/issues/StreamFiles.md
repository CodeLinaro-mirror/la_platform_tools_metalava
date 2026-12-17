## Why This Happens

A method or constructor accepts a `java.io.File` parameter without providing a companion
overload of the same name that accepts a stream (`InputStream` or `OutputStream`) or a
file descriptor (`ParcelFileDescriptor` or `FileDescriptor`).

On Android, apps frequently access content via `ContentResolver` URIs, in-memory buffers,
or scoped storage where raw filesystem paths are unavailable. Requiring a `File` forces
callers to copy data to temporary files on disk.

## Example

```java
// Only accepts java.io.File, preventing callers from passing ContentResolver streams.
public void writeData(@NonNull File destination) throws IOException { ... }
```

```java
// Provides an OutputStream overload (or accepts streams directly).
public void writeData(@NonNull File destination) throws IOException { ... }

public void writeData(@NonNull OutputStream destination) throws IOException { ... }
```

## How to Fix

- Prefer accepting `InputStream`, `OutputStream`, or `ParcelFileDescriptor` instead of
  `File` for new APIs.
- If a `File` overload is needed for convenience, provide a matching overload accepting
  `InputStream`, `OutputStream`, or `ParcelFileDescriptor` (avoid `java.io.FileDescriptor`,
  which triggers `UseParcelFileDescriptor`).

## Limitations

- Metalava's diagnostic message suggests `FileDescriptor` alongside streams, and the
  check treats a `java.io.FileDescriptor` overload as satisfying `StreamFiles`—even
  though `UseParcelFileDescriptor` forbids `java.io.FileDescriptor` as an error. Use
  `ParcelFileDescriptor` or `InputStream`/`OutputStream` instead.
- Metalava checks only whether another callable with the same name in the same class has
  a parameter of type `InputStream`, `OutputStream`, `ParcelFileDescriptor`, or
  `FileDescriptor`; it does not verify that the remaining parameters match or that both
  read and write directions are covered when needed.
