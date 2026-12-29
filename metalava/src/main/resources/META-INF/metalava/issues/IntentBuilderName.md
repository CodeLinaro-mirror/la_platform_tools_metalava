## Why This Happens

A public method (on a class whose simple name is not `Intent`) returns
`android.content.Intent`, and its name does not start with `create` and end with
`Intent`.

Consistent `create<Foo>Intent()` naming tells callers that the method constructs
and returns a new `Intent` configured for a specific action or destination.

## Example

```java
// Factory method returning an Intent does not use create<Foo>Intent naming.
@NonNull
public Intent buildShareIntent(@NonNull Uri contentUri) { ... }
```

```java
// Use the create<Foo>Intent naming convention.
@NonNull
public Intent createShareIntent(@NonNull Uri contentUri) { ... }
```

## How to Fix

- Rename factory methods that create an `Intent` to `create<Description>Intent`
  (for example, `createShareIntent` or `createManageSettingsIntent`).
- If the method is a pure getter returning an existing stored `Intent` rather
  than creating a new one, suppress `IntentBuilderName` with a brief note.

## Relationship to API Guidelines and Limitations

- Metalava flags **every** method returning `android.content.Intent` (outside
  classes named `Intent`), whereas the Android API Guidelines apply specifically
  to intent creator/factory methods; as a result, accessors such as
  `getIntent()` trigger false positives.
- The exemption checks `containingClass.simpleName == "Intent"` rather than the
  fully qualified name `android.content.Intent`.
