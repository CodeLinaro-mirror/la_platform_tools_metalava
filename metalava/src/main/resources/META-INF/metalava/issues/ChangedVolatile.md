## Why This Happens

The `volatile` modifier was either added to or removed from a previously
released field.

Removing `volatile` from a shared field weakens its Java Memory Model visibility
guarantees and can introduce subtle concurrency bugs in existing callers that
relied on volatile reads and writes.

## Example

```java
// Previously released API
public class WorkerState {
    public volatile boolean cancelled;
}
```

```java
// Risky: removing volatile weakens memory-visibility guarantees for callers.
public class WorkerState {
    public boolean cancelled;
}
```

## How to Fix

- Do not remove `volatile` from a previously released public field.
- If you are *adding* `volatile` to fix a concurrency defect on an existing
  public field, review the change and suppress or baseline `ChangedVolatile`.
- Prefer exposing accessor methods rather than mutable public fields in new
  APIs.

## Relationship to API Guidelines and Limitations

- Per JLS §13.4.9, adding or removing `volatile` does not change JVM field
  descriptors and is binary- and source-compatible. Adding `volatile` strictly
  strengthens memory-visibility guarantees and is not forbidden by Android API
  guidelines, yet Metalava currently reports *both* adding and removing
  `volatile` as an `error`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
