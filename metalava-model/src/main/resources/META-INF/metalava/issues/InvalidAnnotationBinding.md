## Why This Happens

Metalava could not bind an annotation instance to its typed annotation schema—
for example, an annotation attribute has an unexpected or unconvertible value
type, an annotation is applied to an incompatible target item kind, or an
annotation proxy invocation failed while reading attribute metadata.

## How to Fix

- Check the diagnostic message to identify the annotation and attribute that
  failed binding.
- Ensure the annotation is applied to a valid target element and that every
  attribute value has the exact type expected by the annotation definition.
