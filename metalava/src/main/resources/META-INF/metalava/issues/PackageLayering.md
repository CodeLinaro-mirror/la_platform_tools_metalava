## Why This Happens

A field, method/constructor return type, or parameter in a lower-layer
`android.*` package references a type from a higher-layer `android.*` package.

Android platform packages are organized into dependency layers from foundational
utilities (`android.util`, `android.os`) up through graphics, content, views,
widgets, application components (`android.app`), and high-level services
(`android.service`, `android.webkit`, `android.appwidget`). Lower layers must
not depend on higher layers to prevent circular dependencies and keep core
packages modular.

## Example

```java
package android.os;

// Lower-layer android.os depends on higher-layer android.app.Activity.
public final class PowerMonitor {
    @Nullable
    public android.app.Activity getActivity() { ... }
}
```

```java
package android.app;

// Place APIs that depend on Activity in an appropriately layered package.
public final class PowerMonitor {
    @Nullable
    public Activity getActivity() { ... }
}
```

## How to Fix

- Move the API class or method to a package at or above the layer of the types
  it references, or refactor the signature to accept a lower-layer abstraction
  (for example, a token or identifier instead of an `Activity` or `View`).

## Relationship to API Guidelines and Limitations

- Metalava checks only 21 exact hardcoded package names (`android.util` through
  `android.service` / `android.print`, including `android.graphics.drawable`)
  and ignores all other subpackages (for example, `android.os.*` or
  `android.app.*`).
- Only fields, parameters, and return types are inspected; superclasses,
  implemented interfaces, type-parameter bounds, and `throws` clauses are not
  checked.
- **Known bug on method parameters:** Because `checkLayering` skips to the next
  callable whenever `returnType` is not in a ranked package (including `void`,
  primitives, and `java.lang.*`), parameter types on such methods are not
  inspected.
- **Known bug in generic types:** `PackageRank` retains the highest numeric
  (lowest-layer) rank across all classes inside a generic type rather than the
  lowest numeric (highest-layer) rank. As a result, a lower-layer wrapper or
  sibling type argument (such as `android.util.Pair<android.app.Activity, String>`)
  masks a layering violation on its higher-layer type argument.
- The public Android API Guidelines state the layering principle without
  publishing the explicit rank ordering table.
