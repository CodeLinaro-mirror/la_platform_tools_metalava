## Why This Happens

A Java method accepts a SAM-convertible (Single Abstract Method) interface parameter
before its final parameter, and the final parameter is not itself SAM-convertible.

Kotlin allows callers to move the final lambda argument outside the parentheses
(`doWork(id) { ... }`) only when the SAM parameter is placed last. Placing a SAM
parameter earlier forces Kotlin callers to pass the lambda inside parentheses, degrading
readability.

## Example

```java
// SAM parameter Runnable appears before the timeout parameter.
public void schedule(@NonNull Runnable task, long delayMillis) { ... }
```

```java
// Placing the SAM parameter last enables Kotlin trailing-lambda syntax.
public void schedule(long delayMillis, @NonNull Runnable task) { ... }
```

## How to Fix

- Reorder the Java method's parameters so the SAM-convertible interface (for example,
  `Runnable`, `Consumer`, `OnClickListener`, or a single-method callback) is the last
  parameter.
- Note that this rule takes precedence over putting optional parameters last when
  designing overloaded Java methods.

## Limitations

- Metalava runs this check only on non-constructor Java methods; Java constructors (for
  example, `new Worker(Runnable r, int id)`) and Kotlin functions/constructors with
  lambda or `fun interface` parameters are not checked.
- `java.util.concurrent.Executor` and `java.lang.Iterable` are explicitly exempted, but
  other stateful single-method interfaces that are not intended as lambdas (such as
  `Closeable`, `AutoCloseable`, or `Comparable`) can still trigger false positives.
- If the final parameter is also SAM-convertible, earlier SAM parameters are not flagged.
- See also the Android API guideline `#callbacks-sam-params` alongside the Kotlin-Java
  interop guide's `#lambda-parameters`.
