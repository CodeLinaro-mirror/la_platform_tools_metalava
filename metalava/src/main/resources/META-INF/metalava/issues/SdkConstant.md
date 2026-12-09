## Why This Happens

An `android.*` constant field whose name contains `ACTION` documents a broadcast
or activity intent action (mentioning `"Broadcast Action:"`, `"protected
intent"` + `"system"`, or `"Activity Action:"`), but is missing the
`@SdkConstant` annotation (`BROADCAST_INTENT_ACTION` or
`ACTIVITY_INTENT_ACTION`).

The Android API guidelines require `@SdkConstant` on SDK action, category, and
feature constants so build and IDE tooling can expose them for manifest
completion and inspection.

## Example

```java
// Missing @SdkConstant on an activity intent action.
/**
 * Activity Action: Launch the device picker.
 */
public static final String ACTION_PICK_DEVICE = "android.app.action.PICK_DEVICE";
```

```java
// Annotated with @SdkConstant.
/**
 * Activity Action: Launch the device picker.
 */
@SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)
public static final String ACTION_PICK_DEVICE = "android.app.action.PICK_DEVICE";
```

## How to Fix

- Add `@SdkConstant(SdkConstantType.BROADCAST_INTENT_ACTION)` or
  `@SdkConstant(SdkConstantType.ACTIVITY_INTENT_ACTION)` as appropriate.

## Limitations

This check runs only on `android.*` packages (excluding `android.icu.*` and
`android.support.*`) and triggers heuristically from Javadoc wording. Although
the Android API guidelines also require `@SdkConstant` for `SERVICE_ACTION`
(such as `SERVICE_INTERFACE`), `INTENT_CATEGORY`, and `FEATURE`, Metalava
currently checks only broadcast and activity action constants here.
