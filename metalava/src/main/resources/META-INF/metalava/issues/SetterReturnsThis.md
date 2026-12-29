## Why This Happens

A `set*`, `add*`, or `clear*` method on a `*Builder` class either:

1. Does not return the builder type (after type erasure), for example returning
   `void` instead of `Builder`.
2. Declares a `@Nullable` return type instead of `@NonNull`.

Returning a non-null `this` from every builder mutator enables fluent method
chaining (`new Foo.Builder().setA(1).setB(2).build()`).

## Example

```java
// Builder setters return void or a nullable builder.
public static final class Builder {
    public void setTitle(@NonNull String title) { ... }

    @Nullable
    public Builder setPriority(int priority) { ... }

    @NonNull
    public AlertConfig build() { ... }
}
```

```java
// Builder setters return @NonNull Builder (returning `this`).
public static final class Builder {
    @NonNull
    public Builder setTitle(@NonNull String title) {
        mTitle = title;
        return this;
    }

    @NonNull
    public Builder setPriority(int priority) {
        mPriority = priority;
        return this;
    }

    @NonNull
    public AlertConfig build() { ... }
}
```

## How to Fix

- Change the return type of every `set*`, `add*`, and `clear*` method on the
  builder to `@NonNull Builder` (or the self type parameter `T` on a generic
  base builder) and return `this`.

## Limitations

- Metalava checks only the erased return type and return nullability; it cannot
  verify from signatures that the method body actually returns `this`.
- Builders that extend another class or implement an interface are skipped
  completely, so subclasses extending a generic base builder
  (`TypeBuilder<T extends TypeBuilder<T>> extends Builder<T>`) are not checked.
- Prefix matching (`set`, `add`, `clear`) does not check for a camelCase word
  boundary.
