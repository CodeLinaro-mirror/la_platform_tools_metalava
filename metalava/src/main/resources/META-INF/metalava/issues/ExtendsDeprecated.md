## Why This Happens

A non-deprecated API class extends a deprecated superclass or directly
implements a deprecated interface. Introducing non-deprecated types that
inherit from deprecated supertypes expands a deprecated API hierarchy instead
of migrating away from it.

## How to Fix

- Remove the inheritance relationship to the deprecated supertype and migrate
  to its non-deprecated replacement.
- If the subclass is itself legacy, mark it `@Deprecated` with a migration
  strategy in its `@deprecated` Javadoc tag or Kotlin `@Deprecated(message = ...)`.

## Relationship to API Guidelines and Limitations

This issue defaults to `hidden` and is not yet codified as a standalone rule in
the Android API Council guidelines (though `#deprecation-changes` advises
against expanding deprecated API surfaces). Metalava checks direct interfaces
and superclass deprecation status on visible classes.
