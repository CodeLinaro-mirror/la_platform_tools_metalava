## Why This Happens

A field, parameter, or return type references `java.net.URI`, `java.net.URL`, or
`android.net.URL`.

On Android, `android.net.Uri` is preferred over `java.net.URI` and
`java.net.URL` because it supports Android-specific `content://` and
`android.resource://` schemes cleanly, avoids DNS lookups in
`URL.equals()`/`hashCode()`, is `Parcelable`, and avoids checked
`URISyntaxException`/`MalformedURLException` boilerplate.

## Example

```java
// Uses java.net.URI instead of android.net.Uri.
public void openDocument(@NonNull java.net.URI documentUri) {}
```

```java
// Uses android.net.Uri for consistent Android URI handling.
public void openDocument(@NonNull android.net.Uri documentUri) {}
```

## How to Fix

- Replace `java.net.URI`, `java.net.URL`, and `android.net.URL` with
  `android.net.Uri` in Android APIs.
- In pure-JVM or Kotlin Multiplatform APIs where `android.net.Uri` is not
  available (or when a false positive occurs on a type like `URLConnection`),
  suppress `AndroidUri` or disable it in Metalava configuration.

## Limitations

- **Known substring-matching bug:** Metalava checks `typeString.contains(...)`
  against `java.net.URL`, `java.net.URI`, and `android.net.URL` rather than
  matching exact class names. This causes false positives on unrelated JDK
  types whose names begin with those strings, such as `java.net.URLConnection`,
  `java.net.URLClassLoader`, `java.net.URLEncoder`, `java.net.URLDecoder`, and
  `java.net.URISyntaxException`.
- Because `checkUri` runs in `legacyCheckType`, it only checks fields,
  parameters, and return types (skipping record components, type parameters,
  superclasses, interfaces, and `throws` clauses).
- The check also fires on non-Android JVM and Kotlin Multiplatform libraries
  where `android.net.Uri` does not exist.
