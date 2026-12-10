## Why This Happens

A public class directly extends `android.os.Binder` or directly implements
`android.os.IInterface`.

Raw AIDL-generated interfaces and `Binder` stubs are low-level IPC transport
mechanisms that expose `RemoteException`, lack argument validation, are hard to
evolve cleanly with builders or overloads, and do not follow Android Java/Kotlin
API conventions.

## Example

```java
// Directly exposes an AIDL interface in the public API.
public interface IAudioService extends IInterface {
    void setVolume(int level) throws RemoteException;
}
```

```java
// Wrap the internal AIDL interface in a clean public Manager class.
public final class AudioManager {
    public void setVolume(int level) {
        try {
            mService.setVolume(level);
        } catch (RemoteException e) {
            throw e.rethrowFromSystemServer();
        }
    }
}
```

## How to Fix

- Hide the AIDL-generated `IInterface` and `Binder` stub classes from the public
  API and wrap them behind a clean `final` public manager or client class that
  validates arguments, uses standard Android types, and handles
  `RemoteException` via `rethrowFromSystemServer()`.

## Relationship to API Guidelines and Limitations

- Metalava checks only direct `extends android.os.Binder` and direct
  `implements android.os.IInterface` on class declarations.
- It does not detect transitive subclasses of `Binder`/`IInterface`, does not
  flag methods or fields that accept or return raw `Binder`/`IBinder` tokens
  (even though the Android API Guidelines also prohibit raw `IBinder` tokens in
  public APIs), and does not detect other raw IDL types such as protobuf or
  FlatBuffers classes.
