## Why This Happens

A public API class extends `android.os.AsyncTask` or `android.app.Activity`.

- `AsyncTask` is deprecated and is an internal execution mechanism rather than an API
  contract; exposing it couples callers to a rigid threading model.
- `Activity` subclasses cannot be composed with other `Activity` base classes (Java and
  Kotlin have single class inheritance), forcing callers to choose between conflicting
  base activities.

## Example

```java
// Forces callers to inherit from a library-specific Activity base class.
public class PaymentActivity extends Activity { ... }
```

```java
// Provides a composable helper or ActivityResultContract instead of an Activity subclass.
public final class PaymentLauncher {
    public PaymentLauncher(@NonNull Activity activity) { ... }
}
```

## How to Fix

- Instead of extending `AsyncTask`, expose an asynchronous API using Kotlin `suspend`
  functions, `ListenableFuture` (in libraries), or `OutcomeReceiver` with an `Executor`
  and optional `CancellationSignal` (in platform APIs).
- Instead of asking callers to extend a custom `Activity` subclass, expose a composable
  helper class, delegate, `LifecycleObserver`, or `ActivityResultContract` that operates
  on an existing `Activity`.

## Limitations

- Metalava only flags subclasses of `android.os.AsyncTask` and `android.app.Activity`; it
  does not enforce the related guideline against adding new `android.view.View`
  subclasses in `android.*` platform packages (`#classes-no-new-framework-views`).
- The diagnostic message for `AsyncTask` mentions listeners and `ListenableFuture`,
  omitting newer alternatives such as Kotlin `suspend` functions and `OutcomeReceiver`.
