## Why This Happens

A method in a class whose simple name ends with `Manager` returns an array type
whose string representation starts with `android.`.

In Android system services, returning a `List<? extends Parcelable>` (instead
of a raw `Parcelable[]` array) allows the binder IPC layer to transfer large
lists incrementally via `ParceledListSlice` without overflowing the binder
transaction buffer, and aligns with preferring collections over arrays in Java
and Kotlin APIs.

## Example

```java
// Manager method returns a raw array of an android.* type.
public final class DeviceManager {
    @NonNull
    public android.os.DeviceInfo[] getConnectedDevices() { ... }
}
```

```java
// Return a List instead of a raw array.
public final class DeviceManager {
    @NonNull
    public List<android.os.DeviceInfo> getConnectedDevices() { ... }
}
```

## How to Fix

- Change the return type from `Foo[]` to `List<Foo>` (returning an unmodifiable
  or defensive copy, and an empty list when no items are available).

## Relationship to API Guidelines and Limitations

- **Known early-return bug:** In `checkManagerList`, Metalava executes `return`
  instead of `continue` when it encounters a method returning a primitive type
  (including `void`). As a result, checking silently stops for all remaining
  methods in a `*Manager` class after the first primitive/`void`-returning
  method.
- **No `Parcelable` verification:** Metalava only checks whether the array type
  string starts with `android.` and does not verify whether the component type
  actually implements `android.os.Parcelable`.
- This check largely overlaps with `ArrayReturn` (which covers arrays generally
  and links to the general collection-over-array guideline) and relies on the
  `*Manager` class-name heuristic. The `ParceledListSlice`-specific rule is not
  separately documented in the public Android API Guidelines.
