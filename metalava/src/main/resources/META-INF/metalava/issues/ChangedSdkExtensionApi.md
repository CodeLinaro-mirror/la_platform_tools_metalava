## Why This Happens

A previously released class, callable, or field had an effective
`@SdkExtensionApi` floor (either declared directly on the item or inherited from
an enclosing class), and in the current API that floor was removed or changed to
a different version number.

Changing or removing an `@SdkExtensionApi` floor does not break binary or source
compatibility directly, but alters the SDK extension availability metadata
recorded for the API (which affects generated `api-versions.xml` history and
downstream compatibility lint checks). Adding an `@SdkExtensionApi` floor to a
previously unannotated item is allowed, and changes inherited solely from an
enclosing class are reported once on that class rather than repeated on each
member.

To support the post-finalization drift window before flag cleanup, changing a
previously released dessert-release floor (excluding
`SdkExtensions.AD_SERVICES` / `1000000`) to
`@SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)` is not reported when the
annotation is declared directly on an item guarded by a non-removal
`@FlaggedApi` (directly or via an enclosing class), or when inherited onto a
nested class that carries its own direct non-removal `@FlaggedApi` from an
enclosing class guarded by `@FlaggedApi`. Unflagged `FLAG_GUARDED` annotations,
dropped overriding member floors, transitions from `SdkExtensions.AD_SERVICES`,
and flagged changes to or removals of concrete floors are still reported.

## Example

```java
// Previously released API
@SdkExtensionApi(12)
public void startBackgroundSync() {}
```

```java
// Warning: changing or removing a released @SdkExtensionApi floor alters
// recorded SDK extension availability.
@SdkExtensionApi(14)
public void startBackgroundSync() {}
```

## How to Fix

- Restore the previously released `@SdkExtensionApi` floor value on the item or
  its enclosing class.
- If updating the recorded SDK extension floor is intentional (for example,
  fixing erroneous metadata), review the impact on `api-versions.xml` and
  baseline or suppress the warning if approved.

## Limitations

- `@SdkExtensionApi` floor evolution is not currently documented in the public
  Android API guidelines.
- This check applies to classes, callables, and fields, and does not flag adding
  a floor to an item that previously had none.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
