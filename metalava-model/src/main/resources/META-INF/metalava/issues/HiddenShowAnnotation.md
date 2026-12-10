## Why This Happens

An API element is annotated with a show annotation for a non-public API surface
(such as `@SystemApi` or `@TestApi`) while also carrying a legacy `@hide`
Javadoc block tag.

When an item carries a show annotation like `@SystemApi` or `@TestApi`, Metalava
already excludes it from the public API surface without needing `@hide`. Adding
`@hide` alongside a show annotation is redundant and error-prone.

## Example

```java
// Redundant @hide Javadoc tag on a @SystemApi method.
/**
 * Performs privileged setup.
 * @hide
 */
@SystemApi
public void performPrivilegedSetup() {}
```

```java
// Valid: @SystemApi alone excludes the method from the public surface.
/**
 * Performs privileged setup.
 */
@SystemApi
public void performPrivilegedSetup() {}
```

## How to Fix

- Remove the `@hide` Javadoc tag when the element is already annotated with a
  show annotation such as `@SystemApi` or `@TestApi`.

## Limitations

Metalava currently checks only the `@hide` Javadoc block tag and does not yet
report the same redundancy when an `@android.annotation.Hide` annotation is
combined with a show annotation.
