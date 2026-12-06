## Why This Happens

An explicitly `@Deprecated` API element is being emitted into the API surface.
This optional audit issue is disabled by default (`hidden`) and can be enabled
when auditing deprecated declarations in an API surface.

## How to Fix

- If you are introducing a new API, do not add it as `@Deprecated` from the
  start (see `#deprecation`).
- For existing deprecated APIs, keep this issue `hidden` (the default) or
  baseline expected entries during audits.

## Limitations

This issue defaults to `hidden`. Metalava currently reports it only for
explicitly deprecated methods (not fields, constructors, or properties, and an
existing branch bug prevents visible deprecated classes from reporting it). It
does not check whether a deprecated API includes a meaningful migration
strategy or whether it has been deprecated for a full release cycle before
removal.
