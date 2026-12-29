## Why This Happens

A subclass of `android.app.Service` declares a `SERVICE_INTERFACE` constant, or
a subclass of `android.content.ContentProvider` declares a `PROVIDER_INTERFACE`
constant, whose compile-time `String` value does not match the declaring class's
fully qualified name.

Android components bind to services and providers using intent actions declared
in manifests. Setting `SERVICE_INTERFACE` (or `PROVIDER_INTERFACE`) to the exact
fully qualified class name prevents action collisions across packages and keeps
manifest declarations predictable.

## Example

```java
package com.example.media;

// Constant value does not match the fully qualified class name.
public abstract class MediaPlaybackService extends Service {
    public static final String SERVICE_INTERFACE =
            "com.example.media.ACTION_MEDIA_PLAYBACK";
}
```

```java
package com.example.media;

// Value matches the declaring class's fully qualified name.
public abstract class MediaPlaybackService extends Service {
    public static final String SERVICE_INTERFACE =
            "com.example.media.MediaPlaybackService";
}
```

## How to Fix

- Set `SERVICE_INTERFACE` (on `Service` subclasses) or `PROVIDER_INTERFACE` (on
  `ContentProvider` subclasses) to the exact fully qualified name of the
  declaring class as a compile-time `String` literal.
- On Android platform services, also annotate `SERVICE_INTERFACE` with
  `@SdkConstant(SdkConstantType.SERVICE_ACTION)`.

## Relationship to API Guidelines and Limitations

- Metalava only validates the constant's value when `SERVICE_INTERFACE` or
  `PROVIDER_INTERFACE` is present; it does not check whether an abstract
  `Service` is missing `SERVICE_INTERFACE` or whether `@SdkConstant` is applied.
- The linked Android API Guideline covers `SERVICE_INTERFACE` on `Service`
  subclasses and does not explicitly mention `PROVIDER_INTERFACE`.
