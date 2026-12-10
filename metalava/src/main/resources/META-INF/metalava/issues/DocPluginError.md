## Why This Happens

A documentation plugin configured via `--doc-plugin` emitted an error
diagnostic while processing an API element, or violated a Metalava doc-plugin
runtime contract—such as supplying an invalid API version label or attempting to
insert documentation at an unsupported target or placement.

## How to Fix

- Follow the specific message emitted by the documentation plugin on the
  annotated API element.
- If the error reports an invalid API version label or unsupported documentation
  target/placement, fix the documentation plugin implementation or its
  configuration.

## Limitations

Documentation plugins run only during documentation-enhancement invocations
(when `--doc-stubs` or `--enhance-documentation` is enabled alongside
`--doc-plugin`); signature-only runs do not execute doc plugins.
