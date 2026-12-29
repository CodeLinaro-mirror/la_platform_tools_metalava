## Why This Happens

An API class extends a hidden superclass and inherits a concrete method that
Metalava must inline into the public subclass stub, but substituting the
subclass's generic type arguments changes the method's JVM erased signature
compared to the hidden superclass declaration.

If callers compile against stubs with the altered erased descriptor while the
runtime class only provides the original superclass descriptor (without a
matching bridge method), calls fail at runtime with `NoSuchMethodError`.

## Example

```java
@Hide
public class HiddenBase<T> {
    public void accept(T value) {} // Erased descriptor: (Ljava/lang/Object;)V
}

// Inlining accept(String) into stubs would emit (Ljava/lang/String;)V,
// which does not match HiddenBase.accept(Object) at runtime.
public class PublicSub extends HiddenBase<String> {}
```

```java
// Explicitly override the method in PublicSub so the compiler generates
// both accept(String) and the bridge method accept(Object).
public class PublicSub extends HiddenBase<String> {
    @Override
    public void accept(String value) {
        super.accept(value);
    }
}
```

## How to Fix

- Override the inherited method directly in the visible subclass so the Java or
  Kotlin compiler emits the matching method and bridge method in bytecode.
- Alternatively, expose the superclass on the API surface or replace hidden
  inheritance with composition.

## Limitations

This check is reported on the hidden superclass method being inherited. It
detects erased-signature mismatches during hidden-aspect inlining and does not
verify runtime behavioral compatibility.
