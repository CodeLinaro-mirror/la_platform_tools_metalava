## Why This Happens

An annotation instance processed by Metalava's annotation binding layer omits a
required attribute that has no default value in the annotation's definition.

## How to Fix

- Provide an explicit value for the missing required attribute on the
  annotation.
