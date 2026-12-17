## Why This Happens

A source method that is explicitly hidden (`@Hide` / `@hide`) or soft-removed
(`@RemovedFromApi`) overrides a visible API method declared on a supertype
loaded from the compilation classpath (such as `java.lang.Object` or a platform
base class outside the current source set).

Because callers can invoke the method polymorphically via the classpath
supertype, hiding the override does not prevent runtime invocation and can
confuse stubs or documentation.

## How to Fix

- Remove `@Hide` / `@hide` from the overriding method so its API visibility
  matches the classpath supertype.

## Limitations

This issue defaults to `hidden` and complements `HidingApiMethodOverride`
(which checks overrides of source supertypes). It exempts `final` classes hiding
`protected` superclass methods.
