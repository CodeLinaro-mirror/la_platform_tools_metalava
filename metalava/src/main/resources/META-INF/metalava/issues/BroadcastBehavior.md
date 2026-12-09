## Why This Happens

An `android.*` `ACTION` constant field's documentation describes a broadcast
intent (mentioning `"Broadcast Action:"` or both `"protected intent"` and
`"system"`), but the field is not annotated with `@BroadcastBehavior`.

`@BroadcastBehavior` documents whether a broadcast is protected, registered-only,
explicit, or includes background receivers so callers and doc tooling know how
the broadcast behaves.

## Example

```java
// Missing @BroadcastBehavior on a broadcast action constant.
/**
 * Broadcast Action: Sent when device state changes.
 */
@SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
public static final String ACTION_STATE_CHANGED = "android.app.action.STATE_CHANGED";
```

```java
// Annotated with @BroadcastBehavior.
/**
 * Broadcast Action: Sent when device state changes.
 */
@BroadcastBehavior(protectedBroadcast = true)
@SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)
public static final String ACTION_STATE_CHANGED = "android.app.action.STATE_CHANGED";
```

## How to Fix

- Add `@BroadcastBehavior(...)` specifying the broadcast's delivery attributes.
- Consider whether a listener or callback API is more appropriate than adding a
  new broadcast intent, per Android API guidelines.

## Limitations

This check runs only on `android.*` packages (excluding `android.icu.*` and
`android.support.*`) and
triggers heuristically from documentation phrases (`"Broadcast Action:"` or
`"protected intent"` + `"system"`). It cannot verify that the declared
`@BroadcastBehavior` flags match actual `sendBroadcast` runtime behavior, and
`@BroadcastBehavior` itself is not currently documented in the public Android
API guidelines.
