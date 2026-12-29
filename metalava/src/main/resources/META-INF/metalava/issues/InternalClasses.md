## Why This Happens

A public API class belongs to the `com.android.` package namespace.

In the Android platform, `com.android.*` packages (most notably
`com.android.internal.*`) are reserved for internal implementation code rather
than public SDK APIs, which belong under `android.*` (or `androidx.*` for
Jetpack libraries).

## Example

```java
// Public class exposed under the com.android.* namespace.
package com.android.internal.media;

public final class CodecHelper {}
```

```java
// Expose public platform APIs under an android.* package (or hide internal
// implementation classes).
package android.media;

public final class CodecInfo {}
```

## How to Fix

- If the class is an internal implementation detail, hide it from the public API
  surface (`@hide`, package-private, or `internal`).
- If the class is an intentional Android platform API, move it to an appropriate
  `android.*` package.
- If you are building an OEM extension library that intentionally uses
  `com.android.extensions.*`, suppress or disable `InternalClasses` in your
  Metalava configuration.

## Relationship to API Guidelines and Limitations

- Metalava flags every class whose qualified name starts with `com.android.`,
  not only `com.android.internal.*`.
- This rule is not documented in the public Android API Guidelines, and it
  conflicts with OEM shared-library conventions that intentionally publish APIs
  under `com.android.extensions.<feature>`.
