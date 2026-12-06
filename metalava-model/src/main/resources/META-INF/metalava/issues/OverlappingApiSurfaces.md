## Why This Happens

An API element carries show annotations for multiple API surfaces where one
surface is already a subset of another (for example, annotating the same method
with both `@SystemApi` and `@TestApi` when `test` extends `system`).

Because the wider surface automatically inherits every element from its base
surface, repeating the wider surface's annotation is redundant and obscures the
true intended audience of the API.

## Example

```java
// Redundant: @TestApi is unnecessary when @SystemApi is already included in test API.
@SystemApi
@TestApi
public void resetState() {}
```

```java
// Valid: declare only the narrowest applicable API surface annotation.
@SystemApi
public void resetState() {}
```

## How to Fix

- Remove the redundant show annotation for the wider API surface, keeping only
  the most specific (narrowest) surface annotation that should expose the API.
