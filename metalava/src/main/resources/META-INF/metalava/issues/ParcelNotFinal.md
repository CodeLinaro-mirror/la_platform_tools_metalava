## Why This Happens

A public type implementing `android.os.Parcelable` is not declared `final`.

`Parcelable` wire formats are tightly coupled to the concrete class's
`writeToParcel` and `CREATOR` layout. Allowing external subclasses breaks
wire-format evolution and can allow untrusted subclasses to interfere with IPC
serialization and deserialization.

## Example

```java
// Non-final Parcelable class can be subclassed externally.
public class SensorReading implements Parcelable {
    ...
}
```

```java
// Final Parcelable class prevents unsafe external subclassing.
public final class SensorReading implements Parcelable {
    ...
}
```

## How to Fix

- Mark the `Parcelable` class `final`.
- If you need polymorphism across several `Parcelable` value types, model
  composition or a closed set of `final` `Parcelable` classes rather than an
  open subclass hierarchy.

## Relationship to API Guidelines and Limitations

- Metalava checks `cls.implements("android.os.Parcelable")` without excluding
  sub-interfaces or `abstract` base classes (which cannot be `final`), causing
  false positives on interfaces extending `Parcelable` and abstract base
  classes.
- Metalava enforces this rule uniformly even on unbundled libraries, whereas the
  Android API Guidelines' strict finality requirement is primarily targeted at
  platform-defined `Parcelable` classes.
