## Why This Happens

A non-`static`, non-`final` method in a non-`final` `*Callback` or `*Listener`
type does not follow the `on<Event>` naming convention (matched by
`on[A-Z][a-z0-9][a-zA-Z0-9]*`).

Prefixing callback and listener methods with `on` makes it immediately clear at
implementation sites that the method is invoked reactively in response to an
event.

## Example

```java
// Callback method does not follow on<Event> naming.
public interface DownloadCallback {
    void progressChanged(int percent);
}
```

```java
// Callback method starts with "on" followed by the event name.
public interface DownloadCallback {
    void onProgressChanged(int percent);
}
```

## How to Fix

- Rename the callback or listener method to `on<Event>` (for example,
  `onProgressChanged` or `onCompleted`).
- If the method is a helper on a callback class that subclasses should not
  override, mark it `final` or `static` (or move it out of the callback type).

## Limitations

- Metalava identifies callbacks purely by class name suffix (`*Callback` or
  `*Listener`) on non-`final` types, so callbacks named differently are not
  checked and non-`final` helper classes ending in `Callback`/`Listener` may
  trigger false positives.
- The pattern `on[A-Z][a-z0-9][a-zA-Z0-9]*` requires at least four characters
  with a lowercase letter or digit in the fourth position, rejecting short names
  like `onX()` or names with an uppercase fourth letter like `onIOError()`.
- Metalava does not verify verb tense (present vs. past) on callback method
  names.
- `android.telephony.ims.ImsCallSessionListener` is explicitly exempt.
