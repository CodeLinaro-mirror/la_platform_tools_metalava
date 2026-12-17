## Why This Happens

A non-`final`, non-`static` method on a subclass of `android.app.Service`,
`android.content.ContentProvider`, `android.content.BroadcastReceiver`, or
`android.app.Activity` does not follow the `on<Event>` naming pattern
(`on[A-Z][a-z0-9][a-zA-Z0-9]*`).

Android component subclasses distinguish overridable lifecycle and event hooks
(named `on*`) from framework-provided helper methods (marked `final`). Leaving
a non-`on*` method overridable obscures whether subclasses are expected to
override it.

## Example

```java
// Overridable non-on* method on a Service subclass.
public abstract class CustomService extends Service {
    public abstract void handleRequest(@NonNull Bundle extras);
    public void notifyReady() {}
}
```

```java
// Use on<Event> for hooks subclasses implement, and mark helper methods final.
public abstract class CustomService extends Service {
    public abstract void onHandleRequest(@NonNull Bundle extras);
    public final void notifyReady() {}
}
```

## How to Fix

- If subclasses are intended to override the method in response to an event or
  lifecycle callback, rename it to `on<Event>` (for example, `onHandleRequest`).
- If subclasses are not expected to override the method (it is a helper invoked
  by the subclass), mark the method itself `final`.

## Relationship to API Guidelines and Limitations

- This rule specific to `Service`, `ContentProvider`, `BroadcastReceiver`, and
  `Activity` subclasses is not documented in the public Android API Guidelines.
- Metalava checks only `method.modifiers.isFinal || method.modifiers.isStatic`
  (not whether the enclosing class is `final`), so in Java marking only the
  component class `final` does not satisfy `OnNameExpected`; the method itself
  must be marked `final`.
- Metalava uses `on[A-Z][a-z0-9][a-zA-Z0-9]*`, which requires at least four
  characters and a lowercase letter or digit as the fourth character, rejecting
  short names like `onX()` or names like `onIOError()`.
