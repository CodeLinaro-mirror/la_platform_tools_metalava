## Why This Happens

A Javadoc comment uses the removed `@doconly` block tag instead of an
annotation configured under `<api-surfaces>/<doc-only>` in Metalava's XML
configuration.

## How to Fix

- Remove the `@doconly` Javadoc tag and replace it with the doc-only annotation
  configured for your project's API surfaces.
