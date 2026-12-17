## Why This Happens

A type that implements `android.os.Parcelable` does not declare a `CREATOR`
field, a `writeToParcel` method, or a `describeContents` method.

Android's IPC and `Bundle` unmarshaling infrastructure looks up the static
`CREATOR` field reflectively to instantiate `Parcelable` objects and relies on
`writeToParcel(Parcel, int)` and `describeContents()` to serialize them.
Missing any of these members causes `BadParcelableException` at runtime.

## Example

```java
// Implements Parcelable without exposing CREATOR.
public final class DeviceInfo implements Parcelable {
    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) { ... }

    @Override
    public int describeContents() {
        return 0;
    }
}
```

```java
// Implements Parcelable with CREATOR, writeToParcel, and describeContents.
public final class DeviceInfo implements Parcelable {
    @NonNull
    public static final Parcelable.Creator<DeviceInfo> CREATOR =
            new Parcelable.Creator<DeviceInfo>() {
                @Override
                public DeviceInfo createFromParcel(@NonNull Parcel in) {
                    return new DeviceInfo(in);
                }

                @Override
                public DeviceInfo[] newArray(int size) {
                    return new DeviceInfo[size];
                }
            };

    @Override
    public void writeToParcel(@NonNull Parcel dest, int flags) { ... }

    @Override
    public int describeContents() {
        return 0;
    }
}
```

## How to Fix

- Declare a `public static final Parcelable.Creator<YourClass> CREATOR` field,
  `public void writeToParcel(@NonNull Parcel dest, int flags)`, and
  `public int describeContents()` on every concrete `Parcelable` class.
- Keep the `Parcel`-taking constructor private (see `ParcelConstructor`).

## Limitations

- Metalava checks `cls.implements("android.os.Parcelable")` without excluding
  sub-interfaces or `abstract` base classes, so an interface extending
  `Parcelable` or an abstract `Parcelable` base class triggers false positives.
- Metalava inspects only members declared directly on the class
  (`includeSuperClassMethods = false`), so a subclass that inherits
  `describeContents()` or `writeToParcel()` from a superclass can be falsely
  flagged.
- Only the presence of names (`CREATOR`, `writeToParcel`, `describeContents`) is
  verified; Metalava does not verify `CREATOR`'s `static final` modifiers or
  generic type parameter, nor the exact signatures of `writeToParcel` and
  `describeContents`.
