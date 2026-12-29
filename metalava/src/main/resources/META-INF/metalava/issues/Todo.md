## Why This Happens

Documentation on a public `android.*` API element contains a literal `TODO:` or
`TODO(` marker. Unfinished internal reminders must not appear in published SDK
reference documentation.

## Example

```java
/**
 * Starts the session.
 * TODO: Document threading behavior.
 */
public void startSession() {}
```

```java
/**
 * Starts the session asynchronously on the caller-provided executor.
 */
public void startSession() {}
```

## How to Fix

- Finish writing the intended documentation and remove the `TODO` marker, or
  move internal engineering notes into regular code comments outside the Javadoc
  block.

## Limitations

This check runs only on `android.*` packages (excluding `android.icu.*`) and
matches only literal `TODO:` and `TODO(` substrings; it does not flag bare
`TODO ` without punctuation, `FIXME`, or unfinished placeholders in `androidx.*`
libraries.
