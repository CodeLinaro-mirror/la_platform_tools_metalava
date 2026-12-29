## Why This Happens

A `Parcelable` type exposes a visible (public or protected) single-parameter
constructor taking `android.os.Parcel`.

`Parcelable` instances should be inflated through their static `CREATOR`
(`Parcelable.Creator<T>`), not through a raw `Parcel` constructor. Exposing a
`Parcel` constructor leaks the internal serialization format into the public API
and prevents callers from using standard `Parcelable` creation mechanisms.

## Example

```java
// Exposes raw Parcel constructor in the public API.
public final class TrackInfo implements Parcelable {
    public TrackInfo(@NonNull Parcel in) { ... }
}
```

```java
// Keep the Parcel constructor private and expose inflation through CREATOR.
public final class TrackInfo implements Parcelable {
    private TrackInfo(@NonNull Parcel in) { ... }

    @NonNull
    public static final Parcelable.Creator<TrackInfo> CREATOR =
            new Parcelable.Creator<TrackInfo>() {
                @Override
                public TrackInfo createFromParcel(@NonNull Parcel in) {
                    return new TrackInfo(in);
                }

                @Override
                public TrackInfo[] newArray(int size) {
                    return new TrackInfo[size];
                }
            };
}
```

## How to Fix

- Make the `Parcel` constructor `private` (or package-private) and inflate
  instances from `CREATOR.createFromParcel(Parcel)`.

## Limitations

- Metalava only checks single-parameter constructors whose parameter type is
  `android.os.Parcel`; multi-parameter constructors such as `(Parcel, int)` or
  `(Parcel, ClassLoader)` are not flagged.
- Metalava reports at most one matching constructor per class (`firstOrNull`).
