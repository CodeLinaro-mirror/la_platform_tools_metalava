## Why This Happens

A public class (rather than an `interface`) has a simple name ending with
`Listener`.

Defining listeners as interfaces lets callers implement them on existing
classes, take advantage of Kotlin SAM (lambda) conversion for single-method
listeners, and avoid consuming a class's single superclass slot.

## Example

```java
// Listener declared as an abstract class instead of an interface.
public abstract class OnClickListener {
    public abstract void onClick(@NonNull View view);
}
```

```java
// Listener declared as an interface (supports lambdas and multiple inheritance).
public interface OnClickListener {
    void onClick(@NonNull View view);
}
```

## How to Fix

- Change the `*Listener` class into an `interface`.
- For multi-method listeners where callers may only care about a subset of
  events, provide empty `default` method implementations on the interface.
- Only use an `abstract class` if the type must hold private state or enforce
  base-class behavior; in that case, give it a name that does not end with
  `Listener`.

## Relationship to API Guidelines and Limitations

- Metalava's diagnostic message still suggests *"or otherwise renamed
  Callback"*, reflecting an obsolete pre-Java-8 rule (`CallbackInterface`).
  Under current Android API Guidelines, multi-method `*Callback` types should
  also prefer `interface` with `default` methods rather than `abstract class`.
- Only checks types whose simple name ends with `Listener`.
