## Why This Happens

A public subclass of one of the four core Android component base classes does
not end with the corresponding suffix:

- `android.app.Service` -> `*Service` or `*ServiceCompat`
- `android.content.ContentProvider` -> `*Provider` or `*ProviderCompat`
- `android.content.BroadcastReceiver` -> `*Receiver` or `*ReceiverCompat`
- `android.app.Activity` -> `*Activity` or `*ActivityCompat`

Preserving the component suffix in subclass names makes the class's lifecycle
and manifest role immediately obvious to developers reading code or manifests.

## Example

```java
// Subclass of Service does not end with Service (or ServiceCompat).
public abstract class MediaPlaybackHandler extends Service {}
```

```java
// Subclass name ends with Service.
public abstract class MediaPlaybackService extends Service {}
```

## How to Fix

- Rename the subclass to end with the suffix matching its component base class
  (`Service`, `Provider`, `Receiver`, or `Activity`, or the `*Compat` variant
  for compatibility libraries).

## Relationship to API Guidelines and Limitations

- Despite the issue name `ContextNameSuffix`, Metalava does **not** check direct
  subclasses of `android.content.Context` (such as `ContextWrapper`), while it
  does check `ContentProvider` and `BroadcastReceiver` (which do not extend
  `Context`).
- Only these four component base classes are checked; other base-class naming
  conventions covered by the general subclass naming guideline (such as `*View`,
  `*Layout`, or `*Drawable`) are not enforced by this issue.
